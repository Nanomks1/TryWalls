package az.pdr.wallaudition.editor

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Per-image basic edit: crop by zoom/pan, dim, blur. Non-destructive. */
data class EditState(
    val scale: Float = 1f,
    val offsetX: Float = 0f, // fraction of width, -0.5..0.5
    val offsetY: Float = 0f,
    val dim: Float = 0f, // 0..0.8
    val blur: Float = 0f, // 0..1
) {
    val isDefault: Boolean get() = this == EditState()
}

class EditStore(context: Context) {
    private val prefs = context.getSharedPreferences("edits", Context.MODE_PRIVATE)

    fun load(uri: Uri): EditState {
        val key = uri.toString()
        return EditState(
            scale = prefs.getFloat("$key:scale", 1f),
            offsetX = prefs.getFloat("$key:ox", 0f),
            offsetY = prefs.getFloat("$key:oy", 0f),
            dim = prefs.getFloat("$key:dim", 0f),
            blur = prefs.getFloat("$key:blur", 0f),
        )
    }

    fun save(uri: Uri, edit: EditState) {
        val key = uri.toString()
        prefs.edit()
            .putFloat("$key:scale", edit.scale)
            .putFloat("$key:ox", edit.offsetX)
            .putFloat("$key:oy", edit.offsetY)
            .putFloat("$key:dim", edit.dim)
            .putFloat("$key:blur", edit.blur)
            .apply()
    }
}

/** Renders the edited bitmap and sends it to wallpaper / gallery / share. */
object WallpaperOutput {

    enum class Target { HOME, LOCK, BOTH }

    suspend fun render(context: Context, uri: Uri, edit: EditState): Bitmap? =
        withContext(Dispatchers.Default) {
            runCatching {
                val source = decode(context, uri) ?: return@runCatching null
                var bitmap = crop(source, edit)
                if (edit.blur > 0.01f) bitmap = blur(bitmap, edit.blur)
                if (edit.dim > 0.01f) bitmap = dim(bitmap, edit.dim)
                bitmap
            }.getOrNull()
        }

    suspend fun setWallpaper(
        context: Context,
        uri: Uri,
        edit: EditState,
        target: Target,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = render(context, uri, edit) ?: return@runCatching false
            val manager = WallpaperManager.getInstance(context)
            val flags = when (target) {
                Target.HOME -> WallpaperManager.FLAG_SYSTEM
                Target.LOCK -> WallpaperManager.FLAG_LOCK
                Target.BOTH ->
                    WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            }
            manager.setBitmap(bitmap, null, true, flags)
            true
        }.getOrDefault(false)
    }

    suspend fun export(context: Context, uri: Uri, edit: EditState): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = render(context, uri, edit) ?: return@runCatching false
                val values = ContentValues().apply {
                    put(
                        MediaStore.Images.Media.DISPLAY_NAME,
                        "wallaudition-${System.currentTimeMillis()}.jpg",
                    )
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/WallAudition")
                    }
                }
                val out = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values,
                ) ?: return@runCatching false
                val stream = context.contentResolver.openOutputStream(out)
                    ?: return@runCatching false
                stream.use {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)
                }
            }.getOrDefault(false)
        }

    suspend fun share(context: Context, uri: Uri, edit: EditState): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = render(context, uri, edit) ?: return@runCatching false
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                val file = File(dir, "wallaudition-wallpaper.jpg")
                file.outputStream().use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
                }
                val shareUri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", file,
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, null))
                true
            }.getOrDefault(false)
        }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > 1440) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    private fun crop(source: Bitmap, edit: EditState): Bitmap {
        val scale = edit.scale.coerceIn(1f, 4f)
        if (scale <= 1.01f && edit.offsetX == 0f && edit.offsetY == 0f) return source
        val cropW = (source.width / scale).toInt().coerceAtLeast(1)
        val cropH = (source.height / scale).toInt().coerceAtLeast(1)
        val maxX = source.width - cropW
        val maxY = source.height - cropH
        val x = ((maxX / 2f) - edit.offsetX * source.width)
            .toInt().coerceIn(0, maxX)
        val y = ((maxY / 2f) - edit.offsetY * source.height)
            .toInt().coerceIn(0, maxY)
        return Bitmap.createBitmap(source, x, y, cropW, cropH)
    }

    /** Downscale-upscale blur: cheap, works on every Android version. */
    private fun blur(source: Bitmap, amount: Float): Bitmap {
        val factor = (1f - amount * 0.92f).coerceAtLeast(0.04f)
        val smallW = (source.width * factor).toInt().coerceAtLeast(8)
        val smallH = (source.height * factor).toInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(source, smallW, smallH, true)
        return Bitmap.createScaledBitmap(small, source.width, source.height, true)
    }

    private fun dim(source: Bitmap, amount: Float): Bitmap {
        val result = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val paint = Paint().apply {
            color = android.graphics.Color.BLACK
            alpha = (amount.coerceIn(0f, 0.8f) * 255).toInt()
        }
        canvas.drawRect(0f, 0f, result.width.toFloat(), result.height.toFloat(), paint)
        return result
    }
}
