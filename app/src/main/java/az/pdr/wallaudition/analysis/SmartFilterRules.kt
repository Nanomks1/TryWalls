package az.pdr.wallaudition.analysis

import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.tags.TagRules

enum class QualityFilter { ALL, GOOD, LOW_OR_CROP }

data class SmartFilterState(
    val searchQuery: String = "",
    val brightness: BrightnessBucket? = null,
    val colorFamily: ColorFamily? = null,
    val orientation: OrientationBucket? = null,
    val quality: QualityFilter = QualityFilter.ALL,
    val needsTopDimOnly: Boolean = false,
) {
    val activeFacetCount: Int
        get() = listOf(
            brightness != null,
            colorFamily != null,
            orientation != null,
            quality != QualityFilter.ALL,
            needsTopDimOnly,
        ).count { it }

    val hasAnyActive: Boolean
        get() = activeFacetCount > 0 || searchQuery.isNotBlank()

    fun cleared(): SmartFilterState = SmartFilterState()
}

/**
 * Pure combined filter matching Decision x Tag x Smart Facets x Filename Search.
 */
object SmartFilterRules {
    fun <T> filter(
        items: List<T>,
        filter: LibraryFilter,
        selectedTagId: String?,
        smart: SmartFilterState,
        nameOf: (T) -> String,
        keyOf: (T) -> String,
        decisionOf: (T) -> Decision?,
        tagsOf: (String) -> Set<String>,
        analysisOf: (T) -> WallpaperAnalysis?,
    ): List<T> {
        val base = TagRules.filterByDecisionAndTag(
            items = items,
            filter = filter,
            selectedTagId = selectedTagId,
            keyOf = keyOf,
            decisionOf = decisionOf,
            tagsOf = tagsOf,
        )
        if (!smart.hasAnyActive) return base
        val query = smart.searchQuery.trim()
        return base.filter { item ->
            if (query.isNotEmpty() && !nameOf(item).contains(query, ignoreCase = true)) {
                return@filter false
            }
            if (smart.activeFacetCount == 0) return@filter true
            val meta = analysisOf(item) ?: return@filter false
            if (smart.brightness != null && meta.brightnessBucket != smart.brightness) return@filter false
            if (smart.colorFamily != null && meta.colorFamily != smart.colorFamily) return@filter false
            if (smart.orientation != null && meta.orientationBucket != smart.orientation) return@filter false
            if (smart.needsTopDimOnly && !meta.needsTopDim) return@filter false
            when (smart.quality) {
                QualityFilter.ALL -> true
                QualityFilter.GOOD -> !meta.isLowQuality
                QualityFilter.LOW_OR_CROP -> meta.isLowQuality
            }
        }
    }
}
