package com.inglish

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZoneId

data class Card(
    val id: Long,
    val sessionId: Long?,
    val kind: String,
    val category: String,
    val promptEs: String,
    val originalEn: String?,
    val targetEn: String,
    val explanation: String,
    val active: Boolean,
    val memory: Memory,
)

data class Session(
    val id: Long,
    val topic: String,
    val focus: String,
    val status: String,
    val note: String?,
    val audioPath: String?,
    val speakingMs: Long,
)

/** Base local. Es la única copia de los datos: exportarla es el backup. */
class Store(private val context: Context) {
    private var helper = Helper(context)
    private val db get() = helper.writableDatabase
    private val zone: ZoneId = ZoneId.systemDefault()

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, VERSION) {
        override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE sessions (
                    id INTEGER PRIMARY KEY, topic TEXT NOT NULL, focus TEXT NOT NULL,
                    status TEXT NOT NULL, note TEXT, audio_path TEXT,
                    speaking_ms INTEGER NOT NULL DEFAULT 0, duration_sec INTEGER NOT NULL DEFAULT 0,
                    started_at INTEGER NOT NULL)""",
            )
            db.execSQL(
                """CREATE TABLE utterances (
                    id INTEGER PRIMARY KEY, session_id INTEGER NOT NULL REFERENCES sessions(id),
                    role TEXT NOT NULL, transcript TEXT NOT NULL, created_at INTEGER NOT NULL)""",
            )
            db.execSQL(
                """CREATE TABLE cards (
                    id INTEGER PRIMARY KEY, session_id INTEGER REFERENCES sessions(id),
                    source TEXT NOT NULL, kind TEXT NOT NULL, category TEXT NOT NULL,
                    prompt_es TEXT NOT NULL, user_original_en TEXT, native_target_en TEXT NOT NULL,
                    explanation TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1,
                    due INTEGER NOT NULL, stability REAL NOT NULL, difficulty REAL NOT NULL,
                    scheduled_days INTEGER NOT NULL, learning_steps INTEGER NOT NULL,
                    reps INTEGER NOT NULL, lapses INTEGER NOT NULL, state INTEGER NOT NULL,
                    last_review INTEGER, created_at INTEGER NOT NULL)""",
            )
            // Guarda el estado previo al repaso, necesario para reoptimizar FSRS más adelante.
            db.execSQL(
                """CREATE TABLE review_logs (
                    id INTEGER PRIMARY KEY, card_id INTEGER NOT NULL REFERENCES cards(id),
                    rating INTEGER NOT NULL, ai_rating INTEGER, user_spoken_en TEXT,
                    state INTEGER NOT NULL, due INTEGER NOT NULL, stability REAL NOT NULL,
                    difficulty REAL NOT NULL, scheduled_days INTEGER NOT NULL,
                    learning_steps INTEGER NOT NULL, reviewed_at INTEGER NOT NULL)""",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    // Sesiones

    fun startSession(topic: String, focus: String, now: Long): Long = db.insertOrThrow(
        "sessions", null,
        ContentValues().apply {
            put("topic", topic); put("focus", focus); put("status", LIVE); put("started_at", now)
        },
    )

    fun setAudio(sessionId: Long, path: String) = updateSession(sessionId) { put("audio_path", path) }

    fun endSession(sessionId: Long, durationSec: Int, speakingMs: Long) = updateSession(sessionId) {
        put("status", PENDING); put("duration_sec", durationSec); put("speaking_ms", speakingMs)
    }

    /** Sesiones que quedaron abiertas porque el sistema mató el proceso. */
    fun recoverInterrupted() {
        db.execSQL("UPDATE sessions SET status = '$PENDING' WHERE status = '$LIVE'")
    }

    fun session(id: Long): Session? = query("SELECT * FROM sessions WHERE id = ?", id) { it.toSession() }.firstOrNull()

    fun pendingSession(): Session? =
        query("SELECT * FROM sessions WHERE status = '$PENDING' ORDER BY id DESC LIMIT 1") { it.toSession() }.firstOrNull()

    fun sessionCount(): Int = query("SELECT COUNT(*) FROM sessions") { it.getInt(0) }.first()

    fun addUtterance(sessionId: Long, role: String, text: String, now: Long) {
        db.insertOrThrow(
            "utterances", null,
            ContentValues().apply {
                put("session_id", sessionId); put("role", role); put("transcript", text); put("created_at", now)
            },
        )
    }

    fun transcript(sessionId: Long): List<Pair<String, String>> =
        query("SELECT role, transcript FROM utterances WHERE session_id = ? ORDER BY id", sessionId) {
            it.getString(0) to it.getString(1)
        }

    /** Guarda el análisis una sola vez, aunque se reintente. Devuelve la ruta del audio a borrar. */
    fun saveAnalysis(sessionId: Long, analysis: Analysis, now: Long): String? {
        val session = session(sessionId) ?: return null
        if (session.status == DONE) return null
        val tomorrow = startOfDay(now, 1)
        db.beginTransaction()
        try {
            analysis.items.forEach { insertCard(sessionId, "talk", it, Memory(due = tomorrow), now) }
            updateSession(sessionId) {
                put("status", DONE); put("note", analysis.note); putNull("audio_path")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return session.audioPath
    }

    fun discardSession(sessionId: Long): String? =
        saveAnalysis(sessionId, Analysis("", emptyList()), System.currentTimeMillis())

    private fun updateSession(id: Long, fill: ContentValues.() -> Unit) {
        db.update("sessions", ContentValues().apply(fill), "id = ?", arrayOf(id.toString()))
    }

    // Tarjetas

    private fun insertCard(sessionId: Long?, source: String, item: Finding, memory: Memory, now: Long): Long =
        db.insertOrThrow(
            "cards", null,
            ContentValues().apply {
                put("session_id", sessionId); put("source", source); put("kind", item.kind)
                put("category", item.category); put("prompt_es", item.promptEs)
                put("user_original_en", item.originalEn); put("native_target_en", item.targetEn)
                put("explanation", item.explanation); put("created_at", now)
                putMemory(memory)
            },
        )

    fun cardsOf(sessionId: Long): List<Card> =
        query("SELECT * FROM cards WHERE session_id = ? ORDER BY id", sessionId) { it.toCard() }

    fun setActive(cardId: Long, active: Boolean) {
        db.update("cards", ContentValues().apply { put("active", if (active) 1 else 0) }, "id = ?", arrayOf(cardId.toString()))
    }

    /** Vencidas hasta el fin del día local, menos las ya repasadas hoy del tope diario. */
    fun dueCards(now: Long, dailyLimit: Int = DAILY_LIMIT): List<Card> {
        val today = startOfDay(now, 0)
        val done = query("SELECT COUNT(*) FROM review_logs WHERE reviewed_at >= ?", today) { it.getInt(0) }.first()
        return query(
            "SELECT * FROM cards WHERE active = 1 AND due < ? ORDER BY due, id LIMIT ?",
            startOfDay(now, 1), max0(dailyLimit - done),
        ) { it.toCard() }
    }

    fun recentMistakes(limit: Int = 30): List<String> =
        query(
            "SELECT category, user_original_en, native_target_en FROM cards WHERE active = 1 ORDER BY id DESC LIMIT ?",
            limit,
        ) { "[${it.getString(0)}] ${it.getString(1).orEmpty()} -> ${it.getString(2)}" }

    fun saveReview(card: Card, next: Memory, rating: Rating, aiRating: Rating?, spoken: String?, now: Long) {
        db.beginTransaction()
        try {
            db.update("cards", ContentValues().apply { putMemory(next) }, "id = ?", arrayOf(card.id.toString()))
            val before = card.memory
            db.insertOrThrow(
                "review_logs", null,
                ContentValues().apply {
                    put("card_id", card.id); put("rating", rating.value); put("ai_rating", aiRating?.value)
                    put("user_spoken_en", spoken); put("state", before.state); put("due", before.due)
                    put("stability", before.stability); put("difficulty", before.difficulty)
                    put("scheduled_days", before.scheduledDays); put("learning_steps", before.learningSteps)
                    put("reviewed_at", now)
                },
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // Backup

    fun export(out: OutputStream) {
        query("PRAGMA wal_checkpoint(TRUNCATE)") { }
        dbFile().inputStream().use { it.copyTo(out) }
    }

    /** Reemplaza todos los datos. Valida la copia antes de tocar la base actual. */
    fun import(input: InputStream) {
        val temp = File(context.cacheDir, "import.db")
        try {
            temp.outputStream().use { input.copyTo(it) }
            val valid = runCatching {
                SQLiteDatabase.openDatabase(temp.path, null, SQLiteDatabase.OPEN_READONLY).use { candidate ->
                    candidate.version in 1..VERSION && candidate.rawQuery(
                        "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN ('sessions','utterances','cards','review_logs')",
                        null,
                    ).use { it.moveToFirst() && it.getInt(0) == 4 }
                }
            }.getOrDefault(false)
            require(valid) { "El archivo no es un backup de inglish" }
            helper.close()
            SQLiteDatabase.deleteDatabase(dbFile())
            temp.copyTo(dbFile(), overwrite = true)
            helper = Helper(context)
            // Los audios pendientes no viajan en el backup.
            db.execSQL("UPDATE sessions SET audio_path = NULL")
        } finally {
            temp.delete()
        }
    }

    fun close() = helper.close()

    private fun dbFile() = context.getDatabasePath(DB_NAME)

    private fun startOfDay(now: Long, plusDays: Long): Long =
        LocalDate.ofInstant(java.time.Instant.ofEpochMilli(now), zone).plusDays(plusDays)
            .atStartOfDay(zone).toInstant().toEpochMilli()

    private fun max0(n: Int) = n.coerceAtLeast(0)

    private fun <T> query(sql: String, vararg args: Any, map: (Cursor) -> T): List<T> =
        db.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { c ->
            buildList { while (c.moveToNext()) add(map(c)) }
        }

    private fun ContentValues.putMemory(m: Memory) {
        put("due", m.due); put("stability", m.stability); put("difficulty", m.difficulty)
        put("scheduled_days", m.scheduledDays); put("learning_steps", m.learningSteps)
        put("reps", m.reps); put("lapses", m.lapses); put("state", m.state); put("last_review", m.lastReview)
    }

    private fun Cursor.str(name: String): String? = getString(getColumnIndexOrThrow(name))
    private fun Cursor.long(name: String): Long = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.int(name: String): Int = getInt(getColumnIndexOrThrow(name))
    private fun Cursor.real(name: String): Double = getDouble(getColumnIndexOrThrow(name))

    private fun Cursor.toSession() = Session(
        id = long("id"), topic = str("topic")!!, focus = str("focus")!!, status = str("status")!!,
        note = str("note"), audioPath = str("audio_path"), speakingMs = long("speaking_ms"),
    )

    private fun Cursor.toCard() = Card(
        id = long("id"),
        sessionId = if (isNull(getColumnIndexOrThrow("session_id"))) null else long("session_id"),
        kind = str("kind")!!, category = str("category")!!, promptEs = str("prompt_es")!!,
        originalEn = str("user_original_en"), targetEn = str("native_target_en")!!,
        explanation = str("explanation")!!, active = int("active") == 1,
        memory = Memory(
            due = long("due"), stability = real("stability"), difficulty = real("difficulty"),
            scheduledDays = int("scheduled_days"), learningSteps = int("learning_steps"),
            reps = int("reps"), lapses = int("lapses"), state = int("state"),
            lastReview = if (isNull(getColumnIndexOrThrow("last_review"))) null else long("last_review"),
        ),
    )

    companion object {
        const val DB_NAME = "inglish.db"
        const val VERSION = 1
        const val DAILY_LIMIT = 10
        const val LIVE = "live"
        const val PENDING = "pending"
        const val DONE = "done"
    }
}
