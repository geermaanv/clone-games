package com.inglish

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.inglish.ui.HomeScreen
import com.inglish.ui.InglishTheme
import com.inglish.ui.ReviewScreen
import com.inglish.ui.SettingsScreen
import com.inglish.ui.SummaryScreen
import com.inglish.ui.TalkScreen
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

    private val card = Card(
        1, 1, "error", "preposition", "Un amigo propone algo. Decile que estás de acuerdo, pero que depende del contexto.",
        "I am agree but depends of the context.", "I agree, but it depends on the context.",
        "Se dice “I agree”, sin “am”, y “depend on”.", true, Memory(0),
    )

    /** Guarda la captura en build/screenshots para revisarla a ojo. */
    private fun show(name: String, content: @Composable () -> Unit) {
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            InglishTheme(content)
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
    fun home() {
        var reviews = 0
        show("home") { HomeScreen(3, true, false, null, { reviews++ }, {}, {}, {}) }
        rule.onNodeWithText("Repaso de hoy (3)").performClick()
        assertEquals(1, reviews)
    }

    @Test
    fun talk() {
        show("talk") { TalkScreen(TalkState(TalkPhase.LISTENING, 1, 431, false, "I think…", "What makes you say that?"), {}, {}) }
        rule.onNodeWithText("Tutor: What makes you say that?").assertDoesNotExist()
        rule.onNodeWithText("Tocá la pantalla para ver el último turno").performClick()
        rule.onNodeWithText("Tutor: What makes you say that?").assertExists()
    }

    @Test
    fun summary() = show("summary") {
        SummaryScreen("Buen ritmo, con pausas al buscar conectores.", listOf(card, card.copy(id = 2, kind = "upgrade", active = false)), null, { _, _ -> }, {}, {})
    }

    @Test
    fun review() {
        var rated: Rating? = null
        val evaluation = Evaluation("I agree but it depend on the context", Rating.AGAIN, "Falta la s: “depends”.")
        show("review") { ReviewScreen(ReviewState(listOf(card), 0, ReviewPhase.RESULT, evaluation, null, 4), {}, {}, { rated = it }, {}, {}, {}) }
        rule.onNodeWithText("Bien").performClick()
        assertEquals(Rating.GOOD, rated)
    }

    @Test
    fun settings() = show("settings") { SettingsScreen(true, "tecnología, viajes", true, null, { _, _, _ -> }, {}, {}) }
}
