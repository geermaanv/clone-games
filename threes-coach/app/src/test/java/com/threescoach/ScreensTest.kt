package com.threescoach

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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

    private val middle = "2023004226113431"
    private val ended = "2413325442425653"
    private val detail = "El 24 deja la esquina."
    private val move = Move(1, 1, 37, middle, Dir.RIGHT, 0, 1, Dir.LEFT, 2140f, 0.18f, Reason.CORNER, detail)
    private fun game(id: Long, score: Int) = Game(id, 1_790_000_000_000 + id * 600_000, ended, "", score, true, 84, 61, 14, 9)

    /** Guarda la captura en build/screenshots para revisarla a ojo. */
    private fun show(name: String, content: @Composable () -> Unit) {
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            CoachTheme(content)
        }
        rule.waitForIdle()
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        rule.runOnUiThread {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun playSwipeAndWarning() {
        val moves = ArrayList<Dir>()
        val warning = Verdict(listOf(12000f, 9860f, null, null), Dir.LEFT, Dir.RIGHT, Reason.CORNER, detail)
        show("play") {
            PlayScreen(Play(game(1, 0), Rules.decode(middle)), warning, true, true, { moves += it }, {}, {}, {}, {}, {})
        }
        rule.onNode(hasContentDescription("Tablero", substring = true)).performTouchInput { swipeRight() }
        assertEquals(listOf(Dir.RIGHT), moves)
    }

    @Test
    fun gameOver() {
        var reviewed = 0L
        show("over") {
            PlayScreen(Play(game(7, 207), Rules.decode(ended), over = true, highScore = 450), null, true, true, {}, {}, {}, { reviewed = it }, {}, {})
        }
        rule.onNodeWithText("Ver mis errores").performClick()
        assertEquals(7L, reviewed)
    }

    @Test
    fun progress() = show("progress") {
        val habits = listOf(Habit(Reason.CORNER, 23, 41), Habit(Reason.PAIRS, 31, 33), Habit(Reason.TRAPPED, 9, 26))
        ProgressScreen(Progress((12L downTo 1).map { game(it, 207 + it.toInt() * 40) }, habits, 10), null, {}, {}, {}, {})
    }

    @Test
    fun replay() {
        var index = -1
        show("replay") { ReplayScreen(Replay(game(1, 345), listOf(move.copy(loss = 0f, reason = null), move, move), 1), {}, { index = it }) }
        rule.onNodeWithText("Error ›").performClick()
        assertEquals(2, index)
    }

    @Test
    fun practice() = show("practice") { PracticeScreen(Practice(listOf(move)), {}, {}, {}) }
}
