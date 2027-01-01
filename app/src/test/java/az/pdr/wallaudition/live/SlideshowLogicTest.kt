package az.pdr.wallaudition.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideshowLogicTest {
    @Test
    fun singleItemCannotPlay() {
        assertFalse(SlideshowRules.canPlay(0))
        assertFalse(SlideshowRules.canPlay(1))
        assertTrue(SlideshowRules.canPlay(2))
        assertEquals(SlideshowStatus.OFF, SlideshowRules.toggle(SlideshowStatus.OFF, 1))
    }

    @Test
    fun toggleAndIntervalClamping() {
        assertEquals(SlideshowStatus.PLAYING, SlideshowRules.toggle(SlideshowStatus.OFF, 5))
        assertEquals(SlideshowStatus.PAUSED, SlideshowRules.toggle(SlideshowStatus.PLAYING, 5))
        assertEquals(SlideshowStatus.PLAYING, SlideshowRules.toggle(SlideshowStatus.PAUSED, 5))
        assertEquals(2, SlideshowConfig(intervalSeconds = 0).clamped().intervalSeconds)
        assertEquals(10, SlideshowConfig(intervalSeconds = 30).clamped().intervalSeconds)
        assertEquals(4000L, SlideshowConfig().intervalMs)
    }

    @Test
    fun pauseRulesRespectConfig() {
        val cfg = SlideshowConfig(
            pauseOnBarTouch = true,
            pauseOnEdit = true,
            pauseOnDecision = false,
        )
        assertEquals(SlideshowStatus.PAUSED, SlideshowRules.onVisibilityChanged(SlideshowStatus.PLAYING, false))
        assertEquals(SlideshowStatus.OFF, SlideshowRules.onVisibilityChanged(SlideshowStatus.OFF, false))
        assertEquals(SlideshowStatus.PAUSED, SlideshowRules.onBarTouched(SlideshowStatus.PLAYING, cfg))
        assertEquals(SlideshowStatus.PAUSED, SlideshowRules.onDrawerOpened(SlideshowStatus.PLAYING, cfg))
        assertEquals(SlideshowStatus.PLAYING, SlideshowRules.onDecisionMade(SlideshowStatus.PLAYING, cfg))
        assertEquals(
            SlideshowStatus.PAUSED,
            SlideshowRules.onDecisionMade(SlideshowStatus.PLAYING, cfg.copy(pauseOnDecision = true)),
        )
    }
}
