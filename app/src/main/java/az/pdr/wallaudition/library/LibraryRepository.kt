package az.pdr.wallaudition.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import az.pdr.wallaudition.data.WallAuditionDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Wallpaper(
    val uri: Uri,
    val name: String,
    val fingerprint: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
)

/**
 * Reads a user-picked folder via SAF (no broad storage permission) and
 * caches metadata + partial file fingerprints in SQLite so unchanged files
 * are never re-hashed during rescans. Originals are only ever read.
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

    suspend fun scan(folder: Uri): List<Wallpaper> = withContext(Dispatchers.IO) {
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
                        // SVG/virtual docs pass image/* but cannot be decoded cleanly.
                        mime.startsWith("image/") && mime != "image/svg+xml" -> {
                            val sizeBytes = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                            val lastModified = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                            val uri = DocumentsContract.buildDocumentUriUsingTree(folder, id)
                            val uriKey = uri.toString()
                            val cachedMeta = cached[uriKey]
                            val fingerprint = if (
                                cachedMeta != null &&
                                cachedMeta.sizeBytes == sizeBytes &&
                                cachedMeta.lastModified == lastModified &&
                                sizeBytes > 0L
                            ) {
                                cachedMeta.fingerprint
                            } else {
                                FileFingerprint.readAndCompute(sizeBytes) {
                                    runCatching {
                                        appContext.contentResolver.openInputStream(uri)
                                    }.getOrNull()
                                } ?: FileFingerprint.compute(
                                    sizeBytes = sizeBytes,
                                    headBytes = uriKey.toByteArray(),
                                    tailBytes = lastModified.toString().toByteArray(),
                                )
                            }
                            found.add(
                                Wallpaper(
                                    uri = uri,
                                    name = name,
                                    fingerprint = fingerprint,
                                    mimeType = mime,
                                    sizeBytes = sizeBytes,
                                    lastModified = lastModified,
                                ),
                            )
                        }
                    }
                }
            }
        }

        val sorted = found.sortedBy { it.name.lowercase() }
        db.upsertFolder(folder)
        db.replaceFolderWallpapers(folder, sorted)
        sorted
    }

    private companion object {
        const val KEY_FOLDER = "folder_uri"
    }
}
