package az.pdr.wallaudition.ui

/**
 * Pure vertical budget calculator for the default home overlay so both
 * 4x5 and 5x6 grids — plus the widget area and dock — always fit cleanly
 * between the top control bar and the bottom position pill / decision bar.
 */
data class HomeOverlayMetrics(
    val topReserveDp: Float,
    val bottomReserveDp: Float,
    val widgetHeightDp: Float,
    val widgetGapDp: Float,
    val iconSizeDp: Float,
    val labelGapDp: Float,
    val labelHeightDp: Float,
    val rowSpacingDp: Float,
    val dockPaddingVerticalDp: Float,
    val dockIconSizeDp: Float,
    val dockGapDp: Float,
) {
    fun totalOccupiedHeightDp(rows: Int): Float {
        val rowHeight = iconSizeDp + labelGapDp + labelHeightDp
        val gridHeight = rows * rowHeight + (rows - 1).coerceAtLeast(0) * rowSpacingDp
        val dockHeight = dockIconSizeDp + dockPaddingVerticalDp * 2f
        return widgetHeightDp + widgetGapDp + gridHeight + dockGapDp + dockHeight
    }
}

object OverlayLayoutMath {
    const val TOP_RESERVE_DP = 72f
    const val BOTTOM_RESERVE_DP = 184f

    fun homeMetrics(
        availableHeightDp: Float,
        columns: Int,
        bottomReserveDp: Float = BOTTOM_RESERVE_DP,
    ): HomeOverlayMetrics {
        val rows = columns + 1
        val effectiveBottom = bottomReserveDp.coerceAtLeast(BOTTOM_RESERVE_DP)
        val usableHeight = (availableHeightDp - TOP_RESERVE_DP - effectiveBottom)
            .coerceAtLeast(200f)

        val widgetHeight = (usableHeight * 0.14f).coerceIn(36f, 104f)
        val widgetGap = (usableHeight * 0.025f).coerceIn(6f, 20f)
        val dockGap = (usableHeight * 0.02f).coerceIn(6f, 18f)
        val dockPadV = (usableHeight * 0.015f).coerceIn(4f, 12f)
        val labelGap = if (usableHeight < 380f) 2f else 4f
        val labelHeight = if (usableHeight < 380f) 4f else 6f

        val fixedChrome = widgetHeight + widgetGap + dockGap + dockPadV * 2f
        val remainingForIcons = (usableHeight - fixedChrome).coerceAtLeast(120f)

        // Distribute remaining vertical budget across icon rows + dock row + inter-row gaps.
        // Dock row counts as 1 icon-height unit (no label).
        val rowGapCount = (rows - 1).coerceAtLeast(0)
        val labelsTotal = rows * (labelGap + labelHeight)
        val slotsBudget = (remainingForIcons - labelsTotal).coerceAtLeast(80f)

        val rawSpacing = if (rowGapCount > 0) (slotsBudget * 0.20f) / rowGapCount else 0f
        val rowSpacing = rawSpacing.coerceIn(4f, 16f)
        val iconAreaTotal = (slotsBudget - rowSpacing * rowGapCount).coerceAtLeast(60f)

        // Dock icon matches grid icon size (total icon units = rows + 1).
        val maxIconFromHeight = iconAreaTotal / (rows + 1)
        val iconSize = maxIconFromHeight.coerceIn(18f, 52f)

        return HomeOverlayMetrics(
            topReserveDp = TOP_RESERVE_DP,
            bottomReserveDp = effectiveBottom,
            widgetHeightDp = widgetHeight,
            widgetGapDp = widgetGap,
            iconSizeDp = iconSize,
            labelGapDp = labelGap,
            labelHeightDp = labelHeight,
            rowSpacingDp = rowSpacing,
            dockPaddingVerticalDp = dockPadV,
            dockIconSizeDp = iconSize,
            dockGapDp = dockGap,
        )
    }
}
