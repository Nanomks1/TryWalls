package az.pdr.wallaudition.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayNightRulesTest {
    private val pair = DayNightPair(
        dayUri = "content://day",
        dayFingerprint = "fp_day",
        dayName = "day.jpg",
        nightUri = "content://night",
        nightFingerprint = "fp_night",
        nightName = "night.jpg",
    )

    @Test
    fun selectsMatchingSlotForLightAndDarkModes() {
        val light = DayNightRules.resolveSlot(pair, isSystemDark = false)!!
        assertEquals("content://day", light.uriString)
        assertFalse(light.isNightSlot)
        assertFalse(light.usedFallbackSlot)

        val dark = DayNightRules.resolveSlot(pair, isSystemDark = true)!!
        assertEquals("content://night", dark.uriString)
        assertTrue(dark.isNightSlot)
        assertFalse(dark.usedFallbackSlot)
    }

    @Test
    fun fallsBackGracefullyWhenPreferredSlotIsMissing() {
        val available = setOf("content://day")
        val darkFallback = DayNightRules.resolveSlot(pair, isSystemDark = true, availableUris = available)!!
        assertEquals("content://day", darkFallback.uriString)
        assertTrue(darkFallback.usedFallbackSlot)

        assertNull(DayNightRules.resolveSlot(pair, isSystemDark = false, availableUris = emptySet()))
    }

    @Test
    fun relinksUrisByFingerprintAcrossDevices() {
        val relinked = DayNightRules.relinkPairByFingerprint(
            pair = pair,
            uriByFingerprint = mapOf("fp_day" to "content://new/day", "fp_night" to "content://new/night"),
        )
        assertEquals("content://new/day", relinked.dayUri)
        assertEquals("content://new/night", relinked.nightUri)
    }
}
