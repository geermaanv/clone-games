package com.threescoach

import kotlin.random.Random

enum class Dir(val dx: Int, val dy: Int, val label: String, val arrow: String, val entrySide: String) {
    LEFT(-1, 0, "izquierda", "←", "por la derecha"),
    RIGHT(1, 0, "derecha", "→", "por la izquierda"),
    UP(0, -1, "arriba", "↑", "por abajo"),
    DOWN(0, 1, "abajo", "↓", "por arriba"),
}

/** Resultado de deslizar, antes de que entre la carta nueva. */
class Slide(
    val board: IntArray,
    /** Filas o columnas con lugar en el borde opuesto, por donde puede entrar la carta nueva. */
    val open: Int,
    /** Casilla a la que va cada carta; -1 en las vacías. */
    val target: IntArray,
    /** Casillas donde se unieron dos cartas. */
    val merges: List<Int>,
) {
    /** La carta nueva entra aunque nada se mueva: solo es imposible si no hay lugar por ese lado. */
    val possible get() = open != 0
    val moved get() = target.indices.any { target[it] >= 0 && target[it] != it }
}

/**
 * Reglas del Threes de Odd Nugget Studio, reconstruidas de dos videos (ver README).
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

    /** Cada carta va hasta la pared o hasta chocar, y se une como mucho una vez por jugada. */
    fun slide(board: IntArray, dir: Dir): Slide {
        val out = IntArray(16)
        val target = IntArray(16) { -1 }
        val merges = ArrayList<Int>()
        var open = 0
        for (line in 0 until 4) {
            val c = cells[dir.ordinal][line]
            var count = 0
            var fresh = false
            for (cell in c) {
                val v = board[cell]
                if (v == 0) continue
                if (count > 0 && !fresh && fits(out[c[count - 1]], v)) {
                    out[c[count - 1]] = if (v < 3) 3 else v + 1
                    merges += c[count - 1]
                    fresh = true
                } else {
                    out[c[count++]] = v
                    fresh = false
                }
                target[cell] = c[count - 1]
            }
            if (count < 4) open = open or (1 shl line)
        }
        return Slide(out, open, target, merges)
    }

    fun over(board: IntArray) = Dir.entries.none { slide(board, it).possible }

    fun encode(board: IntArray) = board.joinToString("") { it.toString(16) }
    fun decode(text: String): IntArray {
        require(text.length == 16) { "Tablero inválido" }
        return IntArray(16) { text[it].digitToInt(16) }
    }
}

/**
 * Reparte las cartas. El juego repone lo que falta: el peso de cada una es su tope menos las que hay en el tablero
 * antes de deslizar. Ajustado con 150 jugadas de dos videos (ver README).
 */
class Dealer(private val random: Random = Random.Default) {
    fun next(before: IntArray): Int {
        val weights = weights(before)
        var x = random.nextInt(weights.sum())
        return (1..3).first { x -= weights[it]; x < 0 }
    }

    /** La partida empieza solo con un 1 y un 2, en casillas al azar. */
    fun deal(): IntArray = IntArray(16).also { board ->
        val (one, two) = (0 until 16).shuffled(random)
        board[one] = 1
        board[two] = 2
    }

    /** Casilla donde entra la carta: el borde opuesto de cualquier línea con lugar, se haya movido o no. */
    fun entry(slide: Slide, dir: Dir): Int =
        Rules.cells[dir.ordinal][(0 until 4).filter { slide.open shr it and 1 == 1 }.random(random)][3]

    companion object {
        private val LIMIT = intArrayOf(0, 4, 5, 4)

        /** Peso de las cartas 1, 2 y 3 (en esas posiciones) según el tablero antes de deslizar. */
        fun weights(before: IntArray): IntArray {
            val left = LIMIT.copyOf()
            for (rank in before) if (rank in 1..3 && left[rank] > 0) left[rank]--
            return if (left.sum() > 0) left else LIMIT
        }
    }
}
