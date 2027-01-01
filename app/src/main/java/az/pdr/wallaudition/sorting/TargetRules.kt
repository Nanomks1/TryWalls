package az.pdr.wallaudition.sorting

import az.pdr.wallaudition.editor.EditState

/** Decision resolved for a target, tracking whether it was inherited from SHARED. */
data class ResolvedDecision(
    val decision: Decision?,
    val isInherited: Boolean = false,
) {
    val hasExplicitOverride: Boolean get() = decision != null && !isInherited
}

/** Edit resolved for a target, tracking whether it was inherited from SHARED. */
data class ResolvedEdit(
    val edit: EditState,
    val isInherited: Boolean = false,
) {
    val hasExplicitOverride: Boolean get() = !edit.isDefault && !isInherited
}

/**
 * Pure ScreenTarget inheritance and undo-symmetry rules:
 * - For SHARED: reads and writes strictly against SHARED.
 * - For HOME / LOCK: displays the target-specific value when present, or
 *   inherits SHARED (flagged isInherited = true) so prior work never looks lost.
 * - Writes always target ONLY the active ScreenTarget.
 * - Undo records ONLY the prior explicit value for the active target, so
 *   undoing the first HOME/LOCK override restores clean inheritance from SHARED
 *   instead of copying a stale override row.
 */
object TargetRules {
    fun resolveDecision(
        fingerprint: String,
        target: ScreenTarget,
        targetDecisions: Map<String, Decision>,
        sharedDecisions: Map<String, Decision>,
    ): ResolvedDecision {
        if (fingerprint.isEmpty()) return ResolvedDecision(null, false)
        if (target == ScreenTarget.SHARED) {
            return ResolvedDecision(sharedDecisions[fingerprint], isInherited = false)
        }
        val explicit = targetDecisions[fingerprint]
        if (explicit != null) {
            return ResolvedDecision(explicit, isInherited = false)
        }
        val inherited = sharedDecisions[fingerprint]
        return ResolvedDecision(inherited, isInherited = inherited != null)
    }

    fun resolveEdit(
        fingerprint: String,
        target: ScreenTarget,
        targetEdits: Map<String, EditState>,
        sharedEdits: Map<String, EditState>,
    ): ResolvedEdit {
        if (fingerprint.isEmpty()) return ResolvedEdit(EditState(), false)
        if (target == ScreenTarget.SHARED) {
            return ResolvedEdit(sharedEdits[fingerprint] ?: EditState(), isInherited = false)
        }
        val explicit = targetEdits[fingerprint]
        if (explicit != null && !explicit.isDefault) {
            return ResolvedEdit(explicit, isInherited = false)
        }
        val inherited = sharedEdits[fingerprint]
        return if (inherited != null && !inherited.isDefault) {
            ResolvedEdit(inherited, isInherited = true)
        } else {
            ResolvedEdit(EditState(), isInherited = false)
        }
    }

    /** Returns the previous EXPLICIT decision for this target (never an inherited value). */
    fun previousExplicitForUndo(
        fingerprint: String,
        target: ScreenTarget,
        targetDecisions: Map<String, Decision>,
        sharedDecisions: Map<String, Decision>,
    ): Decision? {
        if (fingerprint.isEmpty()) return null
        return if (target == ScreenTarget.SHARED) {
            sharedDecisions[fingerprint]
        } else {
            targetDecisions[fingerprint]
        }
    }
}
