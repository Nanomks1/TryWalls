package az.pdr.wallaudition.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSessionLogicTest {

    @Test
    fun nextAndPreviousWrapCleanly() {
        assertEquals(0, LiveSessionLogic.nextIndex(2, 3))
        assertEquals(2, LiveSessionLogic.previousIndex(0, 3))
        assertEquals(0, LiveSessionLogic.nextIndex(0, 1))
        assertEquals(0, LiveSessionLogic.previousIndex(0, 1))
        assertEquals(-1, LiveSessionLogic.nextIndex(0, 0))
        assertEquals(-1, LiveSessionLogic.previousIndex(0, 0))
    }

    @Test
    fun colorUpdateThrottleEnforcesMinimumInterval() {
        val throttle = ColorUpdateThrottle(minIntervalMs = 1100L)
        assertTrue(throttle.canEmitNow(1000L))
        assertEquals(0L, throttle.delayUntilAllowedMs(1000L))

        throttle.markEmitted(1000L)
        assertFalse(throttle.canEmitNow(1500L))
        assertEquals(600L, throttle.delayUntilAllowedMs(1500L))

        assertTrue(throttle.canEmitNow(2100L))
        assertEquals(0L, throttle.delayUntilAllowedMs(2100L))
    }
}
