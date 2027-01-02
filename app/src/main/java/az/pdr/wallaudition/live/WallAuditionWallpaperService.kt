package az.pdr.wallaudition.live

import android.app.WallpaperColors
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.SoftwareBlur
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
import kotlin.math.roundToInt

/**
 * Lightweight live wallpaper engine that renders the current audition
 * candidate behind real launcher icons, widgets, and clock.
 * - Hydrates cached wallpapers, edits, and decisions from SQLite if needed.
 * - Decodes strictly to surface dimensions (zero full-size RAM waste).
 * - Applies non-destructive zoom/pan/dim and quantized off-thread blur
 *   (20 steps = 5%) while keeping the previous frame visible during updates.
 * - Honors FAST mode (no color recomputation flicker) and HONEST mode
 *   (pure untouched WallpaperColors.fromBitmap throttled to >= 1.1s).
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
        private var blurJob: Job? = null
        private var colorNotifyJob: Job? = null

        private var cachedBitmap: Bitmap? = null
        private var cachedUri: Uri? = null
        private var blurredBitmap: Bitmap? = null
        private var blurredUri: Uri? = null
        private var blurredStep: Int = 0
        private var decodeFailed: Boolean = false

        private var surfaceWidth: Int = 0
        private var surfaceHeight: Int = 0
        private var currentXOffset: Float = 0.5f
        private var currentScrollMode: ScrollMode = ScrollMode.CENTERED
        private var currentColorMode: ColorUpdateMode = LiveSessionLogic.DEFAULT_COLOR_MODE
        private var currentEngineMode: EngineMode = EngineMode.AUDITION
        private var currentPermanentTopContrast: Boolean = false
        private var currentEdit: EditState = EditState()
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
            syncSystemDark()
            controller.ensureHydratedFromDisk()
            startObserving()
        }

        private fun syncSystemDark() {
            val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            controller.updateSystemDark(isDark)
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
            if (!isPreview) {
                controller.setSurfaceVisible(visible)
            }
            if (visible) {
                syncSystemDark()
                controller.ensureHydratedFromDisk()
                if (!isPreview) {
                    controller.activateFromWallpaperServiceIfReady()
                }
                val state = controller.state.value
                currentScrollMode = state.scrollMode
                currentColorMode = state.colorMode
                currentEngineMode = state.engineMode
                currentPermanentTopContrast = state.permanentTopContrast
                currentEdit = CropMath.clamp(state.currentEdit)
                val targetUri = state.displayUri
                if (targetUri != cachedUri || (targetUri != null && cachedBitmap == null)) {
                    loadAndDraw(targetUri)
                } else {
                    ensureBlurMatches()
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

            val base = runCatching { WallpaperColors.fromBitmap(bitmapCopy) }.getOrNull() ?: return null
            val isLiveShared = currentEngineMode == EngineMode.LIVE_SHARED || currentEngineMode == EngineMode.DAY_NIGHT
            if (!isLiveShared || !currentPermanentTopContrast || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                // Keep AUDITION "Honest" mode completely untouched to match Android's static extraction.
                return base
            }
            val renderedFrame = renderPreviewFrameForContrast(bitmapCopy) ?: return base
            val stats = try {
                TopStripBitmapHelper.computeStats(renderedFrame, TopStripContrastMath.DEFAULT_STRIP_FRACTION)
            } finally {
                renderedFrame.recycle()
            }
            val hints = if (stats.suggestsDarkStatusText) {
                base.colorHints or WallpaperColors.HINT_SUPPORTS_DARK_TEXT
            } else {
                base.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT.inv()
            }
            return runCatching {
                WallpaperColors(base.primaryColor, base.secondaryColor, base.tertiaryColor, hints)
            }.getOrDefault(base)
        }

        private fun renderPreviewFrameForContrast(source: Bitmap): Bitmap? {
            val w = 108
            val aspect = if (surfaceWidth > 0 && surfaceHeight > 0) {
                surfaceHeight.toFloat() / surfaceWidth.toFloat()
            } else {
                2.0f
            }
            val h = (w * aspect).roundToInt().coerceIn(120, 260)
            return runCatching {
                val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(frame)
                WallpaperBitmapDecoder.drawBitmap(
                    canvas = canvas,
                    bitmap = source,
                    surfaceWidth = w,
                    surfaceHeight = h,
                    scrollMode = currentScrollMode,
                    xOffset = currentXOffset,
                    edit = currentEdit,
                )
                frame
            }.getOrNull()
        }

        override fun onDestroy() {
            super.onDestroy()
            if (!isPreview) {
                controller.setSurfaceVisible(false)
            }
            observeJob?.cancel()
            decodeJob?.cancel()
            blurJob?.cancel()
            colorNotifyJob?.cancel()
            engineScope.cancel()
            synchronized(bitmapLock) {
                cachedBitmap?.recycle()
                cachedBitmap = null
                cachedUri = null
                blurredBitmap?.recycle()
                blurredBitmap = null
                blurredUri = null
                blurredStep = 0
            }
        }

        private fun startObserving() {
            observeJob?.cancel()
            observeJob = engineScope.launch {
                controller.state
                    .map {
                        RenderSnapshot(
                            uri = it.displayUri,
                            scrollMode = it.scrollMode,
                            colorMode = it.colorMode,
                            engineMode = it.engineMode,
                            permanentTopContrast = it.permanentTopContrast,
                            edit = CropMath.clamp(it.currentEdit),
                        )
                    }
                    .distinctUntilChanged()
                    .collect { snapshot ->
                        val scrollChanged = snapshot.scrollMode != currentScrollMode
                        val colorModeChanged = snapshot.colorMode != currentColorMode
                        val contrastChanged = snapshot.engineMode != currentEngineMode ||
                            snapshot.permanentTopContrast != currentPermanentTopContrast
                        val editChanged = snapshot.edit != currentEdit
                        val oldBlurStep = quantizeBlurStep(currentEdit.blur)
                        val newBlurStep = quantizeBlurStep(snapshot.edit.blur)
                        currentScrollMode = snapshot.scrollMode
                        currentColorMode = snapshot.colorMode
                        currentEngineMode = snapshot.engineMode
                        currentPermanentTopContrast = snapshot.permanentTopContrast
                        currentEdit = snapshot.edit

                        if (snapshot.uri != cachedUri || (snapshot.uri != null && cachedBitmap == null)) {
                            loadAndDraw(snapshot.uri)
                        } else {
                            if (editChanged || scrollChanged || contrastChanged) {
                                drawCurrentFrame()
                            }
                            if (newBlurStep != oldBlurStep || (newBlurStep > 0 && blurredStep != newBlurStep)) {
                                ensureBlurMatches()
                            }
                        }
                        val liveSharedActive = snapshot.engineMode == EngineMode.LIVE_SHARED || snapshot.engineMode == EngineMode.DAY_NIGHT
                        if ((colorModeChanged && snapshot.colorMode == ColorUpdateMode.HONEST && cachedBitmap != null) ||
                            (contrastChanged && liveSharedActive && cachedBitmap != null)
                        ) {
                            scheduleHonestColorUpdate(forceForLiveShared = liveSharedActive)
                        }
                    }
            }
        }

        private fun loadAndDraw(uri: Uri?) {
            decodeJob?.cancel()
            blurJob?.cancel()
            if (uri == null) {
                synchronized(bitmapLock) {
                    cachedBitmap?.recycle()
                    cachedBitmap = null
                    cachedUri = null
                    blurredBitmap?.recycle()
                    blurredBitmap = null
                    blurredUri = null
                    blurredStep = 0
                    decodeFailed = false
                }
                drawCurrentFrame()
                return
            }
            if (surfaceWidth <= 0 || surfaceHeight <= 0) {
                cachedUri = uri
                return
            }
            val desiredBlurStep = quantizeBlurStep(currentEdit.blur)
            decodeJob = engineScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    WallpaperBitmapDecoder.decodeForSurface(
                        context = applicationContext,
                        uri = uri,
                        surfaceWidth = surfaceWidth,
                        surfaceHeight = surfaceHeight,
                    )
                }
                val initialBlur = if (decoded != null && desiredBlurStep > 0) {
                    SoftwareBlur.blurBitmap(decoded, desiredBlurStep / BLUR_STEPS.toFloat())
                } else {
                    null
                }
                synchronized(bitmapLock) {
                    val prevSharp = cachedBitmap
                    val prevBlur = blurredBitmap
                    cachedBitmap = decoded
                    cachedUri = uri
                    blurredBitmap = initialBlur
                    blurredUri = if (initialBlur != null) uri else null
                    blurredStep = if (initialBlur != null) desiredBlurStep else 0
                    decodeFailed = (decoded == null)
                    if (prevSharp != null && prevSharp !== decoded) prevSharp.recycle()
                    if (prevBlur != null && prevBlur !== initialBlur) prevBlur.recycle()
                }
                drawCurrentFrame()
                val liveSharedActive = currentEngineMode == EngineMode.LIVE_SHARED || currentEngineMode == EngineMode.DAY_NIGHT
                if ((currentColorMode == ColorUpdateMode.HONEST || liveSharedActive) && decoded != null) {
                    scheduleHonestColorUpdate(forceForLiveShared = liveSharedActive)
                }
            }
        }

        private fun ensureBlurMatches() {
            val step = quantizeBlurStep(currentEdit.blur)
            val uri = cachedUri
            if (step == 0 || uri == null) {
                blurJob?.cancel()
                val hadBlur = synchronized(bitmapLock) {
                    val prev = blurredBitmap
                    blurredBitmap = null
                    blurredUri = null
                    blurredStep = 0
                    if (prev != null) prev.recycle()
                    prev != null
                }
                if (hadBlur) drawCurrentFrame()
                return
            }
            if (blurredUri == uri && blurredStep == step && blurredBitmap?.isRecycled == false) {
                return
            }
            val source = synchronized(bitmapLock) {
                cachedBitmap?.takeIf { !it.isRecycled }
            } ?: return

            blurJob?.cancel()
            blurJob = engineScope.launch {
                val computed = SoftwareBlur.blurBitmap(source, step / BLUR_STEPS.toFloat()) ?: return@launch
                // Ignore stale result if URI or slider moved significantly while computing.
                if (cachedUri != uri || quantizeBlurStep(currentEdit.blur) == 0) {
                    computed.recycle()
                    return@launch
                }
                synchronized(bitmapLock) {
                    val prev = blurredBitmap
                    blurredBitmap = computed
                    blurredUri = uri
                    blurredStep = step
                    if (prev != null && prev !== computed) prev.recycle()
                }
                drawCurrentFrame()
            }
        }

        private fun drawCurrentFrame() {
            val holder = surfaceHolder ?: return
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas() ?: return
                canvas.drawColor(emptyBgColor)
                val desiredBlurStep = quantizeBlurStep(currentEdit.blur)
                val drewBitmap = synchronized(bitmapLock) {
                    val bmp = when {
                        desiredBlurStep > 0 && blurredUri == cachedUri && blurredBitmap?.isRecycled == false -> blurredBitmap
                        cachedBitmap?.isRecycled == false -> cachedBitmap
                        else -> null
                    }
                    if (bmp != null) {
                        WallpaperBitmapDecoder.drawBitmap(
                            canvas = canvas,
                            bitmap = bmp,
                            surfaceWidth = canvas.width,
                            surfaceHeight = canvas.height,
                            scrollMode = currentScrollMode,
                            xOffset = currentXOffset,
                            edit = currentEdit,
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
                } else if ((currentEngineMode == EngineMode.LIVE_SHARED || currentEngineMode == EngineMode.DAY_NIGHT) &&
                    currentPermanentTopContrast &&
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                ) {
                    // API 29-30 fallback: Android cannot receive WallpaperColors colorHints constructor,
                    // so apply a subtle top scrim strictly when opted in.
                    TopStripBitmapHelper.drawAdaptiveTopScrim(canvas)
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

        private fun scheduleHonestColorUpdate(forceForLiveShared: Boolean = false) {
            colorNotifyJob?.cancel()
            colorNotifyJob = engineScope.launch {
                // Brief settle delay avoids flicker while tapping Next quickly.
                delay(350L)
                val waitMs = colorThrottle.delayUntilAllowedMs(SystemClock.elapsedRealtime())
                if (waitMs > 0L) delay(waitMs)
                if (currentColorMode == ColorUpdateMode.HONEST || forceForLiveShared) {
                    colorThrottle.markEmitted(SystemClock.elapsedRealtime())
                    runCatching { notifyColorsChanged() }
                }
            }
        }

        private fun quantizeBlurStep(blur: Float): Int =
            (blur.coerceIn(0f, 1f) * BLUR_STEPS).roundToInt().coerceIn(0, BLUR_STEPS)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val isDark = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        LiveSessionController.getInstance(applicationContext).updateSystemDark(isDark)
    }

    private data class RenderSnapshot(
        val uri: Uri?,
        val scrollMode: ScrollMode,
        val colorMode: ColorUpdateMode,
        val engineMode: EngineMode,
        val permanentTopContrast: Boolean,
        val edit: EditState,
    )

    private companion object {
        const val BLUR_STEPS = 20
    }
}
