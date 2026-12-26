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
        private const val DB_VERSION = 1
        private const val TABLE_ENTRIES = "cin_entries"
        private const val TABLE_META = "cin_meta"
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_ENTRIES")
        db.execSQL("DROP TABLE IF EXISTS $TABLE_META")
        onCreate(db)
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
}
