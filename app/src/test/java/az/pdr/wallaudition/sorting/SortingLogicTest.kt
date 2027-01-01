package az.pdr.wallaudition.sorting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SortingLogicTest {

    private val items = listOf("a", "b", "c", "d")

    @Test
    fun filterItemsMatchesDecisionBuckets() {
        val decisions = mapOf("a" to Decision.KEEP, "b" to Decision.MAYBE, "d" to Decision.REJECT)
        assertEquals(listOf("a"), SortingLogic.filterItems(items, LibraryFilter.KEEP) { decisions[it] })
        assertEquals(listOf("b"), SortingLogic.filterItems(items, LibraryFilter.MAYBE) { decisions[it] })
        assertEquals(listOf("c"), SortingLogic.filterItems(items, LibraryFilter.UNDECIDED) { decisions[it] })
        assertEquals(listOf("d"), SortingLogic.filterItems(items, LibraryFilter.REJECT) { decisions[it] })
        assertEquals(items, SortingLogic.filterItems(items, LibraryFilter.ALL) { decisions[it] })
    }

    @Test
    fun nextIndexInAllPrefersUndecidedWrappingAround() {
        val decisions = mapOf("a" to Decision.KEEP, "c" to Decision.REJECT, "d" to Decision.KEEP)
        val next = SortingLogic.nextIndexAfterDecision(
            currentIndex = 2,
            sessionItems = items,
            filter = LibraryFilter.ALL,
            decisionOf = { decisions[it] },
        )
        assertEquals(1, next)
    }

    @Test
    fun nextIndexInNamedFilterAdvancesSequentiallyInsideSnapshot() {
        val snapshot = listOf("k1", "k2", "k3")
        val decisions = mapOf("k1" to Decision.REJECT, "k2" to Decision.KEEP, "k3" to Decision.KEEP)
        assertEquals(
            1,
            SortingLogic.nextIndexAfterDecision(0, snapshot, LibraryFilter.KEEP) { decisions[it] },
        )
        assertEquals(
            0,
            SortingLogic.nextIndexAfterDecision(2, snapshot, LibraryFilter.KEEP) { decisions[it] },
        )
    }

    @Test
    fun singleItemReturnsNullNextIndex() {
        assertNull(
            SortingLogic.nextIndexAfterDecision(0, listOf("only"), LibraryFilter.KEEP) { Decision.KEEP },
        )
    }

    @Test
    fun resumeIndexFindsFirstUndecidedStartingFromLastSeen() {
        val decisions = mapOf("a" to Decision.KEEP, "b" to Decision.KEEP)
        val index = SortingLogic.resumeIndex(
            items = items,
            lastSeenKey = "b",
            keyOf = { it },
            decisionOf = { decisions[it] },
        )
        assertEquals(2, index)
    }

    @Test
    fun trimUndoHistoryKeepsNewestEntries() {
        val raw = (1..10).map { UndoItem(id = it.toLong(), fingerprint = "f$it", previous = null) }
        val trimmed = SortingLogic.trimUndoHistory(raw, maxSize = 4)
        assertEquals(listOf("f7", "f8", "f9", "f10"), trimmed.map { it.fingerprint })
    }
}
