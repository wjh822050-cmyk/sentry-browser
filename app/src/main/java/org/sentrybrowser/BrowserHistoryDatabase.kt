package org.sentrybrowser

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class BrowserHistoryEntry(
    val id: Long,
    val title: String,
    val url: String,
    val visitedAt: Long
)

class BrowserHistoryDatabase(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_HISTORY (
                $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_TITLE TEXT NOT NULL,
                $COLUMN_URL TEXT NOT NULL,
                $COLUMN_VISITED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX idx_history_visited_at ON $TABLE_HISTORY($COLUMN_VISITED_AT DESC)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_history_visited_at ON $TABLE_HISTORY($COLUMN_VISITED_AT DESC)"
            )
        }
    }

    fun addVisit(url: String, title: String): Long {
        val values = ContentValues().apply {
            put(COLUMN_TITLE, title.ifBlank { url })
            put(COLUMN_URL, url)
            put(COLUMN_VISITED_AT, System.currentTimeMillis())
        }
        return writableDatabase.insert(TABLE_HISTORY, null, values)
    }

    fun updateTitleForUrl(url: String, title: String) {
        if (url.isBlank() || title.isBlank()) return
        val values = ContentValues().apply { put(COLUMN_TITLE, title) }
        writableDatabase.update(
            TABLE_HISTORY,
            values,
            "$COLUMN_URL = ?",
            arrayOf(url)
        )
    }

    fun getRecentHistory(limit: Int = 100): List<BrowserHistoryEntry> {
        val entries = mutableListOf<BrowserHistoryEntry>()
        readableDatabase.query(
            TABLE_HISTORY,
            arrayOf(COLUMN_ID, COLUMN_TITLE, COLUMN_URL, COLUMN_VISITED_AT),
            null,
            null,
            null,
            null,
            "$COLUMN_VISITED_AT DESC",
            limit.coerceIn(1, 500).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                entries += BrowserHistoryEntry(
                    id = cursor.getLong(0),
                    title = cursor.getString(1).orEmpty(),
                    url = cursor.getString(2).orEmpty(),
                    visitedAt = cursor.getLong(3)
                )
            }
        }
        return entries
    }

    fun clearHistory() {
        writableDatabase.delete(TABLE_HISTORY, null, null)
    }

    companion object {
        private const val DATABASE_NAME = "sentry_browser_history.db"
        private const val DATABASE_VERSION = 1
        private const val TABLE_HISTORY = "browser_history"
        private const val COLUMN_ID = "id"
        private const val COLUMN_TITLE = "title"
        private const val COLUMN_URL = "url"
        private const val COLUMN_VISITED_AT = "visited_at"
    }
}
