package com.threescoach

import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private fun board(vararg faces: Int) = IntArray(16) { i -> (0..14).first { Rules.face(it) == faces[i] } }

    /** Tablero final de la captura publicada del juego original: 207 puntos y sin movimientos. */
    @Test
    fun matchesOriginalScreenshot() {
        val end = board(2, 6, 1, 3, 3, 2, 12, 6, 6, 2, 6, 2, 12, 24, 12, 3)
        assertEquals(207, Rules.score(end))
        assertTrue(Rules.over(end))
    }

    /** 150 jugadas leídas cuadro por cuadro de dos videos del juego original. */
    @Test
    fun replaysOriginalGame() {
        val moves = javaClass.getResource("/video.csv")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(150, moves.size)
        moves.forEach { row ->
            val (before, dir, cell, card, after) = row.split(",")
            val slide = Rules.slide(Rules.decode(before), Dir.entries[dir.toInt()])
            val entries = Rules.cells[dir.toInt()].filterIndexed { line, _ -> slide.open shr line and 1 == 1 }.map { it[3] }
            assertTrue(row, cell.toInt() in entries)
            assertTrue(row, Dealer.weights(Rules.decode(before))[card.toInt()] > 0)
            assertEquals(row, after, Rules.encode(slide.board.also { it[cell.toInt()] = card.toInt() }))
        }
    }

    @Test
    fun slidesToTheWallAndMergesOncePerCard() {
        val left = Rules.slide(board(0, 0, 0, 1, 3, 3, 6, 0, 1, 0, 0, 2, 3, 3, 3, 3), Dir.LEFT)
        assertArrayEquals(board(1, 0, 0, 0, 6, 6, 0, 0, 3, 0, 0, 0, 6, 6, 0, 0), left.board)
        assertEquals(listOf(4, 8, 12, 13), left.merges)
        assertEquals(listOf(12, 12, 13, 13), left.target.takeLast(4))
    }

    @Test
    fun cardEntersEvenIfNothingMovesWhileThereIsRoom() {
        val packed = Rules.slide(board(1, 1, 6, 3, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), Dir.LEFT)
        assertTrue(packed.possible)
        assertFalse(packed.moved)
        // La primera fila está llena y no se une: por ahí no entra.
        assertEquals(setOf(7, 11, 15), List(200) { Dealer().entry(packed, Dir.LEFT) }.toSet())
    }

    @Test
    fun dealerRefillsWhatIsMissing() {
        val dealer = Dealer(Random(1))
        assertEquals(listOf(1, 2), dealer.deal().filter { it > 0 }.sorted())
        fun counts(b: IntArray) = List(8000) { dealer.next(b) }.groupingBy { it }.eachCount()
        // Hay cuatro 1 y cuatro 3: solo puede entrar un 2.
        assertEquals(setOf(2), counts(board(1, 1, 1, 1, 3, 3, 3, 3, 0, 0, 0, 0, 0, 0, 0, 0)).keys)
        // Faltan tres 1, cuatro 2 y un 3.
        val some = counts(board(1, 2, 3, 3, 3, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
        assertEquals(3000.0, some[1]!!.toDouble(), 200.0)
        assertEquals(4000.0, some[2]!!.toDouble(), 200.0)
        assertEquals(1000.0, some[3]!!.toDouble(), 150.0)
    }

    @Test
    fun boardTextRoundTrip() {
        val b = board(0, 1, 2, 3, 6, 12, 24, 48, 96, 192, 384, 768, 1536, 3072, 6144, 0)
        assertArrayEquals(b, Rules.decode(Rules.encode(b)))
    }
}
