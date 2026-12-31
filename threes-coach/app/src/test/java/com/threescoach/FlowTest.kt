package com.threescoach

import android.app.Application
import android.os.Looper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Recorrido completo con el evaluador real: jugar, cerrar y retomar, terminar, repasar y practicar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FlowTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private fun waitFor(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < limit) { "No llegó: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun GameViewModel.playOne() {
        dismissWarning()
        Dir.entries.shuffled().first { move(it) != null }
    }

    @Test
    fun playResumeReviewAndPractice() {
        val first = GameViewModel(app)
        waitFor("partida nueva") { first.play != null }
        repeat(5) { first.playOne() }
        val left = first.play!!
        val store = Store(app)
        waitFor("análisis") { store.moves(left.game.id).count { it.best != null } == 5 }

        val vm = GameViewModel(app)
        waitFor("partida retomada") { vm.play != null }
        assertEquals(left.game.id, vm.play!!.game.id)
        assertArrayEquals(left.board, vm.play!!.board)

        while (!vm.play!!.over) vm.playOne()

        // Deshacer con la partida terminada, y repetir la jugada: entra la misma carta en el mismo lugar.
        val finished = vm.play!!
        val lastDir = finished.step!!.dir
        vm.undo()
        waitFor("jugada deshecha") { !vm.play!!.over }
        assertArrayEquals(finished.step!!.before, vm.play!!.board)
        assertEquals(finished.game.moves - 1, vm.play!!.game.moves)
        waitFor("deshacer listo") { vm.move(lastDir) != null }
        assertArrayEquals(finished.board, vm.play!!.board)
        val end = vm.play!!
        waitFor("análisis completo") { store.moves(end.game.id).let { m -> m.size == end.game.moves && m.all { it.best != null } } }
        // Cada tablero guardado se obtiene del anterior con la jugada y la carta registradas.
        store.moves(end.game.id).zipWithNext().forEach { (a, b) ->
            assertEquals(b.board, Rules.encode(Rules.slide(Rules.decode(a.board), a.dir).board.also { it[a.cell] = a.card }))
        }

        vm.openReplay(end.game.id)
        waitFor("repaso") { vm.screen == Screen.Replay }
        val worst = vm.replay!!.move
        assertTrue("Jugar al azar deja errores", worst.severity != Severity.GOOD)
        vm.back()
        waitFor("aprender") { vm.screen == Screen.Progress }
        assertEquals(end.game.score, vm.progress!!.games.single().score)
        assertTrue(vm.progress!!.habits.isNotEmpty())

        vm.openPractice()
        waitFor("práctica") { vm.screen == Screen.Practice }
        val move = vm.practice!!.move!!
        assertEquals(worst.loss, move.loss)
        vm.answer(move.best!!)
        waitFor("respuesta") { vm.practice!!.verdict != null }
        assertEquals(Severity.GOOD, vm.practice!!.verdict!!.severity)
        assertEquals(1, store.undone(end.game.id).size)
        assertTrue(store.toPractice(1000).none { it.board == move.board })

        vm.newGame()
        waitFor("otra partida") { vm.play != null && vm.play!!.game.id != end.game.id }
        assertEquals(Screen.Play, vm.screen)

        // Retomar desde el error: misma posición y misma carta. Al terminar vuelve la partida que estaba en curso.
        val waiting = vm.play!!.game.id
        vm.playFromReplay()
        waitFor("retomada") { vm.play!!.game.origin != null }
        assertEquals(worst.board, Rules.encode(vm.play!!.board))
        assertEquals(Origin(end.game.id, worst.number, end.game.score), vm.play!!.game.origin)
        assertTrue(vm.play!!.pending)
        vm.move(worst.dir)
        assertEquals(worst.card, vm.play!!.board[worst.cell])
        vm.newGame()
        waitFor("vuelta a la partida") { vm.play?.game?.id == waiting }
        assertEquals(false, vm.play!!.pending)
        store.close()
    }
}
