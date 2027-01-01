package az.pdr.wallaudition.sorting

enum class Decision { KEEP, MAYBE, REJECT }

enum class OverlayMode { HOME, LOCK, NONE }

enum class LibraryFilter { ALL, UNDECIDED, KEEP, MAYBE, REJECT }

/** Ready for Phase 3 separate Home/Lock decisions and crops; Phase 1 uses SHARED. */
enum class ScreenTarget { SHARED, HOME, LOCK }

data class UndoItem(
    val id: Long = 0L,
    val fingerprint: String,
    val previous: Decision?,
    val createdAt: Long = 0L,
)

/**
 * Pure filtering, advance, resume, and undo-trimming rules so behavior
 * stays consistent across UI refactors and is fully JVM unit-testable.
 */
object SortingLogic {
    const val MAX_UNDO_HISTORY = 500

    fun <T> filterItems(
        items: List<T>,
        filter: LibraryFilter,
        decisionOf: (T) -> Decision?,
    ): List<T> = items.filter { item ->
        val decision = decisionOf(item)
        when (filter) {
            LibraryFilter.ALL -> true
            LibraryFilter.UNDECIDED -> decision == null
            LibraryFilter.KEEP -> decision == Decision.KEEP
            LibraryFilter.MAYBE -> decision == Decision.MAYBE
            LibraryFilter.REJECT -> decision == Decision.REJECT
        }
    }

    /**
     * Picks the next item inside the CURRENT session list after a decision:
     * - In ALL / UNDECIDED, prefers the next undecided item (wrapping once).
     * - In KEEP / MAYBE / REJECT, simply advances sequentially inside the
     *   active filtered snapshot so the user stays inside that filter.
     */
    fun <T> nextIndexAfterDecision(
        currentIndex: Int,
        sessionItems: List<T>,
        filter: LibraryFilter,
        decisionOf: (T) -> Decision?,
    ): Int? {
        if (sessionItems.size <= 1) return null
        val safeCurrent = currentIndex.coerceIn(0, sessionItems.lastIndex)
        if (filter == LibraryFilter.ALL || filter == LibraryFilter.UNDECIDED) {
            val nextUndecided = (1 until sessionItems.size)
                .map { (safeCurrent + it) % sessionItems.size }
                .firstOrNull { index -> decisionOf(sessionItems[index]) == null }
            if (nextUndecided != null) return nextUndecided
        }
        return if (safeCurrent < sessionItems.lastIndex) safeCurrent + 1 else 0
    }

    fun <T> resumeIndex(
        items: List<T>,
        lastSeenKey: String?,
        keyOf: (T) -> String,
        decisionOf: (T) -> Decision?,
    ): Int {
        if (items.isEmpty()) return -1
        val lastIdx = if (lastSeenKey == null) -1 else items.indexOfFirst { keyOf(it) == lastSeenKey }
        if (lastIdx < 0) return -1
        return items.indices
            .map { (lastIdx + it) % items.size }
            .firstOrNull { decisionOf(items[it]) == null } ?: -1
    }

    fun trimUndoHistory(items: List<UndoItem>, maxSize: Int = MAX_UNDO_HISTORY): List<UndoItem> {
        if (items.size <= maxSize) return items
        return items.takeLast(maxSize)
    }
}
