package com.inglish

import org.junit.Assert.assertEquals
import org.junit.Test

class EndOfSpeechTest {
    private fun run(vararg segments: Pair<Double, Int>): Pair<EndOfSpeech.Result, Int> {
        val detector = EndOfSpeech()
        var elapsed = 0
        for ((level, ms) in segments) repeat(ms / 40) {
            elapsed += 40
            val r = detector.feed(level, 40)
            if (r != EndOfSpeech.Result.CONTINUE) return r to elapsed
        }
        return EndOfSpeech.Result.CONTINUE to elapsed
    }

    @Test
    fun toleratesThinkingPauseThenStops() =
        assertEquals(EndOfSpeech.Result.DONE to 7_000, run(80.0 to 1_000, 2_000.0 to 1_000, 80.0 to 1_520, 2_000.0 to 1_480, 80.0 to 5_000))

    @Test
    fun steadyStreetNoiseIsNotSpeech() =
        assertEquals(EndOfSpeech.Result.NOTHING to 12_000, run(900.0 to 20_000))

    @Test
    fun stopsAtMaximum() = assertEquals(EndOfSpeech.Result.DONE to 30_000, run(80.0 to 400, 3_000.0 to 40_000))
}
