package az.pdr.wallaudition.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayLayoutMathTest {

    @Test
    fun homeOverlayFitsWithoutOverflowAcrossHeightsAndDensities() {
        val heights = listOf(640f, 740f, 800f, 920f)
        val columnOptions = listOf(4, 5)
        for (height in heights) {
            for (columns in columnOptions) {
                val rows = columns + 1
                val metrics = OverlayLayoutMath.homeMetrics(height, columns)
                val usable = height - metrics.topReserveDp - metrics.bottomReserveDp
                val total = metrics.totalOccupiedHeightDp(rows)
                assertTrue(
                    "Overflow for height=$height columns=$columns: total=$total > usable=$usable",
                    total <= usable + 0.5f,
                )
                assertTrue(
                    "Dock icon too small for height=$height columns=$columns: ${metrics.dockIconSizeDp}",
                    metrics.dockIconSizeDp >= 30f,
                )
            }
        }
    }
}
