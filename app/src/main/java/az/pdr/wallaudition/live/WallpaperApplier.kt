package az.pdr.wallaudition.live

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.roundToInt

/**
 * Abstraction over applying rendered wallpaper bitmaps to Home/Lock screens.
 * Isolates Android's WallpaperManager so an optional Shizuku-backed applier
 * can be added in a future phase without changing the rotation UI or scheduler.
 */
interface WallpaperApplier {
    fun apply(bitmap: Bitmap, targetFlags: Int): Boolean
}

class SystemWallpaperApplier(context: Context) : WallpaperApplier {
    private val wallpaperManager = WallpaperManager.getInstance(context.applicationContext)

    override fun apply(bitmap: Bitmap, targetFlags: Int): Boolean =
        runCatching {
            wallpaperManager.setBitmap(bitmap, null, true, targetFlags)
            true
        }.getOrDefault(false)
}

object TopStripBitmapHelper {
    private const val SAMPLE_WIDTH = 64

    fun computeStats(
        bitmap: Bitmap,
        stripFraction: Float = TopStripContrastMath.DEFAULT_STRIP_FRACTION,
    ): TopStripStats {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return TopStripStats(0f, 0f)
        }
        val scaledH = ((bitmap.height.toFloat() / bitmap.width.toFloat()) * SAMPLE_WIDTH)
            .roundToInt()
            .coerceIn(16, 160)
        val tiny = runCatching {
            Bitmap.createScaledBitmap(bitmap, SAMPLE_WIDTH, scaledH, true)
        }.getOrNull() ?: return TopStripStats(0f, 0f)

        return try {
            val rows = (scaledH * stripFraction.coerceIn(0.04f, 0.35f))
                .roundToInt()
                .coerceIn(1, scaledH)
            val pixels = IntArray(SAMPLE_WIDTH * rows)
            tiny.getPixels(pixels, 0, SAMPLE_WIDTH, 0, 0, SAMPLE_WIDTH, rows)
            TopStripContrastMath.computeStripStats(pixels, SAMPLE_WIDTH, rows, stripFraction = 1f)
        } finally {
            if (tiny !== bitmap) tiny.recycle()
        }
    }

    /** Draws a subtle, adaptive dark top gradient scrim onto [canvas]. */
    fun drawAdaptiveTopScrim(canvas: Canvas, heightFraction: Float = 0.22f, maxAlpha: Int = 128) {
        val scrimHeight = canvas.height * heightFraction.coerceIn(0.10f, 0.32f)
        val paint = Paint().apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                scrimHeight,
                Color.argb(maxAlpha.coerceIn(0, 220), 0, 0, 0),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, canvas.width.toFloat(), scrimHeight, paint)
    }
}
