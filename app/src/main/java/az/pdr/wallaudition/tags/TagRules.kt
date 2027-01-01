package az.pdr.wallaudition.tags

import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.SortingLogic
import java.util.Locale

data class WallpaperTag(
    val id: String,
    val name: String,
    val isPreset: Boolean = false,
    val createdAt: Long = 0L,
)

/**
 * Pure tag normalization, duplicate prevention, preset ID registry, and
 * combined decision x tag filtering rules.
 * Preset tags use stable IDs so their visible labels switch seamlessly
 * between Arabic and English with the system language.
 */
object TagRules {
    const val PRESET_CALM = "preset_calm"
    const val PRESET_DARK = "preset_dark"
    const val PRESET_NATURE = "preset_nature"
    const val PRESET_GEOMETRIC = "preset_geometric"
    const val PRESET_DAY = "preset_day"
    const val PRESET_NIGHT = "preset_night"

    val PRESET_IDS: List<String> = listOf(
        PRESET_CALM,
        PRESET_DARK,
        PRESET_NATURE,
        PRESET_GEOMETRIC,
        PRESET_DAY,
        PRESET_NIGHT,
    )

    const val MAX_TAG_LENGTH = 28

    fun normalizeName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_TAG_LENGTH)

    /** Returns an error-free normalized name or null if empty or duplicate (case-insensitive). */
    fun validateNewName(
        raw: String,
        existingNames: Collection<String>,
        excludeName: String? = null,
    ): String? {
        val cleaned = normalizeName(raw)
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase(Locale.ROOT)
        val excludedLower = excludeName?.let { normalizeName(it).lowercase(Locale.ROOT) }
        val exists = existingNames.any { existing ->
            val candidate = normalizeName(existing).lowercase(Locale.ROOT)
            candidate == lower && candidate != excludedLower
        }
        return if (exists) null else cleaned
    }

    fun customTagId(name: String, nowMs: Long): String {
        val slug = normalizeName(name)
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\u0600-\\u06FF]+"), "_")
            .trim('_')
            .take(16)
            .ifEmpty { "tag" }
        return "custom_${slug}_${nowMs}"
    }

    fun <T> filterByDecisionAndTag(
        items: List<T>,
        filter: LibraryFilter,
        selectedTagId: String?,
        keyOf: (T) -> String,
        decisionOf: (T) -> Decision?,
        tagsOf: (String) -> Set<String>,
    ): List<T> {
        val byDecision = SortingLogic.filterItems(items, filter, decisionOf)
        if (selectedTagId.isNullOrEmpty()) return byDecision
        return byDecision.filter { item ->
            val key = keyOf(item)
            key.isNotEmpty() && selectedTagId in tagsOf(key)
        }
    }
}
