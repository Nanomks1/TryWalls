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
    const val BOTTOM_RESERVE_DP = 132f

    fun homeMetrics(
        availableHeightDp: Float,
        columns: Int,
    ): HomeOverlayMetrics {
        val rows = columns + 1
        val usableHeight = (availableHeightDp - TOP_RESERVE_DP - BOTTOM_RESERVE_DP)
            .coerceAtLeast(240f)

        val widgetHeight = (usableHeight * 0.14f).coerceIn(52f, 104f)
        val widgetGap = (usableHeight * 0.025f).coerceIn(10f, 20f)
        val dockGap = (usableHeight * 0.02f).coerceIn(8f, 18f)
        val dockPadV = (usableHeight * 0.015f).coerceIn(6f, 12f)
        val labelGap = 4f
        val labelHeight = 6f

        val fixedChrome = widgetHeight + widgetGap + dockGap + dockPadV * 2f
        val remainingForIcons = (usableHeight - fixedChrome).coerceAtLeast(140f)

        // Distribute remaining vertical budget across icon rows + dock row + inter-row gaps.
        // Dock row counts as 1 icon-height unit (no label).
        val rowGapCount = (rows - 1).coerceAtLeast(0)
        val labelsTotal = rows * (labelGap + labelHeight)
        val slotsBudget = (remainingForIcons - labelsTotal).coerceAtLeast(100f)

        // Target ~20% of slots budget for row spacing, clamped to comfortable range.
        val rawSpacing = if (rowGapCount > 0) (slotsBudget * 0.22f) / rowGapCount else 0f
        val rowSpacing = rawSpacing.coerceIn(6f, 16f)
        val iconAreaTotal = (slotsBudget - rowSpacing * rowGapCount).coerceAtLeast(60f)

        // Dock icon matches grid icon size (total icon units = rows + 1).
        val maxIconFromHeight = iconAreaTotal / (rows + 1)
        val iconSize = maxIconFromHeight.coerceIn(30f, 52f)

        return HomeOverlayMetrics(
            topReserveDp = TOP_RESERVE_DP,
            bottomReserveDp = BOTTOM_RESERVE_DP,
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
