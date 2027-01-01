package az.pdr.wallaudition.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageMetricsTest {
    @Test
    fun exifRotationSwapsDimensionsOnlyFor90And270() {
        assertEquals(1080 to 2400, ImageMetrics.correctedDimensions(2400, 1080, 90))
        assertEquals(1080 to 2400, ImageMetrics.correctedDimensions(2400, 1080, 270))
        assertEquals(2400 to 1080, ImageMetrics.correctedDimensions(2400, 1080, 180))
        assertEquals(2400 to 1080, ImageMetrics.correctedDimensions(2400, 1080, 0))
    }

    @Test
    fun brightnessBucketsFollowThresholds() {
        assertEquals(BrightnessBucket.DARK, ImageMetrics.brightnessBucket(0.10f))
        assertEquals(BrightnessBucket.MEDIUM, ImageMetrics.brightnessBucket(0.50f))
        assertEquals(BrightnessBucket.LIGHT, ImageMetrics.brightnessBucket(0.85f))
    }

    @Test
    fun colorFamiliesClassifyNeutralAndHues() {
        assertEquals(ColorFamily.NEUTRAL, ImageMetrics.classifyColorFamily(0.5f, 0.5f, 0.5f))
        assertEquals(ColorFamily.NEUTRAL, ImageMetrics.classifyColorFamily(0.05f, 0.04f, 0.04f))
        assertEquals(ColorFamily.WARM, ImageMetrics.classifyColorFamily(0.9f, 0.2f, 0.2f))
        assertEquals(ColorFamily.AMBER, ImageMetrics.classifyColorFamily(0.9f, 0.7f, 0.1f))
        assertEquals(ColorFamily.GREEN, ImageMetrics.classifyColorFamily(0.2f, 0.8f, 0.3f))
        assertEquals(ColorFamily.BLUE, ImageMetrics.classifyColorFamily(0.2f, 0.4f, 0.9f))
        assertEquals(ColorFamily.PURPLE, ImageMetrics.classifyColorFamily(0.6f, 0.2f, 0.85f))
    }

    @Test
    fun suggestTopDimReturnsZeroForDarkCalmAndFivePercentStepsForBright() {
        assertEquals(0f, ImageMetrics.suggestTopDim(topBrightness = 0.25f, topStdDev = 0.05f), 0.0001f)
        val dim = ImageMetrics.suggestTopDim(topBrightness = 0.88f, topStdDev = 0.20f)
        assertTrue(dim in 0.15f..0.45f)
        // Must align to 5% step (0.05f)
        val remainder = (dim * 20f) - kotlin.math.round(dim * 20f)
        assertEquals(0f, remainder, 0.001f)
    }

    @Test
    fun lowQualityDetectsSmallImagesAndExtremeCrop() {
        assertFalse(ImageMetrics.isLowQualityForScreen(1080, 2400, 1080, 2400))
        assertTrue(ImageMetrics.isLowQualityForScreen(400, 800, 1080, 2400))
        assertTrue(ImageMetrics.isLowQualityForScreen(3840, 1080, 1080, 2400))
    }

    @Test
    fun analyzePixelsComputesTopBrightContrastCorrectly() {
        val w = 16
        val h = 32
        val pixels = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 8) 0xFFFFFFFF.toInt() else 0xFF101010.toInt()
        }
        val result = ImageMetrics.analyzePixels(
            uriString = "content://test/1",
            argbPixels = pixels,
            sampleW = w,
            sampleH = h,
            correctedWidth = 1080,
            correctedHeight = 2400,
            screenWidth = 1080,
            screenHeight = 2400,
        )
        assertTrue(result.topBrightness > 0.9f)
        assertTrue(result.needsTopDim)
        assertEquals(OrientationBucket.PORTRAIT, result.orientationBucket)
        assertEquals(BrightnessBucket.DARK, result.brightnessBucket)
        assertFalse(result.isLowQuality)
    }
}
