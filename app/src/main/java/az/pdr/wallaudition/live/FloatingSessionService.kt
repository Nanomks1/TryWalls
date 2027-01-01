package az.pdr.wallaudition.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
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
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Foreground service hosting:
 * 1) Persistent lock-screen notification (Previous / Next / Stop), since
 *    Android hides floating overlay windows above the lock screen.
 * 2) Draggable, edge-snapping, collapsible horizontal floating bar themed
 *    to match WallAudition's calm olive dark-neutral identity and RTL support.
 */
class FloatingSessionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: LiveSessionController
    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager

    private var stateJob: Job? = null
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isCollapsed: Boolean = false
    private var fontMedium: Typeface? = null

    private var positionLabel: TextView? = null
    private var undoButton: TextView? = null
    private var colorModeButton: TextView? = null
    private var scrollModeButton: TextView? = null
    private var bubbleText: TextView? = null

    override fun onCreate() {
        super.onCreate()
        controller = LiveSessionController.getInstance(this)
        windowManager = getSystemService(WindowManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        fontMedium = runCatching {
            ResourcesCompat.getFont(this, R.font.ibm_plex_sans_arabic_medium)
        }.getOrNull()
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
                updateOverlayText(state)
            }
        }
    }

    private fun ensureOverlayAttached() {
        if (!Settings.canDrawOverlays(this)) return
        if (overlayView != null) return
        attachOverlay(collapsed = isCollapsed)
    }

    private fun attachOverlay(collapsed: Boolean) {
        val oldParams = layoutParams
        removeOverlay()
        isCollapsed = collapsed

        val view = if (collapsed) buildBubbleView() else buildExpandedBarView()
        val display = resources.displayMetrics
        val defaultY = if (collapsed) display.heightPixels / 3 else (display.heightPixels * 0.72f).toInt()
        val params = WindowManager.LayoutParams(
            if (collapsed) WindowManager.LayoutParams.WRAP_CONTENT else (display.widthPixels - dp(20)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Physical LEFT makes edge-snapping math identical across LTR and RTL.
            gravity = Gravity.TOP or Gravity.LEFT
            x = if (collapsed) {
                oldParams?.x?.let { prevX ->
                    if (prevX < display.widthPixels / 2) dp(8) else display.widthPixels - dp(80)
                } ?: (display.widthPixels - dp(80))
            } else {
                dp(10)
            }
            y = oldParams?.y?.coerceIn(dp(48), (display.heightPixels - dp(160)).coerceAtLeast(dp(48)))
                ?: defaultY
        }

        layoutParams = params
        overlayView = view
        runCatching { windowManager.addView(view, params) }
        updateOverlayText(controller.state.value)
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        runCatching { windowManager.removeView(view) }
        overlayView = null
        positionLabel = null
        undoButton = null
        colorModeButton = null
        scrollModeButton = null
        bubbleText = null
    }

    private fun teardownAndStop() {
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildExpandedBarView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = roundedRect(COLOR_PANEL, dp(18).toFloat(), COLOR_BORDER)
        }

        // Top compact utility strip (also serves as drag handle)
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val posLabel = makeLabel("", COLOR_TEXT, 12f).apply {
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        positionLabel = posLabel

        val undoBtn = makePillButton(getString(R.string.sorting_undo), COLOR_CHIP, COLOR_TEXT) {
            controller.undo()
        }
        undoButton = undoBtn

        val colorBtn = makePillButton(getString(R.string.live_color_fast), COLOR_CHIP, COLOR_ACCENT) {
            controller.toggleColorMode()
        }
        colorModeButton = colorBtn

        val scrollBtn = makePillButton(getString(R.string.live_scroll_centered), COLOR_CHIP, COLOR_TEXT) {
            controller.toggleScrollMode()
        }
        scrollModeButton = scrollBtn

        val foldBtn = makePillButton(getString(R.string.live_bar_collapse), COLOR_CHIP, COLOR_TEXT) {
            attachOverlay(collapsed = true)
        }
        val stopBtn = makePillButton(getString(R.string.live_stop), COLOR_REJECT, COLOR_ON_DECISION) {
            controller.stopSession()
        }

        topRow.addView(posLabel)
        topRow.addView(undoBtn, rowItemParams(marginStart = dp(4)))
        topRow.addView(colorBtn, rowItemParams(marginStart = dp(4)))
        topRow.addView(scrollBtn, rowItemParams(marginStart = dp(4)))
        topRow.addView(foldBtn, rowItemParams(marginStart = dp(4)))
        topRow.addView(stopBtn, rowItemParams(marginStart = dp(4)))
        attachDragListener(topRow, snapToEdge = false)

        // Bottom rapid decision + prev/next strip
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
        }
        val prevBtn = makeActionButton(getString(R.string.live_prev), COLOR_CHIP, COLOR_TEXT) {
            controller.previous()
        }
        val rejectBtn = makeActionButton(getString(R.string.decision_reject), COLOR_REJECT, COLOR_ON_DECISION) {
            controller.decide(Decision.REJECT)
        }
        val maybeBtn = makeActionButton(getString(R.string.decision_maybe), COLOR_MAYBE, COLOR_ON_DECISION) {
            controller.decide(Decision.MAYBE)
        }
        val keepBtn = makeActionButton(getString(R.string.decision_keep), COLOR_KEEP, COLOR_ON_DECISION) {
            controller.decide(Decision.KEEP)
        }
        val nextBtn = makeActionButton(getString(R.string.live_next), COLOR_CHIP, COLOR_TEXT) {
            controller.next()
        }

        bottomRow.addView(prevBtn, weightedParams(weight = 0.85f, endMargin = dp(4)))
        bottomRow.addView(rejectBtn, weightedParams(weight = 1f, endMargin = dp(4)))
        bottomRow.addView(maybeBtn, weightedParams(weight = 1f, endMargin = dp(4)))
        bottomRow.addView(keepBtn, weightedParams(weight = 1f, endMargin = dp(4)))
        bottomRow.addView(nextBtn, weightedParams(weight = 0.85f, endMargin = 0))

        root.addView(topRow)
        root.addView(bottomRow)
        return root
    }

    private fun buildBubbleView(): View {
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
        }
        bubbleText = label
        attachDragListener(
            view = label,
            snapToEdge = true,
            onClick = { attachOverlay(collapsed = false) },
        )
        return label
    }

    private fun updateOverlayText(state: LiveSessionState) {
        val total = state.items.size
        val pos = if (total > 0) state.currentIndex + 1 else 0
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
        undoButton?.visibility = if (state.canUndo) View.VISIBLE else View.GONE
        colorModeButton?.text = getString(
            if (state.colorMode == ColorUpdateMode.FAST) R.string.live_color_fast else R.string.live_color_honest,
        )
        scrollModeButton?.text = getString(
            if (state.scrollMode == ScrollMode.CENTERED) R.string.live_scroll_centered else R.string.live_scroll_moving,
        )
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
                    } else if (snapToEdge) {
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

    private fun makePillButton(
        text: String,
        bgColor: Int,
        fgColor: Int,
        onClick: () -> Unit,
    ): TextView = TextView(this).apply {
        this.text = text
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = fontMedium
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = roundedRect(bgColor, dp(10).toFloat(), null)
        setOnClickListener { onClick() }
    }

    private fun makeActionButton(
        text: String,
        bgColor: Int,
        fgColor: Int,
        onClick: () -> Unit,
    ): TextView = TextView(this).apply {
        this.text = text
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = fontMedium
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(4), dp(8), dp(4), dp(8))
        background = roundedRect(bgColor, dp(12).toFloat(), null)
        setOnClickListener { onClick() }
    }

    private fun roundedRect(color: Int, radiusPx: Float, strokeColor: Int?): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = radiusPx
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun rowItemParams(marginStart: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            this.marginStart = marginStart
        }

    private fun weightedParams(weight: Float, endMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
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

        // Matches WallAudition's calm olive dark-neutral palette.
        private val COLOR_PANEL = Color.argb(232, 0x17, 0x1A, 0x16)
        private val COLOR_BORDER = Color.argb(110, 0x8A, 0x91, 0x82)
        private val COLOR_CHIP = Color.argb(230, 0x2A, 0x2E, 0x28)
        private val COLOR_TEXT = Color.rgb(0xF0, 0xF2, 0xEE)
        private val COLOR_ACCENT = Color.rgb(0x8F, 0xAE, 0x6B)
        private val COLOR_ON_ACCENT = Color.rgb(0x10, 0x12, 0x10)
        private val COLOR_KEEP = Color.rgb(0x5D, 0x80, 0x40)
        private val COLOR_MAYBE = Color.rgb(0x9C, 0x7B, 0x3B)
        private val COLOR_REJECT = Color.rgb(0x94, 0x47, 0x43)
        private val COLOR_ON_DECISION = Color.rgb(0xFD, 0xF8, 0xF5)
    }
}
