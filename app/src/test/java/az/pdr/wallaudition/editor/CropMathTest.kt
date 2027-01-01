package az.pdr.wallaudition.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class CropMathTest {

    @Test
    fun unzoomedImageAllowsZeroOffsetOnly() {
        val clamped = CropMath.clamp(EditState(scale = 1f, offsetX = 0.4f, offsetY = -0.3f))
        assertEquals(1f, clamped.scale, 0.0001f)
        assertEquals(0f, clamped.offsetX, 0.0001f)
        assertEquals(0f, clamped.offsetY, 0.0001f)
    }

    @Test
    fun zoomTwoClampsOffsetToHalf() {
        val clamped = CropMath.clamp(EditState(scale = 2f, offsetX = 0.9f, offsetY = -0.8f))
        assertEquals(2f, clamped.scale, 0.0001f)
        assertEquals(0.5f, clamped.offsetX, 0.0001f)
        assertEquals(-0.5f, clamped.offsetY, 0.0001f)
    }

    @Test
    fun zoomingOutReclampsExistingPan() {
        val zoomed = EditState(scale = 3f, offsetX = 1f, offsetY = -1f)
        val afterZoomOut = CropMath.applyTransform(
            current = zoomed,
            zoomChange = 1f / 3f,
            panFractionX = 0f,
            panFractionY = 0f,
        )
        assertEquals(1f, afterZoomOut.scale, 0.0001f)
        assertEquals(0f, afterZoomOut.offsetX, 0.0001f)
        assertEquals(0f, afterZoomOut.offsetY, 0.0001f)
    }

    @Test
    fun extremeValuesStayWithinAllowedBounds() {
        val clamped = CropMath.clamp(
            EditState(scale = 10f, offsetX = 5f, offsetY = -5f, dim = 2f, blur = -1f),
        )
        assertEquals(CropMath.MAX_SCALE, clamped.scale, 0.0001f)
        assertEquals(1.5f, clamped.offsetX, 0.0001f)
        assertEquals(-1.5f, clamped.offsetY, 0.0001f)
        assertEquals(CropMath.MAX_DIM, clamped.dim, 0.0001f)
        assertEquals(0f, clamped.blur, 0.0001f)
    }
}
