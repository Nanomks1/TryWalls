package az.pdr.wallaudition.editor

/**
 * Pure zoom/pan bounds math. Because Compose scales around the center,
 * overflow on each side equals (scale - 1) / 2 of the container dimension.
 * Clamping offsets to that exact range prevents dragging past edges into
 * empty black space at any zoom level.
 */
object CropMath {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 4f
    const val MAX_DIM = 0.8f
    const val MAX_BLUR = 1f

    fun maxOffsetFraction(scale: Float): Float {
        val safeScale = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        return (safeScale - 1f) / 2f
    }

    fun clamp(edit: EditState): EditState {
        val scale = edit.scale.coerceIn(MIN_SCALE, MAX_SCALE)
        val maxOffset = maxOffsetFraction(scale)
        return edit.copy(
            scale = scale,
            offsetX = edit.offsetX.coerceIn(-maxOffset, maxOffset),
            offsetY = edit.offsetY.coerceIn(-maxOffset, maxOffset),
            dim = edit.dim.coerceIn(0f, MAX_DIM),
            blur = edit.blur.coerceIn(0f, MAX_BLUR),
        )
    }

    fun applyTransform(
        current: EditState,
        zoomChange: Float,
        panFractionX: Float,
        panFractionY: Float,
    ): EditState {
        val newScale = (current.scale * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)
        val maxOffset = maxOffsetFraction(newScale)
        return current.copy(
            scale = newScale,
            offsetX = (current.offsetX + panFractionX).coerceIn(-maxOffset, maxOffset),
            offsetY = (current.offsetY + panFractionY).coerceIn(-maxOffset, maxOffset),
        )
    }
}
