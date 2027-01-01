package az.pdr.wallaudition.analysis

import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.LibraryFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class SmartFilterAndSummaryTest {
    private data class Item(
        val uri: String,
        val name: String,
        val fp: String,
        val size: Long,
        val decision: Decision?,
        val tags: Set<String>,
        val analysis: WallpaperAnalysis?,
    )

    private fun meta(
        uri: String,
        brightness: Float,
        color: ColorFamily,
        w: Int = 1080,
        h: Int = 2400,
        suggestedDim: Float = 0f,
        lowQuality: Boolean = false,
    ) = WallpaperAnalysis(
        uriString = uri,
        width = w,
        height = h,
        brightness = brightness,
        colorFamily = color,
        topBrightness = brightness,
        topStdDev = 0.1f,
        suggestedDim = suggestedDim,
        dHash = 1L,
        dHashVariance = 0.05f,
        isLowQuality = lowQuality,
    )

    @Test
    fun smartFilterCombinesDecisionTagFacetsAndSearch() {
        val items = listOf(
            Item("1", "night_forest.jpg", "f1", 100, Decision.KEEP, setOf("nature"), meta("1", 0.2f, ColorFamily.GREEN)),
            Item("2", "day_forest.jpg", "f2", 100, Decision.KEEP, setOf("nature"), meta("2", 0.8f, ColorFamily.GREEN, suggestedDim = 0.25f)),
            Item("3", "night_city.jpg", "f3", 100, Decision.REJECT, setOf("dark"), meta("3", 0.2f, ColorFamily.BLUE)),
            Item("4", "wide_forest.jpg", "f4", 100, Decision.KEEP, setOf("nature"), meta("4", 0.2f, ColorFamily.GREEN, w = 2400, h = 1080, lowQuality = true)),
        )
        val tagsByKey = items.associate { it.fp to it.tags }
        val filtered = SmartFilterRules.filter(
            items = items,
            filter = LibraryFilter.KEEP,
            selectedTagId = "nature",
            smart = SmartFilterState(
                searchQuery = "forest",
                brightness = BrightnessBucket.DARK,
                colorFamily = ColorFamily.GREEN,
                orientation = OrientationBucket.PORTRAIT,
                quality = QualityFilter.GOOD,
            ),
            nameOf = { it.name },
            keyOf = { it.fp },
            decisionOf = { it.decision },
            tagsOf = { key -> tagsByKey[key].orEmpty() },
            analysisOf = { it.analysis },
        )
        assertEquals(listOf("1"), filtered.map { it.uri })
    }

    @Test
    fun summaryDeduplicatesUnionOfRejectedAndRedundantBytes() {
        val mb = 1024L * 1024L
        val report = DuplicateReport(
            exactGroups = listOf(
                DuplicateGroup(
                    kind = DuplicateKind.EXACT,
                    bestUriString = "keep_best",
                    members = listOf(
                        DuplicateCandidate("keep_best", "fp1", 4 * mb, null),
                        DuplicateCandidate("dup_and_rejected", "fp1", 3 * mb, null),
                        DuplicateCandidate("dup_only", "fp1", 2 * mb, null),
                    ),
                ),
            ),
            similarGroups = emptyList(),
        )
        val inputs = listOf(
            SummaryItemInput("keep_best", 4 * mb, Decision.KEEP, null),
            SummaryItemInput("dup_and_rejected", 3 * mb, Decision.REJECT, null),
            SummaryItemInput("dup_only", 2 * mb, null, null),
            SummaryItemInput("other_rejected", 5 * mb, Decision.REJECT, null),
        )
        val stats = LibrarySummaryCalculator.compute(inputs, report)
        // Union: dup_and_rejected (3) + dup_only (2) + other_rejected (5) = 10 MB (NOT 13 MB!)
        assertEquals(10 * mb, stats.potentialSavingsBytes)
        assertEquals(1, stats.keepCount)
        assertEquals(2, stats.rejectCount)
        assertEquals(1, stats.undecidedCount)
        assertEquals(2, stats.redundantDuplicateCount)
    }
}
