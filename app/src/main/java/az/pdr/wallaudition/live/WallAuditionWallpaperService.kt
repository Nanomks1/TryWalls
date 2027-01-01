package az.pdr.wallaudition.live

import android.app.WallpaperColors
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.SurfaceHolder
import androidx.core.content.res.ResourcesCompat
import az.pdr.wallaudition.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight live wallpaper engine that renders the current audition
 * candidate behind real launcher icons, widgets, and clock.
 * - Hydrates cached wallpapers from SQLite/SharedPreferences if needed so
 *   the system preview and launcher never show an unexplained black screen.
 * - Decodes strictly to surface dimensions (zero full-size RAM waste).
 * - Honors FAST mode (no color recomputation flicker) and HONEST mode
 *   (throttled to >= 1.1s to obey Android's 1-second limit).
 */
class WallAuditionWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AuditionEngine()

    private inner class AuditionEngine : Engine() {
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val controller = LiveSessionController.getInstance(applicationContext)
        private val colorThrottle = ColorUpdateThrottle()
        private val bitmapLock = Any()

        private var observeJob: Job? = null
        private var decodeJob: Job? = null
        private var colorNotifyJob: Job? = null

        private var cachedBitmap: Bitmap? = null
        private var cachedUri: Uri? = null
        private var decodeFailed: Boolean = false
        private var surfaceWidth: Int = 0
        private var surfaceHeight: Int = 0
        private var currentXOffset: Float = 0.5f
        private var currentScrollMode: ScrollMode = ScrollMode.CENTERED
        private var currentColorMode: ColorUpdateMode = LiveSessionLogic.DEFAULT_COLOR_MODE
        private var visible: Boolean = false

        private val emptyBgColor = Color.rgb(0x1B, 0x20, 0x19)
        private val accentBgColor = Color.rgb(0x28, 0x31, 0x23)
        private val fallbackTextColor = Color.rgb(0xF0, 0xF2, 0xEE)
        private val fallbackSubColor = Color.rgb(0xC2, 0xCC, 0xB8)
        private val fontMedium by lazy {
            runCatching {
                ResourcesCompat.getFont(applicationContext, R.font.ibm_plex_sans_arabic_medium)
            }.getOrNull()
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            controller.ensureHydratedFromDisk()
            startObserving()
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            val current = controller.state.value.displayUri
            if (current != null && (cachedBitmap == null || cachedUri != current)) {
                loadAndDraw(current)
            } else {
                drawCurrentFrame()
            }
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            val current = controller.state.value.displayUri
            if (current != null && cachedBitmap == null) {
                loadAndDraw(current)
            } else {
                drawCurrentFrame()
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                controller.ensureHydratedFromDisk()
                if (!isPreview) {
                    controller.activateFromWallpaperServiceIfReady()
                }
                val state = controller.state.value
                currentScrollMode = state.scrollMode
                currentColorMode = state.colorMode
                val targetUri = state.displayUri
                if (targetUri != cachedUri || (targetUri != null && cachedBitmap == null)) {
                    loadAndDraw(targetUri)
                } else {
                    drawCurrentFrame()
                }
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            currentXOffset = xOffset
            if (visible && currentScrollMode == ScrollMode.SCROLLING) {
                drawCurrentFrame()
            }
        }

        override fun onComputeColors(): WallpaperColors? {
            val bitmapCopy = synchronized(bitmapLock) {
                val bmp = cachedBitmap
                if (bmp != null && !bmp.isRecycled) bmp else null
            } ?: return null
            return runCatching {
                val base = WallpaperColors.fromBitmap(bitmapCopy)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val topLum = computeTopStripLuminance(bitmapCopy)
                    val updatedHints = WallpaperColorsMath.applyDarkTextHint(
                        baseHints = base.colorHints,
                        darkTextFlag = WallpaperColors.HINT_SUPPORTS_DARK_TEXT,
                        topLuminance = topLum,
                    )
                    WallpaperColors(
                        base.primaryColor,
                        base.secondaryColor,
                        base.tertiaryColor,
                        updatedHints,
                    )
                } else {
                    base
                }
            }.getOrNull()
        }

        private fun computeTopStripLuminance(bitmap: Bitmap): Double {
            val stripHeight = (bitmap.height * WallpaperColorsMath.TOP_STRIP_FRACTION)
                .toInt()
                .coerceIn(1, bitmap.height)
            // Sample a compact grid across the top strip for fast, zero-GC measurement.
            val cols = bitmap.width.coerceAtMost(24).coerceAtLeast(1)
            val rows = stripHeight.coerceAtMost(10).coerceAtLeast(1)
            val stepX = (bitmap.width / cols).coerceAtLeast(1)
            val stepY = (stripHeight / rows).coerceAtLeast(1)
            val samples = IntArray(cols * rows)
            var idx = 0
            for (r in 0 until rows) {
                val y = (r * stepY).coerceAtMost(stripHeight - 1)
                for (c in 0 until cols) {
                    val x = (c * stepX).coerceAtMost(bitmap.width - 1)
                    samples[idx++] = bitmap.getPixel(x, y)
                }
            }
            return WallpaperColorsMath.averageLuminance(samples)
        }

        override fun onDestroy() {
            super.onDestroy()
            observeJob?.cancel()
            decodeJob?.cancel()
            colorNotifyJob?.cancel()
            engineScope.cancel()
            synchronized(bitmapLock) {
                cachedBitmap?.recycle()
                cachedBitmap = null
                cachedUri = null
            }
        }

        private fun startObserving() {
            observeJob?.cancel()
            observeJob = engineScope.launch {
                controller.state
                    .map { Triple(it.displayUri, it.scrollMode, it.colorMode) }
                    .distinctUntilChanged()
                    .collect { (uri, scrollMode, colorMode) ->
                        val scrollChanged = scrollMode != currentScrollMode
                        val colorModeChanged = colorMode != currentColorMode
                        currentScrollMode = scrollMode
                        currentColorMode = colorMode

                        if (uri != cachedUri || (uri != null && cachedBitmap == null)) {
                            loadAndDraw(uri)
                        } else if (scrollChanged) {
                            drawCurrentFrame()
                        }
                        if (colorModeChanged && colorMode == ColorUpdateMode.HONEST && cachedBitmap != null) {
                            scheduleHonestColorUpdate()
                        }
                    }
            }
        }

        private fun loadAndDraw(uri: Uri?) {
            decodeJob?.cancel()
            if (uri == null) {
                synchronized(bitmapLock) {
                    cachedBitmap?.recycle()
                    cachedBitmap = null
                    cachedUri = null
                    decodeFailed = false
                }
                drawCurrentFrame()
                return
            }
            if (surfaceWidth <= 0 || surfaceHeight <= 0) {
                cachedUri = uri
                return
            }
            decodeJob = engineScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    WallpaperBitmapDecoder.decodeForSurface(
                        context = applicationContext,
                        uri = uri,
                        surfaceWidth = surfaceWidth,
                        surfaceHeight = surfaceHeight,
                    )
                }
                synchronized(bitmapLock) {
                    val previous = cachedBitmap
                    cachedBitmap = decoded
                    cachedUri = uri
                    decodeFailed = (decoded == null)
                    if (previous != null && previous !== decoded) {
                        previous.recycle()
                    }
                }
                drawCurrentFrame()
                if (currentColorMode == ColorUpdateMode.HONEST && decoded != null) {
                    scheduleHonestColorUpdate()
                }
            }
        }

        private fun drawCurrentFrame() {
            val holder = surfaceHolder ?: return
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas() ?: return
                canvas.drawColor(emptyBgColor)
                val drewBitmap = synchronized(bitmapLock) {
                    val bmp = cachedBitmap
                    if (bmp != null && !bmp.isRecycled) {
                        WallpaperBitmapDecoder.drawBitmap(
                            canvas = canvas,
                            bitmap = bmp,
                            surfaceWidth = canvas.width,
                            surfaceHeight = canvas.height,
                            scrollMode = currentScrollMode,
                            xOffset = currentXOffset,
                        )
                        true
                    } else {
                        false
                    }
                }
                if (!drewBitmap) {
                    drawStatusFallback(
                        canvas = canvas,
                        message = if (decodeFailed) {
                            getString(R.string.live_engine_decode_error)
                        } else {
                            getString(R.string.live_engine_empty_hint)
                        },
                    )
                }
            } catch (_: IllegalArgumentException) {
                // Surface may tear down while rotating or exiting preview.
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }

        private fun drawStatusFallback(canvas: Canvas, message: String) {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentBgColor
            }
            canvas.drawCircle(w * 0.5f, h * 0.45f, w.coerceAtMost(h) * 0.42f, bandPaint)

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fallbackTextColor
                textSize = resources.displayMetrics.scaledDensity * 22f
                typeface = fontMedium
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(getString(R.string.app_name), w * 0.5f, h * 0.46f, titlePaint)

            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fallbackSubColor
                textSize = resources.displayMetrics.scaledDensity * 15f
                typeface = fontMedium
            }
            val textWidth = (w * 0.72f).toInt().coerceAtLeast(100)
            val layout = StaticLayout.Builder
                .obtain(message, 0, message.length, bodyPaint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(6f, 1f)
                .build()
            canvas.save()
            canvas.translate((w - textWidth) * 0.5f, h * 0.50f)
            layout.draw(canvas)
            canvas.restore()
        }

        private fun scheduleHonestColorUpdate() {
            colorNotifyJob?.cancel()
            colorNotifyJob = engineScope.launch {
                // Brief settle delay avoids flicker while tapping Next quickly.
                delay(350L)
                val waitMs = colorThrottle.delayUntilAllowedMs(SystemClock.elapsedRealtime())
                if (waitMs > 0L) delay(waitMs)
                if (currentColorMode == ColorUpdateMode.HONEST) {
                    colorThrottle.markEmitted(SystemClock.elapsedRealtime())
                    runCatching { notifyColorsChanged() }
                }
            }
        }
    }
}

