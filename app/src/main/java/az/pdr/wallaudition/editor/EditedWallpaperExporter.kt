package az.pdr.wallaudition.editor

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import az.pdr.wallaudition.live.ScrollMode
import az.pdr.wallaudition.live.WallpaperBitmapDecoder
import az.pdr.wallaudition.sorting.ScreenTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Renders non-destructive edited copies (original files are NEVER touched) for:
 * - Static winner application via WallpaperManager (respecting separate Home/Lock edits).
 * - Saving a standalone edited copy (JPEG 92% or PNG) via system document picker.
 * - Sharing / opening via Android's native chooser with temporary read grant.
 */
object EditedWallpaperExporter {
    private const val EXPORT_BLUR_MAX_SIDE = 540
    private const val JPEG_QUALITY = 92

    suspend fun renderEditedBitmap(
        context: Context,
        uri: Uri,
        width: Int,
        height: Int,
        edit: EditState,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val safeW = width.coerceAtLeast(360)
        val safeH = height.coerceAtLeast(640)
        val base = WallpaperBitmapDecoder.decodeForSurface(context, uri, safeW, safeH)
            ?: return@withContext null
        val clamped = CropMath.clamp(edit)
        val working = if (clamped.blur > 0.01f) {
            SoftwareBlur.blurBitmap(base, clamped.blur, maxSide = EXPORT_BLUR_MAX_SIDE)?.also {
                base.recycle()
            } ?: base
        } else {
            base
        }
        val output = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        WallpaperBitmapDecoder.drawBitmap(
            canvas = canvas,
            bitmap = working,
            surfaceWidth = safeW,
            surfaceHeight = safeH,
            scrollMode = ScrollMode.CENTERED,
            xOffset = 0.5f,
            edit = clamped,
        )
        working.recycle()
        output
    }

    /**
     * Applies the winner as a static wallpaper. When applying to SHARED (Both)
     * and Home/Lock have different edits, sets each screen separately so neither
     * edit is silently overwritten.
     */
    suspend fun applyStaticWinner(
        context: Context,
        uri: Uri,
        width: Int,
        height: Int,
        target: ScreenTarget,
        homeEdit: EditState,
        lockEdit: EditState,
    ): Boolean = withContext(Dispatchers.IO) {
        val wm = WallpaperManager.getInstance(context)
        runCatching {
            when (target) {
                ScreenTarget.HOME -> {
                    val bmp = renderEditedBitmap(context, uri, width, height, homeEdit) ?: return@runCatching false
                    try {
                        wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
                    } finally {
                        bmp.recycle()
                    }
                    true
                }
                ScreenTarget.LOCK -> {
                    val bmp = renderEditedBitmap(context, uri, width, height, lockEdit) ?: return@runCatching false
                    try {
                        wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK)
                    } finally {
                        bmp.recycle()
                    }
                    true
                }
                ScreenTarget.SHARED -> {
                    if (homeEdit == lockEdit) {
                        val bmp = renderEditedBitmap(context, uri, width, height, homeEdit) ?: return@runCatching false
                        try {
                            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
                        } finally {
                            bmp.recycle()
                        }
                    } else {
                        val homeBmp = renderEditedBitmap(context, uri, width, height, homeEdit) ?: return@runCatching false
                        try {
                            wm.setBitmap(homeBmp, null, true, WallpaperManager.FLAG_SYSTEM)
                        } finally {
                            homeBmp.recycle()
                        }
                        val lockBmp = renderEditedBitmap(context, uri, width, height, lockEdit) ?: return@runCatching false
                        try {
                            wm.setBitmap(lockBmp, null, true, WallpaperManager.FLAG_LOCK)
                        } finally {
                            lockBmp.recycle()
                        }
                    }
                    true
                }
            }
        }.getOrDefault(false)
    }

    suspend fun exportEditedCopyToUri(
        context: Context,
        sourceUri: Uri,
        destUri: Uri,
        width: Int,
        height: Int,
        edit: EditState,
        mimeType: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val bmp = renderEditedBitmap(context, sourceUri, width, height, edit) ?: return@withContext false
        val format = if (mimeType.equals("image/png", ignoreCase = true)) {
            Bitmap.CompressFormat.PNG
        } else {
            Bitmap.CompressFormat.JPEG
        }
        try {
            runCatching {
                context.contentResolver.openOutputStream(destUri, "w")?.use { out ->
                    bmp.compress(format, JPEG_QUALITY, out)
                    out.flush()
                    true
                } ?: false
            }.getOrDefault(false)
        } finally {
            bmp.recycle()
        }
    }

    fun suggestedCopyName(originalName: String, mimeType: String): String {
        val ext = if (mimeType.equals("image/png", ignoreCase = true)) ".png" else ".jpg"
        val dot = originalName.lastIndexOf('.')
        val base = if (dot > 0) originalName.substring(0, dot) else originalName
        return "${base}_edited$ext"
    }

    fun shareWallpaper(context: Context, uri: Uri, mimeType: String, title: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "image/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }
}
