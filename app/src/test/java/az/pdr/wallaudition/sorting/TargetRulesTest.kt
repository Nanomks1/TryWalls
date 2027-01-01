package az.pdr.wallaudition.sorting

import az.pdr.wallaudition.editor.EditState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetRulesTest {
    @Test
    fun homeInheritsSharedDecisionWhenNoOverride() {
        val shared = mapOf("fp1" to Decision.KEEP)
        val home = emptyMap<String, Decision>()
        val resolved = TargetRules.resolveDecision("fp1", ScreenTarget.HOME, home, shared)
        assertEquals(Decision.KEEP, resolved.decision)
        assertTrue(resolved.isInherited)
        assertFalse(resolved.hasExplicitOverride)
    }

    @Test
    fun explicitHomeOverrideShadowsShared() {
        val shared = mapOf("fp1" to Decision.KEEP)
        val home = mapOf("fp1" to Decision.REJECT)
        val resolved = TargetRules.resolveDecision("fp1", ScreenTarget.HOME, home, shared)
        assertEquals(Decision.REJECT, resolved.decision)
        assertFalse(resolved.isInherited)
        assertTrue(resolved.hasExplicitOverride)
    }

    @Test
    fun undoPreviousExplicitReturnsNullForFirstOverride() {
        val shared = mapOf("fp1" to Decision.KEEP)
        val home = emptyMap<String, Decision>()
        // Undoing the first HOME override must restore null so it inherits SHARED cleanly.
        assertNull(TargetRules.previousExplicitForUndo("fp1", ScreenTarget.HOME, home, shared))
        // For SHARED itself, previous explicit IS the SHARED value.
        assertEquals(
            Decision.KEEP,
            TargetRules.previousExplicitForUndo("fp1", ScreenTarget.SHARED, shared, shared),
        )
    }

    @Test
    fun lockEditInheritsSharedAndRespectsExplicitOverride() {
        val sharedEdit = EditState(scale = 1.4f, dim = 0.25f)
        val lockEdit = EditState(dim = 0.5f)
        val inherited = TargetRules.resolveEdit(
            "fp1",
            ScreenTarget.LOCK,
            targetEdits = emptyMap(),
            sharedEdits = mapOf("fp1" to sharedEdit),
        )
        assertTrue(inherited.isInherited)
        assertEquals(sharedEdit, inherited.edit)

        val overridden = TargetRules.resolveEdit(
            "fp1",
            ScreenTarget.LOCK,
            targetEdits = mapOf("fp1" to lockEdit),
            sharedEdits = mapOf("fp1" to sharedEdit),
        )
        assertFalse(overridden.isInherited)
        assertEquals(lockEdit, overridden.edit)
    }
}
