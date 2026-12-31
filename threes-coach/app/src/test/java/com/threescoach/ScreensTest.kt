package com.threescoach

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-420dpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private val middle = "7341462030001010"
    private val ended = "2413325442425653"
    private val detail = "Para la jugada siguiente podías dejar 3 uniones listas, y dejaste 1."
    private val move = Move(1, 1, 37, middle, Dir.RIGHT, 12, 2, Dir.LEFT, 207f, 0.23f, Reason.PAIRS, detail)
    private fun game(id: Long, score: Int) = Game(id, 1_790_000_000_000 + id * 600_000, ended, score, true, 84, 61, 14, 9)

    /** Guarda la captura en build/screenshots para revisarla a ojo. */
    private fun show(name: String, content: @Composable () -> Unit) {
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            CoachTheme(content)
        }
        rule.waitForIdle()
        save(view, name)
    }

    private fun save(view: View, name: String) {
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        rule.runOnUiThread {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun playSwipe() {
        val moves = ArrayList<Dir>()
        show("play") {
            PlayScreen(Play(game(1, 0), Rules.decode(middle)), null, true, false, true, { moves += it }, {}, {}, {}, {}, {}, {}, {}, {})
        }
        rule.onNode(hasContentDescription("Tablero", substring = true)).performTouchInput { swipeRight() }
        assertEquals(listOf(Dir.RIGHT), moves)
    }

    @Test
    fun warningShowsBeforeAndAfter() {
        val clicks = ArrayList<String>()
        val before = Rules.decode(middle)
        val after = Rules.slide(before, Dir.RIGHT).board.also { it[12] = 2 }
        val warning = Verdict(listOf(900f, 693f, null, null), Dir.LEFT, Dir.RIGHT, Reason.PAIRS, detail)
        show("warning") {
            PlayScreen(
                Play(game(1, 0), after, Step(before, Dir.RIGHT, 12, 1)), warning, true, false, true,
                { clicks += "mover" }, { clicks += "deshacer" }, {}, {}, {}, { clicks += "seguir" }, {}, {}, {},
            )
        }
        rule.onNodeWithText("Entró un 2 por la izquierda.").assertExists()
        rule.onRoot().performTouchInput { swipeRight() }
        rule.onNodeWithText("Seguir así").performClick()
        rule.onNodeWithText("Deshacer y probar otra").performClick()
        assertEquals(listOf("seguir", "deshacer"), clicks)
    }

    @Test
    fun moveAnimation() {
        val before = Rules.decode("4550333210002000")
        val left = Rules.slide(before, Dir.LEFT)
        var step by mutableStateOf<Step?>(null)
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            BoardView(if (step == null) before else left.board.copyOf().also { it[11] = 1 }, step = step)
        }
        rule.mainClock.autoAdvance = false
        step = Step(before, Dir.LEFT, 11, 1)
        rule.mainClock.advanceTimeByFrame()
        for (frame in 1..6) {
            rule.mainClock.advanceTimeBy(if (frame == 1) 30 else 60)
            save(view, "move$frame")
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        save(view, "move7")
    }

    @Test
    fun gameOver() {
        var reviewed = 0L
        var undone = false
        rule.mainClock.autoAdvance = false
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            CoachTheme { PlayScreen(Play(game(7, 207), Rules.decode(ended), over = true, record = 450), null, true, true, true, {}, { undone = true }, {}, {}, { reviewed = it }, {}, {}, {}, {}) }
        }
        rule.mainClock.advanceTimeBy(2200)
        save(view, "over1")
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        save(view, "over2")
        rule.onNodeWithText("Ver mis errores").performClick()
        assertEquals(7L, reviewed)
        rule.onNodeWithText("Deshacer última jugada").performClick()
        assertEquals(true, undone)
    }

    @Test
    fun progress() = show("progress") {
        val habits = listOf(Habit(Reason.PAIRS, 31, 41), Habit(Reason.WASTE, 23, 33), Habit(Reason.ENTRY, 9, 26))
        ProgressScreen(Progress((12L downTo 1).map { game(it, 207 + it.toInt() * 40) }, habits, 10, BlindSpot(Dir.DOWN, 18, 28, 3)), null, {}, {}, {}, {})
    }

    @Test
    fun replay() {
        var index = -1
        var from = false
        show("replay") { ReplayScreen(Replay(game(1, 345), listOf(move.copy(loss = 0f, reason = null), move, move), 1), {}, { index = it }) { from = true } }
        rule.onNodeWithText("Error ›").performClick()
        assertEquals(2, index)
        rule.onNodeWithText("Jugar desde acá").performClick()
        assertEquals(true, from)
    }

    @Test
    fun practice() = show("practice") { PracticeScreen(Practice(listOf(move), entered = mapOf(1L to 3)), {}, {}, {}) }
}
