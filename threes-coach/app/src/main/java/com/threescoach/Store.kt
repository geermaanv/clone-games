package com.threescoach

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Writer
import java.time.Instant
import java.time.ZoneId

/** De dónde sale una partida retomada: la jugada original y el puntaje al que había llegado esa partida. */
data class Origin(val gameId: Long, val number: Int, val score: Int)

data class Game(
    val id: Long, val startedAt: Long, val board: String, val score: Int, val over: Boolean,
    val moves: Int = 0, val good: Int = 0, val mistakes: Int = 0, val blunders: Int = 0, val undone: Int = 0,
    val origin: Origin? = null,
) {
    /** Porcentaje de jugadas iguales o casi iguales a la mejor. */
    val precision: Int? get() = (good + mistakes + blunders).takeIf { it > 0 }?.let { good * 100 / it }
}

data class Move(
    val id: Long, val gameId: Long, val number: Int, val board: String, val dir: Dir, val cell: Int, val card: Int,
    val best: Dir?, val cost: Float, val loss: Float, val reason: Reason?, val detail: String?,
) {
    val severity get() = Verdict.severity(loss)
}

data class Habit(val reason: Reason, val count: Int, val share: Int)

/** Dirección que más veces era la mejor en tus errores, y qué porcentaje de tus jugadas la usa. */
data class BlindSpot(val dir: Dir, val errors: Int, val total: Int, val usage: Int)

class Store(context: Context) : SQLiteOpenHelper(context, "threes-coach.db", null, 4) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE games (id INTEGER PRIMARY KEY, started_at INTEGER NOT NULL, board TEXT NOT NULL,
                score INTEGER NOT NULL, over INTEGER NOT NULL DEFAULT 0, from_move INTEGER)""",
        )
        // number es negativo (-id) en las jugadas deshechas: siguen contando como errores, pero no en la partida.
        // best = null mientras la jugada no se analizó. board es la posición antes de deslizar.
        db.execSQL(
            """CREATE TABLE moves (id INTEGER PRIMARY KEY, game_id INTEGER NOT NULL REFERENCES games(id),
                number INTEGER NOT NULL, board TEXT NOT NULL, dir INTEGER NOT NULL, cell INTEGER NOT NULL,
                card INTEGER NOT NULL, best INTEGER, cost REAL NOT NULL DEFAULT 0, loss REAL NOT NULL DEFAULT 0,
                reason TEXT, detail TEXT, practiced INTEGER NOT NULL DEFAULT 0, UNIQUE (game_id, number))""",
        )
    }

    /** La versión 1 usaba otras reglas: sus jugadas no se pueden reproducir ni juzgar con estas. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion == 2) {
            // Mismas reglas, pero el evaluador suponía otro reparto: se conservan las jugadas y se vuelven a analizar.
            db.execSQL("UPDATE moves SET best = NULL, cost = 0, loss = 0, reason = NULL, detail = NULL")
        }
        if (oldVersion >= 2) {
            db.execSQL("ALTER TABLE games ADD COLUMN from_move INTEGER")
            return
        }
        db.execSQL("DROP TABLE moves")
        db.execSQL("DROP TABLE games")
        onCreate(db)
    }

    /** Con `fromMove`, la partida arranca en la posición de esa jugada. */
    fun newGame(board: IntArray, now: Long, fromMove: Long? = null): Game {
        val id = writableDatabase.insertOrThrow(
            "games", null,
            ContentValues().apply {
                put("started_at", now); put("board", Rules.encode(board))
                put("score", Rules.score(board)); put("from_move", fromMove)
            },
        )
        return game(id)!!
    }

    /** Guarda la jugada y el tablero que resulta en una sola transacción. */
    fun addMove(gameId: Long, number: Int, before: IntArray, dir: Dir, cell: Int, card: Int, after: IntArray): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = db.insertOrThrow(
                "moves", null,
                ContentValues().apply {
                    put("game_id", gameId); put("number", number); put("board", Rules.encode(before))
                    put("dir", dir.ordinal); put("cell", cell); put("card", card)
                },
            )
            db.update(
                "games",
                ContentValues().apply {
                    put("board", Rules.encode(after)); put("score", Rules.score(after))
                    put("over", if (Rules.over(after)) 1 else 0)
                },
                "id = ?", arrayOf("$gameId"),
            )
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    fun saveVerdict(moveId: Long, v: Verdict) {
        writableDatabase.update(
            "moves",
            ContentValues().apply {
                put("best", v.best.ordinal); put("cost", v.cost); put("loss", v.loss)
                put("reason", v.reason?.name); put("detail", v.detail)
            },
            "id = ?", arrayOf("$moveId"),
        )
    }

    /** Vuelve a la posición anterior a la última jugada. La jugada queda registrada como deshecha. */
    fun undo(gameId: Long): Move? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val last = moves(gameId).lastOrNull() ?: return null
            db.execSQL("UPDATE moves SET number = -id WHERE id = ${last.id}")
            db.execSQL("UPDATE games SET board = ?, score = ?, over = 0 WHERE id = $gameId", arrayOf<Any>(last.board, Rules.score(Rules.decode(last.board))))
            db.setTransactionSuccessful()
            return last
        } finally {
            db.endTransaction()
        }
    }

    fun undone(gameId: Long): List<Move> = query("SELECT * FROM moves WHERE game_id = $gameId AND number < 0 ORDER BY id") { it.move() }

    fun abandon(gameId: Long) = writableDatabase.execSQL("UPDATE games SET over = 1 WHERE id = $gameId")

    fun unanalyzed(): List<Move> = query("SELECT * FROM moves WHERE best IS NULL ORDER BY id") { it.move() }

    fun game(id: Long) = games("g.id = $id").firstOrNull()
    /** La última sin terminar. Puede haber otra debajo si se retomó una posición en medio de una partida. */
    fun openGame() = games("g.over = 0", "DESC LIMIT 1").firstOrNull()
    fun otherOpen(gameId: Long): Boolean = games("g.over = 0 AND g.id != $gameId", "DESC LIMIT 1").isNotEmpty()

    /** Jugada desde la que se retomó la partida. */
    fun origin(gameId: Long): Move? =
        query("SELECT * FROM moves WHERE id = (SELECT from_move FROM games WHERE id = $gameId)") { it.move() }.firstOrNull()

    /** Terminadas y con al menos una jugada, de la más nueva a la más vieja. */
    fun finished(limit: Int = 100) =
        games("g.over = 1 AND g.id IN (SELECT game_id FROM moves WHERE number > 0)", "DESC LIMIT $limit")

    /** Mejor puntaje de las otras partidas. Las que usaron deshacer o se retomaron no cuentan. */
    fun record(exceptGame: Long): Int = query(
        """SELECT COALESCE(MAX(score), 0) FROM games WHERE id != $exceptGame AND from_move IS NULL
            AND id NOT IN (SELECT game_id FROM moves WHERE number < 0)""",
    ) { it.getInt(0) }.first()

    fun moves(gameId: Long): List<Move> = query("SELECT * FROM moves WHERE game_id = $gameId AND number > 0 ORDER BY number") { it.move() }

    /** Hábitos que más puntos cuestan en las últimas partidas, según la suma de pérdidas. */
    fun habits(lastGames: Int = 10): List<Habit> {
        val rows = query(
            """SELECT reason, COUNT(*), SUM(loss) FROM moves WHERE reason IS NOT NULL
                AND game_id IN (SELECT DISTINCT game_id FROM moves ORDER BY game_id DESC LIMIT $lastGames)
                GROUP BY reason ORDER BY SUM(loss) DESC""",
        ) { Triple(Reason.valueOf(it.getString(0)), it.getInt(1), it.getDouble(2)) }
        val total = rows.sumOf { it.third }
        return rows.map { Habit(it.first, it.second, (it.third / total * 100).toInt()) }
    }

    /** null si hay pocos errores o si ninguna dirección se destaca. */
    fun blindSpot(lastGames: Int = 10): BlindSpot? {
        val recent = "game_id IN (SELECT DISTINCT game_id FROM moves ORDER BY game_id DESC LIMIT $lastGames)"
        val missed = query("SELECT best, COUNT(*) FROM moves WHERE loss >= ${Verdict.MISTAKE} AND $recent GROUP BY best ORDER BY COUNT(*) DESC") {
            Dir.entries[it.getInt(0)] to it.getInt(1)
        }
        val total = missed.sumOf { it.second }
        val (dir, errors) = missed.firstOrNull() ?: return null
        if (total < 8 || errors * 100 < total * 40) return null
        val usage = query("SELECT 100 * SUM(dir = ${dir.ordinal}) / COUNT(*) FROM moves WHERE $recent") { it.getInt(0) }.first()
        return BlindSpot(dir, errors, total, usage)
    }

    /** Errores propios todavía no resueltos, los más caros primero, sin repetir posición. */
    fun toPractice(limit: Int = 10): List<Move> = query(
        """SELECT * FROM moves WHERE practiced = 0 AND loss >= ${Verdict.MISTAKE}
            GROUP BY board ORDER BY loss DESC LIMIT $limit""",
    ) { it.move() }

    /** Casilla donde entró la carta que llevó a la posición de `move`, aunque una de las dos se haya deshecho. */
    fun enteredBefore(move: Move): Int? =
        query("SELECT * FROM moves WHERE game_id = ${move.gameId} AND id < ${move.id} ORDER BY id DESC") { it.move() }.firstOrNull {
            val after = Rules.slide(Rules.decode(it.board), it.dir).board
            after[it.cell] = it.card
            Rules.encode(after) == move.board
        }?.cell

    fun solved(board: String) = writableDatabase.execSQL("UPDATE moves SET practiced = 1 WHERE board = ?", arrayOf(board))

    fun exportCsv(out: Writer) {
        out.write("partida,fecha,jugada,tablero,jugaste,mejor,costo_puntos,costo_pct,motivo,carta_nueva,deshecha,retomada_de\n")
        games("1").forEach { game ->
            val date = Instant.ofEpochMilli(game.startedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            (moves(game.id) + undone(game.id)).sortedBy { it.id }.forEach { m ->
                val board = Rules.decode(m.board).joinToString(" ") { Rules.face(it).toString() }
                out.write(
                    listOf(
                        game.id, date, m.number.takeIf { it > 0 } ?: "", board, m.dir.label, m.best?.label.orEmpty(), m.cost.toInt(),
                        (m.loss * 100).toInt(), m.reason?.title.orEmpty(), Rules.face(m.card),
                        if (m.number < 0) "si" else "no", game.origin?.let { "${it.gameId}:${it.number}" }.orEmpty(),
                    ).joinToString(",") + "\n",
                )
            }
        }
    }

    private fun games(where: String, order: String = "ASC"): List<Game> = query(
        """SELECT g.id, g.started_at, g.board, g.score, g.over, COALESCE(SUM(m.number > 0), 0),
            SUM(m.best IS NOT NULL AND m.loss < ${Verdict.MISTAKE}),
            SUM(m.loss >= ${Verdict.MISTAKE} AND m.loss < ${Verdict.BLUNDER}), SUM(m.loss >= ${Verdict.BLUNDER}), SUM(m.number < 0),
            o.id, f.number, o.score
            FROM games g LEFT JOIN moves m ON m.game_id = g.id LEFT JOIN moves f ON f.id = g.from_move
            LEFT JOIN games o ON o.id = f.game_id WHERE $where GROUP BY g.id ORDER BY g.id $order""",
    ) {
        Game(
            it.getLong(0), it.getLong(1), it.getString(2), it.getInt(3), it.getInt(4) == 1,
            it.getInt(5), it.getInt(6), it.getInt(7), it.getInt(8), it.getInt(9),
            if (it.isNull(10)) null else Origin(it.getLong(10), it.getInt(11), it.getInt(12)),
        )
    }

    private fun <T> query(sql: String, map: (Cursor) -> T): List<T> =
        writableDatabase.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }

    private fun Cursor.move(): Move {
        fun at(name: String) = getColumnIndexOrThrow(name)
        return Move(
            getLong(at("id")), getLong(at("game_id")), getInt(at("number")), getString(at("board")),
            Dir.entries[getInt(at("dir"))], getInt(at("cell")), getInt(at("card")),
            if (isNull(at("best"))) null else Dir.entries[getInt(at("best"))],
            getFloat(at("cost")), getFloat(at("loss")),
            getString(at("reason"))?.let(Reason::valueOf), getString(at("detail")),
        )
    }
}
