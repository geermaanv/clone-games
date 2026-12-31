package com.threescoach

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachTest {
    private val coach = Coach(Evaluator(File("src/main/assets/coach.bin").inputStream()))
    private val cases = javaClass.getResource("/coach.csv")!!.readText().lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(",") }

    /** Los valores deben coincidir con los de tools/validate.cpp, que es donde se comprobó el evaluador. */
    @Test
    fun matchesReferenceSearch() {
        assertEquals(40, cases.size)
        cases.forEach { row ->
            coach.values(Rules.decode(row[0])).forEachIndexed { d, value ->
                val expected = row[d + 1].toFloat()
                if (expected < 0) assertNull(value) else assertEquals("$row", expected, value!!, 1f + expected * 0.001f)
            }
        }
    }

    @Test
    fun errorsAlwaysCarryAnExplanation() {
        cases.forEach { row ->
            val board = Rules.decode(row[0])
            Dir.entries.filter { Rules.slide(board, it).possible }.forEach { dir ->
                val v = coach.judge(board, dir)
                assertTrue(v.cost >= 0)
                if (v.severity == Severity.GOOD) assertNull(v.reason) else assertNotNull(v.detail)
            }
        }
    }
}
