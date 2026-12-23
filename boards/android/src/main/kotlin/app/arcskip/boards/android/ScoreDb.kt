package app.arcskip.boards.android

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.arcskip.boards.SavedScore
import app.arcskip.boards.ScoreState
import app.arcskip.boards.ScoreStore

/**
 * The phone's own score book: a small SQLite file in the app's private storage ([ScoreStore] is the contract, ScoreOutbox holds the rules).
 * A finished run is written here first, so it survives a missing connection, a killed app and a restart. Call it from a worker thread.
 */
class ScoreDb(context: Context) : SQLiteOpenHelper(context.applicationContext, "arcskip_scores.db", null, VERSION), ScoreStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE scores (" +
                "run_id TEXT PRIMARY KEY, mode TEXT NOT NULL, score INTEGER NOT NULL, streak INTEGER NOT NULL, ticks INTEGER NOT NULL, " +
                "sim TEXT NOT NULL, seed TEXT NOT NULL, revives INTEGER NOT NULL, created INTEGER NOT NULL, replay TEXT NOT NULL, state INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX scores_by_state ON scores (state, score DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the only one so far. A later version adds its columns here, never drops the player's scores.
    }

    override fun insert(s: SavedScore): Boolean {
        val v = ContentValues()
        v.put("run_id", s.runId)
        v.put("mode", s.mode)
        v.put("score", s.score)
        v.put("streak", s.streak)
        v.put("ticks", s.ticks)
        v.put("sim", s.sim)
        v.put("seed", s.seed)
        v.put("revives", s.revives)
        v.put("created", s.createdUtc)
        v.put("replay", s.replay)
        v.put("state", s.state.code)
        return writableDatabase.insertWithOnConflict("scores", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    override fun pending(): List<SavedScore> =
        readableDatabase.rawQuery("SELECT $COLUMNS FROM scores WHERE state = 0 ORDER BY score DESC, created ASC", null).use { c ->
            val out = ArrayList<SavedScore>()
            while (c.moveToNext()) out.add(row(c))
            out
        }

    override fun sentBest(assisted: Boolean, sinceUtc: Long): Int {
        val sql = "SELECT COALESCE(MAX(score), 0) FROM scores WHERE state = 1 AND revives " + (if (assisted) "> 0" else "= 0") + " AND created >= " + sinceUtc
        return readableDatabase.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    override fun setState(runId: String, state: ScoreState) {
        val v = ContentValues()
        v.put("state", state.code)
        writableDatabase.update("scores", v, "run_id = ?", arrayOf(runId))
    }

    override fun top(limit: Int, mode: String?): List<SavedScore> {
        val sql = "SELECT $COLUMNS FROM scores WHERE state <> 3" + (if (mode != null) " AND mode = ?" else "") +
            " ORDER BY score DESC, created DESC LIMIT " + limit.coerceIn(1, 500)
        return readableDatabase.rawQuery(sql, if (mode != null) arrayOf(mode) else null).use { c ->
            val out = ArrayList<SavedScore>()
            while (c.moveToNext()) out.add(row(c))
            out
        }
    }

    override fun pendingCount(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM scores WHERE state = 0", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    override fun prune(keep: Int) {
        val n = keep.coerceIn(0, 10_000)
        writableDatabase.execSQL(
            "DELETE FROM scores WHERE state IN (2, 3, 4) AND run_id NOT IN " +
                "(SELECT run_id FROM scores WHERE state IN (2, 3, 4) ORDER BY created DESC LIMIT $n)",
        )
    }

    private fun row(c: Cursor) = SavedScore(
        runId = c.getString(0) ?: "",
        mode = c.getString(1) ?: "FREE",
        score = c.getInt(2),
        streak = c.getInt(3),
        ticks = c.getInt(4),
        sim = c.getString(5) ?: "",
        seed = c.getString(6) ?: "",
        revives = c.getInt(7),
        createdUtc = c.getLong(8),
        replay = c.getString(9) ?: "",
        state = ScoreState.of(c.getInt(10)),
    )

    private companion object {
        const val VERSION = 1
        const val COLUMNS = "run_id, mode, score, streak, ticks, sim, seed, revives, created, replay, state"
    }
}
