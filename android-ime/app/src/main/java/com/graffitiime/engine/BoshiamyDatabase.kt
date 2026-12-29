package com.graffitiime.engine

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * SQLite-backed indexed store for user-imported Boshiamy .cin tables.
 * Supports tens of thousands of radical entries with < 5ms prefix/exact lookup.
 */
class BoshiamyDatabase(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION), BoshiamyStore {

    companion object {
        private const val DB_NAME = "boshiamy_cin.db"
        private const val DB_VERSION = 3
        private const val TABLE_ENTRIES = "cin_entries"
        private const val TABLE_META = "cin_meta"
        private const val TABLE_USER_PHRASES = "user_phrases"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_ENTRIES (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                code TEXT NOT NULL,
                word TEXT NOT NULL,
                ord INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_cin_code ON $TABLE_ENTRIES(code, ord)")
        db.execSQL(
            """
            CREATE TABLE $TABLE_META (
                k TEXT PRIMARY KEY,
                v TEXT NOT NULL
            )
            """.trimIndent()
        )
        createUserPhrasesTable(db)
    }

    private fun createUserPhrasesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_USER_PHRASES (
                phrase TEXT PRIMARY KEY,
                freq INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL DEFAULT 0,
                manual INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createUserPhrasesTable(db)
        } else if (oldVersion < 3) {
            db.execSQL("ALTER TABLE $TABLE_USER_PHRASES ADD COLUMN manual INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun recordUserPhrase(phrase: String) {
        if (phrase.isEmpty() || phrase.length > 8) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.execSQL(
            """
            INSERT INTO $TABLE_USER_PHRASES (phrase, freq, updated_at)
            VALUES (?, 1, ?)
            ON CONFLICT(phrase) DO UPDATE SET freq = freq + 1, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf(phrase, now)
        )
    }

    /** Manually added phrase (add-word mode / import): marks it as manual and ensures freq >= 1. */
    fun addManualPhrase(phrase: String) {
        val clean = phrase.trim()
        if (clean.length !in 2..8) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.execSQL(
            """
            INSERT INTO $TABLE_USER_PHRASES (phrase, freq, updated_at, manual)
            VALUES (?, 1, ?, 1)
            ON CONFLICT(phrase) DO UPDATE SET manual = 1, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf(clean, now)
        )
    }

    fun loadManualPhrases(): List<String> {
        val out = ArrayList<String>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT phrase FROM $TABLE_USER_PHRASES WHERE manual = 1 ORDER BY updated_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    fun manualPhraseCount(): Int {
        val db = readableDatabase
        db.rawQuery("SELECT COUNT(*) FROM $TABLE_USER_PHRASES WHERE manual = 1", null).use { c ->
            if (c.moveToFirst()) return c.getInt(0)
        }
        return 0
    }

    fun loadUserPhrases(limit: Int = 2000): Map<String, Int> {
        val out = HashMap<String, Int>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT phrase, freq FROM $TABLE_USER_PHRASES ORDER BY manual DESC, freq DESC, updated_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = c.getInt(1)
            }
        }
        return out
    }

    fun userPhraseCount(): Int {
        val db = readableDatabase
        db.rawQuery("SELECT COUNT(*) FROM $TABLE_USER_PHRASES", null).use { c ->
            if (c.moveToFirst()) return c.getInt(0)
        }
        return 0
    }

    fun clearUserPhrases() {
        writableDatabase.delete(TABLE_USER_PHRASES, null, null)
    }

    fun exportUserPhrases(): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT phrase, freq FROM $TABLE_USER_PHRASES ORDER BY freq DESC, updated_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(c.getString(0) to c.getInt(1))
            }
        }
        return out
    }

    fun importUserPhrases(entries: List<Pair<String, Int>>): Int {
        if (entries.isEmpty()) return 0
        val db = writableDatabase
        val now = System.currentTimeMillis()
        var imported = 0
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                """
                INSERT INTO $TABLE_USER_PHRASES (phrase, freq, updated_at, manual)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(phrase) DO UPDATE SET
                    freq = MAX(freq, excluded.freq),
                    manual = MAX(manual, excluded.manual),
                    updated_at = excluded.updated_at
                """.trimIndent()
            )
            for ((phrase, freq) in entries) {
                val clean = phrase.trim()
                if (clean.isEmpty() || clean.length > 8) continue
                stmt.clearBindings()
                stmt.bindString(1, clean)
                stmt.bindLong(2, freq.coerceAtLeast(1).toLong())
                stmt.bindLong(3, now)
                stmt.bindLong(4, if (clean.length >= 2) 1L else 0L)
                stmt.executeInsert()
                imported++
            }
            stmt.close()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return imported
    }

    fun hasCustomTable(): Boolean = entryCount > 0

    override val cname: String
        get() {
            val db = readableDatabase
            db.rawQuery("SELECT v FROM $TABLE_META WHERE k = 'cname'", null).use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
            return "未匯入"
        }

    override val entryCount: Int
        get() {
            val db = readableDatabase
            db.rawQuery("SELECT v FROM $TABLE_META WHERE k = 'entryCount'", null).use { c ->
                if (c.moveToFirst()) return c.getString(0).toIntOrNull() ?: 0
            }
            return 0
        }

    fun importParsedCin(parsed: ParsedCin) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_ENTRIES, null, null)
            db.delete(TABLE_META, null, null)

            val stmt = db.compileStatement("INSERT INTO $TABLE_ENTRIES (code, word, ord) VALUES (?, ?, ?)")
            for ((code, words) in parsed.entries) {
                for ((idx, word) in words.withIndex()) {
                    stmt.clearBindings()
                    stmt.bindString(1, code)
                    stmt.bindString(2, word)
                    stmt.bindLong(3, idx.toLong())
                    stmt.executeInsert()
                }
            }
            stmt.close()

            db.execSQL("INSERT OR REPLACE INTO $TABLE_META (k, v) VALUES ('cname', ?)", arrayOf(parsed.meta.cname))
            db.execSQL("INSERT OR REPLACE INTO $TABLE_META (k, v) VALUES ('ename', ?)", arrayOf(parsed.meta.ename))
            db.execSQL(
                "INSERT OR REPLACE INTO $TABLE_META (k, v) VALUES ('entryCount', ?)",
                arrayOf(parsed.entryCount.toString())
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearImportedTable() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_ENTRIES, null, null)
            db.delete(TABLE_META, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun getExact(code: String): List<String> {
        val out = ArrayList<String>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT word FROM $TABLE_ENTRIES WHERE code = ? ORDER BY ord ASC",
            arrayOf(code)
        ).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    override fun getByPrefix(prefix: String, limit: Int): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(limit)
        val db = readableDatabase
        val upperBound = prefix + "\uFFFF"
        db.rawQuery(
            "SELECT code, word FROM $TABLE_ENTRIES WHERE code > ? AND code < ? ORDER BY length(code) ASC, code ASC, ord ASC LIMIT ?",
            arrayOf(prefix, upperBound, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val code = c.getString(0)
                if (code.startsWith(prefix)) {
                    out.add(code to c.getString(1))
                }
            }
        }
        return out
    }

    override fun hasPrefix(prefix: String): Boolean {
        val db = readableDatabase
        val upperBound = prefix + "\uFFFF"
        db.rawQuery(
            "SELECT 1 FROM $TABLE_ENTRIES WHERE code >= ? AND code < ? LIMIT 1",
            arrayOf(prefix, upperBound)
        ).use { c ->
            return c.moveToFirst()
        }
    }

    override fun findByPrefixAndWords(prefix: String, words: Set<String>, limit: Int): List<Pair<String, String>> {
        if (prefix.isEmpty() || words.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<Pair<String, String>>(limit)
        val db = readableDatabase
        val upperBound = prefix + "\uFFFF"
        val wordList = words.take(64)
        val placeholders = wordList.joinToString(",") { "?" }
        val args = Array(wordList.size + 3) { "" }
        args[0] = prefix
        args[1] = upperBound
        for (i in wordList.indices) args[i + 2] = wordList[i]
        args[wordList.size + 2] = limit.toString()
        db.rawQuery(
            "SELECT code, word FROM $TABLE_ENTRIES WHERE code > ? AND code < ? AND word IN ($placeholders) ORDER BY length(code) ASC, ord ASC LIMIT ?",
            args
        ).use { c ->
            while (c.moveToNext()) {
                val code = c.getString(0)
                if (code.startsWith(prefix)) {
                    out.add(code to c.getString(1))
                }
            }
        }
        return out
    }
}
