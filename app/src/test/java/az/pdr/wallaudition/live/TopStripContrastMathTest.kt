package az.pdr.wallaudition.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopStripContrastMathTest {

    @Test
    fun brightTopStripRequestsDarkStatusTextAndScrim() {
        val white = 0xFFFFFFFF.toInt()
        val dark = 0xFF101010.toInt()
        // 10x10 frame with top 2 rows pure white, rest dark.
        val pixels = IntArray(100) { idx -> if (idx < 20) white else dark }
        val stats = TopStripContrastMath.computeStripStats(pixels, width = 10, height = 10, stripFraction = 0.12f)
        assertEquals(1f, stats.meanLuminance, 0.01f)
        assertEquals(0f, stats.stdDev, 0.01f)
        assertTrue(stats.suggestsDarkStatusText)
        assertTrue(stats.needsAdaptiveScrim)
    }

    @Test
    fun darkCalmTopStripKeepsLightStatusTextWithoutScrim() {
        val dark = 0xFF141812.toInt()
        val pixels = IntArray(100) { dark }
        val stats = TopStripContrastMath.computeStripStats(pixels, width = 10, height = 10, stripFraction = 0.12f)
        assertFalse(stats.suggestsDarkStatusText)
        assertFalse(stats.needsAdaptiveScrim)
    }

    @Test
    fun busyMidBrightTopStripTriggersAdaptiveScrim() {
        val bright = 0xFFE8E8E8.toInt()
        val dark = 0xFF181818.toInt()
        val pixels = IntArray(100) { idx -> if (idx % 2 == 0) bright else dark }
        val stats = TopStripContrastMath.computeStripStats(pixels, width = 10, height = 10, stripFraction = 0.12f)
        assertTrue(stats.stdDev >= TopStripContrastMath.SCRIM_BUSY_STD_THRESHOLD)
        assertTrue(stats.needsAdaptiveScrim)
    }

    @Test
    fun luminanceAfterDimReducesBrightFrameBelowThreshold() {
        val dimmed = TopStripContrastMath.luminanceAfterDim(luminance = 0.9f, dimAmount = 0.5f)
        assertEquals(0.45f, dimmed, 0.001f)
        assertFalse(TopStripContrastMath.shouldUseDarkStatusText(dimmed))
    }
}
