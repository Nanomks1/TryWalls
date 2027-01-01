package az.pdr.wallaudition.tags

import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.LibraryFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagRulesTest {
    @Test
    fun validateNewNameTrimsAndRejectsDuplicatesCaseInsensitive() {
        val existing = listOf("Calm", "طبيعة")
        assertEquals("AMOLED Night", TagRules.validateNewName("  AMOLED   Night  ", existing))
        assertNull(TagRules.validateNewName("   ", existing))
        assertNull(TagRules.validateNewName("calm", existing))
        assertNull(TagRules.validateNewName("طبيعة", existing))
        // Allow keeping the same name when renaming itself.
        assertEquals("Calm", TagRules.validateNewName("Calm", existing, excludeName = "calm"))
    }

    @Test
    fun presetIdsAreUniqueAndStable() {
        assertEquals(6, TagRules.PRESET_IDS.size)
        assertEquals(TagRules.PRESET_IDS.size, TagRules.PRESET_IDS.toSet().size)
        assertTrue(TagRules.PRESET_IDS.all { it.startsWith("preset_") })
    }

    @Test
    fun filterByDecisionAndTagCombinesBoth() {
        val items = listOf("a", "b", "c", "d")
        val decisions = mapOf("a" to Decision.KEEP, "b" to Decision.KEEP, "c" to Decision.REJECT)
        val links = mapOf(
            "a" to setOf(TagRules.PRESET_CALM),
            "b" to setOf(TagRules.PRESET_DARK),
            "c" to setOf(TagRules.PRESET_CALM),
        )
        val result = TagRules.filterByDecisionAndTag(
            items = items,
            filter = LibraryFilter.KEEP,
            selectedTagId = TagRules.PRESET_CALM,
            keyOf = { it },
            decisionOf = { decisions[it] },
            tagsOf = { links[it].orEmpty() },
        )
        assertEquals(listOf("a"), result)
    }
}
