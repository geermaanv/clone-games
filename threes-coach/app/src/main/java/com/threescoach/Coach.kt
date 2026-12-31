package com.threescoach

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Estima cuántos puntos quedan por sumar desde un tablero. Entrenado con tools/train.cpp. */
class Evaluator(input: InputStream) {
    private val scales = FloatArray(PATTERNS.size)
    private val weights: Array<ShortArray>
    private val maps = PATTERNS.map { pattern ->
        Array(8) { s ->
            IntArray(pattern.size) { i ->
                var r = pattern[i] / 4
                var c = pattern[i] % 4
                if (s and 1 != 0) c = 3 - c
                if (s and 2 != 0) r = 3 - r
                if (s and 4 != 0) r * 1 + c * 4 else r * 4 + c
            }
        }
    }.toTypedArray()

    init {
        val buffer = ByteBuffer.wrap(input.use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
        weights = Array(PATTERNS.size) { p ->
            scales[p] = buffer.float
            var size = 1
            repeat(PATTERNS[p].size) { size *= CAP }
            ShortArray(size).also {
                buffer.asShortBuffer().get(it)
                buffer.position(buffer.position() + size * 2)
            }
        }
        require(!buffer.hasRemaining()) { "Modelo inválido" }
    }

    fun value(board: IntArray): Float {
        var total = 0f
        for (p in weights.indices) {
            val table = weights[p]
            var sum = 0
            for (map in maps[p]) {
                var index = 0
                for (cell in map) index = index * CAP + minOf(board[cell], CAP - 1)
                sum += table[index]
            }
            total += sum * scales[p]
        }
        return total
    }

    private companion object {
        const val CAP = 12
        val PATTERNS = arrayOf(
            intArrayOf(0, 1, 2, 3), intArrayOf(4, 5, 6, 7), intArrayOf(0, 1, 4, 5), intArrayOf(1, 2, 5, 6),
            intArrayOf(5, 6, 9, 10), intArrayOf(0, 1, 2, 4, 5, 6), intArrayOf(4, 5, 6, 8, 9, 10),
        )
    }
}

enum class Severity { GOOD, MISTAKE, BLUNDER }

/** Qué tenía de peor la jugada elegida. `tip` es la regla práctica que la corrige. */
enum class Reason(val title: String, val tip: String) {
    SPACE("Llenás el tablero", "Antes de deslizar, contá cuántas uniones hace cada dirección. A igualdad, elegí la que más junta: cada unión es una casilla libre."),
    PAIRS("No preparás la próxima unión", "Antes de deslizar, imaginá cómo queda el tablero: buscá que un 1 quede frente a un 2, o dos iguales frente a frente. Sirve aunque haya huecos en el medio, porque las cartas van hasta chocar."),
    CORNER("Sacás la carta más alta de la esquina", "Elegí una esquina para tu carta más alta y evitá las direcciones que la mueven. Ordená las demás de mayor a menor alrededor."),
    WASTE("Deslizás sin mover nada", "Si ninguna carta se mueve, igual entra una nueva y perdés un lugar. Mirá si esa dirección mueve o une algo antes de deslizar."),
    ENTRY("Dejás entrar la carta junto a las grandes", "La carta nueva entra por el lado opuesto al que deslizás, en cualquier línea con lugar. Evitá que caiga al lado de tus cartas de 12 o más."),
    LOOKAHEAD("No mirás la jugada siguiente", "A simple vista parecían iguales. Antes de deslizar, imaginá tu próxima jugada si entra un 1, un 2 o un 3."),
}

class Verdict(
    /** Puntos que se espera sumar con cada dirección; null si no se puede. */
    val values: List<Float?>,
    val best: Dir,
    val played: Dir,
    val reason: Reason?,
    val detail: String?,
) {
    /** Puntos esperados que se pierden contra la mejor jugada. */
    val cost: Float = values[best.ordinal]!! - values[played.ordinal]!!
    val loss: Float = cost / maxOf(values[best.ordinal]!!, 1f)
    val severity get() = severity(loss)

    companion object {
        // Umbrales comprobados con tools/validate.cpp (ver README).
        const val MISTAKE = 0.10f
        const val BLUNDER = 0.20f

        fun severity(loss: Float) = when {
            loss >= BLUNDER -> Severity.BLUNDER
            loss >= MISTAKE -> Severity.MISTAKE
            else -> Severity.GOOD
        }
    }
}

class Coach(private val evaluator: Evaluator) {
    /** Mira la jugada, la carta que puede entrar y la mejor respuesta. */
    fun values(board: IntArray): List<Float?> {
        val cards = Dealer.weights(board)
        return Dir.entries.map { dir ->
            val slide = Rules.slide(board, dir)
            if (!slide.possible) null else gain(board, slide) + after(slide, dir, cards, 1)
        }
    }

    fun judge(board: IntArray, played: Dir): Verdict {
        val values = values(board)
        requireNotNull(values[played.ordinal]) { "Jugada imposible" }
        val best = Dir.entries.filter { values[it.ordinal] != null }.maxBy { values[it.ordinal]!! }
        val plain = Verdict(values, best, played, null, null)
        if (plain.severity == Severity.GOOD) return plain
        val (reason, detail) = explain(board, best, played)
        return Verdict(values, best, played, reason, detail)
    }

    private fun gain(before: IntArray, slide: Slide) = (Rules.score(slide.board) - Rules.score(before)).toFloat()

    private fun after(slide: Slide, dir: Dir, cards: IntArray, depth: Int): Float {
        var total = 0f
        var weight = 0
        val board = slide.board
        for (line in 0 until 4) {
            if (slide.open shr line and 1 == 0) continue
            val cell = Rules.cells[dir.ordinal][line][3]
            for (card in 1..3) {
                if (cards[card] == 0) continue
                board[cell] = card
                val value = Rules.points(card) + if (depth == 0) evaluator.value(board) else bestFrom(board, depth - 1)
                total += value * cards[card]
                weight += cards[card]
            }
            board[cell] = 0
        }
        return total / weight
    }

    private fun bestFrom(board: IntArray, depth: Int): Float {
        val cards = Dealer.weights(board)
        return Dir.entries.maxOf { dir ->
            val slide = Rules.slide(board, dir)
            if (slide.possible) gain(board, slide) + after(slide, dir, cards, depth) else 0f
        }
    }

    private class Features(before: IntArray, dir: Dir) {
        val slide = Rules.slide(before, dir)
        private val b = slide.board
        val merges = before.count { it > 0 } - b.count { it > 0 }
        var pairs = 0
            private set
        /** Cartas de 12 o más vecinas a la nueva, en promedio entre las casillas por donde puede entrar. */
        val crowding = (0 until 4).filter { slide.open shr it and 1 == 1 }.map { line ->
            neighbors(b, Rules.cells[dir.ordinal][line][3]).count { it >= 5 }
        }.average().toFloat()
        val top = b.max()
        val corner = top >= 5 && intArrayOf(0, 3, 12, 15).any { b[it] == top }

        init {
            for (i in 0 until 16) {
                val v = b[i]
                if (v == 0) continue
                // Se unen aunque haya huecos en el medio: las cartas van hasta chocar.
                val right = (i + 1..i / 4 * 4 + 3).firstOrNull { b[it] > 0 }
                val below = (i + 4..15 step 4).firstOrNull { b[it] > 0 }
                if (right != null && Rules.fits(v, b[right])) pairs++
                if (below != null && Rules.fits(v, b[below])) pairs++
            }
        }
    }

    private fun explain(board: IntArray, bestDir: Dir, playedDir: Dir): Pair<Reason, String> {
        val best = Features(board, bestDir)
        val mine = Features(board, playedDir)
        fun n(count: Int, one: String, many: String) = if (count == 1) "1 $one" else "$count $many"
        val options = listOf(
            Triple(Reason.SPACE, (best.merges - mine.merges) * W_SPACE,
                "Podías hacer ${n(best.merges, "unión", "uniones")}, e hiciste ${mine.merges}: quedaba más lugar."),
            Triple(Reason.PAIRS, (best.pairs - mine.pairs) * W_PAIRS,
                "Para la jugada siguiente podías dejar ${n(best.pairs, "unión lista", "uniones listas")}, y dejaste ${mine.pairs}."),
            Triple(Reason.CORNER, if (best.corner && !mine.corner) W_CORNER else 0f,
                "El ${Rules.face(mine.top)} deja la esquina."),
            Triple(Reason.WASTE, if (best.slide.moved && !mine.slide.moved) W_WASTE else 0f,
                "No se movió ninguna carta y entró una nueva."),
            Triple(Reason.ENTRY, (mine.crowding - best.crowding) * W_ENTRY,
                "La carta nueva entra ${playedDir.entrySide}, más cerca de tus cartas grandes que ${bestDir.entrySide}."),
        )
        val top = options.maxBy { it.second }
        return if (top.second > 0f) top.first to top.third
        else Reason.LOOKAHEAD to "La diferencia aparece una jugada después: mirá qué unión te queda disponible con cada opción."
    }

    private companion object {
        fun neighbors(b: IntArray, i: Int): List<Int> = buildList {
            if (i >= 4) add(b[i - 4])
            if (i < 12) add(b[i + 4])
            if (i % 4 > 0) add(b[i - 1])
            if (i % 4 < 3) add(b[i + 1])
        }

        // Costo medio de cada rasgo, por regresión en tools/validate.cpp.
        const val W_SPACE = 0.0091f
        const val W_PAIRS = 0.0493f
        const val W_CORNER = 0.0098f
        const val W_WASTE = 0.0486f
        const val W_ENTRY = 0.0360f
    }
}
