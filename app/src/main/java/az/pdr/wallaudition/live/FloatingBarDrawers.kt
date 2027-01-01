package az.pdr.wallaudition.live

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import az.pdr.wallaudition.R
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.WallpaperTag
import kotlin.math.roundToInt

/** Palette shared between FloatingSessionService and its modular drawers. */
internal object BarPalette {
    val PANEL = Color.argb(240, 0x17, 0x1A, 0x16)
    val BORDER = Color.argb(140, 0x8A, 0x91, 0x82)
    val CHIP = Color.argb(244, 0x30, 0x36, 0x2D)
    val CHIP_BORDER = Color.argb(135, 0x7A, 0x84, 0x71)
    val CHIP_ACTIVE = Color.argb(248, 0x3F, 0x4E, 0x34)
    val TEXT = Color.rgb(0xF0, 0xF2, 0xEE)
    val MUTED = Color.rgb(0xB4, 0xBD, 0xAC)
    val ACCENT = Color.rgb(0x8F, 0xAE, 0x6B)
    val ON_ACCENT = Color.rgb(0x10, 0x12, 0x10)
    val KEEP = Color.rgb(0x5D, 0x80, 0x40)
    val MAYBE = Color.rgb(0x9C, 0x7B, 0x3B)
    val REJECT = Color.rgb(0x94, 0x47, 0x43)
    val ON_DECISION = Color.rgb(0xFD, 0xF8, 0xF5)
}

internal enum class ActiveDrawer { NONE, EDIT, OPTIONS, TAGS }

internal class OptionsDrawerRefs(
    val root: View,
    val opacityLabel: TextView,
    val opacitySeekBar: SeekBar,
    val undoBtn: TextView,
    val tagsBtn: TextView,
    val colorModeBtn: TextView,
    val scrollModeBtn: TextView,
    val rowModeBtn: TextView,
    val sizeBtn: TextView,
    val hapticsBtn: TextView,
    val slimPlayBtn: TextView?,
)

internal class EditDrawerRefs(
    val root: View,
    val inheritedBadge: TextView,
    val resetBtn: TextView,
    val dimLabel: TextView,
    val dimSeek: SeekBar,
    val blurLabel: TextView,
    val blurSeek: SeekBar,
    val zoomLabel: TextView,
    val zoomSeek: SeekBar,
    val panRow: LinearLayout,
    val panXLabel: TextView,
    val panXSeek: SeekBar,
    val panYLabel: TextView,
    val panYSeek: SeekBar,
)

internal class TagsDrawerRefs(
    val root: View,
    val chipsContainer: LinearLayout,
)

internal class FloatingBarDrawers(
    private val context: Context,
    private val fontMedium: Typeface?,
) {
    fun buildOptionsDrawer(
        settings: FloatingBarSettings,
        sizeSp: Float,
        pillHeight: Int,
        callbacks: OptionsCallbacks,
    ): OptionsDrawerRefs {
        val drawer = container()
        drawer.addView(divider())

        // Quick actions strip (Undo · Tags · Peek · Fold)
        val quickRow = row(bottomMargin = dp(6))
        val undoBtn = actionButton(
            context.getString(R.string.sorting_undo), BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight,
        ) { callbacks.onUndo(it) }
        val tagsBtn = actionButton(
            context.getString(R.string.tags_title), BarPalette.CHIP, BarPalette.ACCENT, BarPalette.CHIP_BORDER, sizeSp, pillHeight,
        ) { callbacks.onOpenTags() }
        val peekBtn = actionButton(
            context.getString(R.string.live_bar_peek), BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight,
        ) { callbacks.onPeek() }
        val foldBtn = actionButton(
            context.getString(R.string.live_bar_collapse), BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight,
        ) { callbacks.onFold() }

        quickRow.addView(undoBtn, weighted(1f, pillHeight, dp(4)))
        quickRow.addView(tagsBtn, weighted(1f, pillHeight, dp(4)))
        quickRow.addView(peekBtn, weighted(1f, pillHeight, dp(4)))
        quickRow.addView(foldBtn, weighted(1f, pillHeight, 0))
        drawer.addView(quickRow)

        // Opacity slider (30%–100%)
        val opRow = row(bottomMargin = dp(6))
        val opLabel = label("", BarPalette.TEXT, sizeSp + 0.5f).apply {
            setPadding(dp(4), 0, dp(8), 0)
        }
        val opSeek = styledSeekBar(
            max = 70,
            progress = ((settings.opacity - FloatingBarSettings.MIN_OPACITY) * 100f).roundToInt().coerceIn(0, 70),
            desc = context.getString(R.string.live_bar_opacity_desc),
        ) { value, fromUser ->
            if (!fromUser) return@styledSeekBar
            val next = (FloatingBarSettings.MIN_OPACITY + value / 100f)
                .coerceIn(FloatingBarSettings.MIN_OPACITY, FloatingBarSettings.MAX_OPACITY)
            callbacks.onOpacityChanged(next)
        }
        opRow.addView(opLabel)
        opRow.addView(opSeek, LinearLayout.LayoutParams(0, dp(48), 1f))
        drawer.addView(opRow)

        // Modes row
        val modesRow = row(bottomMargin = dp(6))
        val colorBtn = actionButton("", BarPalette.CHIP, BarPalette.ACCENT, BarPalette.CHIP_BORDER, sizeSp, pillHeight) {
            callbacks.onToggleColorMode()
        }
        val scrollBtn = actionButton("", BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight) {
            callbacks.onToggleScrollMode()
        }
        val rowBtn = actionButton("", BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight) {
            callbacks.onToggleUtilityRow()
        }
        modesRow.addView(colorBtn, weighted(1f, pillHeight, dp(4)))
        modesRow.addView(scrollBtn, weighted(1f, pillHeight, dp(4)))
        modesRow.addView(rowBtn, weighted(1f, pillHeight, 0))
        drawer.addView(modesRow)

        // Size + Haptics + Full Settings row
        val prefsRow = row(bottomMargin = if (!settings.showUtilityRow) dp(6) else 0)
        val sizeBtn = actionButton("", BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight) {
            callbacks.onCycleSize()
        }
        val hapticsBtn = actionButton("", BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight) {
            callbacks.onToggleHaptics(it)
        }
        val fullSettingsBtn = actionButton(
            context.getString(R.string.live_bar_full_settings),
            BarPalette.CHIP_ACTIVE,
            BarPalette.ACCENT,
            BarPalette.ACCENT,
            sizeSp,
            pillHeight,
        ) { callbacks.onOpenFullSettings() }
        prefsRow.addView(sizeBtn, weighted(0.9f, pillHeight, dp(4)))
        prefsRow.addView(hapticsBtn, weighted(1f, pillHeight, dp(4)))
        prefsRow.addView(fullSettingsBtn, weighted(1.1f, pillHeight, 0))
        drawer.addView(prefsRow)

        // Slim 1-row extra controls so Edit / Play / Stop remain reachable
        var slimPlayBtn: TextView? = null
        if (!settings.showUtilityRow) {
            val slimRow = row(bottomMargin = 0)
            val editBtn = actionButton(
                context.getString(R.string.live_bar_edit), BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, pillHeight,
            ) { callbacks.onOpenEdit() }
            val playBtn = actionButton(
                context.getString(R.string.slideshow_play_short), BarPalette.CHIP, BarPalette.ACCENT, BarPalette.CHIP_BORDER, sizeSp, pillHeight,
            ) { callbacks.onToggleSlideshow() }
            val stopBtn = actionButton(
                context.getString(R.string.live_stop), BarPalette.REJECT, BarPalette.ON_DECISION, null, sizeSp, pillHeight,
            ) { callbacks.onStop() }
            slimPlayBtn = playBtn
            slimRow.addView(editBtn, weighted(1f, pillHeight, dp(4)))
            slimRow.addView(playBtn, weighted(1f, pillHeight, dp(4)))
            slimRow.addView(stopBtn, weighted(1f, pillHeight, 0))
            drawer.addView(slimRow)
        }

        return OptionsDrawerRefs(
            root = drawer,
            opacityLabel = opLabel,
            opacitySeekBar = opSeek,
            undoBtn = undoBtn,
            tagsBtn = tagsBtn,
            colorModeBtn = colorBtn,
            scrollModeBtn = scrollBtn,
            rowModeBtn = rowBtn,
            sizeBtn = sizeBtn,
            hapticsBtn = hapticsBtn,
            slimPlayBtn = slimPlayBtn,
        )
    }

    fun buildEditDrawer(
        sizeSp: Float,
        pillHeight: Int,
        getEdit: () -> EditState,
        onEditChanged: (EditState) -> Unit,
        onReset: () -> Unit,
    ): EditDrawerRefs {
        val drawer = container()
        drawer.addView(divider())

        // Header with optional inherited badge + reset button
        val header = row(bottomMargin = dp(4))
        val title = label(context.getString(R.string.live_edit_title), BarPalette.TEXT, sizeSp + 1f).apply {
            setPadding(dp(4), 0, dp(4), 0)
        }
        val inheritedBadge = label(context.getString(R.string.target_inherited_badge), BarPalette.ACCENT, sizeSp - 0.5f).apply {
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = roundedRect(BarPalette.CHIP_ACTIVE, dp(8).toFloat(), BarPalette.ACCENT)
            visibility = View.GONE
        }
        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f)
        }
        val resetBtn = actionButton(
            context.getString(R.string.editor_reset), BarPalette.CHIP, BarPalette.TEXT, BarPalette.CHIP_BORDER, sizeSp, dp(48),
        ) { onReset() }.apply {
            minWidth = dp(64)
            setPadding(dp(12), 0, dp(12), 0)
            visibility = View.GONE
        }
        header.addView(title)
        header.addView(inheritedBadge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(8)
        })
        header.addView(spacer)
        header.addView(resetBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)))
        drawer.addView(header)

        // Dim slider (0%..80%)
        val dimRow = row(bottomMargin = dp(2))
        val dimLabel = label("", BarPalette.TEXT, sizeSp).apply {
            minWidth = dp(84)
            setPadding(dp(4), 0, dp(6), 0)
        }
        val dimSeek = styledSeekBar(max = 80, progress = 0, desc = context.getString(R.string.editor_dim)) { v, fromUser ->
            if (!fromUser) return@styledSeekBar
            onEditChanged(CropMath.clamp(getEdit().copy(dim = v / 100f)))
        }
        dimRow.addView(dimLabel)
        dimRow.addView(dimSeek, LinearLayout.LayoutParams(0, dp(48), 1f))
        drawer.addView(dimRow)

        // Blur slider (0%..100%)
        val blurRow = row(bottomMargin = dp(2))
        val blurLabel = label("", BarPalette.TEXT, sizeSp).apply {
            minWidth = dp(84)
            setPadding(dp(4), 0, dp(6), 0)
        }
        val blurSeek = styledSeekBar(max = 20, progress = 0, desc = context.getString(R.string.editor_blur)) { v, fromUser ->
            if (!fromUser) return@styledSeekBar
            onEditChanged(CropMath.clamp(getEdit().copy(blur = v / 20f)))
        }
        blurRow.addView(blurLabel)
        blurRow.addView(blurSeek, LinearLayout.LayoutParams(0, dp(48), 1f))
        drawer.addView(blurRow)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            drawer.addView(
                label(context.getString(R.string.editor_blur_compat_note), BarPalette.MUTED, sizeSp - 1f).apply {
                    maxLines = 2
                    setPadding(dp(4), 0, dp(4), dp(4))
                },
            )
        }

        // Zoom slider (1.0x .. 3.0x)
        val zoomRow = row(bottomMargin = dp(2))
        val zoomLabel = label("", BarPalette.TEXT, sizeSp).apply {
            minWidth = dp(84)
            setPadding(dp(4), 0, dp(6), 0)
        }
        val zoomSeek = styledSeekBar(max = 200, progress = 0, desc = context.getString(R.string.editor_zoom)) { v, fromUser ->
            if (!fromUser) return@styledSeekBar
            val nextScale = 1f + v / 100f
            onEditChanged(CropMath.clamp(getEdit().copy(scale = nextScale)))
        }
        zoomRow.addView(zoomLabel)
        zoomRow.addView(zoomSeek, LinearLayout.LayoutParams(0, dp(48), 1f))
        drawer.addView(zoomRow)

        // Pan X & Y sliders (visible when zoomed in > 1.01x)
        val panContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val panXRow = row(bottomMargin = dp(2))
        val panXLabel = label(context.getString(R.string.editor_pan_x), BarPalette.MUTED, sizeSp).apply {
            minWidth = dp(84)
            setPadding(dp(4), 0, dp(6), 0)
        }
        val panXSeek = styledSeekBar(max = 200, progress = 100, desc = context.getString(R.string.editor_pan_x)) { v, fromUser ->
            if (!fromUser) return@styledSeekBar
            val edit = getEdit()
            val maxOff = CropMath.maxOffsetFraction(edit.scale)
            val frac = ((v - 100) / 100f) * maxOff
            onEditChanged(CropMath.clamp(edit.copy(offsetX = frac)))
        }
        panXRow.addView(panXLabel)
        panXRow.addView(panXSeek, LinearLayout.LayoutParams(0, dp(48), 1f))
        panContainer.addView(panXRow)

        val panYRow = row(bottomMargin = 0)
        val panYLabel = label(context.getString(R.string.editor_pan_y), BarPalette.MUTED, sizeSp).apply {
            minWidth = dp(84)
            setPadding(dp(4), 0, dp(6), 0)
        }
        val panYSeek = styledSeekBar(max = 200, progress = 100, desc = context.getString(R.string.editor_pan_y)) { v, fromUser ->
            if (!fromUser) return@styledSeekBar
            val edit = getEdit()
            val maxOff = CropMath.maxOffsetFraction(edit.scale)
            val frac = ((v - 100) / 100f) * maxOff
            onEditChanged(CropMath.clamp(edit.copy(offsetY = frac)))
        }
        panYRow.addView(panYLabel)
        panYRow.addView(panYSeek, LinearLayout.LayoutParams(0, dp(48), 1f))
        panContainer.addView(panYRow)
        drawer.addView(panContainer)

        return EditDrawerRefs(
            root = drawer,
            inheritedBadge = inheritedBadge,
            resetBtn = resetBtn,
            dimLabel = dimLabel,
            dimSeek = dimSeek,
            blurLabel = blurLabel,
            blurSeek = blurSeek,
            zoomLabel = zoomLabel,
            zoomSeek = zoomSeek,
            panRow = panContainer,
            panXLabel = panXLabel,
            panXSeek = panXSeek,
            panYLabel = panYLabel,
            panYSeek = panYSeek,
        )
    }

    fun buildTagsDrawer(
        sizeSp: Float,
        pillHeight: Int,
        onManageTags: () -> Unit,
    ): TagsDrawerRefs {
        val drawer = container()
        drawer.addView(divider())

        val header = row(bottomMargin = dp(6))
        val title = label(context.getString(R.string.tags_title), BarPalette.TEXT, sizeSp + 1f).apply {
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val addBtn = actionButton(
            context.getString(R.string.tags_manage_short),
            BarPalette.CHIP_ACTIVE,
            BarPalette.ACCENT,
            BarPalette.ACCENT,
            sizeSp,
            dp(48),
        ) { onManageTags() }.apply {
            minWidth = dp(76)
            setPadding(dp(10), 0, dp(10), 0)
        }
        header.addView(title)
        header.addView(addBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)))
        drawer.addView(header)

        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            addView(chipsRow)
        }
        drawer.addView(scroll)

        return TagsDrawerRefs(root = drawer, chipsContainer = chipsRow)
    }

    fun populateTagChips(
        refs: TagsDrawerRefs,
        tags: List<WallpaperTag>,
        activeTagIds: Set<String>,
        sizeSp: Float,
        onToggle: (String) -> Unit,
    ) {
        refs.chipsContainer.removeAllViews()
        tags.forEachIndexed { idx, tag ->
            val selected = tag.id in activeTagIds
            val chip = actionButton(
                text = TagLabelHelper.tagLabel(context, tag),
                bgColor = if (selected) BarPalette.CHIP_ACTIVE else BarPalette.CHIP,
                fgColor = if (selected) BarPalette.ACCENT else BarPalette.TEXT,
                strokeColor = if (selected) BarPalette.ACCENT else BarPalette.CHIP_BORDER,
                sizeSp = sizeSp,
                heightPx = dp(48),
            ) { onToggle(tag.id) }.apply {
                minWidth = dp(64)
                setPadding(dp(14), 0, dp(14), 0)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48),
            ).apply {
                if (idx > 0) marginStart = dp(6)
            }
            refs.chipsContainer.addView(chip, lp)
        }
    }

    fun roundedRect(color: Int, radiusPx: Float, strokeColor: Int?): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = radiusPx
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    fun label(text: String, color: Int, sizeSp: Float): TextView =
        TextView(context).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            typeface = fontMedium
            maxLines = 1
        }

    fun topPill(
        text: String,
        bgColor: Int,
        fgColor: Int,
        strokeColor: Int?,
        sizeSp: Float,
        heightPx: Int,
        desc: String,
        onClick: (View) -> Unit,
    ): TextView = TextView(context).apply {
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

    fun actionButton(
        text: String,
        bgColor: Int,
        fgColor: Int,
        strokeColor: Int?,
        sizeSp: Float,
        heightPx: Int,
        onClick: (View) -> Unit,
    ): TextView = TextView(context).apply {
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

    @SuppressLint("ClickableViewAccessibility")
    private fun styledSeekBar(
        max: Int,
        progress: Int,
        desc: String,
        onChange: (Int, Boolean) -> Unit,
    ): SeekBar = SeekBar(context).apply {
        this.max = max
        this.progress = progress.coerceIn(0, max)
        progressTintList = ColorStateList.valueOf(BarPalette.ACCENT)
        thumbTintList = ColorStateList.valueOf(BarPalette.ACCENT)
        progressBackgroundTintList = ColorStateList.valueOf(BarPalette.CHIP_BORDER)
        contentDescription = desc
        // Touch isolation: prevent parent overlay containers from intercepting slider drags.
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            false
        }
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                onChange(value, fromUser)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
    }

    private fun container(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(8), dp(4), dp(2))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(BarPalette.CHIP_BORDER)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1),
        ).apply { bottomMargin = dp(8) }
    }

    private fun row(bottomMargin: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { this.bottomMargin = bottomMargin }
    }

    private fun weighted(weight: Float, heightPx: Int, endMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, heightPx, weight).apply { marginEnd = endMargin }

    fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    interface OptionsCallbacks {
        fun onUndo(view: View)
        fun onOpenTags()
        fun onPeek()
        fun onFold()
        fun onOpacityChanged(opacity: Float)
        fun onToggleColorMode()
        fun onToggleScrollMode()
        fun onToggleUtilityRow()
        fun onCycleSize()
        fun onToggleHaptics(view: View)
        fun onOpenFullSettings()
        fun onOpenEdit()
        fun onToggleSlideshow()
        fun onStop()
    }
}
