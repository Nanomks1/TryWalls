package az.pdr.wallaudition.live

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveSessionSettingsTest {

    @Test
    fun defaultColorModeIsHonestAndOpacityClampsSafely() {
        assertEquals(ColorUpdateMode.HONEST, LiveSessionLogic.DEFAULT_COLOR_MODE)
        assertEquals(0.30f, FloatingBarSettings(opacity = 0.05f).clamped().opacity, 0.001f)
        assertEquals(1.00f, FloatingBarSettings(opacity = 2.0f).clamped().opacity, 0.001f)
        assertEquals(0.90f, FloatingBarSettings().opacity, 0.001f)
    }
}
