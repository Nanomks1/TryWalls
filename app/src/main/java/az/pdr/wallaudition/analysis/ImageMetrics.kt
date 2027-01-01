package az.pdr.wallaudition.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class BrightnessBucket { DARK, MEDIUM, LIGHT }

enum class ColorFamily { WARM, AMBER, GREEN, BLUE, PURPLE, NEUTRAL }

enum class OrientationBucket { PORTRAIT, LANDSCAPE }

enum class SimilaritySensitivity(val maxHammingDistance: Int) {
    STRICT(4),
    BALANCED(6),
    FLEXIBLE(9),
}

/**
 * Persisted, EXIF-corrected lightweight metrics computed from a single tiny
 * decode (<= 64px longest side) so smart filters, contrast hints, and visual
 * duplicate detection run instantaneously on 1,143+ photos.
 */
data class WallpaperAnalysis(
    val uriString: String,
    val width: Int,
    val height: Int,
    val brightness: Float,
    val colorFamily: ColorFamily,
    val topBrightness: Float,
    val topStdDev: Float,
    val suggestedDim: Float,
    val dHash: Long,
    val dHashVariance: Float,
    val isLowQuality: Boolean,
    val analysisVersion: Int = CURRENT_VERSION,
) {
    val pixelCount: Long get() = width.toLong() * height.toLong()
    val aspectRatio: Float get() = if (height > 0) width.toFloat() / height.toFloat() else 0f
    val brightnessBucket: BrightnessBucket get() = ImageMetrics.brightnessBucket(brightness)
    val orientationBucket: OrientationBucket get() = ImageMetrics.orientationBucket(width, height)
    val needsTopDim: Boolean get() = suggestedDim >= 0.15f

    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * Pure image metrics math (EXIF dimension swap, luminance, HSV color family,
 * top-strip contrast risk, suggested non-destructive dim, quality check).
 */
object ImageMetrics {
    /** Swaps raw width and height for EXIF 90/270-degree orientations. */
    fun correctedDimensions(rawWidth: Int, rawHeight: Int, exifDegrees: Int): Pair<Int, Int> =
        if (exifDegrees == 90 || exifDegrees == 270) {
            rawHeight to rawWidth
        } else {
            rawWidth to rawHeight
        }

    fun brightnessBucket(luminance: Float): BrightnessBucket = when {
        luminance < 0.34f -> BrightnessBucket.DARK
        luminance > 0.66f -> BrightnessBucket.LIGHT
        else -> BrightnessBucket.MEDIUM
    }

    fun orientationBucket(width: Int, height: Int): OrientationBucket =
        if (width > height * 1.05f) OrientationBucket.LANDSCAPE else OrientationBucket.PORTRAIT

    /** Perceptual sRGB luminance (0f..1f) from 0xRRGGBB pixel int. */
    fun pixelLuminance(argb: Int): Float {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
    }

    /** Classifies the dominant RGB average into a calm, user-friendly color family. */
    fun classifyColorFamily(avgR: Float, avgG: Float, avgB: Float): ColorFamily {
        val maxC = max(avgR, max(avgG, avgB))
        val minC = min(avgR, min(avgG, avgB))
        val delta = maxC - minC
        val saturation = if (maxC <= 0.001f) 0f else delta / maxC
        if (saturation < 0.14f || maxC < 0.12f) return ColorFamily.NEUTRAL

        val hue = when {
            delta <= 0.0001f -> 0f
            maxC == avgR -> ((avgG - avgB) / delta) * 60f
            maxC == avgG -> (((avgB - avgR) / delta) + 2f) * 60f
            else -> (((avgR - avgG) / delta) + 4f) * 60f
        }.let { if (it < 0f) it + 360f else it }

        return when {
            hue < 22f || hue >= 332f -> ColorFamily.WARM
            hue < 68f -> ColorFamily.AMBER
            hue < 165f -> ColorFamily.GREEN
            hue < 252f -> ColorFamily.BLUE
            else -> ColorFamily.PURPLE
        }
    }

    /**
     * Evaluates top-strip luminance and visual busyness (std-dev) behind the
     * clock & status bar and recommends a calm optional dim in 5% steps
     * (0f or 0.15f..0.45f). Never applied automatically.
     */
    fun suggestTopDim(topBrightness: Float, topStdDev: Float): Float {
        val brightRisk = ((topBrightness - 0.50f) / 0.45f).coerceIn(0f, 1f)
        val busyRisk = ((topStdDev - 0.18f) / 0.28f).coerceIn(0f, 1f)
        val rawScore = max(brightRisk, busyRisk * 0.72f + brightRisk * 0.28f)
        if (rawScore < 0.18f) return 0f
        val dim = 0.15f + rawScore * 0.30f
        val roundedStep = (dim * 20f).roundToInt() / 20f
        return roundedStep.coerceIn(0.15f, 0.45f)
    }

    /**
     * Flags wallpapers whose resolution or crop ratio degrades noticeably on
     * the actual phone screen (e.g. tiny thumbnails or extreme wide images).
     */
    fun isLowQualityForScreen(
        imgWidth: Int,
        imgHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
    ): Boolean {
        if (imgWidth <= 0 || imgHeight <= 0) return false
        val safeSw = screenWidth.coerceAtLeast(360)
        val safeSh = screenHeight.coerceAtLeast(640)
        val tooSmall = imgWidth < (safeSw * 0.65f) || imgHeight < (safeSh * 0.55f)
        val screenRatio = safeSw.toFloat() / safeSh.toFloat()
        val imgRatio = imgWidth.toFloat() / imgHeight.toFloat()
        val cropFactor = max(imgRatio / screenRatio, screenRatio / imgRatio)
        val extremeCrop = cropFactor > 2.35f
        return tooSmall || extremeCrop
    }

    /** Computes mean and standard deviation over a slice of float values. */
    fun meanAndStdDev(values: FloatArray): Pair<Float, Float> {
        if (values.isEmpty()) return 0f to 0f
        var sum = 0.0
        for (v in values) sum += v
        val mean = (sum / values.size).toFloat()
        var sq = 0.0
        for (v in values) {
            val d = v - mean
            sq += d * d
        }
        return mean to sqrt(sq / values.size).toFloat()
    }

    /**
     * Analyzes an ARGB pixel grid (already EXIF-rotated, <= 64px wide/tall)
     * in a single pass with zero allocations beyond a small top-strip buffer.
     */
    fun analyzePixels(
        uriString: String,
        argbPixels: IntArray,
        sampleW: Int,
        sampleH: Int,
        correctedWidth: Int,
        correctedHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
    ): WallpaperAnalysis {
        val count = (sampleW * sampleH).coerceAtLeast(1)
        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var lumSum = 0.0

        val topRows = (sampleH * 0.24f).roundToInt().coerceIn(1, sampleH)
        val topBuffer = FloatArray(topRows * sampleW)
        var topIdx = 0

        for (y in 0 until sampleH) {
            val rowOff = y * sampleW
            for (x in 0 until sampleW) {
                val p = argbPixels[rowOff + x]
                val r = ((p shr 16) and 0xFF) / 255f
                val g = ((p shr 8) and 0xFF) / 255f
                val b = (p and 0xFF) / 255f
                val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
                rSum += r; gSum += g; bSum += b
                lumSum += lum
                if (y < topRows) {
                    topBuffer[topIdx++] = lum
                }
            }
        }

        val brightness = (lumSum / count).toFloat().coerceIn(0f, 1f)
        val colorFamily = classifyColorFamily(
            (rSum / count).toFloat(),
            (gSum / count).toFloat(),
            (bSum / count).toFloat(),
        )
        val (topBright, topStd) = meanAndStdDev(topBuffer)
        val suggestedDim = suggestTopDim(topBright, topStd)
        val (dHash, dHashVariance) = PerceptualHash.computeFromPixels(argbPixels, sampleW, sampleH)
        val lowQuality = isLowQualityForScreen(correctedWidth, correctedHeight, screenWidth, screenHeight)

        return WallpaperAnalysis(
            uriString = uriString,
            width = correctedWidth,
            height = correctedHeight,
            brightness = brightness,
            colorFamily = colorFamily,
            topBrightness = topBright,
            topStdDev = topStd,
            suggestedDim = suggestedDim,
            dHash = dHash,
            dHashVariance = dHashVariance,
            isLowQuality = lowQuality,
        )
    }
}
