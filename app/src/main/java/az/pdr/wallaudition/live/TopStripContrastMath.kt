package az.pdr.wallaudition.live

import kotlin.math.roundToInt
import kotlin.math.sqrt

data class TopStripStats(
    val meanLuminance: Float,
    val stdDev: Float,
) {
    val suggestsDarkStatusText: Boolean
        get() = TopStripContrastMath.shouldUseDarkStatusText(meanLuminance)

    val needsAdaptiveScrim: Boolean
        get() = TopStripContrastMath.shouldApplyAdaptiveScrim(meanLuminance, stdDev)
}

/**
 * Pure JVM luminance calculation for the top 12% status-bar strip of an already
 * rendered (cropped & dimmed) wallpaper frame.
 * - On Android 12+ in LIVE_SHARED mode, informs WallpaperColors.HINT_SUPPORTS_DARK_TEXT.
 * - In STATIC_SCHEDULE mode, decides whether the opt-in adaptive top scrim applies.
 */
object TopStripContrastMath {
    const val DEFAULT_STRIP_FRACTION = 0.12f
    const val DARK_TEXT_LUMINANCE_THRESHOLD = 0.58f
    const val SCRIM_BRIGHT_THRESHOLD = 0.54f
    const val SCRIM_BUSY_STD_THRESHOLD = 0.22f

    fun shouldUseDarkStatusText(topStripLuminance: Float): Boolean =
        topStripLuminance.coerceIn(0f, 1f) >= DARK_TEXT_LUMINANCE_THRESHOLD

    fun shouldApplyAdaptiveScrim(topStripLuminance: Float, topStripStdDev: Float): Boolean =
        topStripLuminance >= SCRIM_BRIGHT_THRESHOLD ||
            (topStripLuminance >= 0.40f && topStripStdDev >= SCRIM_BUSY_STD_THRESHOLD)

    /** Applies a uniform black scrim of [dimAmount] (0..1) analytically to a luminance value. */
    fun luminanceAfterDim(luminance: Float, dimAmount: Float): Float =
        (luminance.coerceIn(0f, 1f) * (1f - dimAmount.coerceIn(0f, 1f))).coerceIn(0f, 1f)

    fun computeStripStats(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        stripFraction: Float = DEFAULT_STRIP_FRACTION,
    ): TopStripStats {
        if (width <= 0 || height <= 0 || argbPixels.isEmpty()) {
            return TopStripStats(meanLuminance = 0f, stdDev = 0f)
        }
        val safeFraction = stripFraction.coerceIn(0.04f, 0.35f)
        val rows = (height * safeFraction).roundToInt().coerceIn(1, height)
        val count = (rows * width).coerceAtMost(argbPixels.size).coerceAtLeast(1)
        var sum = 0.0
        val lums = FloatArray(count)
        for (i in 0 until count) {
            val p = argbPixels[i]
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
            lums[i] = lum
            sum += lum
        }
        val mean = (sum / count).toFloat().coerceIn(0f, 1f)
        var sq = 0.0
        for (lum in lums) {
            val d = lum - mean
            sq += d * d
        }
        return TopStripStats(
            meanLuminance = mean,
            stdDev = sqrt(sq / count).toFloat().coerceIn(0f, 1f),
        )
    }
}
