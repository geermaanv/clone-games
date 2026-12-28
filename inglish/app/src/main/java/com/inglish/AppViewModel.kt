package com.inglish

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data object Talk : Screen
    data class Summary(val sessionId: Long) : Screen
    data object Review : Screen
    data object Settings : Screen
}

enum class ReviewPhase { PROMPT, LISTENING, EVALUATING, RESULT, FINISHED }

data class ReviewState(
    val cards: List<Card> = emptyList(),
    val index: Int = 0,
    val phase: ReviewPhase = ReviewPhase.PROMPT,
    val evaluation: Evaluation? = null,
    val problem: String? = null,
    /** Segundos para aceptar la calificación propuesta; null = espera al usuario. */
    val countdown: Int? = null,
) {
    val card get() = cards.getOrNull(index)
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val settings = Settings(app)
    private val store = Store(app)
    private val fsrs = Fsrs()
    private val speaker = Speaker(app)

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var dueCount by mutableStateOf(0)
        private set
    var pending by mutableStateOf<Session?>(null)
        private set
    var analyzing by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var summary by mutableStateOf<Pair<Session, List<Card>>?>(null)
        private set
    var review by mutableStateOf(ReviewState())
        private set

    /** Tema elegido en el inicio, para la charla que sigue al repaso. */
    var nextTopic = ""
        private set

    private var reviewJob: Job? = null
    @Volatile private var stopListening = false

    init {
        if (TalkService.talk.value.phase == TalkPhase.IDLE) store.recoverInterrupted() else screen = Screen.Talk
        refresh()
        viewModelScope.launch {
            TalkService.talk.collect { talk ->
                when (talk.phase) {
                    TalkPhase.FINISHED -> {
                        message = talk.error
                        TalkService.reset()
                        talk.sessionId?.let(::openSummary)
                    }
                    TalkPhase.ERROR -> {
                        message = talk.error
                        TalkService.reset()
                        home()
                    }
                    else -> Unit
                }
            }
        }
    }

    fun refresh() {
        dueCount = store.dueCards(System.currentTimeMillis()).size
        pending = store.pendingSession()
    }

    fun home() {
        cancelReview()
        speaker.stop()
        refresh()
        screen = Screen.Home
    }

    fun openSettings() {
        screen = Screen.Settings
    }

    fun startTalk(topic: String) {
        cancelReview()
        speaker.stop()
        message = null
        screen = Screen.Talk
        TalkService.start(getApplication(), topic)
    }

    // Resumen

    private fun openSummary(sessionId: Long) {
        val session = store.session(sessionId) ?: return home()
        summary = session to store.cardsOf(sessionId)
        screen = Screen.Summary(sessionId)
    }

    fun setActive(card: Card, active: Boolean) {
        store.setActive(card.id, active)
        summary = summary?.let { (s, _) -> s to store.cardsOf(s.id) }
    }

    fun say(text: String) {
        viewModelScope.launch {
            if (!speaker.speak(text, Speaker.ENGLISH)) message = "Falta la voz en inglés del sistema"
        }
    }

    fun retryAnalysis() {
        val session = pending ?: return
        val key = settings.apiKey ?: return openSettings()
        if (analyzing) return
        analyzing = true
        viewModelScope.launch {
            try {
                analyzeSession(store, key, session.id)
                openSummary(session.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Análisis pendiente: ${e.message}"
            } finally {
                analyzing = false
                refresh()
            }
        }
    }

    // Repaso

    fun startReview(topic: String) {
        nextTopic = topic
        message = null
        review = ReviewState(store.dueCards(System.currentTimeMillis()))
        screen = Screen.Review
        ask()
    }

    private fun ask() {
        reviewJob?.cancel()
        val card = review.card
        if (card == null) {
            review = review.copy(phase = ReviewPhase.FINISHED)
            return
        }
        stopListening = false
        reviewJob = viewModelScope.launch {
            review = review.copy(phase = ReviewPhase.PROMPT, evaluation = null, problem = null, countdown = null)
            speaker.speak(card.promptEs, Speaker.SPANISH)
            review = review.copy(phase = ReviewPhase.LISTENING)
            val evaluation = try {
                val pcm = recordAnswer { stopListening }
                if (pcm == null) return@launch showResult(card, null, "No se escuchó ninguna respuesta")
                review = review.copy(phase = ReviewPhase.EVALUATING)
                val key = settings.apiKey ?: error("Falta la API key de Gemini")
                GeminiApi(key).evaluate(pcm, card)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch showResult(card, null, e.message ?: "No se pudo evaluar")
            }
            showResult(card, evaluation, null)
        }
    }

    private suspend fun showResult(card: Card, evaluation: Evaluation?, problem: String?) {
        review = review.copy(phase = ReviewPhase.RESULT, evaluation = evaluation, problem = problem)
        if (evaluation != null) speaker.speak(evaluation.feedbackEs, Speaker.SPANISH)
        speaker.speak(card.targetEn, Speaker.ENGLISH)
        // Sin evaluación no hay nada que aceptar: califica el usuario.
        if (evaluation == null || !settings.handsFree) return
        for (left in 5 downTo 1) {
            review = review.copy(countdown = left)
            delay(1_000)
        }
        rate(evaluation.rating)
    }

    fun stopListening() {
        stopListening = true
    }

    fun retryAnswer() = ask()

    fun rate(rating: Rating) {
        val card = review.card ?: return
        if (review.phase != ReviewPhase.RESULT) return
        val now = System.currentTimeMillis()
        store.saveReview(
            card, fsrs.review(card.memory, rating, now), rating,
            review.evaluation?.rating, review.evaluation?.transcript, now,
        )
        speaker.stop()
        review = review.copy(index = review.index + 1, phase = ReviewPhase.PROMPT)
        ask()
    }

    fun holdCountdown() {
        if (review.phase != ReviewPhase.RESULT) return
        reviewJob?.cancel()
        speaker.stop()
        review = review.copy(countdown = null)
    }

    private fun cancelReview() {
        reviewJob?.cancel()
        reviewJob = null
    }

    /** El micrófono del repaso solo funciona con la app visible. */
    fun onBackground() {
        if (screen == Screen.Review && review.phase != ReviewPhase.FINISHED) home()
    }

    // Backup

    fun export(uri: Uri) = backup("Backup guardado") {
        val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt") ?: error("No se pudo abrir el archivo")
        out.use { store.export(it) }
    }

    fun import(uri: Uri) = backup("Backup restaurado") {
        val input = getApplication<Application>().contentResolver.openInputStream(uri) ?: error("No se pudo abrir el archivo")
        input.use { store.import(it) }
    }

    private fun backup(success: String, action: () -> Unit) {
        viewModelScope.launch {
            message = try {
                withContext(Dispatchers.IO) { action() }
                success
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "Falló la operación"
            }
            refresh()
        }
    }

    override fun onCleared() {
        speaker.shutdown()
        store.close()
    }
}
