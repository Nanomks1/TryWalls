package az.pdr.wallaudition.tournament

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TournamentEngineTest {
    @Test
    fun returnsNullWhenFewerThanTwoContestants() {
        assertNull(TournamentEngine.start(emptyList<String>()))
        assertNull(TournamentEngine.start(listOf("only")))
    }

    @Test
    fun playsFullEvenBracketAndSupportsCrossRoundUndo() {
        var state = TournamentEngine.start(listOf("A", "B", "C", "D"), shuffle = false)!!
        assertEquals(1, state.roundNumber)
        assertEquals(2, state.totalMatchesInRound)
        assertEquals("A", state.left)
        assertEquals("B", state.right)

        state = TournamentEngine.pickWinner(state, winnerIsLeft = true) // A beats B
        assertEquals("C", state.left)
        assertEquals("D", state.right)

        state = TournamentEngine.pickWinner(state, winnerIsLeft = false) // D beats C -> Round 2 (A vs D)
        assertEquals(2, state.roundNumber)
        assertEquals(1, state.totalMatchesInRound)
        assertEquals("A", state.left)
        assertEquals("D", state.right)

        // Undo across round boundary back to C vs D in Round 1.
        state = TournamentEngine.undo(state)
        assertEquals(1, state.roundNumber)
        assertEquals("C", state.left)
        assertEquals("D", state.right)

        state = TournamentEngine.pickWinner(state, winnerIsLeft = true) // C beats D -> Round 2 (A vs C)
        state = TournamentEngine.pickWinner(state, winnerIsLeft = false) // C wins final
        assertEquals("C", state.champion)
        assertTrue(state.canUndo)
    }

    @Test
    fun oddCountAdvancesLastItemWithAutomaticBye() {
        var state = TournamentEngine.start(listOf("A", "B", "C"), shuffle = false)!!
        assertEquals(1, state.totalMatchesInRound)
        state = TournamentEngine.pickWinner(state, winnerIsLeft = true) // A beats B; C gets Bye -> Round 2 (A vs C)
        assertEquals(2, state.roundNumber)
        assertEquals("A", state.left)
        assertEquals("C", state.right)
        state = TournamentEngine.pickWinner(state, winnerIsLeft = false)
        assertEquals("C", state.champion)
    }

    @Test
    fun skipMovesCurrentPairToBackOfRoundQueue() {
        var state = TournamentEngine.start(listOf("A", "B", "C", "D"), shuffle = false)!!
        state = TournamentEngine.skipCurrent(state)
        assertEquals("C", state.left)
        assertEquals("D", state.right)
        assertEquals(listOf("C", "D", "A", "B"), state.currentQueue)
        assertTrue(state.canUndo)

        state = TournamentEngine.undo(state)
        assertEquals("A", state.left)
        assertEquals("B", state.right)
        assertFalse(state.canUndo)

        val pairOnly = TournamentEngine.start(listOf("X", "Y"), shuffle = false)!!
        assertEquals(pairOnly, TournamentEngine.skipCurrent(pairOnly))
        assertNotNull(TournamentEngine.pickWinner(pairOnly, true).champion)
    }
}
