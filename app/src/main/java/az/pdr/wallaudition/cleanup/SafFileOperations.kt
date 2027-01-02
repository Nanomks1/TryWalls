package az.pdr.wallaudition.cleanup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.library.Wallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BatchOperationResult(
    val succeededUris: List<String>,
    val failedCount: Int,
    val missingWriteRoots: List<Uri>,
    val cancelled: Boolean,
)

/**
 * Safe SAF file operations (zero broad storage permissions):
 * - Checks persisted WRITE permission before attempting mutating operations.
 * - Resolves the true parent document ID for nested subfolders before calling
 *   DocumentsContract.moveDocument; if a provider refuses move, falls back to
 *   copy -> verify non-zero byte count -> delete source (never deleting on error).
 * - Immediately marks _WallAudition_Rejected excluded in SQLite.
 * - Stops cleanly between files when cancellation is requested.
 */
object SafFileOperations {
    fun hasWritePermission(context: Context, treeUri: Uri): Boolean {
        val target = treeUri.toString()
        return context.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri.toString() == target && perm.isWritePermission
        }
    }

    fun findOwningRoot(uri: Uri, roots: List<Uri>): Uri? {
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        return roots.firstOrNull { root ->
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(root) }.getOrNull()
                ?: return@firstOrNull false
            root.authority == uri.authority && (docId == rootId || docId.startsWith("$rootId/"))
        }
    }

    suspend fun archiveFiles(
        context: Context,
        items: List<Wallpaper>,
        roots: List<Uri>,
        shouldStop: () -> Boolean,
        onProgress: suspend (done: Int, total: Int) -> Unit,
    ): BatchOperationResult = withContext(Dispatchers.IO) {
        val db = WallAuditionDatabase.getInstance(context)
        val succeeded = mutableListOf<String>()
        var failed = 0
        val missingWrite = linkedSetOf<Uri>()
        var cancelled = false
        val archiveCache = mutableMapOf<String, Pair<Uri, MutableSet<String>>>()

        items.forEachIndexed { idx, item ->
            if (shouldStop()) {
                cancelled = true
                return@forEachIndexed
            }
            val root = findOwningRoot(item.uri, roots)
            if (root == null) {
                failed++
                onProgress(idx + 1, items.size)
                return@forEachIndexed
            }
            if (!hasWritePermission(context, root)) {
                missingWrite.add(root)
                failed++
                onProgress(idx + 1, items.size)
                return@forEachIndexed
            }

            val archiveEntry = archiveCache.getOrPut(root.toString()) {
                val created = findOrCreateSubfolder(context, root, CleanupPlanner.ARCHIVE_FOLDER_NAME)
                if (created == null) {
                    failed++
                    onProgress(idx + 1, items.size)
                    return@forEachIndexed
                }
                val archiveId = runCatching { DocumentsContract.getDocumentId(created) }.getOrNull().orEmpty()
                if (archiveId.isNotEmpty()) {
                    db.setSubfolderExcluded(root, archiveId, CleanupPlanner.ARCHIVE_FOLDER_NAME, true)
                }
                created to listChildNames(context, root, archiveId).toMutableSet()
            }

            val (archiveUri, existingNames) = archiveEntry
            val ok = moveOrCopyVerifyDelete(
                context = context,
                item = item,
                sourceRoot = root,
                destTree = root,
                destDirUri = archiveUri,
                existingNames = existingNames,
            )
            if (ok) {
                succeeded.add(item.uri.toString())
            } else {
                failed++
            }
            onProgress(idx + 1, items.size)
        }

        if (succeeded.isNotEmpty()) {
            db.removeWallpapersByUris(succeeded)
        }
        BatchOperationResult(
            succeededUris = succeeded,
            failedCount = failed,
            missingWriteRoots = missingWrite.toList(),
            cancelled = cancelled,
        )
    }

    suspend fun deleteFiles(
        context: Context,
        items: List<Wallpaper>,
        roots: List<Uri>,
        shouldStop: () -> Boolean,
        onProgress: suspend (done: Int, total: Int) -> Unit,
    ): BatchOperationResult = withContext(Dispatchers.IO) {
        val db = WallAuditionDatabase.getInstance(context)
        val succeeded = mutableListOf<String>()
        var failed = 0
        val missingWrite = linkedSetOf<Uri>()
        var cancelled = false

        items.forEachIndexed { idx, item ->
            if (shouldStop()) {
                cancelled = true
                return@forEachIndexed
            }
            val root = findOwningRoot(item.uri, roots)
            if (root != null && !hasWritePermission(context, root)) {
                missingWrite.add(root)
                failed++
                onProgress(idx + 1, items.size)
                return@forEachIndexed
            }
            val deleted = runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, item.uri)
            }.getOrDefault(false)
            if (deleted) succeeded.add(item.uri.toString()) else failed++
            onProgress(idx + 1, items.size)
        }

        if (succeeded.isNotEmpty()) {
            db.removeWallpapersByUris(succeeded)
        }
        BatchOperationResult(
            succeededUris = succeeded,
            failedCount = failed,
            missingWriteRoots = missingWrite.toList(),
            cancelled = cancelled,
        )
    }

    suspend fun copyOrMoveToFolder(
        context: Context,
        item: Wallpaper,
        sourceRoots: List<Uri>,
        destTreeUri: Uri,
        moveInsteadOfCopy: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!hasWritePermission(context, destTreeUri)) return@withContext false
        val destRootId = runCatching { DocumentsContract.getTreeDocumentId(destTreeUri) }.getOrNull()
            ?: return@withContext false
        val destDirUri = DocumentsContract.buildDocumentUriUsingTree(destTreeUri, destRootId)
        val existingNames = listChildNames(context, destTreeUri, destRootId).toMutableSet()

        if (!moveInsteadOfCopy) {
            return@withContext copyFileSafe(context, item, destDirUri, existingNames) != null
        }
        val sourceRoot = findOwningRoot(item.uri, sourceRoots) ?: return@withContext false
        if (!hasWritePermission(context, sourceRoot)) return@withContext false
        val moved = moveOrCopyVerifyDelete(
            context = context,
            item = item,
            sourceRoot = sourceRoot,
            destTree = destTreeUri,
            destDirUri = destDirUri,
            existingNames = existingNames,
        )
        if (moved) {
            WallAuditionDatabase.getInstance(context).removeWallpapersByUris(listOf(item.uri.toString()))
        }
        moved
    }

    private fun moveOrCopyVerifyDelete(
        context: Context,
        item: Wallpaper,
        sourceRoot: Uri,
        destTree: Uri,
        destDirUri: Uri,
        existingNames: MutableSet<String>,
    ): Boolean {
        val resolver = context.contentResolver
        val sameTree = sourceRoot.toString() == destTree.toString()
        val hasNameCollision = existingNames.any { it.equals(item.name, ignoreCase = true) }

        if (sameTree && !hasNameCollision) {
            val sourceParentId = parentDocumentId(item.uri, sourceRoot)
            if (sourceParentId != null) {
                val sourceParentUri = DocumentsContract.buildDocumentUriUsingTree(sourceRoot, sourceParentId)
                val movedUri = runCatching {
                    DocumentsContract.moveDocument(resolver, item.uri, sourceParentUri, destDirUri)
                }.getOrNull()
                if (movedUri != null) {
                    existingNames.add(item.name)
                    return true
                }
            }
        }

        // Fallback: copy -> verify non-zero bytes -> delete source (never delete if copy failed).
        copyFileSafe(context, item, destDirUri, existingNames) ?: return false
        return runCatching {
            DocumentsContract.deleteDocument(resolver, item.uri)
        }.getOrDefault(false)
    }

    private fun copyFileSafe(
        context: Context,
        item: Wallpaper,
        destDirUri: Uri,
        existingNames: MutableSet<String>,
    ): Uri? {
        val resolver = context.contentResolver
        val mime = item.mimeType.ifBlank { "image/jpeg" }
        val targetName = CleanupPlanner.uniqueTargetName(item.name, existingNames)
        val created = runCatching {
            DocumentsContract.createDocument(resolver, destDirUri, mime, targetName)
        }.getOrNull() ?: return null

        var totalBytes = 0L
        val copiedOk = runCatching {
            resolver.openInputStream(item.uri)?.use { input ->
                resolver.openOutputStream(created, "w")?.use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        totalBytes += read
                    }
                    output.flush()
                } ?: return@runCatching false
            } ?: return@runCatching false
            totalBytes > 0L
        }.getOrDefault(false)

        if (!copiedOk) {
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            return null
        }
        existingNames.add(targetName)
        return created
    }

    private fun parentDocumentId(docUri: Uri, rootUri: Uri): String? {
        val docId = runCatching { DocumentsContract.getDocumentId(docUri) }.getOrNull() ?: return null
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(rootUri) }.getOrNull() ?: return null
        if (docId == rootId) return null
        val slash = docId.lastIndexOf('/')
        return if (slash > 0) docId.substring(0, slash) else rootId
    }

    private fun findOrCreateSubfolder(context: Context, rootUri: Uri, folderName: String): Uri? {
        val resolver = context.contentResolver
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(rootUri) }.getOrNull() ?: return null
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootUri, rootId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        runCatching {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val mime = cursor.getString(2)
                    val name = cursor.getString(1)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR && name.equals(folderName, ignoreCase = true)) {
                        return DocumentsContract.buildDocumentUriUsingTree(rootUri, cursor.getString(0))
                    }
                }
            }
        }
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(rootUri, rootId)
        return runCatching {
            DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName,
            )
        }.getOrNull()
    }

    private fun listChildNames(context: Context, treeUri: Uri, parentDocId: String): List<String> {
        val names = mutableListOf<String>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        runCatching {
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.let(names::add)
                }
            }
        }
        return names
    }
}
