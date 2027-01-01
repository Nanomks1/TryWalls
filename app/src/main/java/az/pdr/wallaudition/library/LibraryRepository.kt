package az.pdr.wallaudition.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import az.pdr.wallaudition.data.WallAuditionDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class Wallpaper(
    val uri: Uri,
    val name: String,
    val fingerprint: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
) {
    val hasFingerprint: Boolean get() = fingerprint.isNotEmpty()
    val decisionKey: String get() = fingerprint.ifEmpty { "" }
}

/**
 * Fast two-stage SAF library loader:
 * 1) scanMetadata() walks the folder cursor only (never opens image streams)
 *    so even 1,143+ photos appear quickly with live progress counts.
 * 2) computePendingFingerprints() hashes only uncached/changed files in a
 *    bounded parallel batch in the background, flushing to SQLite in chunks.
 * ensureFingerprint() computes a single image hash immediately if the user
 * interacts with it before background hashing reaches it.
 */
class LibraryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val db = WallAuditionDatabase.getInstance(appContext)

    fun savedFolder(): Uri? =
        prefs.getString(KEY_FOLDER, null)?.let(Uri::parse)

    fun saveFolder(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        prefs.edit().putString(KEY_FOLDER, uri.toString()).apply()
        db.upsertFolder(uri)
    }

    suspend fun loadCached(folder: Uri): List<Wallpaper> = withContext(Dispatchers.IO) {
        db.loadWallpapers(folder)
    }

    suspend fun scanMetadata(
        folder: Uri,
        onCountUpdate: (Int) -> Unit = {},
    ): List<Wallpaper> = withContext(Dispatchers.IO) {
        val cached = db.loadCachedFingerprints(folder)
        val rootId = DocumentsContract.getTreeDocumentId(folder)
        val found = mutableListOf<Wallpaper>()
        val stack = ArrayDeque<String>()
        val visited = mutableSetOf<String>()
        stack.add(rootId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        var lastReported = 0
        while (stack.isNotEmpty()) {
            val parentId = stack.removeLast()
            if (!visited.add(parentId)) continue
            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(folder, parentId)
            appContext.contentResolver.query(
                childrenUri,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: id
                    val mime = cursor.getString(2) ?: continue
                    when {
                        mime == DocumentsContract.Document.MIME_TYPE_DIR -> stack.add(id)
                        mime.startsWith("image/") && mime != "image/svg+xml" -> {
                            val sizeBytes = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                            val lastModified = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                            val uri = DocumentsContract.buildDocumentUriUsingTree(folder, id)
                            val cachedMeta = cached[uri.toString()]
                            val reusedFingerprint = if (
                                cachedMeta != null &&
                                cachedMeta.fingerprint.isNotEmpty() &&
                                cachedMeta.sizeBytes == sizeBytes &&
                                cachedMeta.lastModified == lastModified &&
                                sizeBytes > 0L
                            ) {
                                cachedMeta.fingerprint
                            } else {
                                ""
                            }
                            found.add(
                                Wallpaper(
                                    uri = uri,
                                    name = name,
                                    fingerprint = reusedFingerprint,
                                    mimeType = mime,
                                    sizeBytes = sizeBytes,
                                    lastModified = lastModified,
                                ),
                            )
                            if (found.size - lastReported >= 25) {
                                lastReported = found.size
                                val countSnapshot = found.size
                                withContext(Dispatchers.Main) {
                                    onCountUpdate(countSnapshot)
                                }
                            }
                        }
                    }
                }
            }
        }
        val finalCount = found.size
        withContext(Dispatchers.Main) {
            onCountUpdate(finalCount)
        }

        val sorted = found.sortedBy { it.name.lowercase() }
        db.upsertFolder(folder)
        db.replaceFolderWallpapers(folder, sorted)
        sorted
    }

    suspend fun ensureFingerprint(wallpaper: Wallpaper): String = withContext(Dispatchers.IO) {
        if (wallpaper.hasFingerprint) return@withContext wallpaper.fingerprint
        val computed = computeHash(wallpaper)
        db.updateFingerprints(mapOf(wallpaper.uri.toString() to computed))
        computed
    }

    suspend fun computePendingFingerprints(
        pending: List<Wallpaper>,
        onBatchComputed: (batch: Map<String, String>, doneCount: Int, totalCount: Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (pending.isEmpty()) return@withContext
        val total = pending.size
        val semaphore = Semaphore(HASH_PARALLELISM)
        val bufferLock = Mutex()
        val batchBuffer = mutableMapOf<String, String>()
        var doneCount = 0

        coroutineScope {
            pending.map { item ->
                async {
                    semaphore.withPermit {
                        val hash = computeHash(item)
                        var flushBatch: Map<String, String>? = null
                        var flushDone = 0
                        bufferLock.withLock {
                            batchBuffer[item.uri.toString()] = hash
                            doneCount++
                            if (batchBuffer.size >= HASH_BATCH_SIZE || doneCount == total) {
                                flushBatch = batchBuffer.toMap()
                                batchBuffer.clear()
                                flushDone = doneCount
                            }
                        }
                        val readyBatch = flushBatch
                        if (readyBatch != null) {
                            db.updateFingerprints(readyBatch)
                            withContext(Dispatchers.Main) {
                                onBatchComputed(readyBatch, flushDone, total)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun computeHash(wallpaper: Wallpaper): String =
        FileFingerprint.readAndCompute(wallpaper.sizeBytes) {
            runCatching {
                appContext.contentResolver.openInputStream(wallpaper.uri)
            }.getOrNull()
        } ?: FileFingerprint.compute(
            sizeBytes = wallpaper.sizeBytes,
            headBytes = wallpaper.uri.toString().toByteArray(),
            tailBytes = wallpaper.lastModified.toString().toByteArray(),
        )

    private companion object {
        const val KEY_FOLDER = "folder_uri"
        const val HASH_PARALLELISM = 4
        const val HASH_BATCH_SIZE = 20
    }
}
