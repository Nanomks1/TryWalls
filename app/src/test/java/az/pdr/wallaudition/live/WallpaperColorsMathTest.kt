package az.pdr.wallaudition.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperColorsMathTest {
    private val darkTextBit = 1 shl 0
    private val otherBit = 1 shl 2

    @Test
    fun brightTopForcesDarkTextHintOn() {
        val brightTop = intArrayOf(0xFFEAECEE.toInt(), 0xFFDDE2E5.toInt(), 0xFFF5F7F8.toInt())
        val lum = WallpaperColorsMath.averageLuminance(brightTop)
        assertTrue("Expected bright top luminance >= 0.56, got $lum", lum >= 0.56)

        val hints = WallpaperColorsMath.applyDarkTextHint(
            baseHints = otherBit, // system missed dark text hint
            darkTextFlag = darkTextBit,
            topLuminance = lum,
        )
        assertTrue((hints and darkTextBit) != 0)
        assertTrue((hints and otherBit) != 0)
    }

    @Test
    fun darkTopForcesDarkTextHintOff() {
        val darkTop = intArrayOf(0xFF101214.toInt(), 0xFF182019.toInt(), 0xFF0A0A0C.toInt())
        val lum = WallpaperColorsMath.averageLuminance(darkTop)
        assertTrue("Expected dark top luminance <= 0.44, got $lum", lum <= 0.44)

        val hints = WallpaperColorsMath.applyDarkTextHint(
            baseHints = darkTextBit or otherBit,
            darkTextFlag = darkTextBit,
            topLuminance = lum,
        )
        assertFalse((hints and darkTextBit) != 0)
        assertTrue((hints and otherBit) != 0)
    }

    @Test
    fun midLuminancePreservesSystemHint() {
        assertTrue(WallpaperColorsMath.resolveSupportsDarkText(0.50, systemHint = true))
        assertFalse(WallpaperColorsMath.resolveSupportsDarkText(0.50, systemHint = false))
    }

    @Test
    fun floatingBarOpacityAndDefaultsAreSafe() {
        assertEquals(ColorUpdateMode.HONEST, LiveSessionLogic.DEFAULT_COLOR_MODE)
        assertEquals(0.30f, FloatingBarSettings(opacity = 0.05f).clamped().opacity, 0.001f)
        assertEquals(1.00f, FloatingBarSettings(opacity = 2.0f).clamped().opacity, 0.001f)
    }
}
