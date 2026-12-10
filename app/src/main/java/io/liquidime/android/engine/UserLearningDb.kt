package io.liquidime.android.engine

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.exp

/**
 * Day 7–8: Dynamic Self-Learning Layer (100% local SQLite, zero external ORM deps).
 *
 * - Records committed Chinese words (`user_unigrams`) and adjacent word pairs (`user_bigrams`)
 *   on a dedicated low-priority background thread so typing latency stays strictly 0ms.
 * - Applies exponential time decay (half-life = 14 days):
 *     decayedScore = freq * exp(-ln(2) * ageDays / 14.0)
 *   ensuring recent personal phrasing habits immediately rise to the top of predictions.
 */
class UserLearningDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    private val writerThread = HandlerThread("LiquidIME-Learner").apply { start() }
    private val writerHandler = Handler(writerThread.looper)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS user_unigrams (
                word TEXT PRIMARY KEY,
                freq REAL NOT NULL,
                last_used_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS user_bigrams (
                prev_word TEXT NOT NULL,
                next_word TEXT NOT NULL,
                freq REAL NOT NULL,
                last_used_ms INTEGER NOT NULL,
                PRIMARY KEY (prev_word, next_word)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_bigrams_prev ON user_bigrams(prev_word)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /**
     * Asynchronously records a committed word and its transition from [prevWord].
     */
    fun recordCommitAsync(prevWord: String?, word: String) {
        if (word.isBlank() || word.length > 16) return
        val now = System.currentTimeMillis()
        writerHandler.post {
            try {
                val db = writableDatabase
                db.beginTransaction()
                try {
                    upsertUnigram(db, word, now)
                    if (!prevWord.isNullOrBlank() && prevWord.length <= 16) {
                        upsertBigram(db, prevWord, word, now)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } catch (_: Exception) {
                // Never crash IME on storage edge cases
            }
        }
    }

    private fun upsertUnigram(db: SQLiteDatabase, word: String, nowMs: Long) {
        var decayed = 0.0
        db.rawQuery("SELECT freq, last_used_ms FROM user_unigrams WHERE word = ?", arrayOf(word)).use { c ->
            if (c.moveToFirst()) {
                decayed = applyTimeDecay(c.getDouble(0), c.getLong(1), nowMs)
            }
        }
        val newFreq = decayed + 1.0
        db.execSQL(
            "INSERT OR REPLACE INTO user_unigrams(word, freq, last_used_ms) VALUES (?, ?, ?)",
            arrayOf(word, newFreq, nowMs)
        )
    }

    private fun upsertBigram(db: SQLiteDatabase, prevWord: String, nextWord: String, nowMs: Long) {
        var decayed = 0.0
        db.rawQuery(
            "SELECT freq, last_used_ms FROM user_bigrams WHERE prev_word = ? AND next_word = ?",
            arrayOf(prevWord, nextWord)
        ).use { c ->
            if (c.moveToFirst()) {
                decayed = applyTimeDecay(c.getDouble(0), c.getLong(1), nowMs)
            }
        }
        val newFreq = decayed + 1.0
        db.execSQL(
            "INSERT OR REPLACE INTO user_bigrams(prev_word, next_word, freq, last_used_ms) VALUES (?, ?, ?, ?)",
            arrayOf(prevWord, nextWord, newFreq, nowMs)
        )
    }

    /**
     * Returns personalized next-word predictions ranked by time-decayed frequency.
     */
    fun predictNext(prevWord: String, limit: Int = 8): List<PredictedWord> {
        if (prevWord.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val results = ArrayList<PredictedWord>(limit)
        try {
            readableDatabase.rawQuery(
                "SELECT next_word, freq, last_used_ms FROM user_bigrams WHERE prev_word = ? ORDER BY freq DESC LIMIT ?",
                arrayOf(prevWord, (limit * 2).toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val word = c.getString(0)
                    val score = applyTimeDecay(c.getDouble(1), c.getLong(2), now)
                    if (score > 0.05) {
                        results.add(PredictedWord(word, score))
                    }
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        results.sortByDescending { it.score }
        return if (results.size > limit) results.subList(0, limit) else results
    }

    /**
     * Looks up personalized boost for a candidate word during active Pinyin re-ranking.
     */
    fun getUnigramBoost(word: String): Int {
        val now = System.currentTimeMillis()
        try {
            readableDatabase.rawQuery(
                "SELECT freq, last_used_ms FROM user_unigrams WHERE word = ?",
                arrayOf(word)
            ).use { c ->
                if (c.moveToFirst()) {
                    val decayed = applyTimeDecay(c.getDouble(0), c.getLong(1), now)
                    return (decayed * 1800.0).toInt().coerceAtMost(25000)
                }
            }
        } catch (_: Exception) {
            return 0
        }
        return 0
    }

    fun shutdown() {
        writerThread.quitSafely()
        close()
    }

    companion object {
        private const val DB_NAME = "liquid_user_learning.db"
        private const val DB_VERSION = 1
        private const val MS_PER_DAY = 86_400_000.0
        private const val DECAY_LAMBDA = 0.69314718 / 14.0 // 14-day half-life

        fun applyTimeDecay(freq: Double, lastUsedMs: Long, nowMs: Long): Double {
            val ageDays = ((nowMs - lastUsedMs).coerceAtLeast(0L)) / MS_PER_DAY
            return freq * exp(-DECAY_LAMBDA * ageDays)
        }
    }
}
