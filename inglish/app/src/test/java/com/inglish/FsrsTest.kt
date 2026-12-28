package com.inglish

import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class FsrsTest {
    @Test
    fun matchesTsFsrs() {
        val fsrs = Fsrs(zone = ZoneOffset.UTC)
        val rows = javaClass.getResource("/fsrs.csv")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(",") }
        assertEquals(720, rows.size)
        rows.groupBy { it[0] }.values.forEach { series ->
            var card = Memory(due = series.first()[1].toLong())
            series.forEach { row ->
                card = fsrs.review(card, Rating.entries.first { it.value == row[2].toInt() }, row[1].toLong())
                val where = row.toString()
                assertEquals(where, row[3].toLong(), card.due)
                assertEquals(where, row[4].toDouble(), card.stability, 1e-6)
                assertEquals(where, row[5].toDouble(), card.difficulty, 1e-6)
                assertEquals(where, row[6].toInt(), card.scheduledDays)
                assertEquals(where, row[7].toInt(), card.reps)
                assertEquals(where, row[8].toInt(), card.lapses)
            }
        }
    }
}
