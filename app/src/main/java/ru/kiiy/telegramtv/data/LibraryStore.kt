package ru.kiiy.telegramtv.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Local-only index. Telegram folders and pins are never changed by this database. */
class LibraryStore(context: Context) : SQLiteOpenHelper(context, "video-library.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE videos (
            chat_id INTEGER NOT NULL, message_id INTEGER NOT NULL, channel_title TEXT NOT NULL,
            title TEXT NOT NULL, published_at INTEGER NOT NULL, duration_sec INTEGER NOT NULL,
            file_id INTEGER NOT NULL, thumbnail_file_id INTEGER, watch_state TEXT NOT NULL DEFAULT 'NEW',
            position_ms INTEGER NOT NULL DEFAULT 0, completed INTEGER NOT NULL DEFAULT 0,
            last_started_at INTEGER, PRIMARY KEY(chat_id, message_id))""")
        db.execSQL("CREATE INDEX videos_by_published ON videos(published_at DESC)")
        db.execSQL("CREATE INDEX videos_by_state ON videos(watch_state, last_started_at DESC)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}
