package az.pdr.wallaudition.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes wallpaper images strictly to surface dimensions (with EXIF rotation
 * applied) and draws them centered or horizontally scrolling without leaving
 * empty black borders.
 */
object WallpaperBitmapDecoder {
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun decodeForSurface(
        context: Context,
        uri: Uri,
        surfaceWidth: Int,
        surfaceHeight: Int,
    ): Bitmap? {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return null
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val gotBounds = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }.isSuccess
        if (!gotBounds || bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val rotation = readExifRotation(context, uri)
        val rawW = if (rotation == 90 || rotation == 270) bounds.outHeight else bounds.outWidth
        val rawH = if (rotation == 90 || rotation == 270) bounds.outWidth else bounds.outHeight

        // Allow slightly wider decode so horizontal scrolling stays crisp.
        val targetW = (surfaceWidth * 1.25f).roundToInt()
        val targetH = surfaceHeight
        val scaleFactor = max(
            rawW.toFloat() / targetW.coerceAtLeast(1),
            rawH.toFloat() / targetH.coerceAtLeast(1),
        )
        var sample = 1
        while (sample * 2 <= scaleFactor) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull() ?: return null

        return if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(
                decoded, 0, 0, decoded.width, decoded.height, matrix, true,
            )
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }
    }

    fun drawBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        surfaceWidth: Int,
        surfaceHeight: Int,
        scrollMode: ScrollMode,
        xOffset: Float,
        edit: az.pdr.wallaudition.editor.EditState = az.pdr.wallaudition.editor.EditState(),
    ) {
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val sw = surfaceWidth.toFloat()
        val sh = surfaceHeight.toFloat()
        if (bw <= 0f || bh <= 0f || sw <= 0f || sh <= 0f) return

        val safeEdit = az.pdr.wallaudition.editor.CropMath.clamp(edit)
        val baseScale = max(sw / bw, sh / bh)
        val scale = baseScale * safeEdit.scale
        val drawW = bw * scale
        val drawH = bh * scale
        val extraX = (drawW - sw).coerceAtLeast(0f)
        val extraY = (drawH - sh).coerceAtLeast(0f)

        val tx = when {
            safeEdit.scale > 1.001f -> {
                // User pan shifts around center; launcher scroll gently uses remaining slack.
                val panShift = safeEdit.offsetX * sw
                val scrollShift = if (scrollMode == ScrollMode.SCROLLING) {
                    val slack = (extraX / 2f - kotlin.math.abs(panShift)).coerceAtLeast(0f)
                    (0.5f - xOffset.coerceIn(0f, 1f)) * 2f * slack
                } else {
                    0f
                }
                (-extraX / 2f + panShift + scrollShift).coerceIn(-extraX, 0f)
            }
            scrollMode == ScrollMode.SCROLLING -> -extraX * xOffset.coerceIn(0f, 1f)
            else -> -extraX / 2f
        }
        val ty = (-extraY / 2f + safeEdit.offsetY * sh).coerceIn(-extraY, 0f)

        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(tx, ty)
        }
        canvas.drawBitmap(bitmap, matrix, drawPaint)

        if (safeEdit.dim > 0.005f) {
            val alpha = (safeEdit.dim.coerceIn(0f, 1f) * 255f).roundToInt()
            canvas.drawColor(android.graphics.Color.argb(alpha, 0, 0, 0))
        }
    }

    private fun readExifRotation(context: Context, uri: Uri): Int {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }
}
