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

    @Test
    fun slidesOneCellAndMergesOncePerLine() {
        val before = board(1, 2, 3, 3, 3, 3, 6, 0, 0, 1, 1, 2, 2, 2, 1, 6)
        val left = Rules.slide(before, Dir.LEFT)
        assertArrayEquals(board(3, 3, 3, 0, 6, 6, 0, 0, 1, 1, 2, 0, 2, 3, 6, 0), left.board)
        assertEquals(0b1111, left.lines)
        assertEquals(4, left.merged)
        val blocked = board(1, 1, 3, 6, 2, 2, 6, 3, 1, 1, 3, 6, 2, 2, 6, 3)
        assertFalse(Rules.slide(blocked, Dir.LEFT).possible)
        assertTrue(Rules.slide(blocked, Dir.UP).possible)
    }

    @Test
    fun deckDealsBalancedCardsAndEntersOnMovedLines() {
        val deck = Deck(random = Random(1))
        val start = deck.deal()
        assertEquals(9, start.count { it > 0 })
        val firstTwelve = start.filter { it > 0 } + List(3) { deck.next(start) }
        assertEquals(mapOf(1 to 4, 2 to 4, 3 to 4), firstTwelve.groupingBy { it }.eachCount())
        assertEquals("", deck.toString())

        val slide = Rules.slide(board(1, 2, 0, 0, 1, 1, 3, 6, 0, 0, 0, 0, 0, 0, 0, 0), Dir.LEFT)
        repeat(20) { assertEquals(3, deck.entry(slide, Dir.LEFT)) }

        val high = board(96, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        assertEquals(setOf(1, 2, 3, 4, 5), List(3000) { deck.next(high) }.toSet())
    }

    @Test
    fun boardTextRoundTrip() {
        val b = board(0, 1, 2, 3, 6, 12, 24, 48, 96, 192, 384, 768, 1536, 3072, 6144, 0)
        assertArrayEquals(b, Rules.decode(Rules.encode(b)))
    }
}
