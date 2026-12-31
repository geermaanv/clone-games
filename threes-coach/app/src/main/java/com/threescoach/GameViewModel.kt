package com.threescoach

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Play : Screen
    data object Progress : Screen
    data object Replay : Screen
    data object Practice : Screen
}

/** Última jugada, para animarla desde el tablero `before`. `serial` distingue dos iguales seguidas. */
class Step(val before: IntArray, val dir: Dir, val cell: Int, val serial: Int)

data class Play(
    val game: Game, val board: IntArray, val step: Step? = null, val over: Boolean = false, val highScore: Int = 0,
)

data class Replay(val game: Game, val moves: List<Move>, val index: Int) {
    val move get() = moves[index]
}

data class Practice(val moves: List<Move>, val index: Int = 0, val verdict: Verdict? = null) {
    val move get() = moves.getOrNull(index)
}

data class Progress(val games: List<Game>, val habits: List<Habit>, val pending: Int, val blindSpot: BlindSpot? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    // Un solo hilo: las escrituras y el análisis salen en el orden de las jugadas.
    private val worker: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val coach by lazy { Coach(Evaluator(app.assets.open("coach.bin"))) }

    var screen by mutableStateOf<Screen>(Screen.Play)
        private set
    var play by mutableStateOf<Play?>(null)
        private set
    /** Último error grave, si los avisos están activados. */
    var warning by mutableStateOf<Verdict?>(null)
        private set
    var warnings by mutableStateOf(prefs.getBoolean("warnings", true))
        private set
    var sound by mutableStateOf(prefs.getBoolean("sound", true))
        private set
    var music by mutableStateOf(prefs.getBoolean("music", false))
        private set
    var progress by mutableStateOf<Progress?>(null)
        private set
    var replay by mutableStateOf<Replay?>(null)
        private set
    var practice by mutableStateOf<Practice?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    private val dealer = Dealer()
    private var serial = 0

    init {
        launchWork {
            val open = store.openGame()
            val high = store.highScore()
            withContext(Dispatchers.Main) {
                if (open != null) {
                    play = Play(open, Rules.decode(open.board), highScore = high)
                }
            }
            if (open == null) startGame()
            // Jugadas que quedaron sin analizar porque se cerró la app.
            store.unanalyzed().forEach { store.saveVerdict(it.id, coach.judge(Rules.decode(it.board), it.dir)) }
        }
    }

    private fun launchWork(block: suspend CoroutineScope.() -> Unit) = viewModelScope.launch(worker, block = block)

    private suspend fun startGame() {
        val board = dealer.deal()
        val game = store.newGame(board, System.currentTimeMillis())
        val high = store.highScore()
        withContext(Dispatchers.Main) {
            warning = null
            play = Play(game, board, highScore = high)
            screen = Screen.Play
        }
    }

    fun newGame() {
        val current = play ?: return
        play = null
        launchWork {
            if (!current.over) store.abandon(current.game.id)
            startGame()
        }
    }

    /** Devuelve el rango más alto que se formó, 0 si no hubo uniones, o null si no se podía. */
    fun move(dir: Dir): Int? {
        val now = play ?: return null
        val slide = Rules.slide(now.board, dir)
        if (now.over || !slide.possible) return null
        val card = dealer.next(now.board)
        val cell = dealer.entry(slide, dir)
        val board = slide.board.copyOf().also { it[cell] = card }
        val number = now.game.moves + 1
        val over = Rules.over(board)
        warning = null
        play = now.copy(
            game = now.game.copy(moves = number, score = Rules.score(board)), board = board,
            step = Step(now.board, dir, cell, ++serial), over = over, highScore = maxOf(now.highScore, Rules.score(board)),
        )
        launchWork {
            val id = store.addMove(now.game.id, number, now.board, dir, cell, card, board)
            val verdict = coach.judge(now.board, dir)
            store.saveVerdict(id, verdict)
            if (warnings && verdict.severity == Severity.BLUNDER) withContext(Dispatchers.Main) {
                // Si ya jugó otra carta, el aviso llegaría tarde y confundiría.
                if (play?.game?.id == now.game.id && play?.game?.moves == number) warning = verdict
            }
        }
        return slide.merges.maxOfOrNull { slide.board[it] } ?: 0
    }

    fun toggleWarnings() {
        warnings = !warnings
        warning = null
        prefs.edit().putBoolean("warnings", warnings).apply()
    }

    fun toggleSound() {
        sound = !sound
        prefs.edit().putBoolean("sound", sound).apply()
    }

    fun toggleMusic() {
        music = !music
        prefs.edit().putBoolean("music", music).apply()
    }

    fun back() {
        when (screen) {
            Screen.Replay, Screen.Practice -> openProgress()
            else -> screen = Screen.Play
        }
    }

    fun openProgress() {
        launchWork {
            val data = Progress(store.finished(), store.habits(), store.toPractice().size, store.blindSpot())
            withContext(Dispatchers.Main) {
                progress = data
                message = null
                screen = Screen.Progress
            }
        }
    }

    /** Abre la partida en su error más caro. */
    fun openReplay(gameId: Long) {
        launchWork {
            val game = store.game(gameId) ?: return@launchWork
            val moves = store.moves(gameId)
            if (moves.isEmpty()) return@launchWork
            val worst = moves.indices.maxBy { moves[it].loss }
            withContext(Dispatchers.Main) {
                replay = Replay(game, moves, worst)
                screen = Screen.Replay
            }
        }
    }

    fun seek(index: Int) {
        replay = replay?.let { it.copy(index = index.coerceIn(it.moves.indices)) }
    }

    fun openPractice() {
        launchWork {
            val moves = store.toPractice()
            withContext(Dispatchers.Main) {
                practice = Practice(moves)
                screen = Screen.Practice
            }
        }
    }

    fun answer(dir: Dir) {
        val current = practice ?: return
        val move = current.move ?: return
        if (current.verdict != null) return
        launchWork {
            val verdict = coach.judge(Rules.decode(move.board), dir)
            if (verdict.severity == Severity.GOOD) store.solved(move.board)
            withContext(Dispatchers.Main) { if (practice == current) practice = current.copy(verdict = verdict) }
        }
    }

    fun nextPractice() {
        practice = practice?.let { it.copy(index = it.index + 1, verdict = null) }
    }

    fun export(uri: Uri) {
        launchWork {
            val result = runCatching {
                val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt") ?: error("No se pudo abrir el archivo")
                out.bufferedWriter().use(store::exportCsv)
            }
            withContext(Dispatchers.Main) {
                message = result.fold({ "Registro exportado" }, { "No se pudo exportar: ${it.message}" })
            }
        }
    }
}
