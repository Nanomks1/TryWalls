package az.pdr.wallaudition.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.res.ResourcesCompat
import az.pdr.wallaudition.MainActivity
import az.pdr.wallaudition.R
import az.pdr.wallaudition.sorting.Decision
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
 * 1) Persistent silent lock-screen notification (Previous / Next / Stop), since
 *    Android hides floating overlay windows above the lock screen.
 * 2) Customizable, draggable, edge-snapping, collapsible horizontal floating bar
 *    themed to match WallAudition's calm olive dark-neutral identity and RTL layout.
 *    Supports opacity (30%–100%), size presets, 1-row/2-row layout, 3-second Peek,
 *    optional haptics, inline Honest/Fast & Fixed/Scroll toggles, and position memory.
 */
class FloatingSessionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: LiveSessionController
    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager

    private var stateJob: Job? = null
    private var peekJob: Job? = null
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isCollapsed: Boolean = false
    private var optionsOpen: Boolean = false
    private var renderedSize: FloatingBarSize = FloatingBarSize.NORMAL
    private var renderedUtilityRow: Boolean = true
    private var fontMedium: Typeface? = null

    private var positionLabel: TextView? = null
    private var undoButton: TextView? = null
    private var undoDrawerButton: TextView? = null
    private var colorModeButton: TextView? = null
    private var scrollModeButton: TextView? = null
    private var sizeButton: TextView? = null
    private var rowModeButton: TextView? = null
    private var hapticsButton: TextView? = null
    private var opacityLabel: TextView? = null
    private var optionsToggleButton: TextView? = null
    private var optionsDrawer: View? = null
    private var bubbleText: TextView? = null

    override fun onCreate() {
        super.onCreate()
        controller = LiveSessionController.getInstance(this)
        windowManager = getSystemService(WindowManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        fontMedium = runCatching {
            ResourcesCompat.getFont(this, R.font.ibm_plex_sans_arabic_medium)
        }.getOrNull()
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
        if (!Settings.canDrawOverlays(this)) return
        if (overlayView != null) return
        val saved = controller.state.value.barSettings
        attachOverlay(collapsed = saved.lastCollapsed, persistState = false)
    }

    private fun attachOverlay(collapsed: Boolean, persistState: Boolean = true) {
        peekJob?.cancel()
        val oldParams = layoutParams
        removeOverlay()
        isCollapsed = collapsed
        val settings = controller.state.value.barSettings
        renderedSize = settings.size
        renderedUtilityRow = settings.showUtilityRow

        val view = if (collapsed) buildBubbleView(settings) else buildExpandedBarView(settings)
        val display = resources.displayMetrics
        val defaultY = if (collapsed) display.heightPixels / 3 else (display.heightPixels * 0.72f).toInt()
        val baseX = when {
            oldParams != null -> oldParams.x
            settings.lastX >= 0 -> settings.lastX
            else -> if (collapsed) display.widthPixels - dp(80) else dp(10)
        }
        val baseY = when {
            oldParams != null -> oldParams.y
            settings.lastY >= 0 -> settings.lastY
            else -> defaultY
        }

        val params = WindowManager.LayoutParams(
            if (collapsed) WindowManager.LayoutParams.WRAP_CONTENT else (display.widthPixels - dp(20)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Physical LEFT keeps drag and edge-snapping coordinates identical in LTR and RTL.
            gravity = Gravity.TOP or Gravity.LEFT
            x = if (collapsed) {
                if (baseX < display.widthPixels / 2) dp(8) else (display.widthPixels - dp(80)).coerceAtLeast(0)
            } else {
                dp(10)
            }
            y = baseY.coerceIn(dp(36), (display.heightPixels - dp(160)).coerceAtLeast(dp(36)))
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

    private fun triggerPeek() {
        val target = overlayView ?: return
        peekJob?.cancel()
        target.visibility = View.GONE
        peekJob = serviceScope.launch {
            delay(LiveSessionLogic.PEEK_DURATION_MS)
            overlayView?.visibility = View.VISIBLE
        }
    }

    private fun removeOverlay() {
        peekJob?.cancel()
        val view = overlayView ?: return
        runCatching { windowManager.removeView(view) }
        overlayView = null
        positionLabel = null
        undoButton = null
        undoDrawerButton = null
        colorModeButton = null
        scrollModeButton = null
        sizeButton = null
        rowModeButton = null
        hapticsButton = null
        opacityLabel = null
        optionsToggleButton = null
        optionsDrawer = null
        bubbleText = null
    }

    private fun teardownAndStop() {
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildExpandedBarView(settings: FloatingBarSettings): View {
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
            background = roundedRect(COLOR_PANEL, dp(18).toFloat(), COLOR_BORDER)
        }

        // Top compact utility strip (drag handle + single-line uniform-height buttons)
        if (settings.showUtilityRow) {
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dp(6)
                }
            }
            val posLabel = makeLabel("", COLOR_TEXT, smallSp + 0.5f).apply {
                setPadding(dp(4), 0, dp(4), 0)
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, pillHeight, 1f).apply {
                    gravity = Gravity.CENTER_VERTICAL
                }
                gravity = Gravity.CENTER_VERTICAL
            }
            positionLabel = posLabel

            val undoBtn = makeTopPill(
                text = "↩",
                bgColor = COLOR_CHIP,
                fgColor = COLOR_TEXT,
                strokeColor = COLOR_CHIP_BORDER,
                sizeSp = smallSp + 2f,
                heightPx = pillHeight,
                desc = getString(R.string.sorting_undo),
            ) { v ->
                maybeHaptic(v)
                controller.undo()
            }
            undoButton = undoBtn

            val peekBtn = makeTopPill(
                text = getString(R.string.live_bar_peek),
                bgColor = COLOR_CHIP,
                fgColor = COLOR_TEXT,
                strokeColor = COLOR_CHIP_BORDER,
                sizeSp = smallSp,
                heightPx = pillHeight,
                desc = getString(R.string.live_bar_peek_desc),
            ) { triggerPeek() }

            val optsBtn = makeTopPill(
                text = "⚙",
                bgColor = if (optionsOpen) COLOR_CHIP_ACTIVE else COLOR_CHIP,
                fgColor = if (optionsOpen) COLOR_ACCENT else COLOR_TEXT,
                strokeColor = if (optionsOpen) COLOR_ACCENT else COLOR_CHIP_BORDER,
                sizeSp = smallSp + 2f,
                heightPx = pillHeight,
                desc = getString(R.string.live_bar_options),
            ) { toggleOptionsDrawer() }
            optionsToggleButton = optsBtn

            val foldBtn = makeTopPill(
                text = getString(R.string.live_bar_collapse),
                bgColor = COLOR_CHIP,
                fgColor = COLOR_TEXT,
                strokeColor = COLOR_CHIP_BORDER,
                sizeSp = smallSp,
                heightPx = pillHeight,
                desc = getString(R.string.live_bar_collapse),
            ) { attachOverlay(collapsed = true) }

            val stopBtn = makeTopPill(
                text = getString(R.string.live_stop),
                bgColor = COLOR_REJECT,
                fgColor = COLOR_ON_DECISION,
                strokeColor = null,
                sizeSp = smallSp,
                heightPx = pillHeight,
                desc = getString(R.string.live_stop),
            ) { controller.stopSession() }

            topRow.addView(posLabel)
            topRow.addView(undoBtn, topPillParams(heightPx = pillHeight, marginStart = dp(4)))
            topRow.addView(peekBtn, topPillParams(heightPx = pillHeight, marginStart = dp(4)))
            topRow.addView(optsBtn, topPillParams(heightPx = pillHeight, marginStart = dp(4)))
            topRow.addView(foldBtn, topPillParams(heightPx = pillHeight, marginStart = dp(4)))
            topRow.addView(stopBtn, topPillParams(heightPx = pillHeight, marginStart = dp(4)))
            attachDragListener(topRow, snapToEdge = false)
            root.addView(topRow)
        }

        // Bottom rapid decision + prev/next strip
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val prevBtn = makeActionButton(
            text = getString(R.string.live_prev),
            bgColor = COLOR_CHIP,
            fgColor = COLOR_TEXT,
            strokeColor = COLOR_CHIP_BORDER,
            sizeSp = actionSp,
            heightPx = pillHeight,
        ) { controller.previous() }
        val rejectBtn = makeActionButton(
            text = getString(R.string.decision_reject),
            bgColor = COLOR_REJECT,
            fgColor = COLOR_ON_DECISION,
            strokeColor = null,
            sizeSp = actionSp,
            heightPx = pillHeight,
        ) { v ->
            maybeHaptic(v)
            controller.decide(Decision.REJECT)
        }
        val maybeBtn = makeActionButton(
            text = getString(R.string.decision_maybe),
            bgColor = COLOR_MAYBE,
            fgColor = COLOR_ON_DECISION,
            strokeColor = null,
            sizeSp = actionSp,
            heightPx = pillHeight,
        ) { v ->
            maybeHaptic(v)
            controller.decide(Decision.MAYBE)
        }
        val keepBtn = makeActionButton(
            text = getString(R.string.decision_keep),
            bgColor = COLOR_KEEP,
            fgColor = COLOR_ON_DECISION,
            strokeColor = null,
            sizeSp = actionSp,
            heightPx = pillHeight,
        ) { v ->
            maybeHaptic(v)
            controller.decide(Decision.KEEP)
        }
        val nextBtn = makeActionButton(
            text = getString(R.string.live_next),
            bgColor = COLOR_CHIP,
            fgColor = COLOR_TEXT,
            strokeColor = COLOR_CHIP_BORDER,
            sizeSp = actionSp,
            heightPx = pillHeight,
        ) { controller.next() }

        bottomRow.addView(prevBtn, weightedParams(weight = 0.85f, heightPx = pillHeight, endMargin = dp(4)))
        bottomRow.addView(rejectBtn, weightedParams(weight = 1f, heightPx = pillHeight, endMargin = dp(4)))
        bottomRow.addView(maybeBtn, weightedParams(weight = 1f, heightPx = pillHeight, endMargin = dp(4)))
        bottomRow.addView(keepBtn, weightedParams(weight = 1f, heightPx = pillHeight, endMargin = dp(4)))
        bottomRow.addView(nextBtn, weightedParams(weight = 0.85f, heightPx = pillHeight, endMargin = if (settings.showUtilityRow) 0 else dp(4)))

        if (!settings.showUtilityRow) {
            val slimOptsBtn = makeTopPill(
                text = "⚙",
                bgColor = if (optionsOpen) COLOR_CHIP_ACTIVE else COLOR_CHIP,
                fgColor = if (optionsOpen) COLOR_ACCENT else COLOR_TEXT,
                strokeColor = if (optionsOpen) COLOR_ACCENT else COLOR_CHIP_BORDER,
                sizeSp = smallSp + 2f,
                heightPx = pillHeight,
                desc = getString(R.string.live_bar_options),
            ) { toggleOptionsDrawer() }
            optionsToggleButton = slimOptsBtn
            attachDragListener(slimOptsBtn, snapToEdge = false) { toggleOptionsDrawer() }
            bottomRow.addView(slimOptsBtn, topPillParams(heightPx = pillHeight, marginStart = 0))
            attachDragListener(bottomRow, snapToEdge = false)
        }
        root.addView(bottomRow)

        // Inline collapsible customization drawer
        val drawer = buildOptionsDrawer(settings, smallSp, pillHeight).apply {
            visibility = if (optionsOpen) View.VISIBLE else View.GONE
        }
        optionsDrawer = drawer
        root.addView(drawer)

        return root
    }

    private fun buildOptionsDrawer(
        settings: FloatingBarSettings,
        sizeSp: Float,
        pillHeight: Int,
    ): View {
        val drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val divider = View(this).apply {
            setBackgroundColor(COLOR_CHIP_BORDER)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1),
            ).apply {
                bottomMargin = dp(8)
            }
        }
        drawer.addView(divider)

        // Opacity slider row (30% - 100%)
        val opRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(6)
            }
        }
        val opLabel = makeLabel("", COLOR_TEXT, sizeSp + 0.5f).apply {
            setPadding(dp(4), 0, dp(8), 0)
        }
        opacityLabel = opLabel

        val seekBar = SeekBar(this).apply {
            max = 70
            progress = ((settings.opacity - FloatingBarSettings.MIN_OPACITY) * 100f).roundToInt().coerceIn(0, 70)
            progressTintList = ColorStateList.valueOf(COLOR_ACCENT)
            thumbTintList = ColorStateList.valueOf(COLOR_ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(COLOR_CHIP_BORDER)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            contentDescription = getString(R.string.live_bar_opacity_desc)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val nextOpacity = (FloatingBarSettings.MIN_OPACITY + value / 100f)
                        .coerceIn(FloatingBarSettings.MIN_OPACITY, FloatingBarSettings.MAX_OPACITY)
                    overlayView?.alpha = nextOpacity
                    opacityLabel?.text = getString(
                        R.string.live_bar_opacity,
                        (nextOpacity * 100f).roundToInt(),
                    )
                    controller.updateBarOpacity(nextOpacity)
                }

                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        opRow.addView(opLabel)
        opRow.addView(seekBar)
        drawer.addView(opRow)

        // Mode toggles row
        val modesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(6)
            }
        }
        val colorBtn = makeActionButton(
            text = "",
            bgColor = COLOR_CHIP,
            fgColor = COLOR_ACCENT,
            strokeColor = COLOR_CHIP_BORDER,
            sizeSp = sizeSp,
            heightPx = pillHeight,
        ) { controller.toggleColorMode() }
        colorModeButton = colorBtn

        val scrollBtn = makeActionButton(
            text = "",
            bgColor = COLOR_CHIP,
            fgColor = COLOR_TEXT,
            strokeColor = COLOR_CHIP_BORDER,
            sizeSp = sizeSp,
            heightPx = pillHeight,
        ) { controller.toggleScrollMode() }
        scrollModeButton = scrollBtn

        val rowBtn = makeActionButton(
            text = "",
            bgColor = COLOR_CHIP,
            fgColor = COLOR_TEXT,
            strokeColor = COLOR_CHIP_BORDER,
            sizeSp = sizeSp,
            heightPx = pillHeight,
        ) { controller.toggleUtilityRow() }
        rowModeButton = rowBtn

        modesRow.addView(colorBtn, weightedParams(1f, pillHeight, dp(4)))
        modesRow.addView(scrollBtn, weightedParams(1f, pillHeight, dp(4)))
        modesRow.addView(rowBtn, weightedParams(1f, pillHeight, 0))
        drawer.addView(modesRow)

        // Size + Haptics row
        val prefsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val sizeBtn = makeActionButton(
            text = "",
            bgColor = COLOR_CHIP,
            fgColor = COLOR_TEXT,
            strokeColor = COLOR_CHIP_BORDER,
            sizeSp = sizeSp,
            heightPx = pillHeight,
        ) { controller.cycleBarSize() }
        sizeButton = sizeBtn

        val hapticBtn = makeActionButton(
            text = "",
            bgColor = COLOR_CHIP,
            fgColor = COLOR_TEXT,
            strokeColor = COLOR_CHIP_BORDER,
            sizeSp = sizeSp,
            heightPx = pillHeight,
        ) { v ->
            controller.toggleHaptics()
            maybeHaptic(v)
        }
        hapticsButton = hapticBtn

        prefsRow.addView(sizeBtn, weightedParams(1f, pillHeight, dp(4)))
        prefsRow.addView(hapticBtn, weightedParams(1f, pillHeight, 0))
        drawer.addView(prefsRow)

        // Extra quick controls row visible when in 1-row slim mode
        if (!settings.showUtilityRow) {
            val slimActionsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(6)
                }
            }
            val undoBtn = makeActionButton(
                text = getString(R.string.sorting_undo),
                bgColor = COLOR_CHIP,
                fgColor = COLOR_TEXT,
                strokeColor = COLOR_CHIP_BORDER,
                sizeSp = sizeSp,
                heightPx = pillHeight,
            ) { v ->
                maybeHaptic(v)
                controller.undo()
            }
            undoDrawerButton = undoBtn

            val peekBtn = makeActionButton(
                text = getString(R.string.live_bar_peek),
                bgColor = COLOR_CHIP,
                fgColor = COLOR_TEXT,
                strokeColor = COLOR_CHIP_BORDER,
                sizeSp = sizeSp,
                heightPx = pillHeight,
            ) { triggerPeek() }

            val foldBtn = makeActionButton(
                text = getString(R.string.live_bar_collapse),
                bgColor = COLOR_CHIP,
                fgColor = COLOR_TEXT,
                strokeColor = COLOR_CHIP_BORDER,
                sizeSp = sizeSp,
                heightPx = pillHeight,
            ) { attachOverlay(collapsed = true) }

            val stopBtn = makeActionButton(
                text = getString(R.string.live_stop),
                bgColor = COLOR_REJECT,
                fgColor = COLOR_ON_DECISION,
                strokeColor = null,
                sizeSp = sizeSp,
                heightPx = pillHeight,
            ) { controller.stopSession() }

            slimActionsRow.addView(undoBtn, weightedParams(1f, pillHeight, dp(4)))
            slimActionsRow.addView(peekBtn, weightedParams(1f, pillHeight, dp(4)))
            slimActionsRow.addView(foldBtn, weightedParams(1f, pillHeight, dp(4)))
            slimActionsRow.addView(stopBtn, weightedParams(1f, pillHeight, 0))
            drawer.addView(slimActionsRow)
        }

        return drawer
    }

    private fun toggleOptionsDrawer() {
        optionsOpen = !optionsOpen
        optionsDrawer?.visibility = if (optionsOpen) View.VISIBLE else View.GONE
        optionsToggleButton?.apply {
            setTextColor(if (optionsOpen) COLOR_ACCENT else COLOR_TEXT)
            background = roundedRect(
                color = if (optionsOpen) COLOR_CHIP_ACTIVE else COLOR_CHIP,
                radiusPx = dp(10).toFloat(),
                strokeColor = if (optionsOpen) COLOR_ACCENT else COLOR_CHIP_BORDER,
            )
        }
    }

    private fun buildBubbleView(settings: FloatingBarSettings): View {
        val label = TextView(this).apply {
            text = getString(R.string.live_bubble_label)
            setTextColor(COLOR_ON_ACCENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = fontMedium
            gravity = Gravity.CENTER
            minWidth = dp(56)
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedRect(COLOR_ACCENT, dp(24).toFloat(), COLOR_PANEL)
            contentDescription = getString(R.string.live_bar_expand)
            alpha = settings.opacity.coerceIn(FloatingBarSettings.MIN_OPACITY, FloatingBarSettings.MAX_OPACITY)
        }
        bubbleText = label
        attachDragListener(
            view = label,
            snapToEdge = true,
            onClick = { attachOverlay(collapsed = false) },
        )
        return label
    }

    private fun updateOverlayUi(state: LiveSessionState) {
        val total = state.items.size
        val pos = if (total > 0) state.currentIndex + 1 else 0
        val settings = state.barSettings
        val decisionSuffix = state.currentDecision?.let {
            " · " + getString(
                when (it) {
                    Decision.KEEP -> R.string.decision_keep
                    Decision.MAYBE -> R.string.decision_maybe
                    Decision.REJECT -> R.string.decision_reject
                },
            )
        } ?: ""
        positionLabel?.text = getString(R.string.library_position, pos, total) + decisionSuffix
        bubbleText?.text = "$pos/$total"
        overlayView?.alpha = settings.opacity.coerceIn(
            FloatingBarSettings.MIN_OPACITY,
            FloatingBarSettings.MAX_OPACITY,
        )
        undoButton?.visibility = if (state.canUndo) View.VISIBLE else View.GONE
        undoDrawerButton?.visibility = if (state.canUndo) View.VISIBLE else View.GONE
        opacityLabel?.text = getString(
            R.string.live_bar_opacity,
            (settings.opacity * 100f).roundToInt(),
        )
        colorModeButton?.text = getString(
            if (state.colorMode == ColorUpdateMode.FAST) R.string.live_color_fast else R.string.live_color_honest,
        )
        scrollModeButton?.text = getString(
            if (state.scrollMode == ScrollMode.CENTERED) R.string.live_scroll_centered else R.string.live_scroll_moving,
        )
        rowModeButton?.text = getString(
            if (settings.showUtilityRow) R.string.live_bar_two_rows else R.string.live_bar_one_row,
        )
        sizeButton?.text = getString(
            when (settings.size) {
                FloatingBarSize.COMPACT -> R.string.live_bar_size_compact
                FloatingBarSize.NORMAL -> R.string.live_bar_size_normal
                FloatingBarSize.LARGE -> R.string.live_bar_size_large
            },
        )
        hapticsButton?.text = getString(
            if (settings.hapticsEnabled) R.string.live_bar_haptics_on else R.string.live_bar_haptics_off,
        )
    }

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
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    val display = resources.displayMetrics
                    val maxX = (display.widthPixels - target.width).coerceAtLeast(0)
                    val maxY = (display.heightPixels - target.height).coerceAtLeast(0)
                    params.x = (initialX + dx).coerceIn(0, maxX)
                    params.y = (initialY + dy).coerceIn(dp(24), maxY)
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
                            val viewW = target.width.coerceAtLeast(dp(56))
                            params.x = if (params.x + viewW / 2 < mid) {
                                dp(8)
                            } else {
                                (display.widthPixels - viewW - dp(8)).coerceAtLeast(0)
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

    private fun makeLabel(text: String, color: Int, sizeSp: Float): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            typeface = fontMedium
            maxLines = 1
        }

    private fun makeTopPill(
        text: String,
        bgColor: Int,
        fgColor: Int,
        strokeColor: Int?,
        sizeSp: Float,
        heightPx: Int,
        desc: String,
        onClick: (View) -> Unit,
    ): TextView = TextView(this).apply {
        this.text = text
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = fontMedium
        gravity = Gravity.CENTER
        isSingleLine = true
        maxLines = 1
        minWidth = dp(48)
        minHeight = heightPx
        setPadding(dp(6), 0, dp(6), 0)
        background = roundedRect(bgColor, dp(10).toFloat(), strokeColor)
        contentDescription = desc
        setOnClickListener { onClick(it) }
    }

    private fun makeActionButton(
        text: String,
        bgColor: Int,
        fgColor: Int,
        strokeColor: Int?,
        sizeSp: Float,
        heightPx: Int,
        onClick: (View) -> Unit,
    ): TextView = TextView(this).apply {
        this.text = text
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = fontMedium
        gravity = Gravity.CENTER
        isSingleLine = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = heightPx
        setPadding(dp(4), 0, dp(4), 0)
        background = roundedRect(bgColor, dp(12).toFloat(), strokeColor)
        setOnClickListener { onClick(it) }
    }

    private fun roundedRect(color: Int, radiusPx: Float, strokeColor: Int?): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = radiusPx
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun topPillParams(heightPx: Int, marginStart: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            heightPx,
        ).apply {
            this.marginStart = marginStart
        }

    private fun weightedParams(weight: Float, heightPx: Int, endMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, heightPx, weight).apply {
            this.marginEnd = endMargin
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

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
        val title = getString(R.string.live_notif_title, pos, total)
        val body = state.currentWallpaper?.name ?: getString(R.string.app_name)

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val prevIntent = serviceActionIntent(ACTION_PREV, 1)
        val nextIntent = serviceActionIntent(ACTION_NEXT, 2)
        val stopIntent = serviceActionIntent(ACTION_STOP, 3)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.live_prev), prevIntent)
            .addAction(0, getString(R.string.live_next), nextIntent)
            .addAction(0, getString(R.string.live_stop), stopIntent)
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

        // Matches WallAudition's calm olive dark-neutral palette with distinct button borders.
        private val COLOR_PANEL = Color.argb(238, 0x17, 0x1A, 0x16)
        private val COLOR_BORDER = Color.argb(135, 0x8A, 0x91, 0x82)
        private val COLOR_CHIP = Color.argb(242, 0x30, 0x36, 0x2D)
        private val COLOR_CHIP_BORDER = Color.argb(130, 0x7A, 0x84, 0x71)
        private val COLOR_CHIP_ACTIVE = Color.argb(245, 0x3F, 0x4E, 0x34)
        private val COLOR_TEXT = Color.rgb(0xF0, 0xF2, 0xEE)
        private val COLOR_ACCENT = Color.rgb(0x8F, 0xAE, 0x6B)
        private val COLOR_ON_ACCENT = Color.rgb(0x10, 0x12, 0x10)
        private val COLOR_KEEP = Color.rgb(0x5D, 0x80, 0x40)
        private val COLOR_MAYBE = Color.rgb(0x9C, 0x7B, 0x3B)
        private val COLOR_REJECT = Color.rgb(0x94, 0x47, 0x43)
        private val COLOR_ON_DECISION = Color.rgb(0xFD, 0xF8, 0xF5)
    }
}
