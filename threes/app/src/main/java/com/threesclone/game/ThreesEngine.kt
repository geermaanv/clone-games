package com.threesclone.game

import kotlin.math.pow
import kotlin.random.Random

enum class Direction(val dx: Int, val dy: Int) {
    LEFT(-1, 0),
    RIGHT(1, 0),
    UP(0, -1),
    DOWN(0, 1),
}

data class Tile(
    val id: Long,
    val value: Int,
)

data class NextCard(
    val actualValue: Int,
    val isBonus: Boolean,
    val hintValues: List<Int>,
)

data class MovePlan(
    val direction: Direction,
    val movingTileIds: Set<Long>,
    val mergingTargetIds: Set<Long>,
    val shiftedLineIndices: List<Int>,
) {
    val canMove: Boolean get() = movingTileIds.isNotEmpty()
}

data class MoveOutcome(
    val moved: Boolean,
    val maxMergedValue: Int,
    val unlockedNewBestTile: Boolean,
    val spawnedRow: Int,
    val spawnedCol: Int,
    val spawnedTileId: Long,
    val mergedTileIds: Set<Long>,
    val isGameOver: Boolean,
)

class ThreesEngine(
    initialHighScore: Int = 0,
    initialBestTile: Int = 3,
) {
    companion object {
        const val SIZE = 4

        fun canMerge(a: Int, b: Int): Boolean {
            if ((a == 1 && b == 2) || (a == 2 && b == 1)) return true
            if (a >= 3 && a == b) return true
            return false
        }

        fun tileScore(value: Int): Int {
            if (value < 3) return 0
            var k = 0
            var v = value / 3
            while (v > 1) {
                v /= 2
                k++
            }
            return 3.0.pow(k + 1).toInt()
        }
    }

    val grid: Array<Array<Tile?>> = Array(SIZE) { arrayOfNulls(SIZE) }
    var nextCard: NextCard = NextCard(1, false, listOf(1))
        private set
    var isGameOver: Boolean = false
        private set
    var highScore: Int = initialHighScore
        private set
    var bestTileEver: Int = initialBestTile
        private set
    var highestTileThisRun: Int = 3
        private set
    var moveCount: Int = 0
        private set

    private var nextTileId: Long = 1L
    private val deck = ArrayDeque<Int>()

    init {
        newGame()
    }

    fun newGame() {
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                grid[r][c] = null
            }
        }
        deck.clear()
        refillDeck()
        isGameOver = false
        highestTileThisRun = 3
        moveCount = 0

        // Authentic Threes! starting board: 9 tiles drawn from the 12-card deck
        val positions = (0 until SIZE * SIZE).shuffled()
        for (i in 0 until 9) {
            val pos = positions[i]
            val r = pos / SIZE
            val c = pos % SIZE
            val value = drawFromDeck()
            grid[r][c] = Tile(id = nextTileId++, value = value)
        }
        nextCard = drawNextCard()
        updateRunHighTile()
    }

    fun currentScore(): Int {
        var total = 0
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                val t = grid[r][c] ?: continue
                total += tileScore(t.value)
            }
        }
        return total
    }

    fun maxTileOnBoard(): Int {
        var maxV = 0
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                val v = grid[r][c]?.value ?: 0
                if (v > maxV) maxV = v
            }
        }
        return maxV
    }

    fun computeMovePlan(dir: Direction): MovePlan {
        val movingIds = HashSet<Long>()
        val mergingTargets = HashSet<Long>()
        val shiftedLines = ArrayList<Int>(SIZE)

        for (lineIdx in 0 until SIZE) {
            val coords = lineCoords(dir, lineIdx)
            val line = Array(SIZE) { idx ->
                val (r, c) = coords[idx]
                grid[r][c]
            }

            var lineMoved = false
            for (i in 0 until SIZE - 1) {
                val curr = line[i]
                val next = line[i + 1]
                if (curr == null && next != null) {
                    movingIds.add(next.id)
                    line[i] = next
                    line[i + 1] = null
                    lineMoved = true
                } else if (curr != null && next != null && canMerge(curr.value, next.value)) {
                    movingIds.add(next.id)
                    mergingTargets.add(curr.id)
                    line[i] = Tile(curr.id, curr.value + next.value)
                    line[i + 1] = null
                    lineMoved = true
                }
            }
            if (lineMoved) {
                shiftedLines.add(lineIdx)
            }
        }

        return MovePlan(
            direction = dir,
            movingTileIds = movingIds,
            mergingTargetIds = mergingTargets,
            shiftedLineIndices = shiftedLines,
        )
    }

    fun applyMove(dir: Direction): MoveOutcome {
        if (isGameOver) {
            return MoveOutcome(false, 0, false, -1, -1, -1L, emptySet(), true)
        }

        val shiftedLines = ArrayList<Int>(SIZE)
        val mergedIds = HashSet<Long>()
        var maxMerged = 0

        for (lineIdx in 0 until SIZE) {
            val coords = lineCoords(dir, lineIdx)
            var lineMoved = false

            for (i in 0 until SIZE - 1) {
                val (r0, c0) = coords[i]
                val (r1, c1) = coords[i + 1]
                val curr = grid[r0][c0]
                val next = grid[r1][c1]

                if (curr == null && next != null) {
                    grid[r0][c0] = next
                    grid[r1][c1] = null
                    lineMoved = true
                } else if (curr != null && next != null && canMerge(curr.value, next.value)) {
                    val newVal = curr.value + next.value
                    val mergedTile = Tile(id = nextTileId++, value = newVal)
                    grid[r0][c0] = mergedTile
                    grid[r1][c1] = null
                    mergedIds.add(mergedTile.id)
                    if (newVal > maxMerged) maxMerged = newVal
                    lineMoved = true
                }
            }

            if (lineMoved) {
                shiftedLines.add(lineIdx)
            }
        }

        if (shiftedLines.isEmpty()) {
            return MoveOutcome(false, 0, false, -1, -1, -1L, emptySet(), isGameOver)
        }

        moveCount++

        // Spawn nextCard at the trailing edge of ONE randomly chosen shifted line
        val spawnLine = shiftedLines[Random.nextInt(shiftedLines.size)]
        val trailingCoord = lineCoords(dir, spawnLine)[SIZE - 1]
        val spawnedTile = Tile(id = nextTileId++, value = nextCard.actualValue)
        grid[trailingCoord.first][trailingCoord.second] = spawnedTile

        val unlockedNew = updateRunHighTile()
        nextCard = drawNextCard()

        // Check if any move remains
        isGameOver = !hasAnyValidMove()
        val scoreNow = currentScore()
        if (scoreNow > highScore) highScore = scoreNow

        return MoveOutcome(
            moved = true,
            maxMergedValue = maxMerged,
            unlockedNewBestTile = unlockedNew,
            spawnedRow = trailingCoord.first,
            spawnedCol = trailingCoord.second,
            spawnedTileId = spawnedTile.id,
            mergedTileIds = mergedIds,
            isGameOver = isGameOver,
        )
    }

    fun hasAnyValidMove(): Boolean {
        for (dir in Direction.entries) {
            if (computeMovePlan(dir).canMove) return true
        }
        return false
    }

    // Simple persistence string: "v0,v1,...,v15|deck0,deck1...|nextVal|isBonus|hints|moveCount"
    fun serialize(): String {
        val boardVals = ArrayList<Int>(16)
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                boardVals.add(grid[r][c]?.value ?: 0)
            }
        }
        val deckStr = deck.joinToString(",")
        val hintsStr = nextCard.hintValues.joinToString(",")
        return listOf(
            boardVals.joinToString(","),
            deckStr,
            nextCard.actualValue.toString(),
            if (nextCard.isBonus) "1" else "0",
            hintsStr,
            moveCount.toString(),
            highestTileThisRun.toString(),
        ).joinToString("|")
    }

    fun restore(serialized: String): Boolean {
        return runCatching {
            val parts = serialized.split("|")
            if (parts.size < 7) return false
            val vals = parts[0].split(",").map { it.toInt() }
            if (vals.size != 16) return false
            for (i in 0 until 16) {
                val v = vals[i]
                grid[i / SIZE][i % SIZE] = if (v > 0) Tile(nextTileId++, v) else null
            }
            deck.clear()
            if (parts[1].isNotBlank()) {
                parts[1].split(",").forEach { deck.addLast(it.toInt()) }
            } else {
                refillDeck()
            }
            val nextVal = parts[2].toInt()
            val isBonus = parts[3] == "1"
            val hints = parts[4].split(",").filter { it.isNotBlank() }.map { it.toInt() }
            nextCard = NextCard(nextVal, isBonus, hints.ifEmpty { listOf(nextVal) })
            moveCount = parts[5].toInt()
            highestTileThisRun = parts[6].toInt()
            isGameOver = !hasAnyValidMove()
            true
        }.getOrDefault(false)
    }

    private fun updateRunHighTile(): Boolean {
        val maxNow = maxTileOnBoard()
        var unlocked = false
        if (maxNow > highestTileThisRun) {
            highestTileThisRun = maxNow
            unlocked = maxNow >= 6
        }
        if (maxNow > bestTileEver) {
            bestTileEver = maxNow
        }
        return unlocked
    }

    private fun lineCoords(dir: Direction, lineIdx: Int): List<Pair<Int, Int>> = when (dir) {
        Direction.LEFT -> List(SIZE) { col -> lineIdx to col }
        Direction.RIGHT -> List(SIZE) { i -> lineIdx to (SIZE - 1 - i) }
        Direction.UP -> List(SIZE) { row -> row to lineIdx }
        Direction.DOWN -> List(SIZE) { i -> (SIZE - 1 - i) to lineIdx }
    }

    private fun refillDeck() {
        val fresh = mutableListOf(1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3)
        fresh.shuffle()
        fresh.forEach { deck.addLast(it) }
    }

    private fun drawFromDeck(): Int {
        if (deck.isEmpty()) refillDeck()
        return deck.removeFirst()
    }

    private fun drawNextCard(): NextCard {
        val maxTile = maxTileOnBoard()
        // Authentic Threes! bonus card rule: when maxTile >= 48, 1/21 chance to draw a bonus card (6..maxTile/8)
        if (maxTile >= 48 && Random.nextInt(21) == 0) {
            val candidates = ArrayList<Int>()
            var v = 6
            while (v <= maxTile / 8) {
                candidates.add(v)
                v *= 2
            }
            if (candidates.isNotEmpty()) {
                val chosen = candidates[Random.nextInt(candidates.size)]
                // Show up to 3 neighboring bonus hints (classic Threes! "+" mystery card)
                val hints = if (candidates.size <= 3) {
                    candidates
                } else {
                    val idx = candidates.indexOf(chosen)
                    val start = (idx - 1).coerceIn(0, candidates.size - 3)
                    candidates.subList(start, start + 3)
                }
                return NextCard(actualValue = chosen, isBonus = true, hintValues = hints)
            }
        }
        val v = drawFromDeck()
        return NextCard(actualValue = v, isBonus = false, hintValues = listOf(v))
    }
}
