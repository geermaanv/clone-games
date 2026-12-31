package com.threescoach

import android.app.Application
import java.io.StringWriter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoreTest {
    private val store = Store(RuntimeEnvironment.getApplication())
    private val start = Rules.decode("1200000000000000")

    @After fun close() = store.close()

    private fun verdict(best: Float, played: Float, reason: Reason?) =
        Verdict(listOf(best, played, null, null), Dir.LEFT, Dir.RIGHT, reason, reason?.title)

    private fun play(game: Game, number: Int, board: IntArray, verdict: Verdict?) {
        val after = Rules.slide(board, Dir.RIGHT).board.also { it[0] = 3 }
        val id = store.addMove(game.id, number, board, Dir.RIGHT, 0, 3, after)
        verdict?.let { store.saveVerdict(id, it) }
    }

    @Test
    fun resumesOpenGameAndFindsUnanalyzedMoves() {
        val game = store.newGame(start, 0)
        play(game, 1, start, null)
        val open = store.openGame()!!
        assertEquals(1, open.moves)
        assertEquals(Rules.encode(Rules.slide(start, Dir.RIGHT).board.also { it[0] = 3 }), open.board)
        assertEquals(1, store.unanalyzed().size)
        assertTrue(store.finished().isEmpty())
        store.abandon(game.id)
        assertNull(store.openGame())
        assertEquals(1, store.finished().size)
    }

    @Test
    fun upgradeKeepsMovesAndClearsOldVerdicts() {
        val game = store.newGame(start, 0)
        play(game, 1, start, verdict(100f, 70f, Reason.PAIRS))
        store.writableDatabase.execSQL("UPDATE moves SET reason = 'CORNER'")
        with(store.writableDatabase) {
            execSQL("CREATE TABLE old AS SELECT id, started_at, board, score, over FROM games")
            execSQL("DROP TABLE games")
            execSQL("ALTER TABLE old RENAME TO games")
        }
        store.onUpgrade(store.writableDatabase, 2, 4)
        assertEquals(1, store.unanalyzed().size)
        assertEquals(1, store.game(game.id)!!.moves)
    }

    @Test
    fun undoRestoresTheBoardAndKeepsTheMistake() {
        val game = store.newGame(start, 0)
        val other = Rules.decode("0012000000000000")
        play(game, 1, start, verdict(100f, 99f, null))
        play(game, 2, other, verdict(100f, 70f, Reason.PAIRS))
        assertEquals(Rules.encode(other), store.undo(game.id)!!.board)
        val back = store.game(game.id)!!
        assertEquals(Rules.encode(other), back.board)
        assertEquals(listOf(1, 1, 1), listOf(back.moves, back.undone, back.blunders))
        play(game, 2, other, verdict(100f, 100f, null))
        assertEquals(listOf(1, 2), store.moves(game.id).map { it.number })
        assertEquals(1, store.habits().single().count)
        assertEquals(1, store.toPractice().size)
        assertEquals(0, store.record(exceptGame = -1))
        repeat(2) { store.undo(game.id) }
        assertNull(store.undo(game.id))
        assertEquals(Rules.encode(start), store.game(game.id)!!.board)
    }

    @Test
    fun findsTheCardThatEnteredBeforeAMove() {
        val game = store.newGame(start, 0)
        val slide = Rules.slide(start, Dir.LEFT)
        fun next(cell: Int) = slide.board.copyOf().also { it[cell] = 3 }
        val (a, b) = slide.board.indices.filter { slide.board[it] == 0 }
        store.addMove(game.id, 1, start, Dir.LEFT, a, 3, next(a))
        store.addMove(game.id, 2, next(a), Dir.UP, 0, 1, start)
        repeat(2) { store.undo(game.id) }
        store.addMove(game.id, 1, start, Dir.LEFT, b, 3, next(b))
        store.addMove(game.id, 2, next(b), Dir.UP, 0, 1, start)
        assertEquals(listOf(null, b), store.moves(game.id).map(store::enteredBefore))
        assertEquals(listOf(null, a), store.undone(game.id).map(store::enteredBefore))
    }

    @Test
    fun gameFromAMistakeRemembersItsOrigin() {
        val game = store.newGame(start, 0)
        play(game, 1, start, verdict(100f, 70f, Reason.PAIRS))
        val move = store.moves(game.id).single()
        val again = store.newGame(start, 0, move.id)
        assertEquals(Origin(game.id, 1, store.game(game.id)!!.score), again.origin)
        assertEquals(move.id, store.origin(again.id)!!.id)
        assertNull(store.origin(game.id))
        assertEquals(again.id, store.openGame()!!.id)
        assertTrue(store.otherOpen(again.id))
        assertEquals(0, store.record(exceptGame = game.id))
        store.abandon(again.id)
        assertEquals(game.id, store.openGame()!!.id)
    }

    @Test
    fun findsTheDirectionThePlayerMisses() {
        val game = store.newGame(start, 0)
        repeat(7) { play(game, it + 1, start, verdict(100f, 70f, Reason.PAIRS)) }
        assertNull(store.blindSpot())
        play(game, 8, start, verdict(100f, 70f, Reason.PAIRS))
        assertEquals(BlindSpot(Dir.LEFT, 8, 8, 0), store.blindSpot())
    }

    @Test
    fun summarizesErrorsHabitsAndPractice() {
        val game = store.newGame(start, 0)
        val other = Rules.decode("0012000000000000")
        play(game, 1, start, verdict(100f, 70f, Reason.PAIRS))
        play(game, 2, other, verdict(100f, 83f, Reason.SPACE))
        play(game, 3, start, verdict(100f, 99f, null))
        val summary = store.game(game.id)!!
        assertEquals(listOf(1, 1, 1), listOf(summary.good, summary.mistakes, summary.blunders))
        assertEquals(33, summary.precision)
        assertEquals(listOf(Reason.PAIRS, Reason.SPACE), store.habits().map { it.reason })
        assertEquals(listOf(63, 36), store.habits().map { it.share })

        assertEquals(listOf(Rules.encode(start), Rules.encode(other)), store.toPractice().map { it.board })
        store.solved(Rules.encode(start))
        assertEquals(listOf(Rules.encode(other)), store.toPractice().map { it.board })

        val csv = StringWriter().also(store::exportCsv).toString().lines()
        assertEquals(5, csv.size)
        assertTrue(csv[1].contains("derecha,izquierda,30,30,No preparás la próxima unión,3,no,"))
    }
}
