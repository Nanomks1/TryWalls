package az.pdr.wallaudition.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayLayoutMathTest {

    @Test
    fun homeOverlayFitsWithoutOverflowAcrossHeightsAndDensities() {
        val heights = listOf(640f, 740f, 800f, 920f)
        val columnOptions = listOf(4, 5)
        val reserves = listOf(OverlayLayoutMath.BOTTOM_RESERVE_DP, 216f)
        for (height in heights) {
            for (columns in columnOptions) {
                for (reserve in reserves) {
                    val rows = columns + 1
                    val metrics = OverlayLayoutMath.homeMetrics(height, columns, reserve)
                    val usable = height - metrics.topReserveDp - metrics.bottomReserveDp
                    val total = metrics.totalOccupiedHeightDp(rows)
                    assertTrue(
                        "Overflow for height=$height columns=$columns reserve=$reserve: total=$total > usable=$usable",
                        total <= usable + 0.5f,
                    )
                    val minExpectedIcon = if (height >= 740f) 24f else 18f
                    assertTrue(
                        "Dock icon too small for height=$height columns=$columns reserve=$reserve: ${metrics.dockIconSizeDp}",
                        metrics.dockIconSizeDp >= minExpectedIcon,
                    )
                }
            }
        }
    }
}
