package com.inglish

import android.app.Application
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoreTest {
    private val store = Store(RuntimeEnvironment.getApplication())
    private val now = System.currentTimeMillis()

    @After fun close() = store.close()

    private fun finding(target: String) = Finding("error", "preposition", "bad $target", target, "consigna", "porque sí")

    private fun sessionWith(count: Int): Long {
        val id = store.startSession("tema", "foco", now)
        store.setAudio(id, "/tmp/a.pcm")
        store.endSession(id, 60, 30_000)
        assertEquals("/tmp/a.pcm", store.saveAnalysis(id, Analysis("nota", (1..count).map { finding("t$it") }), now))
        return id
    }

    @Test
    fun newCardsAreDueTomorrowAndRetryDoesNotDuplicate() {
        val id = sessionWith(2)
        assertNull(store.saveAnalysis(id, Analysis("otra", listOf(finding("x"))), now))
        assertEquals(2, store.cardsOf(id).size)
        assertEquals(0, store.dueCards(now).size)
        assertEquals(2, store.dueCards(now + Fsrs.DAY_MS).size)
        store.setActive(store.cardsOf(id).first().id, false)
        assertEquals(1, store.dueCards(now + Fsrs.DAY_MS).size)
    }

    @Test
    fun reviewsReschedulesAndCountTowardsDailyLimit() {
        sessionWith(12)
        val tomorrow = now + Fsrs.DAY_MS
        val due = store.dueCards(tomorrow)
        assertEquals(Store.DAILY_LIMIT, due.size)
        val next = Fsrs().review(due[0].memory, Rating.GOOD, tomorrow)
        store.saveReview(due[0], next, Rating.GOOD, Rating.AGAIN, "said", tomorrow)
        assertEquals(Store.DAILY_LIMIT - 1, store.dueCards(tomorrow).size)
        assertEquals(next, store.cardsOf(due[0].sessionId!!).first { it.id == due[0].id }.memory)
    }

    @Test
    fun interruptedSessionBecomesPending() {
        val id = store.startSession("tema", "foco", now)
        assertNull(store.pendingSession())
        store.recoverInterrupted()
        assertEquals(id, store.pendingSession()!!.id)
    }

    @Test
    fun backupRoundTripAndRejectsGarbage() {
        val id = sessionWith(1)
        val backup = ByteArrayOutputStream().also(store::export).toByteArray()
        sessionWith(3)
        assertThrows(IllegalArgumentException::class.java) { store.import("basura".byteInputStream()) }
        assertEquals(2, store.sessionCount())
        store.import(backup.inputStream())
        assertEquals(1, store.sessionCount())
        assertEquals("t1", store.cardsOf(id).single().targetEn)
    }
}
