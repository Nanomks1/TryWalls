package az.pdr.wallaudition.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lightweight downscaled software blur for Android 10 and 11 (API 29-30),
 * where Compose RenderEffect.BlurEffect is unavailable. Runs off the main
 * thread on a small bitmap to keep memory tiny and frame rates smooth.
 */
object SoftwareBlur {
    private const val MAX_PREVIEW_SIDE = 260
    private const val MAX_RADIUS = 14

    suspend fun blurUri(
        context: Context,
        uri: Uri,
        amount: Float,
    ): Bitmap? = withContext(Dispatchers.Default) {
        val clamped = amount.coerceIn(0f, 1f)
        if (clamped <= 0.01f) return@withContext null
        val source = decodeDownsampled(context, uri, MAX_PREVIEW_SIDE) ?: return@withContext null
        val radius = (clamped * MAX_RADIUS).roundToInt().coerceIn(1, MAX_RADIUS)
        boxBlur(source, radius, passes = 3)
    }

    /**
     * Blurs an already-decoded bitmap on a downscaled copy without recycling
     * the caller's source bitmap (safe for the live wallpaper engine).
     */
    suspend fun blurBitmap(
        source: Bitmap,
        amount: Float,
        maxSide: Int = MAX_PREVIEW_SIDE,
    ): Bitmap? = withContext(Dispatchers.Default) {
        if (source.isRecycled) return@withContext null
        val clamped = amount.coerceIn(0f, 1f)
        if (clamped <= 0.01f) return@withContext null
        val targetSide = maxSide.coerceIn(128, 720)
        val longest = max(source.width, source.height).coerceAtLeast(1)
        val scale = targetSide.toFloat() / longest.toFloat()
        val working = if (scale < 1f) {
            val w = (source.width * scale).roundToInt().coerceAtLeast(1)
            val h = (source.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, w, h, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } ?: return@withContext null
        val scaledRadius = (clamped * MAX_RADIUS * (targetSide.toFloat() / MAX_PREVIEW_SIDE)).roundToInt()
            .coerceIn(1, 24)
        boxBlur(working, scaledRadius, passes = 3)
    }

    private fun decodeDownsampled(
        context: Context,
        uri: Uri,
        maxSide: Int,
    ): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }.getOrNull() ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val longest = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / (sample * 2) >= maxSide) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull() ?: return null

        val scale = maxSide.toFloat() / max(decoded.width, decoded.height).toFloat()
        return if (scale < 1f) {
            val w = (decoded.width * scale).roundToInt().coerceAtLeast(1)
            val h = (decoded.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, w, h, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
    }

    private fun boxBlur(source: Bitmap, radius: Int, passes: Int): Bitmap {
        val width = source.width
        val height = source.height
        val size = width * height
        val pixels = IntArray(size)
        val buffer = IntArray(size)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        source.recycle()

        var src = pixels
        var dst = buffer
        repeat(passes) {
            blurHorizontal(src, dst, width, height, radius)
            blurVertical(dst, src, width, height, radius)
        }
        return Bitmap.createBitmap(src, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun blurHorizontal(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        radius: Int,
    ) {
        val window = radius * 2 + 1
        for (y in 0 until height) {
            val rowOffset = y * width
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = src[rowOffset + i.coerceIn(0, width - 1)]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (x in 0 until width) {
                dst[rowOffset + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val outPixel = src[rowOffset + (x - radius).coerceIn(0, width - 1)]
                val inPixel = src[rowOffset + (x + radius + 1).coerceIn(0, width - 1)]
                rSum += ((inPixel shr 16) and 0xFF) - ((outPixel shr 16) and 0xFF)
                gSum += ((inPixel shr 8) and 0xFF) - ((outPixel shr 8) and 0xFF)
                bSum += (inPixel and 0xFF) - (outPixel and 0xFF)
            }
        }
    }

    private fun blurVertical(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        radius: Int,
    ) {
        val window = radius * 2 + 1
        for (x in 0 until width) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = src[i.coerceIn(0, height - 1) * width + x]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (y in 0 until height) {
                dst[y * width + x] = (0xFF shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val outPixel = src[(y - radius).coerceIn(0, height - 1) * width + x]
                val inPixel = src[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                rSum += ((inPixel shr 16) and 0xFF) - ((outPixel shr 16) and 0xFF)
                gSum += ((inPixel shr 8) and 0xFF) - ((outPixel shr 8) and 0xFF)
                bSum += (inPixel and 0xFF) - (outPixel and 0xFF)
            }
        }
    }
}
