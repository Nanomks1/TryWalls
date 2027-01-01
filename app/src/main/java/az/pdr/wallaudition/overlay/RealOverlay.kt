package az.pdr.wallaudition.overlay

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

/**
 * Phase 3 real overlay: the user temporarily sets a solid bright color as
 * wallpaper, screenshots home and lock, and the app removes that color
 * (chroma key, soft edges) leaving their real icons/widgets/clock as a
 * transparent overlay. Everything stays on-device.
 */
object RealOverlay {

    /** Bright key colors unlikely to appear in icons. ARGB ints. */
    val KEY_COLORS: List<Int> = listOf(
        0xFF00FF00.toInt(), // green
        0xFFFF00FF.toInt(), // magenta
        0xFF00FFFF.toInt(), // cyan
    )

    fun homeFile(context: Context): File = File(context.filesDir, "real_home.png")
    fun lockFile(context: Context): File = File(context.filesDir, "real_lock.png")

    fun hasReal(context: Context): Boolean =
        homeFile(context).exists() || lockFile(context).exists()

    /** Saves a solid key-color image to Pictures/WallAudition for the user to set. */
    suspend fun saveSolidImage(context: Context, keyColor: Int): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(keyColor)
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "wallaudition-key-color.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            "Pictures/WallAudition",
                        )
                    }
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values,
                ) ?: return@runCatching false
                val stream = context.contentResolver.openOutputStream(uri)
                if (stream == null) {
                    bitmap.recycle()
                    return@runCatching false
                }
                val ok = stream.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                bitmap.recycle()
                ok
            }.getOrDefault(false)
        }

    /**
     * Extracts the overlay from a screenshot: pixels near the key color
     * become transparent, with a soft alpha ramp so icon edges and shadows
     * do not get a hard halo. [threshold] is color distance 0..255.
     * Returns the extracted bitmap (also saved to [target]).
     */
    suspend fun extract(
        context: Context,
        screenshot: Uri,
        keyColor: Int,
        threshold: Float,
        target: File,
    ): Bitmap? = withContext(Dispatchers.Default) {
        runCatching {
            val source = decodeDownscaled(context, screenshot) ?: return@runCatching null
            val width = source.width
            val height = source.height
            val pixels = IntArray(width * height)
            source.getPixels(pixels, 0, width, 0, 0, width, height)
            val kr = (keyColor shr 16) and 0xFF
            val kg = (keyColor shr 8) and 0xFF
            val kb = keyColor and 0xFF
            val soft = 40f
            // The screenshot's status bar would double the real one in
            // preview; clear the top strip entirely.
            val statusStrip = (height * 0.04f).toInt() * width
            for (i in pixels.indices) {
                if (i < statusStrip) {
                    pixels[i] = 0
                    continue
                }
                val pixel = pixels[i]
                val dr = ((pixel shr 16) and 0xFF) - kr
                val dg = ((pixel shr 8) and 0xFF) - kg
                val db = (pixel and 0xFF) - kb
                val distance = sqrt((dr * dr + dg * dg + db * db).toFloat())
                val alpha = when {
                    distance <= threshold -> 0
                    distance >= threshold + soft -> 255
                    else -> ((distance - threshold) / soft * 255).toInt()
                }
                pixels[i] = (alpha shl 24) or (pixel and 0x00FFFFFF)
            }
            val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            result.setPixels(pixels, 0, width, 0, 0, width, height)
            target.outputStream().use { out ->
                result.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            source.recycle()
            result
        }.getOrNull()
    }

    private fun decodeDownscaled(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > 1080) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }
}
