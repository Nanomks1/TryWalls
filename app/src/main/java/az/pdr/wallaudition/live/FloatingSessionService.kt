package az.pdr.wallaudition.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.res.ResourcesCompat
import az.pdr.wallaudition.MainActivity
import az.pdr.wallaudition.R
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.WallpaperTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Foreground service hosting:
 * 1) Persistent silent lock-screen notification (Previous / Next / Stop).
 * 2) Draggable, edge-snapping, collapsible floating bar with a clean 4-button
 *    top row (Edit · Play/Pause · Options · Stop) and three modular inline
 *    drawers built by FloatingBarDrawers. Dragging is strictly isolated to
 *    the top bar header/counter and collapsed bubble.
 */
class FloatingSessionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: LiveSessionController
    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var drawers: FloatingBarDrawers

    private var stateJob: Job? = null
    private var peekJob: Job? = null
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isCollapsed: Boolean = false
    private var activeDrawer: ActiveDrawer = ActiveDrawer.NONE
    private var renderedSize: FloatingBarSize = FloatingBarSize.NORMAL
    private var renderedUtilityRow: Boolean = true
    private var renderedTagSignature: String = ""
    private var fontMedium: Typeface? = null

    private var positionLabel: TextView? = null
    private var editToggleButton: TextView? = null
    private var playToggleButton: TextView? = null
    private var optionsToggleButton: TextView? = null
    private var bubbleText: TextView? = null
    private var optionsRefs: OptionsDrawerRefs? = null
    private var editRefs: EditDrawerRefs? = null
    private var tagsRefs: TagsDrawerRefs? = null

    override fun onCreate() {
        super.onCreate()
        controller = LiveSessionController.getInstance(this)
        windowManager = getSystemService(WindowManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        fontMedium = runCatching {
            ResourcesCompat.getFont(this, R.font.ibm_plex_sans_arabic_medium)
        }.getOrNull()
        drawers = FloatingBarDrawers(this, fontMedium)
        isCollapsed = controller.state.value.barSettings.lastCollapsed
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PREV -> controller.previous()
            ACTION_NEXT -> controller.next()
            ACTION_STOP -> {
                controller.stopSession()
                teardownAndStop()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val notification = buildNotification(controller.state.value)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                ensureOverlayAttached()
                observeSession()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        peekJob?.cancel()
        stateJob?.cancel()
        serviceScope.cancel()
        removeOverlay()
        super.onDestroy()
    }

    private fun observeSession() {
        if (stateJob != null) return
        stateJob = serviceScope.launch {
            controller.state.collect { state ->
                if (!state.isActive) {
                    teardownAndStop()
                    return@collect
                }
                notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
                val bar = state.barSettings
                if (overlayView != null && !isCollapsed &&
                    (bar.size != renderedSize || bar.showUtilityRow != renderedUtilityRow)
                ) {
                    attachOverlay(collapsed = false, persistState = false)
                } else {
                    updateOverlayUi(state)
                }
            }
        }
    }

    private fun ensureOverlayAttached() {
        if (!Settings.canDrawOverlays(this) || overlayView != null) return
        attachOverlay(collapsed = controller.state.value.barSettings.lastCollapsed, persistState = false)
    }

    private fun attachOverlay(collapsed: Boolean, persistState: Boolean = true) {
        peekJob?.cancel()
        val oldParams = layoutParams
        removeOverlay()
        isCollapsed = collapsed
        val settings = controller.state.value.barSettings
        renderedSize = settings.size
        renderedUtilityRow = settings.showUtilityRow
        renderedTagSignature = ""

        val view = if (collapsed) buildBubbleView(settings) else buildExpandedBarView(settings)
        val display = resources.displayMetrics
        val defaultY = if (collapsed) display.heightPixels / 3 else (display.heightPixels * 0.72f).toInt()
        val baseX = when {
            oldParams != null -> oldParams.x
            settings.lastX >= 0 -> settings.lastX
            else -> if (collapsed) display.widthPixels - drawers.dp(80) else drawers.dp(10)
        }
        val baseY = when {
            oldParams != null -> oldParams.y
            settings.lastY >= 0 -> settings.lastY
            else -> defaultY
        }

        val params = WindowManager.LayoutParams(
            if (collapsed) WindowManager.LayoutParams.WRAP_CONTENT else (display.widthPixels - drawers.dp(20)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = if (collapsed) {
                if (baseX < display.widthPixels / 2) drawers.dp(8) else (display.widthPixels - drawers.dp(80)).coerceAtLeast(0)
            } else {
                drawers.dp(10)
            }
            y = baseY.coerceIn(drawers.dp(36), (display.heightPixels - drawers.dp(160)).coerceAtLeast(drawers.dp(36)))
        }

        view.alpha = settings.opacity.coerceIn(FloatingBarSettings.MIN_OPACITY, FloatingBarSettings.MAX_OPACITY)
        layoutParams = params
        overlayView = view
        runCatching { windowManager.addView(view, params) }
        updateOverlayUi(controller.state.value)
        if (persistState) {
            controller.saveBarPosition(params.x, params.y, collapsed)
        }
    }

    private fun removeOverlay() {
        peekJob?.cancel()
        val view = overlayView ?: return
        runCatching { windowManager.removeView(view) }
        overlayView = null
        positionLabel = null
        editToggleButton = null
        playToggleButton = null
        optionsToggleButton = null
        bubbleText = null
        optionsRefs = null
        editRefs = null
        tagsRefs = null
    }

    private fun teardownAndStop() {
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildExpandedBarView(settings: FloatingBarSettings): View {
        val dp = { v: Int -> drawers.dp(v) }
        val pad = when (settings.size) {
            FloatingBarSize.COMPACT -> dp(6)
            FloatingBarSize.NORMAL -> dp(8)
            FloatingBarSize.LARGE -> dp(10)
        }
        val pillHeight = when (settings.size) {
            FloatingBarSize.COMPACT -> dp(48)
            FloatingBarSize.NORMAL -> dp(48)
            FloatingBarSize.LARGE -> dp(54)
        }
        val smallSp = when (settings.size) {
            FloatingBarSize.COMPACT -> 10.5f
            FloatingBarSize.NORMAL -> 11f
            FloatingBarSize.LARGE -> 12.5f
        }
        val actionSp = when (settings.size) {
            FloatingBarSize.COMPACT -> 11f
            FloatingBarSize.NORMAL -> 12f
            FloatingBarSize.LARGE -> 13.5f
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            setPadding(pad, pad, pad, pad)
            background = drawers.roundedRect(BarPalette.PANEL, dp(18).toFloat(), BarPalette.BORDER)
        }

        // Top row: counter/target (drag handle) + strictly 4 pills (Edit · Play/Pause · Options · Stop)
        if (settings.showUtilityRow) {
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(6) }
            }
            val posLabel = drawers.label("", BarPalette.TEXT, smallSp + 0.5f).apply {
                setPadding(dp(4), 0, dp(4), 0)
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, pillHeight, 1f)
            }
            positionLabel = posLabel
            attachDragListener(posLabel, snapToEdge = false)

            val editBtn = drawers.topPill(
                text = getString(R.string.live_bar_edit),
                bgColor = BarPalette.CHIP,
                fgColor = BarPalette.TEXT,
                strokeColor = BarPalette.CHIP_BORDER,
                sizeSp = smallSp,
                heightPx = pillHeight,
                desc = getString(R.string.live_edit_title),
            ) { toggleDrawer(ActiveDrawer.EDIT) }
            editToggleButton = editBtn

            val playBtn = drawers.topPill(
                text = "▶",
                bgColor = BarPalette.CHIP,
                fgColor = BarPalette.ACCENT,
                strokeColor = BarPalette.CHIP_BORDER,
                sizeSp = smallSp + 1f,
                heightPx = pillHeight,
                desc = getString(R.string.slideshow_toggle_desc),
            ) { v ->
                maybeHaptic(v)
                controller.toggleSlideshow()
            }
            playToggleButton = playBtn

            val optsBtn = drawers.topPill(
                text = "⚙",
                bgColor = BarPalette.CHIP,
                fgColor = BarPalette.TEXT,
                strokeColor = BarPalette.CHIP_BORDER,
                sizeSp = smallSp + 2f,
                heightPx = pillHeight,
                desc = getString(R.string.live_bar_options),
            ) { toggleDrawer(ActiveDrawer.OPTIONS) }
            optionsToggleButton = optsBtn

            val stopBtn = drawers.topPill(
                text = getString(R.string.live_stop),
                bgColor = BarPalette.REJECT,
                fgColor = BarPalette.ON_DECISION,
                strokeColor = null,
                sizeSp = smallSp,
                heightPx = pillHeight,
                desc = getString(R.string.live_stop),
            ) { controller.stopSession() }

            topRow.addView(posLabel)
            topRow.addView(editBtn, topPillParams(pillHeight, dp(4)))
            topRow.addView(playBtn, topPillParams(pillHeight, dp(4)))
            topRow.addView(optsBtn, topPillParams(pillHeight, dp(4)))
            topRow.addView(stopBtn, topPillParams(pillHeight, dp(4)))
            attachDragListener(topRow, snapToEdge = false)
            root.addView(topRow)
        }

        // Action row: Prev · Reject · Maybe · Keep · Next (+ slim Options drag handle in 1-row mode)
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val prevBtn = drawers.actionButton(getString(R.string.live_prev), BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, actionSp, pillHeight) {
            controller.onBarTouched()
            controller.previous()
        }
        val rejectBtn = drawers.actionButton(getString(R.string.decision_reject), BarPalette.REJECT, BarPalette.ON_DECISION, null, actionSp, pillHeight) { v ->
            maybeHaptic(v)
            controller.decide(Decision.REJECT)
        }
        val maybeBtn = drawers.actionButton(getString(R.string.decision_maybe), BarPalette.MAYBE, BarPalette.ON_DECISION, null, actionSp, pillHeight) { v ->
            maybeHaptic(v)
            controller.decide(Decision.MAYBE)
        }
        val keepBtn = drawers.actionButton(getString(R.string.decision_keep), BarPalette.KEEP, BarPalette.ON_DECISION, null, actionSp, pillHeight) { v ->
            maybeHaptic(v)
            controller.decide(Decision.KEEP)
        }
        val nextBtn = drawers.actionButton(getString(R.string.live_next), BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, actionSp, pillHeight) {
            controller.onBarTouched()
            controller.next()
        }

        bottomRow.addView(prevBtn, weightedParams(0.85f, pillHeight, dp(4)))
        bottomRow.addView(rejectBtn, weightedParams(1f, pillHeight, dp(4)))
        bottomRow.addView(maybeBtn, weightedParams(1f, pillHeight, dp(4)))
        bottomRow.addView(keepBtn, weightedParams(1f, pillHeight, dp(4)))
        bottomRow.addView(nextBtn, weightedParams(0.85f, pillHeight, if (settings.showUtilityRow) 0 else dp(4)))

        if (!settings.showUtilityRow) {
            val slimOptsBtn = drawers.topPill(
                text = "⚙",
                bgColor = BarPalette.CHIP,
                fgColor = BarPalette.TEXT,
                strokeColor = BarPalette.CHIP_BORDER,
                sizeSp = smallSp + 2f,
                heightPx = pillHeight,
                desc = getString(R.string.live_bar_options),
            ) { toggleDrawer(ActiveDrawer.OPTIONS) }
            optionsToggleButton = slimOptsBtn
            attachDragListener(slimOptsBtn, snapToEdge = false) { toggleDrawer(ActiveDrawer.OPTIONS) }
            bottomRow.addView(slimOptsBtn, topPillParams(pillHeight, 0))
        }
        root.addView(bottomRow)

        // Drawer 1: Options
        val opts = drawers.buildOptionsDrawer(
            settings = settings,
            sizeSp = smallSp,
            pillHeight = pillHeight,
            callbacks = object : FloatingBarDrawers.OptionsCallbacks {
                override fun onUndo(view: View) {
                    maybeHaptic(view)
                    controller.undo()
                }
                override fun onOpenTags() = toggleDrawer(ActiveDrawer.TAGS)
                override fun onPeek() = triggerPeek()
                override fun onFold() = attachOverlay(collapsed = true)
                override fun onOpacityChanged(opacity: Float) {
                    overlayView?.alpha = opacity
                    optionsRefs?.opacityLabel?.text = getString(R.string.live_bar_opacity, (opacity * 100f).roundToInt())
                    controller.updateBarOpacity(opacity)
                }
                override fun onToggleColorMode() = controller.toggleColorMode()
                override fun onToggleScrollMode() = controller.toggleScrollMode()
                override fun onToggleUtilityRow() = controller.toggleUtilityRow()
                override fun onCycleSize() = controller.cycleBarSize()
                override fun onToggleHaptics(view: View) {
                    controller.toggleHaptics()
                    maybeHaptic(view)
                }
                override fun onOpenFullSettings() = openMainScreen(MainActivity.EXTRA_OPEN_SETTINGS)
                override fun onOpenEdit() = toggleDrawer(ActiveDrawer.EDIT)
                override fun onToggleSlideshow() = controller.toggleSlideshow()
                override fun onStop() = controller.stopSession()
            },
        )
        opts.root.visibility = if (activeDrawer == ActiveDrawer.OPTIONS) View.VISIBLE else View.GONE
        optionsRefs = opts
        root.addView(opts.root)

        // Drawer 2: Live Edit (dim, blur, zoom, pan)
        val edits = drawers.buildEditDrawer(
            sizeSp = smallSp,
            pillHeight = pillHeight,
            getEdit = { controller.state.value.currentEdit },
            onEditChanged = { controller.updateCurrentEdit(it) },
            onReset = { controller.resetCurrentEdit() },
        )
        edits.root.visibility = if (activeDrawer == ActiveDrawer.EDIT) View.VISIBLE else View.GONE
        editRefs = edits
        root.addView(edits.root)

        // Drawer 3: Tags
        val tags = drawers.buildTagsDrawer(
            sizeSp = smallSp,
            pillHeight = pillHeight,
            onManageTags = { openMainScreen(MainActivity.EXTRA_OPEN_TAGS) },
        )
        tags.root.visibility = if (activeDrawer == ActiveDrawer.TAGS) View.VISIBLE else View.GONE
        tagsRefs = tags
        root.addView(tags.root)

        return root
    }

    private fun buildBubbleView(settings: FloatingBarSettings): View {
        val dp = { v: Int -> drawers.dp(v) }
        val label = TextView(this).apply {
            text = getString(R.string.live_bubble_label)
            setTextColor(BarPalette.ON_ACCENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = fontMedium
            gravity = Gravity.CENTER
            minWidth = dp(56)
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = drawers.roundedRect(BarPalette.ACCENT, dp(24).toFloat(), BarPalette.PANEL)
            contentDescription = getString(R.string.live_bar_expand)
            alpha = settings.opacity.coerceIn(FloatingBarSettings.MIN_OPACITY, FloatingBarSettings.MAX_OPACITY)
        }
        bubbleText = label
        attachDragListener(label, snapToEdge = true) { attachOverlay(collapsed = false) }
        return label
    }

    private fun toggleDrawer(target: ActiveDrawer) {
        val next = if (activeDrawer == target) ActiveDrawer.NONE else target
        activeDrawer = next
        if (next != ActiveDrawer.NONE) {
            controller.onDrawerOpened()
        }
        optionsRefs?.root?.visibility = if (next == ActiveDrawer.OPTIONS) View.VISIBLE else View.GONE
        editRefs?.root?.visibility = if (next == ActiveDrawer.EDIT) View.VISIBLE else View.GONE
        tagsRefs?.root?.visibility = if (next == ActiveDrawer.TAGS) View.VISIBLE else View.GONE
        styleTogglePill(editToggleButton, next == ActiveDrawer.EDIT, defaultText = BarPalette.TEXT)
        styleTogglePill(optionsToggleButton, next == ActiveDrawer.OPTIONS || next == ActiveDrawer.TAGS, defaultText = BarPalette.TEXT)
        if (next == ActiveDrawer.TAGS) {
            renderedTagSignature = ""
            updateOverlayUi(controller.state.value)
        }
    }

    private fun styleTogglePill(button: TextView?, active: Boolean, defaultText: Int) {
        button ?: return
        button.setTextColor(if (active) BarPalette.ACCENT else defaultText)
        button.background = drawers.roundedRect(
            color = if (active) BarPalette.CHIP_ACTIVE else BarPalette.CHIP,
            radiusPx = drawers.dp(10).toFloat(),
            strokeColor = if (active) BarPalette.ACCENT else BarPalette.CHIP_BORDER,
        )
    }

    private fun triggerPeek() {
        val target = overlayView ?: return
        peekJob?.cancel()
        target.visibility = View.GONE
        peekJob = serviceScope.launch {
            delay(LiveSessionLogic.PEEK_DURATION_MS)
            overlayView?.visibility = View.VISIBLE
        }
    }

    private fun openMainScreen(extraKey: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(extraKey, true)
        }
        runCatching { startActivity(intent) }
    }

    private fun updateOverlayUi(state: LiveSessionState) {
        val total = state.items.size
        val pos = if (total > 0) state.currentIndex + 1 else 0
        val settings = state.barSettings
        val targetName = TagLabelHelper.targetLabel(this, state.target)
        val decisionSuffix = state.currentDecision?.let {
            " · " + getString(
                when (it) {
                    Decision.KEEP -> R.string.decision_keep
                    Decision.MAYBE -> R.string.decision_maybe
                    Decision.REJECT -> R.string.decision_reject
                },
            )
        } ?: ""
        positionLabel?.text = "$pos/$total · $targetName$decisionSuffix"
        bubbleText?.text = "$pos/$total"
        overlayView?.alpha = settings.opacity.coerceIn(FloatingBarSettings.MIN_OPACITY, FloatingBarSettings.MAX_OPACITY)

        // Slideshow button state
        val isPlaying = state.slideshowStatus == SlideshowStatus.PLAYING
        val canPlay = state.canPlaySlideshow
        playToggleButton?.apply {
            text = if (isPlaying) "⏸" else "▶"
            alpha = if (canPlay) 1f else 0.4f
            isEnabled = canPlay
        }
        styleTogglePill(
            editToggleButton,
            activeDrawer == ActiveDrawer.EDIT,
            defaultText = if (!state.currentEdit.isDefault) BarPalette.ACCENT else BarPalette.TEXT,
        )
        styleTogglePill(
            optionsToggleButton,
            activeDrawer == ActiveDrawer.OPTIONS || activeDrawer == ActiveDrawer.TAGS,
            defaultText = BarPalette.TEXT,
        )

        // Options drawer sync
        optionsRefs?.apply {
            undoBtn.visibility = if (state.canUndo) View.VISIBLE else View.GONE
            opacityLabel.text = getString(R.string.live_bar_opacity, (settings.opacity * 100f).roundToInt())
            val expectedOp = ((settings.opacity - FloatingBarSettings.MIN_OPACITY) * 100f).roundToInt().coerceIn(0, 70)
            if (opacitySeekBar.progress != expectedOp) opacitySeekBar.progress = expectedOp
            colorModeBtn.text = getString(
                if (state.colorMode == ColorUpdateMode.FAST) R.string.live_color_fast else R.string.live_color_honest,
            )
            scrollModeBtn.text = getString(
                if (state.scrollMode == ScrollMode.CENTERED) R.string.live_scroll_centered else R.string.live_scroll_moving,
            )
            rowModeBtn.text = getString(
                if (settings.showUtilityRow) R.string.live_bar_two_rows else R.string.live_bar_one_row,
            )
            sizeBtn.text = getString(
                when (settings.size) {
                    FloatingBarSize.COMPACT -> R.string.live_bar_size_compact
                    FloatingBarSize.NORMAL -> R.string.live_bar_size_normal
                    FloatingBarSize.LARGE -> R.string.live_bar_size_large
                },
            )
            hapticsBtn.text = getString(
                if (settings.hapticsEnabled) R.string.live_bar_haptics_on else R.string.live_bar_haptics_off,
            )
            slimPlayBtn?.apply {
                text = getString(if (isPlaying) R.string.slideshow_pause_short else R.string.slideshow_play_short)
                isEnabled = canPlay
                alpha = if (canPlay) 1f else 0.4f
            }
        }

        // Live Edit drawer sync
        editRefs?.apply {
            val resolved = state.currentResolvedEdit
            val edit = CropMath.clamp(resolved.edit)
            val dimPct = (edit.dim * 100f).roundToInt().coerceIn(0, 80)
            val blurStep = (edit.blur * 20f).roundToInt().coerceIn(0, 20)
            val zoomPct = ((edit.scale - 1f) * 100f).roundToInt().coerceIn(0, 200)
            dimLabel.text = "${getString(R.string.editor_dim)} $dimPct%"
            blurLabel.text = "${getString(R.string.editor_blur)} ${blurStep * 5}%"
            zoomLabel.text = "${getString(R.string.editor_zoom)} ${"%.1f".format(edit.scale)}×"
            if (dimSeek.progress != dimPct) dimSeek.progress = dimPct
            if (blurSeek.progress != blurStep) blurSeek.progress = blurStep
            if (zoomSeek.progress != zoomPct) zoomSeek.progress = zoomPct

            val zoomed = edit.scale > 1.01f
            panRow.visibility = if (zoomed) View.VISIBLE else View.GONE
            if (zoomed) {
                val maxOff = CropMath.maxOffsetFraction(edit.scale).coerceAtLeast(0.001f)
                val px = (100 + (edit.offsetX / maxOff * 100f).roundToInt()).coerceIn(0, 200)
                val py = (100 + (edit.offsetY / maxOff * 100f).roundToInt()).coerceIn(0, 200)
                if (panXSeek.progress != px) panXSeek.progress = px
                if (panYSeek.progress != py) panYSeek.progress = py
            }
            inheritedBadge.visibility = if (resolved.isInherited) View.VISIBLE else View.GONE
            resetBtn.visibility = if (!edit.isDefault) View.VISIBLE else View.GONE
        }

        // Tags drawer chips sync only when tag list or selection changes
        tagsRefs?.let { refs ->
            val signature = buildTagSignature(state.tags, state.currentTagIds)
            if (signature != renderedTagSignature) {
                renderedTagSignature = signature
                val sizeSp = when (settings.size) {
                    FloatingBarSize.COMPACT -> 10.5f
                    FloatingBarSize.NORMAL -> 11f
                    FloatingBarSize.LARGE -> 12.5f
                }
                drawers.populateTagChips(refs, state.tags, state.currentTagIds, sizeSp) { tagId ->
                    controller.toggleTagForCurrent(tagId)
                }
            }
        }
    }

    private fun buildTagSignature(tags: List<WallpaperTag>, active: Set<String>): String =
        tags.joinToString(",") { "${it.id}:${it.name}:${if (it.id in active) 1 else 0}" }

    private fun maybeHaptic(view: View) {
        if (controller.state.value.barSettings.hapticsEnabled) {
            runCatching { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
        }
    }

    private fun attachDragListener(
        view: View,
        snapToEdge: Boolean,
        onClick: (() -> Unit)? = null,
    ) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            val params = layoutParams ?: return@setOnTouchListener false
            val target = overlayView ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    controller.onBarTouched()
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > drawers.dp(6) || abs(dy) > drawers.dp(6)) moved = true
                    val display = resources.displayMetrics
                    val maxX = (display.widthPixels - target.width).coerceAtLeast(0)
                    val maxY = (display.heightPixels - target.height).coerceAtLeast(0)
                    params.x = (initialX + dx).coerceIn(0, maxX)
                    params.y = (initialY + dy).coerceIn(drawers.dp(24), maxY)
                    runCatching { windowManager.updateViewLayout(target, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onClick?.invoke()
                    } else {
                        if (snapToEdge) {
                            val display = resources.displayMetrics
                            val mid = display.widthPixels / 2
                            val viewW = target.width.coerceAtLeast(drawers.dp(56))
                            params.x = if (params.x + viewW / 2 < mid) {
                                drawers.dp(8)
                            } else {
                                (display.widthPixels - viewW - drawers.dp(8)).coerceAtLeast(0)
                            }
                            runCatching { windowManager.updateViewLayout(target, params) }
                        }
                        controller.saveBarPosition(params.x, params.y, isCollapsed)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun topPillParams(heightPx: Int, marginStart: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, heightPx).apply {
            this.marginStart = marginStart
        }

    private fun weightedParams(weight: Float, heightPx: Int, endMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, heightPx, weight).apply { this.marginEnd = endMargin }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.live_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.live_notif_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: LiveSessionState): Notification {
        val total = state.items.size
        val pos = if (total > 0) state.currentIndex + 1 else 0
        val playMark = if (state.slideshowStatus == SlideshowStatus.PLAYING) " ▶" else ""
        val targetName = TagLabelHelper.targetLabel(this, state.target)
        val title = getString(R.string.live_notif_title, pos, total) + " · $targetName$playMark"
        val body = state.currentWallpaper?.name ?: getString(R.string.app_name)

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.live_prev), serviceActionIntent(ACTION_PREV, 1))
            .addAction(0, getString(R.string.live_next), serviceActionIntent(ACTION_NEXT, 2))
            .addAction(0, getString(R.string.live_stop), serviceActionIntent(ACTION_STOP, 3))
            .build()
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, FloatingSessionService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        const val ACTION_START = "az.pdr.wallaudition.live.START"
        const val ACTION_PREV = "az.pdr.wallaudition.live.PREV"
        const val ACTION_NEXT = "az.pdr.wallaudition.live.NEXT"
        const val ACTION_STOP = "az.pdr.wallaudition.live.STOP"

        private const val CHANNEL_ID = "live_audition_session"
        private const val NOTIFICATION_ID = 4102
    }
}
