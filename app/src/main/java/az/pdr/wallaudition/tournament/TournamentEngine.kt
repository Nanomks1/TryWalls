package az.pdr.wallaudition.tournament

import kotlin.random.Random

/**
 * Immutable pure single-elimination bracket state:
 * - Handles odd counts cleanly with an automatic Bye to the next round.
 * - Supports full Undo of the last choice (even across round boundaries).
 * - Supports Skip/Defer (re-queues the current pair to the end of the round).
 */
data class TournamentState<T>(
    val roundNumber: Int,
    val totalMatchesInRound: Int,
    val completedInRound: Int,
    val currentQueue: List<T>,
    val nextRoundWinners: List<T>,
    val champion: T?,
    private val history: List<TournamentSnapshot<T>> = emptyList(),
) {
    val hasPair: Boolean get() = champion == null && currentQueue.size >= 2
    val left: T? get() = if (hasPair) currentQueue[0] else null
    val right: T? get() = if (hasPair) currentQueue[1] else null
    val canUndo: Boolean get() = history.isNotEmpty()
    val hasByeWaiting: Boolean get() = champion == null && currentQueue.size == 1

    fun withHistorySnapshot(): TournamentSnapshot<T> = TournamentSnapshot(
        roundNumber = roundNumber,
        totalMatchesInRound = totalMatchesInRound,
        completedInRound = completedInRound,
        currentQueue = currentQueue,
        nextRoundWinners = nextRoundWinners,
        champion = champion,
    )

    fun pushHistory(): List<TournamentSnapshot<T>> = history + withHistorySnapshot()

    fun restorePrevious(): TournamentState<T> {
        val prev = history.lastOrNull() ?: return this
        return TournamentState(
            roundNumber = prev.roundNumber,
            totalMatchesInRound = prev.totalMatchesInRound,
            completedInRound = prev.completedInRound,
            currentQueue = prev.currentQueue,
            nextRoundWinners = prev.nextRoundWinners,
            champion = prev.champion,
            history = history.dropLast(1),
        )
    }
}

data class TournamentSnapshot<T>(
    val roundNumber: Int,
    val totalMatchesInRound: Int,
    val completedInRound: Int,
    val currentQueue: List<T>,
    val nextRoundWinners: List<T>,
    val champion: T?,
)

object TournamentEngine {
    fun <T> start(
        contestants: List<T>,
        shuffle: Boolean = true,
        random: Random = Random.Default,
    ): TournamentState<T>? {
        if (contestants.size < 2) return null
        val ordered = if (shuffle) contestants.shuffled(random) else contestants.toList()
        return TournamentState(
            roundNumber = 1,
            totalMatchesInRound = ordered.size / 2,
            completedInRound = 0,
            currentQueue = ordered,
            nextRoundWinners = emptyList(),
            champion = null,
        )
    }

    fun <T> pickWinner(state: TournamentState<T>, winnerIsLeft: Boolean): TournamentState<T> {
        if (!state.hasPair) return state
        val winner = if (winnerIsLeft) state.currentQueue[0] else state.currentQueue[1]
        val remaining = state.currentQueue.drop(2)
        val winnersSoFar = state.nextRoundWinners + winner
        val completed = state.completedInRound + 1
        val newHistory = state.pushHistory()

        if (remaining.size >= 2) {
            return TournamentState(
                roundNumber = state.roundNumber,
                totalMatchesInRound = state.totalMatchesInRound,
                completedInRound = completed,
                currentQueue = remaining,
                nextRoundWinners = winnersSoFar,
                champion = null,
                history = newHistory,
            )
        }

        // Handle odd bye cleanly: single remaining contestant advances automatically.
        val advancing = if (remaining.size == 1) winnersSoFar + remaining[0] else winnersSoFar
        return if (advancing.size == 1) {
            TournamentState(
                roundNumber = state.roundNumber,
                totalMatchesInRound = state.totalMatchesInRound,
                completedInRound = completed,
                currentQueue = emptyList(),
                nextRoundWinners = emptyList(),
                champion = advancing[0],
                history = newHistory,
            )
        } else {
            TournamentState(
                roundNumber = state.roundNumber + 1,
                totalMatchesInRound = advancing.size / 2,
                completedInRound = 0,
                currentQueue = advancing,
                nextRoundWinners = emptyList(),
                champion = null,
                history = newHistory,
            )
        }
    }

    /** Moves the current pair to the back of this round's queue so the user can decide later. */
    fun <T> skipCurrent(state: TournamentState<T>): TournamentState<T> {
        if (state.currentQueue.size < 3) return state
        val first = state.currentQueue[0]
        val second = state.currentQueue[1]
        val reordered = state.currentQueue.drop(2) + listOf(first, second)
        return state.copy(
            currentQueue = reordered,
            history = state.pushHistory(),
        )
    }

    fun <T> undo(state: TournamentState<T>): TournamentState<T> = state.restorePrevious()
}
