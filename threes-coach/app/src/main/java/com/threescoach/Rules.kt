package com.threescoach

import kotlin.random.Random

enum class Dir(val dx: Int, val dy: Int, val label: String, val arrow: String, val entrySide: String) {
    LEFT(-1, 0, "izquierda", "←", "por la derecha"),
    RIGHT(1, 0, "derecha", "→", "por la izquierda"),
    UP(0, -1, "arriba", "↑", "por abajo"),
    DOWN(0, 1, "abajo", "↓", "por arriba"),
}

/**
 * Resultado de deslizar, antes de que entre la carta nueva. `lines` marca las filas o columnas que se movieron
 * y `merged` es el rango más alto que se formó (0 si no hubo uniones).
 */
class Slide(val board: IntArray, val lines: Int, val moving: Set<Int>, val merged: Int) {
    val possible get() = lines != 0
}

/**
 * Reglas del Threes de Odd Nugget Studio: tablero 4×4 y sin aviso de la próxima carta.
 * Un tablero son 16 rangos: 0 vacío, 1, 2, 3 = carta 3, 4 = 6, 5 = 12, ... 14 = 6144.
 */
object Rules {
    /** Casillas de cada línea, desde la pared hacia la que se desliza. */
    val cells: Array<Array<IntArray>> = Array(4) { d ->
        Array(4) { line ->
            IntArray(4) { i ->
                when (Dir.entries[d]) {
                    Dir.LEFT -> line * 4 + i
                    Dir.RIGHT -> line * 4 + 3 - i
                    Dir.UP -> i * 4 + line
                    Dir.DOWN -> (3 - i) * 4 + line
                }
            }
        }
    }

    private val points = IntArray(16).also { p ->
        var v = 3
        for (rank in 3..14) { p[rank] = v; v *= 3 }
    }

    fun face(rank: Int): Int = if (rank < 3) rank else 3 shl (rank - 3)
    fun points(rank: Int): Int = points[rank]
    fun score(board: IntArray): Int = board.sumOf { points[it] }
    fun fits(a: Int, b: Int) = (a in 1..2 && b in 1..2 && a != b) || (a in 3..13 && a == b)

    fun slide(board: IntArray, dir: Dir): Slide {
        val out = board.copyOf()
        var lines = 0
        var merged = 0
        val moving = HashSet<Int>()
        for (line in 0 until 4) {
            val c = cells[dir.ordinal][line]
            for (i in 0 until 3) {
                val a = out[c[i]]
                val b = out[c[i + 1]]
                if (b == 0) continue
                if (a == 0) {
                    out[c[i]] = b
                } else if (fits(a, b)) {
                    out[c[i]] = if (a < 3) 3 else a + 1
                    merged = maxOf(merged, out[c[i]])
                } else {
                    continue
                }
                out[c[i + 1]] = 0
                lines = lines or (1 shl line)
                moving += c[i + 1]
            }
        }
        return Slide(out, lines, moving, merged)
    }

    fun over(board: IntArray) = Dir.entries.none { slide(board, it).possible }

    fun encode(board: IntArray) = board.joinToString("") { it.toString(16) }
    fun decode(text: String): IntArray {
        require(text.length == 16) { "Tablero inválido" }
        return IntArray(16) { text[it].digitToInt(16) }
    }
}

/** Mazo de 12 cartas (cuatro 1, cuatro 2, cuatro 3) y, con 48 o más en juego, 1 de cada 21 es especial. */
class Deck(cards: List<Int> = emptyList(), private val random: Random = Random.Default) {
    private val cards = ArrayDeque(cards)

    fun next(board: IntArray): Int {
        val top = board.max()
        return if (top >= 7 && random.nextInt(21) == 0) 4 + random.nextInt(top - 6) else draw()
    }

    private fun draw(): Int {
        if (cards.isEmpty()) cards += listOf(1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3).shuffled(random)
        return cards.removeFirst()
    }

    /** La partida empieza solo con un 1 y un 2, en casillas al azar. */
    fun deal(): IntArray = IntArray(16).also { board ->
        val (one, two) = (0 until 16).shuffled(random)
        board[one] = 1
        board[two] = 2
    }

    /** Casilla donde entra la carta: el borde opuesto de una de las líneas que se movieron. */
    fun entry(slide: Slide, dir: Dir): Int =
        Rules.cells[dir.ordinal][(0 until 4).filter { slide.lines shr it and 1 == 1 }.random(random)][3]

    override fun toString() = cards.joinToString("")

    companion object {
        fun parse(text: String, random: Random = Random.Default) = Deck(text.map { it.digitToInt() }, random)
    }
}
