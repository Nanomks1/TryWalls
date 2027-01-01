package az.pdr.wallaudition.live

import android.app.WallpaperColors
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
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
 * - Decodes strictly to surface dimensions (zero full-size RAM waste).
 * - Works cleanly inside the system live-wallpaper preview as well.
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
        private var surfaceWidth: Int = 0
        private var surfaceHeight: Int = 0
        private var currentXOffset: Float = 0.5f
        private var currentScrollMode: ScrollMode = ScrollMode.CENTERED
        private var currentColorMode: ColorUpdateMode = ColorUpdateMode.FAST
        private var visible: Boolean = false

        private val emptyBgColor = Color.rgb(0x10, 0x12, 0x10)

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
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
            val current = controller.state.value.currentWallpaper?.uri
            if (current != null && (cachedBitmap == null || cachedUri != current)) {
                loadAndDraw(current)
            } else {
                drawCurrentFrame()
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                val state = controller.state.value
                currentScrollMode = state.scrollMode
                currentColorMode = state.colorMode
                val targetUri = state.currentWallpaper?.uri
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
            return runCatching { WallpaperColors.fromBitmap(bitmapCopy) }.getOrNull()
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
                    .map { Triple(it.currentWallpaper?.uri, it.scrollMode, it.colorMode) }
                    .distinctUntilChanged()
                    .collect { (uri, scrollMode, colorMode) ->
                        val scrollChanged = scrollMode != currentScrollMode
                        val colorModeChanged = colorMode != currentColorMode
                        currentScrollMode = scrollMode
                        currentColorMode = colorMode

                        if (uri != cachedUri) {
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
            var canvas = null as android.graphics.Canvas?
            try {
                canvas = holder.lockCanvas() ?: return
                canvas.drawColor(emptyBgColor)
                synchronized(bitmapLock) {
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
                    }
                }
            } catch (_: IllegalArgumentException) {
                // Surface may tear down while rotating or exiting preview.
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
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
