package az.pdr.wallaudition.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure 64-bit difference hash (dHash) over a 9x8 resampled grayscale grid,
 * paired with a variance check so solid black AMOLED or smooth flat gradients
 * are never falsely flagged as visual duplicates.
 */
object PerceptualHash {
    const val GRID_W = 9
    const val GRID_H = 8
    const val MIN_VARIANCE_FOR_MATCH = 0.0045f
    const val MAX_ASPECT_DIFF_RATIO = 0.15f
    const val MAX_BRIGHTNESS_DIFF_DAY_NIGHT_GUARD = 0.18f

    /** Computes (dHash, grayscaleVariance) from any ARGB pixel buffer >= 1x1. */
    fun computeFromPixels(argb: IntArray, width: Int, height: Int): Pair<Long, Float> {
        if (width <= 0 || height <= 0 || argb.isEmpty()) return 0L to 0f
        val grid = FloatArray(GRID_W * GRID_H)
        var sum = 0.0
        for (gy in 0 until GRID_H) {
            val sy = ((gy + 0.5f) * height / GRID_H).toInt().coerceIn(0, height - 1)
            for (gx in 0 until GRID_W) {
                val sx = ((gx + 0.5f) * width / GRID_W).toInt().coerceIn(0, width - 1)
                val lum = ImageMetrics.pixelLuminance(argb[sy * width + sx])
                grid[gy * GRID_W + gx] = lum
                sum += lum
            }
        }
        val mean = (sum / grid.size).toFloat()
        var varSum = 0.0
        for (v in grid) {
            val d = v - mean
            varSum += d * d
        }
        val variance = (varSum / grid.size).toFloat()

        var hash = 0L
        var bit = 0
        for (gy in 0 until GRID_H) {
            val rowOff = gy * GRID_W
            for (gx in 0 until GRID_W - 1) {
                if (grid[rowOff + gx] > grid[rowOff + gx + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash to variance
    }

    fun hammingDistance(a: Long, b: Long): Int =
        java.lang.Long.bitCount(a xor b)

    /**
     * Triple guard against false-positive duplicate links:
     * 1) Flat/AMOLED variance floor.
     * 2) Aspect-ratio alignment (<= 15% difference).
     * 3) Brightness guard (<= 0.18 difference) so Day/Night variants of the
     *    same artwork are protected from being flagged as redundant duplicates.
     */
    fun areVisuallySimilar(
        a: WallpaperAnalysis,
        b: WallpaperAnalysis,
        sensitivity: SimilaritySensitivity,
    ): Boolean {
        if (a.dHashVariance < MIN_VARIANCE_FOR_MATCH || b.dHashVariance < MIN_VARIANCE_FOR_MATCH) {
            return false
        }
        if (a.aspectRatio > 0f && b.aspectRatio > 0f) {
            val ratioDiff = abs(a.aspectRatio - b.aspectRatio) / max(a.aspectRatio, b.aspectRatio)
            if (ratioDiff > MAX_ASPECT_DIFF_RATIO) return false
        }
        if (abs(a.brightness - b.brightness) > MAX_BRIGHTNESS_DIFF_DAY_NIGHT_GUARD) {
            return false
        }
        return hammingDistance(a.dHash, b.dHash) <= sensitivity.maxHammingDistance
    }

    fun standardDeviation(variance: Float): Float = sqrt(variance.coerceAtLeast(0f))
}
