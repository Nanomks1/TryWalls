package az.pdr.wallaudition.editor

import android.content.Context
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.sorting.ScreenTarget

/**
 * Per-image preview adjustment: crop by zoom/pan, dim, blur.
 * Non-destructive parameters only; originals are never touched.
 */
data class EditState(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val dim: Float = 0f,
    val blur: Float = 0f,
) {
    val isDefault: Boolean get() = this == EditState()
}

class EditStore(context: Context) {
    private val db = WallAuditionDatabase.getInstance(context.applicationContext)

    fun loadAll(target: ScreenTarget = ScreenTarget.SHARED): Map<String, EditState> =
        db.loadEdits(target)

    fun save(
        fingerprint: String,
        edit: EditState,
        target: ScreenTarget = ScreenTarget.SHARED,
    ) {
        db.saveEdit(fingerprint, edit, target)
    }
}
