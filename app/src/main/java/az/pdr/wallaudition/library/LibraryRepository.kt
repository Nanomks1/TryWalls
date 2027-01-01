package az.pdr.wallaudition.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Wallpaper(
    val uri: Uri,
    val name: String,
)

/**
 * Phase 1 library access: one user-picked folder (system picker, persisted
 * permission, no broad photo permission), scanned recursively for images.
 * Originals are only ever read.
 */
class LibraryRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    fun savedFolder(): Uri? =
        prefs.getString(KEY_FOLDER, null)?.let(Uri::parse)

    fun saveFolder(uri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        prefs.edit().putString(KEY_FOLDER, uri.toString()).apply()
    }

    suspend fun scan(folder: Uri): List<Wallpaper> = withContext(Dispatchers.IO) {
        val rootId = DocumentsContract.getTreeDocumentId(folder)
        val found = mutableListOf<Wallpaper>()
        val stack = ArrayDeque<String>()
        val visited = mutableSetOf<String>()
        stack.add(rootId)
        while (stack.isNotEmpty()) {
            val parentId = stack.removeLast()
            if (!visited.add(parentId)) continue
            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(folder, parentId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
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
                        // SVG/virtual docs pass image/* but cannot be
                        // decoded by Coil/BitmapFactory; skip them.
                        mime.startsWith("image/") &&
                            mime != "image/svg+xml" -> found.add(
                            Wallpaper(
                                uri = DocumentsContract.buildDocumentUriUsingTree(folder, id),
                                name = name,
                            ),
                        )
                    }
                }
            }
        }
        found.sortedBy { it.name.lowercase() }
    }

    private companion object {
        const val KEY_FOLDER = "folder_uri"
    }
}
