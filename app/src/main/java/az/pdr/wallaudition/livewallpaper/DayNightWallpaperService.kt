package az.pdr.wallaudition.livewallpaper

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * Live wallpaper that switches between the day/night pair with the system
 * theme and reports forced text-color hints via WallpaperColors, so the
 * launcher/status bar use dark or light text as the user chose per slot.
 * Static wallpaper setting cannot do this; that is why this engine exists.
 */
class DayNightWallpaperService : WallpaperService() {

    private val engines = mutableSetOf<DayNightEngine>()

    override fun onCreateEngine(): Engine = DayNightEngine().also { engines += it }

    // Engine has no onConfigurationChanged; the Service receives theme
    // changes and forwards them so day/night switching reacts immediately.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        engines.forEach { it.onThemeChanged() }
    }

    inner class DayNightEngine : Engine() {

        private var visible = false
        private var cachedBitmap: Bitmap? = null
        private var cachedKey: String? = null

        override fun onDestroy() {
            engines -= this
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                // Slot images/text may have changed while hidden.
                cachedKey = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    notifyColorsChanged()
                }
                draw()
            }
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            draw()
        }

        fun onThemeChanged() {
            cachedKey = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                notifyColorsChanged()
            }
            draw()
        }

        private fun isLockScreen(): Boolean {
            // getWallpaperFlags exists from API 30.
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                wallpaperFlags and WallpaperManager.FLAG_LOCK != 0
            } else {
                false
            }
        }

        private fun currentBitmap(): Bitmap? {
            val store = DayNightStore(this@DayNightWallpaperService)
            val night = isNightMode()
            val lock = isLockScreen()
            val uri = store.imageFor(lock, night) ?: return null
            val key = "$uri|$lock|$night"
            if (key == cachedKey) return cachedBitmap
            // Decode downscaled: a full-size photo can OOM the wallpaper
            // process. 1440 wide is beyond any phone surface need here.
            val bitmap = runCatching {
                val bounds = BitmapFactory.Options()
                    .apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sample = 1
                while (bounds.outWidth / sample > 1440) sample *= 2
                val options = BitmapFactory.Options()
                    .apply { inSampleSize = sample }
                contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                }
            }.getOrNull()
            cachedBitmap = bitmap
            cachedKey = key
            return bitmap
        }

        private fun draw() {
            val holder = surfaceHolder
            val frame = holder.surfaceFrame
            if (frame.width() <= 0 || frame.height() <= 0) return
            val canvas: Canvas = try {
                holder.lockCanvas() ?: return
            } catch (e: Exception) {
                return
            }
            try {
                canvas.drawColor(Color.BLACK)
                val bitmap = currentBitmap()
                if (bitmap != null) {
                    val dest = centerCropRect(
                        bitmap.width, bitmap.height,
                        frame.width(), frame.height(),
                    )
                    canvas.drawBitmap(bitmap, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: Exception) {
                    // Surface went away mid-draw; next visibility change redraws.
                }
            }
        }

        private fun centerCropRect(
            srcW: Int, srcH: Int, dstW: Int, dstH: Int,
        ): Rect {
            val scale = maxOf(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
            val w = (srcW * scale).toInt()
            val h = (srcH * scale).toInt()
            val left = (dstW - w) / 2
            val top = (dstH - h) / 2
            return Rect(left, top, left + w, top + h)
        }

        override fun onComputeColors(): WallpaperColors? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
            val store = DayNightStore(this@DayNightWallpaperService)
            val night = isNightMode()
            val slot = store.effectiveSlot(isLockScreen(), night)
            val bitmap = currentBitmap()
            val base = if (bitmap != null) {
                WallpaperColors.fromBitmap(bitmap)
            } else {
                WallpaperColors(
                    Color.valueOf(Color.DKGRAY),
                    Color.valueOf(Color.GRAY),
                    Color.valueOf(Color.LTGRAY),
                )
            }
            // Forced text color needs the hints constructor (API 31+).
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return base
            var hints = 0
            when (store.textColor(slot)) {
                TextColorMode.DARK -> hints =
                    hints or WallpaperColors.HINT_SUPPORTS_DARK_TEXT
                TextColorMode.LIGHT -> Unit // absence of the hint = light text
                TextColorMode.AUTO -> hints = base.colorHints
            }
            if (night) hints = hints or WallpaperColors.HINT_SUPPORTS_DARK_THEME
            return WallpaperColors(
                base.primaryColor, base.secondaryColor, base.tertiaryColor, hints,
            )
        }
    }
}
