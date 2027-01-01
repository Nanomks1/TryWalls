package az.pdr.wallaudition.editor

import android.content.Context
import android.net.Uri

/** Per-image preview adjustment: crop by zoom/pan, dim, blur.
 * Non-destructive; parameters only, originals are never touched. */
data class EditState(
    val scale: Float = 1f,
    val offsetX: Float = 0f, // fraction of width, -0.5..0.5
    val offsetY: Float = 0f,
    val dim: Float = 0f, // 0..0.8
    val blur: Float = 0f, // 0..1
) {
    val isDefault: Boolean get() = this == EditState()
}

class EditStore(context: Context) {
    private val prefs = context.getSharedPreferences("edits", Context.MODE_PRIVATE)

    fun load(uri: Uri): EditState {
        val key = uri.toString()
        return EditState(
            scale = prefs.getFloat("$key:scale", 1f),
            offsetX = prefs.getFloat("$key:ox", 0f),
            offsetY = prefs.getFloat("$key:oy", 0f),
            dim = prefs.getFloat("$key:dim", 0f),
            blur = prefs.getFloat("$key:blur", 0f),
        )
    }

    fun save(uri: Uri, edit: EditState) {
        val key = uri.toString()
        prefs.edit()
            .putFloat("$key:scale", edit.scale)
            .putFloat("$key:ox", edit.offsetX)
            .putFloat("$key:oy", edit.offsetY)
            .putFloat("$key:dim", edit.dim)
            .putFloat("$key:blur", edit.blur)
            .apply()
    }
}
