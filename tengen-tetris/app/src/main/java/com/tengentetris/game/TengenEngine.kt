package com.tengentetris.game

import com.tengentetris.audio.MusicTrack
import com.tengentetris.audio.NesAudioEngine
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

enum class PieceType { I, J, L, O, S, T, Z }

enum class GamePhase { MENU, PLAYING, LINE_CLEAR, PAUSED, GAMEOVER }

enum class InputAction { LEFT, RIGHT, DOWN, UP, ROTATE_CW, ROTATE_CCW, START, SELECT }

enum class HapticCue { TICK, ROTATE, LOCK, TETRIS, GAMEOVER }

data class ActivePiece(
    val type: PieceType,
    var rot: Int,
    var x: Int,
    var y: Int,
)

data class MenuOptions(
    var cursor: Int = 0,
    var startLevel: Int = 0,
    var handicap: Int = 0,
    var musicIndex: Int = 0,
    var showNext: Boolean = true,
) {
    val track: MusicTrack
        get() = MusicTrack.entries[musicIndex]
}

object TengenShapes {
    // Atari / Tengen Rotation System (top-left anchored bounding boxes, flat-side up spawn)
    val shapes: Map<PieceType, Array<Array<IntArray>>> = mapOf(
        PieceType.I to arrayOf(
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(2, 0), intArrayOf(3, 0)),
            arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, 2), intArrayOf(1, 3)),
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(2, 0), intArrayOf(3, 0)),
            arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, 2), intArrayOf(1, 3)),
        ),
        PieceType.O to arrayOf(
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1)),
        ),
        PieceType.T to arrayOf(
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(2, 0), intArrayOf(1, 1)),
            arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(1, 2)),
            arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(2, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(0, 2)),
        ),
        PieceType.S to arrayOf(
            arrayOf(intArrayOf(1, 0), intArrayOf(2, 0), intArrayOf(0, 1), intArrayOf(1, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(1, 2)),
            arrayOf(intArrayOf(1, 0), intArrayOf(2, 0), intArrayOf(0, 1), intArrayOf(1, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(1, 2)),
        ),
        PieceType.Z to arrayOf(
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(2, 1)),
            arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(0, 2)),
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(2, 1)),
            arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(0, 2)),
        ),
        PieceType.J to arrayOf(
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(2, 0), intArrayOf(2, 1)),
            arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 2), intArrayOf(1, 2)),
            arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(2, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(0, 2)),
        ),
        PieceType.L to arrayOf(
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(2, 0), intArrayOf(0, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, 2)),
            arrayOf(intArrayOf(2, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(2, 1)),
            arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(0, 2), intArrayOf(1, 2)),
        ),
    )
}

class TengenEngine(
    private val audio: NesAudioEngine,
    initialHighScore: Int,
    private val onSaveHighScore: (Int) -> Unit,
    private val onHaptic: (HapticCue) -> Unit,
) {
    companion object {
        const val COLS = 10
        const val ROWS = 20
        private const val DAS_DELAY = 15
        private const val DAS_REPEAT = 4

        private val GRAVITY_FRAMES = intArrayOf(
            48, 43, 38, 33, 28, 23, 18, 13, 8, 6,
            5, 5, 5, 4, 4, 4, 3, 3, 3, 2,
        )
    }

    var phase: GamePhase = GamePhase.MENU
        private set
    val menu = MenuOptions()

    val board: Array<Array<PieceType?>> = Array(ROWS) { arrayOfNulls(COLS) }
    var currentPiece: ActivePiece? = null
        private set
    var nextPieceType: PieceType = PieceType.T
        private set

    var score: Int = 0
        private set
    var highScore: Int = initialHighScore
        private set
    var lines: Int = 0
        private set
    var level: Int = 0
        private set

    var lineClearRows: List<Int> = emptyList()
        private set
    var lineClearTimer: Int = 0
        private set
    var flashTimer: Int = 0
        private set
    var popupText: String = ""
        private set
    var popupTimer: Int = 0
        private set
    var animTick: Int = 0
        private set
    var gameOverCurtain: Int = 0
        private set

    private var nextLevelThreshold = 30
    private var lastPieceType: PieceType? = null
    private var softDropPoints = 0
    private var gravityTimer = 0

    private var leftHeld = false
    private var rightHeld = false
    private var downHeld = false
    private var dasDir = 0
    private var dasCounter = 0

    fun pauseIfPlaying() {
        if (phase == GamePhase.PLAYING) {
            phase = GamePhase.PAUSED
            audio.stopMusic()
            clearHeldInputs()
        }
    }

    fun clearHeldInputs() {
        leftHeld = false
        rightHeld = false
        downHeld = false
        dasDir = 0
        dasCounter = 0
    }

    fun stepFrame() {
        animTick++
        if (flashTimer > 0) flashTimer--
        if (popupTimer > 0) popupTimer--

        when (phase) {
            GamePhase.LINE_CLEAR -> {
                lineClearTimer--
                if (lineClearTimer <= 0) {
                    finishLineClear()
                }
            }
            GamePhase.GAMEOVER -> {
                if (gameOverCurtain < ROWS && animTick % 2 == 0) {
                    gameOverCurtain++
                }
            }
            GamePhase.PLAYING -> {
                val piece = currentPiece ?: return
                if (dasDir != 0) {
                    dasCounter++
                    if (dasCounter >= DAS_DELAY && (dasCounter - DAS_DELAY) % DAS_REPEAT == 0) {
                        if (tryMove(dasDir, 0)) {
                            audio.sfxMove()
                        }
                    }
                }

                val framesPerDrop = if (downHeld) {
                    2
                } else {
                    GRAVITY_FRAMES[min(level, GRAVITY_FRAMES.lastIndex)]
                }

                gravityTimer++
                if (gravityTimer >= framesPerDrop) {
                    gravityTimer = 0
                    if (tryMove(0, 1)) {
                        if (downHeld) softDropPoints++
                    } else {
                        lockPiece(piece)
                    }
                }
            }
            else -> Unit
        }
    }

    fun onMenuTapRow(rowIndex: Int) {
        if (phase != GamePhase.MENU) return
        if (rowIndex !in 0..4) return
        menu.cursor = rowIndex
        if (rowIndex == 4) {
            audio.sfxMenuSelect()
            onHaptic(HapticCue.LOCK)
            startNewGame()
        } else {
            handleMenuAction(InputAction.RIGHT)
        }
    }

    fun pressAction(action: InputAction) {
        when (phase) {
            GamePhase.MENU -> handleMenuAction(action)
            GamePhase.GAMEOVER -> {
                if (gameOverCurtain < ROWS) return
                when (action) {
                    InputAction.START, InputAction.ROTATE_CW -> {
                        audio.sfxMenuSelect()
                        onHaptic(HapticCue.LOCK)
                        startNewGame()
                    }
                    InputAction.SELECT, InputAction.ROTATE_CCW -> {
                        audio.sfxMenuMove()
                        phase = GamePhase.MENU
                    }
                    else -> Unit
                }
            }
            GamePhase.PAUSED -> {
                when (action) {
                    InputAction.START -> {
                        phase = GamePhase.PLAYING
                        audio.sfxMenuSelect()
                        audio.startMusic(menu.track)
                    }
                    InputAction.SELECT -> {
                        audio.stopMusic()
                        audio.sfxMenuMove()
                        phase = GamePhase.MENU
                    }
                    else -> Unit
                }
            }
            GamePhase.LINE_CLEAR -> {
                if (action == InputAction.SELECT) {
                    menu.showNext = !menu.showNext
                    audio.sfxMenuMove()
                }
            }
            GamePhase.PLAYING -> {
                when (action) {
                    InputAction.START -> {
                        phase = GamePhase.PAUSED
                        audio.stopMusic()
                        audio.sfxMenuMove()
                        clearHeldInputs()
                    }
                    InputAction.SELECT -> {
                        menu.showNext = !menu.showNext
                        audio.sfxMenuMove()
                        onHaptic(HapticCue.TICK)
                    }
                    InputAction.LEFT -> {
                        leftHeld = true
                        dasDir = -1
                        dasCounter = 0
                        if (tryMove(-1, 0)) {
                            audio.sfxMove()
                            onHaptic(HapticCue.TICK)
                        }
                    }
                    InputAction.RIGHT -> {
                        rightHeld = true
                        dasDir = 1
                        dasCounter = 0
                        if (tryMove(1, 0)) {
                            audio.sfxMove()
                            onHaptic(HapticCue.TICK)
                        }
                    }
                    InputAction.DOWN -> {
                        downHeld = true
                        gravityTimer = 0
                        if (tryMove(0, 1)) {
                            softDropPoints++
                        } else {
                            currentPiece?.let { lockPiece(it) }
                        }
                    }
                    InputAction.ROTATE_CW -> tryRotate(1)
                    InputAction.ROTATE_CCW -> tryRotate(-1)
                    InputAction.UP -> Unit
                }
            }
        }
    }

    fun releaseAction(action: InputAction) {
        when (action) {
            InputAction.LEFT -> {
                leftHeld = false
                dasDir = if (rightHeld) 1 else 0
                dasCounter = 0
            }
            InputAction.RIGHT -> {
                rightHeld = false
                dasDir = if (leftHeld) -1 else 0
                dasCounter = 0
            }
            InputAction.DOWN -> downHeld = false
            else -> Unit
        }
    }

    private fun handleMenuAction(action: InputAction) {
        when (action) {
            InputAction.UP -> {
                menu.cursor = (menu.cursor + 4) % 5
                audio.sfxMenuMove()
                onHaptic(HapticCue.TICK)
            }
            InputAction.DOWN -> {
                menu.cursor = (menu.cursor + 1) % 5
                audio.sfxMenuMove()
                onHaptic(HapticCue.TICK)
            }
            InputAction.LEFT, InputAction.RIGHT -> {
                val delta = if (action == InputAction.RIGHT) 1 else -1
                when (menu.cursor) {
                    0 -> menu.startLevel = (menu.startLevel + delta + 16) % 16
                    1 -> menu.handicap = (menu.handicap + delta + 6) % 6
                    2 -> menu.musicIndex = (menu.musicIndex + delta + MusicTrack.entries.size) % MusicTrack.entries.size
                    3 -> menu.showNext = !menu.showNext
                }
                audio.sfxMenuMove()
                onHaptic(HapticCue.TICK)
            }
            InputAction.START, InputAction.ROTATE_CW, InputAction.ROTATE_CCW -> {
                if (menu.cursor == 4 || action == InputAction.START) {
                    audio.sfxMenuSelect()
                    onHaptic(HapticCue.LOCK)
                    startNewGame()
                } else {
                    handleMenuAction(InputAction.RIGHT)
                }
            }
            InputAction.SELECT -> Unit
        }
    }

    private fun startNewGame() {
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                board[r][c] = null
            }
        }
        applyHandicap(menu.handicap)

        score = 0
        lines = 0
        level = menu.startLevel
        nextLevelThreshold = 30
        lastPieceType = null
        softDropPoints = 0
        gravityTimer = 0
        lineClearRows = emptyList()
        lineClearTimer = 0
        flashTimer = 0
        popupText = ""
        popupTimer = 0
        gameOverCurtain = 0
        clearHeldInputs()

        nextPieceType = rollNextPiece()
        spawnNextPiece()

        if (phase != GamePhase.GAMEOVER) {
            phase = GamePhase.PLAYING
            audio.setTempoMultiplier(1.0 + min(0.22, level * 0.015))
            audio.startMusic(menu.track)
        }
    }

    private fun applyHandicap(rowsCount: Int) {
        if (rowsCount <= 0) return
        val types = PieceType.entries
        val totalGarbageRows = min(12, rowsCount * 2)
        for (r in ROWS - 1 downTo ROWS - totalGarbageRows) {
            var filled = 0
            for (c in 0 until COLS) {
                if (Random.nextFloat() < 0.55f) {
                    board[r][c] = types[Random.nextInt(types.size)]
                    filled++
                }
            }
            if (filled >= COLS - 1) {
                val h1 = Random.nextInt(COLS)
                val h2 = (h1 + 3) % COLS
                board[r][h1] = null
                board[r][h2] = null
            }
        }
    }

    private fun rollNextPiece(): PieceType {
        val types = PieceType.entries
        var pick = types[Random.nextInt(types.size)]
        if (pick == lastPieceType) {
            pick = types[Random.nextInt(types.size)]
        }
        lastPieceType = pick
        return pick
    }

    private fun spawnNextPiece() {
        val type = nextPieceType
        nextPieceType = rollNextPiece()
        val startX = if (type == PieceType.O) 4 else 3
        val spawned = ActivePiece(type = type, rot = 0, x = startX, y = 0)
        currentPiece = spawned
        softDropPoints = 0
        gravityTimer = 0

        if (collides(spawned, spawned.rot, spawned.x, spawned.y)) {
            triggerGameOver()
        }
    }

    private fun triggerGameOver() {
        phase = GamePhase.GAMEOVER
        gameOverCurtain = 0
        audio.stopMusic()
        audio.sfxGameOver()
        onHaptic(HapticCue.GAMEOVER)
        checkHighScore()
    }

    private fun collides(piece: ActivePiece, rot: Int, x: Int, y: Int): Boolean {
        val cells = TengenShapes.shapes.getValue(piece.type)[rot]
        for (cell in cells) {
            val cx = x + cell[0]
            val cy = y + cell[1]
            if (cx < 0 || cx >= COLS || cy >= ROWS) return true
            if (cy >= 0 && board[cy][cx] != null) return true
        }
        return false
    }

    private fun tryMove(dx: Int, dy: Int): Boolean {
        val piece = currentPiece ?: return false
        if (!collides(piece, piece.rot, piece.x + dx, piece.y + dy)) {
            piece.x += dx
            piece.y += dy
            return true
        }
        return false
    }

    private fun tryRotate(dir: Int): Boolean {
        val piece = currentPiece ?: return false
        if (piece.type == PieceType.O) return false
        val nextRot = (piece.rot + dir + 4) % 4

        if (!collides(piece, nextRot, piece.x, piece.y)) {
            piece.rot = nextRot
            audio.sfxRotate()
            onHaptic(HapticCue.ROTATE)
            return true
        }

        // Authentic Atari / Tengen 1-cell LEFT wall kick
        if (!collides(piece, nextRot, piece.x - 1, piece.y)) {
            piece.x -= 1
            piece.rot = nextRot
            audio.sfxRotate()
            onHaptic(HapticCue.ROTATE)
            return true
        }

        return false
    }

    private fun lockPiece(piece: ActivePiece) {
        val cells = TengenShapes.shapes.getValue(piece.type)[piece.rot]
        for (cell in cells) {
            val cx = piece.x + cell[0]
            val cy = piece.y + cell[1]
            if (cy in 0 until ROWS && cx in 0 until COLS) {
                board[cy][cx] = piece.type
            }
        }

        if (softDropPoints > 0) {
            score += softDropPoints
            checkHighScore()
        }

        audio.sfxLock()
        onHaptic(HapticCue.LOCK)

        val fullRows = ArrayList<Int>(4)
        for (r in 0 until ROWS) {
            var full = true
            for (c in 0 until COLS) {
                if (board[r][c] == null) {
                    full = false
                    break
                }
            }
            if (full) fullRows.add(r)
        }

        if (fullRows.isNotEmpty()) {
            lineClearRows = fullRows
            lineClearTimer = 18
            phase = GamePhase.LINE_CLEAR
            audio.sfxLineClear(fullRows.size)
            when (fullRows.size) {
                4 -> {
                    flashTimer = 18
                    popupText = "TETRIS!"
                    popupTimer = 55
                    onHaptic(HapticCue.TETRIS)
                }
                3 -> {
                    popupText = "TRIPLE"
                    popupTimer = 40
                }
                2 -> {
                    popupText = "DOUBLE"
                    popupTimer = 35
                }
            }
        } else {
            spawnNextPiece()
        }
    }

    private fun finishLineClear() {
        val count = lineClearRows.size
        val clearSet = lineClearRows.toHashSet()
        var writeRow = ROWS - 1
        for (r in ROWS - 1 downTo 0) {
            if (r !in clearSet) {
                if (writeRow != r) {
                    for (c in 0 until COLS) {
                        board[writeRow][c] = board[r][c]
                    }
                }
                writeRow--
            }
        }
        while (writeRow >= 0) {
            for (c in 0 until COLS) board[writeRow][c] = null
            writeRow--
        }

        val base = when (count) {
            1 -> 40
            2 -> 100
            3 -> 300
            else -> 1200
        }
        val nextOffMult = if (menu.showNext) 1.0 else 1.15
        score += (base * (level + 1) * nextOffMult).roundToInt()
        checkHighScore()

        lines += count
        while (lines >= nextLevelThreshold) {
            level++
            val step = if (level >= 17) 50 else 30
            nextLevelThreshold += step
            audio.sfxLevelUp()
            audio.setTempoMultiplier(1.0 + min(0.24, level * 0.015))
            popupText = "LEVEL $level"
            popupTimer = 55
        }

        lineClearRows = emptyList()
        phase = GamePhase.PLAYING
        spawnNextPiece()
    }

    private fun checkHighScore() {
        if (score > highScore) {
            highScore = score
            onSaveHighScore(highScore)
        }
    }
}
