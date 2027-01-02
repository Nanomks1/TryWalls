package az.pdr.wallaudition.live

import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.ScreenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RotationRulesTest {

    @Test
    fun dayNightWindowHandlesNormalAndMidnightCrossing() {
        // Normal window: 07:00 -> 19:00
        assertEquals(RotationPeriod.DAY, DayNightWindowMath.periodAt(7 * 60, 7 * 60, 19 * 60))
        assertEquals(RotationPeriod.DAY, DayNightWindowMath.periodAt(12 * 60, 7 * 60, 19 * 60))
        assertEquals(RotationPeriod.NIGHT, DayNightWindowMath.periodAt(19 * 60, 7 * 60, 19 * 60))
        assertEquals(RotationPeriod.NIGHT, DayNightWindowMath.periodAt(2 * 60, 7 * 60, 19 * 60))

        // Midnight-crossing window: Day 20:00 -> Night 06:00
        assertEquals(RotationPeriod.DAY, DayNightWindowMath.periodAt(21 * 60, 20 * 60, 6 * 60))
        assertEquals(RotationPeriod.DAY, DayNightWindowMath.periodAt(2 * 60, 20 * 60, 6 * 60))
        assertEquals(RotationPeriod.NIGHT, DayNightWindowMath.periodAt(6 * 60, 20 * 60, 6 * 60))
        assertEquals(RotationPeriod.NIGHT, DayNightWindowMath.periodAt(14 * 60, 20 * 60, 6 * 60))
    }

    @Test
    fun nextBoundaryDelayIsAlwaysPositiveAcrossDstAndMidnight() {
        val tz = TimeZone.getTimeZone("America/New_York")
        val cal = Calendar.getInstance(tz).apply {
            set(2027, Calendar.MARCH, 13, 23, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val delay = DayNightWindowMath.nextBoundaryDelayMs(
            nowMillis = cal.timeInMillis,
            dayStartMinute = 7 * 60,
            nightStartMinute = 19 * 60,
            timeZone = tz,
        )
        assertTrue("Expected positive delay, got $delay", delay > 0L)
        // March 14, 2027 springs forward in New York, so 23:30 -> 07:00 is 6.5 hours.
        assertEquals(6L * 60 * 60 * 1000 + 30L * 60 * 1000, delay)
        assertEquals("07:05", DayNightWindowMath.formatMinuteOfDay(7 * 60 + 5))
    }

    @Test
    fun effectiveRuleRespectsFollowHomeAndMergeToggle() {
        val homeDay = RotationSlotRule(
            target = ScreenTarget.HOME,
            period = RotationPeriod.DAY,
            sourceType = RotationSourceType.TAGS,
            tagIds = setOf("calm"),
        )
        val lockDay = RotationSlotRule(
            target = ScreenTarget.LOCK,
            period = RotationPeriod.DAY,
            sourceType = RotationSourceType.SINGLE_IMAGE,
            singleUri = "content://lock_day",
        )
        val rules = mapOf(
            RotationPicker.slotKey(ScreenTarget.HOME, RotationPeriod.DAY) to homeDay,
            RotationPicker.slotKey(ScreenTarget.LOCK, RotationPeriod.DAY) to lockDay,
        )

        // Separate lock rule wins when merge is off.
        assertEquals(
            lockDay,
            RotationPicker.effectiveRule(ScreenTarget.LOCK, RotationPeriod.DAY, rules, mergeHomeAndLock = false),
        )
        // Home rule wins when merge is on.
        assertEquals(
            homeDay,
            RotationPicker.effectiveRule(ScreenTarget.LOCK, RotationPeriod.DAY, rules, mergeHomeAndLock = true),
        )
        // Missing/FOLLOW_HOME lock rule inherits Home.
        val followRule = lockDay.copy(sourceType = RotationSourceType.FOLLOW_HOME)
        assertEquals(
            homeDay,
            RotationPicker.effectiveRule(
                ScreenTarget.LOCK,
                RotationPeriod.DAY,
                rules + (RotationPicker.slotKey(ScreenTarget.LOCK, RotationPeriod.DAY) to followRule),
                mergeHomeAndLock = false,
            ),
        )
    }

    @Test
    fun tagMatchingAndProtectionFiltersWorkAccurately() {
        val candidates = listOf(
            RotationCandidate("u1", "f1", "a.jpg", Decision.KEEP, setOf("day", "calm")),
            RotationCandidate("u2", "f2", "b.jpg", Decision.MAYBE, setOf("day")),
            RotationCandidate("u3", "f3", "c.jpg", Decision.REJECT, setOf("day", "calm")),
            RotationCandidate("u4", "f4", "d.jpg", null, setOf("night", "calm")),
        )

        val anyRule = RotationSlotRule(
            target = ScreenTarget.HOME,
            period = RotationPeriod.DAY,
            sourceType = RotationSourceType.TAGS,
            tagIds = setOf("day", "calm"),
            tagMatchMode = TagMatchMode.ANY,
        )
        val anyFiltered = RotationPicker.filterLibraryCandidates(
            anyRule, candidates, excludeRejected = true, keepOnly = false,
        )
        assertEquals(listOf("u1", "u2", "u4"), anyFiltered.map { it.uriString })

        val allRule = anyRule.copy(tagMatchMode = TagMatchMode.ALL)
        val allFiltered = RotationPicker.filterLibraryCandidates(
            allRule, candidates, excludeRejected = true, keepOnly = false,
        )
        assertEquals(listOf("u1"), allFiltered.map { it.uriString })

        val keepOnly = RotationPicker.filterLibraryCandidates(
            anyRule, candidates, excludeRejected = false, keepOnly = true,
        )
        assertEquals(listOf("u1"), keepOnly.map { it.uriString })
    }

    @Test
    fun shuffleNoRepeatAndSequentialCycleProperly() {
        val candidates = listOf(
            RotationCandidate("u1", "f1", "b.jpg", Decision.KEEP),
            RotationCandidate("u2", "f2", "a.jpg", Decision.KEEP),
            RotationCandidate("u3", "f3", "c.jpg", Decision.KEEP),
        )

        // Sequential sorts by filename lowercase: a -> b -> c -> a.
        val seq1 = RotationPicker.pickNext(candidates, RotationOrder.SEQUENTIAL, lastAppliedUri = "", recentHistory = emptyList())
        assertEquals("u2", seq1?.candidate?.uriString)
        val seq2 = RotationPicker.pickNext(candidates, RotationOrder.SEQUENTIAL, lastAppliedUri = "u2", recentHistory = seq1!!.updatedHistory)
        assertEquals("u1", seq2?.candidate?.uriString)
        val seq3 = RotationPicker.pickNext(candidates, RotationOrder.SEQUENTIAL, lastAppliedUri = "u3", recentHistory = emptyList())
        assertEquals("u2", seq3?.candidate?.uriString)

        // Shuffle avoids repeating items in recentHistory, and resets without immediate repeat.
        val pickUnseen = RotationPicker.pickNext(
            candidates = candidates,
            order = RotationOrder.SHUFFLE_NO_REPEAT,
            lastAppliedUri = "u1",
            recentHistory = listOf("u1", "u2"),
            randomIndexProvider = { 0 },
        )
        assertNotNull(pickUnseen)
        assertEquals("u3", pickUnseen!!.candidate.uriString)

        val pickReset = RotationPicker.pickNext(
            candidates = candidates,
            order = RotationOrder.SHUFFLE_NO_REPEAT,
            lastAppliedUri = "u3",
            recentHistory = listOf("u1", "u2", "u3"),
            randomIndexProvider = { 0 },
        )
        assertNotNull(pickReset)
        assertNotEquals("u3", pickReset!!.candidate.uriString)
        assertEquals(1, pickReset.updatedHistory.size)
    }

    @Test
    fun relinkRuleUpdatesSingleUriAndSubfolderCaseInsensitively() {
        val original = RotationSlotRule(
            target = ScreenTarget.HOME,
            period = RotationPeriod.NIGHT,
            sourceType = RotationSourceType.SUBFOLDER,
            singleUri = "content://old",
            singleFingerprint = "fp_1",
            subfolderRootUri = "content://old_root",
            subfolderId = "old_id",
            subfolderName = "Night AMOLED",
        )
        val relinked = RotationPicker.relinkRule(
            rule = original,
            uriByFingerprint = mapOf("fp_1" to "content://new"),
            subfolderByName = mapOf("night amoled" to ("content://new_root" to "new_id")),
        )
        assertEquals("content://new", relinked.singleUri)
        assertEquals("content://new_root", relinked.subfolderRootUri)
        assertEquals("new_id", relinked.subfolderId)
    }
}
