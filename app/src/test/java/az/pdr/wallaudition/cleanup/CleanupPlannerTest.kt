package az.pdr.wallaudition.cleanup

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanupPlannerTest {
    private fun item(
        uri: String,
        size: Long,
        rejected: Boolean = false,
        redundant: Boolean = false,
        best: Boolean = false,
    ) = CleanupItem(
        uriString = uri,
        name = "$uri.jpg",
        fingerprint = "fp_$uri",
        sizeBytes = size,
        isRejected = rejected,
        isRedundantDuplicate = redundant,
        isBestDuplicateCopy = best,
    )

    @Test
    fun deduplicatesIntersectionInBothScopeAndSummary() {
        val items = listOf(
            item("a", size = 1_000, rejected = true, redundant = true),
            item("b", size = 2_000, rejected = true),
            item("c", size = 3_000, redundant = true),
            item("a", size = 1_000, rejected = true, redundant = true),
        )
        val both = CleanupPlanner.buildCandidates(items, CleanupScope.BOTH)
        assertEquals(listOf("c", "b", "a"), both.map { it.uriString })
        val summary = CleanupPlanner.summarize(both)
        assertEquals(3, summary.count)
        assertEquals(6_000L, summary.totalBytes)
    }

    @Test
    fun protectsBestDuplicateCopyUnlessExplicitlyRejected() {
        val items = listOf(
            item("best_keep", size = 5_000, redundant = true, best = true),
            item("best_rejected", size = 4_000, rejected = true, redundant = true, best = true),
            item("extra", size = 2_000, redundant = true, best = false),
        )
        val dupesOnly = CleanupPlanner.buildCandidates(items, CleanupScope.DUPLICATES_ONLY)
        assertEquals(listOf("extra"), dupesOnly.map { it.uriString })

        val rejectedOnly = CleanupPlanner.buildCandidates(items, CleanupScope.REJECTED_ONLY)
        assertEquals(listOf("best_rejected"), rejectedOnly.map { it.uriString })

        val both = CleanupPlanner.buildCandidates(items, CleanupScope.BOTH)
        assertEquals(listOf("best_rejected", "extra"), both.map { it.uriString })
    }

    @Test
    fun uniqueTargetNameAppendsNumericSuffixCaseInsensitively() {
        val existing = setOf("wall.jpg", "wall_1.JPG", "noext")
        assertEquals("wall_2.jpg", CleanupPlanner.uniqueTargetName("wall.jpg", existing))
        assertEquals("noext_1", CleanupPlanner.uniqueTargetName("noext", existing))
        assertEquals("fresh.png", CleanupPlanner.uniqueTargetName("fresh.png", existing))
    }
}
