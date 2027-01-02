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

data class SubfolderInfo(
    val rootUri: Uri,
    val subfolderId: String,
    val displayName: String,
    val imageCount: Int,
    val excluded: Boolean,
)

data class FolderScanResult(
    val wallpapers: List<Wallpaper>,
    val subfolders: List<SubfolderInfo>,
    val inaccessibleRoots: List<Uri>,
)

/**
 * Fast two-stage multi-folder SAF library loader:
 * - Supports multiple root folders (migrating legacy single folder automatically).
 * - Detects nested folder overlap so duplicate tree roots warn the user.
 * - Discovers subfolders with image counts and honors exclusions (auto-excluding
 *   future _WallAudition_ archive subfolders by default).
 * - Gracefully handles externally moved/deleted folders without crashing or
 *   losing saved decisions/edits/tags.
 */
class LibraryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val db = WallAuditionDatabase.getInstance(appContext)

    /** Legacy compatibility accessor returning the first active folder, if any. */
    fun savedFolder(): Uri? = savedFolders().firstOrNull()?.uri

    fun savedFolders(): List<WallAuditionDatabase.FolderRecord> {
        migrateLegacyFolderIfNeeded()
        return db.loadFolders()
    }

    /** Returns true if [candidate] is already the same as or nested inside an added root. */
    fun isNestedOrDuplicateFolder(candidate: Uri): Boolean {
        val candidateId = runCatching { DocumentsContract.getTreeDocumentId(candidate) }.getOrNull() ?: return false
        return savedFolders().any { existing ->
            val existingId = runCatching { DocumentsContract.getTreeDocumentId(existing.uri) }.getOrNull()
                ?: return@any false
            existing.uri == candidate ||
                (existing.uri.authority == candidate.authority &&
                    (candidateId == existingId || candidateId.startsWith("$existingId/")))
        }
    }

    fun addFolder(uri: Uri) {
        val grantedBoth = runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            true
        }.getOrDefault(false)
        if (!grantedBoth) {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        val displayName = friendlyFolderName(uri)
        prefs.edit().putString(KEY_FOLDER, uri.toString()).apply()
        db.upsertFolder(uri, displayName)
    }

    fun grantWritePermission(uri: Uri): Boolean = runCatching {
        appContext.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        true
    }.getOrDefault(false)

    fun saveFolder(uri: Uri) = addFolder(uri)

    fun removeFolder(uri: Uri) {
        db.removeFolder(uri)
        val remaining = db.loadFolders().firstOrNull()?.uri
        prefs.edit().apply {
            if (remaining == null) remove(KEY_FOLDER) else putString(KEY_FOLDER, remaining.toString())
        }.apply()
    }

    fun setSubfolderExcluded(rootUri: Uri, subfolderId: String, displayName: String, excluded: Boolean) {
        db.setSubfolderExcluded(rootUri, subfolderId, displayName, excluded)
    }

    suspend fun loadCached(folder: Uri): List<Wallpaper> = withContext(Dispatchers.IO) {
        db.loadWallpapers(folder)
    }

    suspend fun loadAllCached(): List<Wallpaper> = withContext(Dispatchers.IO) {
        migrateLegacyFolderIfNeeded()
        db.loadAllWallpapers()
    }

    suspend fun scanAllFolders(
        onCountUpdate: (Int) -> Unit = {},
    ): FolderScanResult = withContext(Dispatchers.IO) {
        val roots = savedFolders()
        val allFound = mutableListOf<Wallpaper>()
        val allSubfolders = mutableListOf<SubfolderInfo>()
        val inaccessible = mutableListOf<Uri>()
        val seenKeys = HashSet<String>()
        var reportedCount = 0

        for (record in roots) {
            val folder = record.uri
            val cached = db.loadCachedFingerprints(folder)
            val excludedIds = db.loadExcludedSubfolderIds(folder)
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(folder) }.getOrNull()
            if (rootId == null) {
                inaccessible.add(folder)
                continue
            }

            val folderItems = mutableListOf<Wallpaper>()
            val discoveredDirs = linkedMapOf<String, String>()
            val dirImageCounts = mutableMapOf<String, Int>()
            val stack = ArrayDeque<Pair<String, String?>>()
            val visited = mutableSetOf<String>()
            stack.add(rootId to null)

            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )

            val rootSeenKeys = HashSet<String>()
            val rootReadable = runCatching {
                var queriedAny = false
                while (stack.isNotEmpty()) {
                    val (parentId, topSubfolderId) = stack.removeLast()
                    if (!visited.add(parentId)) continue
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(folder, parentId)
                    appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        queriedAny = true
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0) ?: continue
                            val name = cursor.getString(1) ?: id
                            val mime = cursor.getString(2) ?: continue
                            when {
                                mime == DocumentsContract.Document.MIME_TYPE_DIR -> {
                                    val subKey = topSubfolderId ?: id
                                    val isDirectChild = (topSubfolderId == null)
                                    val autoExclude = name.startsWith(ARCHIVE_PREFIX)
                                    if (isDirectChild) {
                                        discoveredDirs[id] = name
                                        if (autoExclude && id !in excludedIds) {
                                            db.setSubfolderExcluded(folder, id, name, true)
                                        }
                                    }
                                    stack.add(id to subKey)
                                }
                                mime.startsWith("image/") && mime != "image/svg+xml" -> {
                                    if (topSubfolderId != null) {
                                        dirImageCounts[topSubfolderId] = (dirImageCounts[topSubfolderId] ?: 0) + 1
                                        val dirName = discoveredDirs[topSubfolderId].orEmpty()
                                        if (topSubfolderId in excludedIds || dirName.startsWith(ARCHIVE_PREFIX)) {
                                            continue
                                        }
                                    }
                                    val sizeBytes = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                                    val lastModified = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                                    val uri = DocumentsContract.buildDocumentUriUsingTree(folder, id)
                                    // Deduplicate overlapping trees across DIFFERENT roots only, so
                                    // same-folder duplicates remain visible for DuplicateFinder.
                                    val dedupeKey = "${name.lowercase()}|$sizeBytes|$lastModified"
                                    if (roots.size > 1 && dedupeKey in seenKeys) continue
                                    rootSeenKeys.add(dedupeKey)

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
                                    val item = Wallpaper(
                                        uri = uri,
                                        name = name,
                                        fingerprint = reusedFingerprint,
                                        mimeType = mime,
                                        sizeBytes = sizeBytes,
                                        lastModified = lastModified,
                                    )
                                    folderItems.add(item)
                                    allFound.add(item)
                                    if (allFound.size - reportedCount >= 25) {
                                        reportedCount = allFound.size
                                        val snap = allFound.size
                                        withContext(Dispatchers.Main) { onCountUpdate(snap) }
                                    }
                                }
                            }
                        }
                    }
                }
                queriedAny
            }.getOrDefault(false)
            seenKeys.addAll(rootSeenKeys)

            if (!rootReadable) {
                inaccessible.add(folder)
                continue
            }

            discoveredDirs.forEach { (subId, subName) ->
                allSubfolders.add(
                    SubfolderInfo(
                        rootUri = folder,
                        subfolderId = subId,
                        displayName = subName,
                        imageCount = dirImageCounts[subId] ?: 0,
                        excluded = subId in excludedIds || subName.startsWith(ARCHIVE_PREFIX),
                    ),
                )
            }
            db.replaceFolderWallpapers(folder, folderItems.sortedBy { it.name.lowercase() })
        }

        val finalCount = allFound.size
        withContext(Dispatchers.Main) { onCountUpdate(finalCount) }

        FolderScanResult(
            wallpapers = allFound.sortedBy { it.name.lowercase() },
            subfolders = allSubfolders.sortedBy { it.displayName.lowercase() },
            inaccessibleRoots = inaccessible,
        )
    }

    /**
     * Scans images inside a single SAF subfolder directly (works even when the
     * subfolder is excluded from the main sorting library), skipping any nested
     * _WallAudition_ archive folder.
     */
    suspend fun scanSubfolderImages(
        rootUri: Uri,
        subfolderId: String,
    ): List<Wallpaper> = withContext(Dispatchers.IO) {
        val cached = db.loadCachedFingerprints(rootUri)
        val result = mutableListOf<Wallpaper>()
        val stack = ArrayDeque<String>()
        val visited = mutableSetOf<String>()
        stack.add(subfolderId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        runCatching {
            while (stack.isNotEmpty()) {
                val parentId = stack.removeLast()
                if (!visited.add(parentId)) continue
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootUri, parentId)
                appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0) ?: continue
                        val name = cursor.getString(1) ?: id
                        val mime = cursor.getString(2) ?: continue
                        when {
                            mime == DocumentsContract.Document.MIME_TYPE_DIR -> {
                                if (!name.startsWith(ARCHIVE_PREFIX)) {
                                    stack.add(id)
                                }
                            }
                            mime.startsWith("image/") && mime != "image/svg+xml" -> {
                                val sizeBytes = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                                val lastModified = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                                val uri = DocumentsContract.buildDocumentUriUsingTree(rootUri, id)
                                val cachedMeta = cached[uri.toString()]
                                val reusedFp = if (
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
                                result.add(
                                    Wallpaper(
                                        uri = uri,
                                        name = name,
                                        fingerprint = reusedFp,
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
        }
        result.sortedBy { it.name.lowercase() }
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

    private fun migrateLegacyFolderIfNeeded() {
        val legacy = prefs.getString(KEY_FOLDER, null) ?: return
        val existing = db.loadFolders()
        if (existing.isEmpty()) {
            val uri = runCatching { Uri.parse(legacy) }.getOrNull() ?: return
            db.upsertFolder(uri, friendlyFolderName(uri))
        }
    }

    private fun friendlyFolderName(uri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val tail = docId.substringAfter(':').substringAfterLast('/').ifEmpty { docId }
        return tail.ifEmpty { uri.lastPathSegment ?: "Folder" }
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
        const val ARCHIVE_PREFIX = "_WallAudition_"
        const val HASH_PARALLELISM = 4
        const val HASH_BATCH_SIZE = 20
    }
}
