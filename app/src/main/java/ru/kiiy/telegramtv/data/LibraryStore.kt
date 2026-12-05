package ru.kiiy.telegramtv.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues

data class SavedWatchProgress(val positionMs: Long, val completed: Boolean)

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

    fun upsert(video: VideoCard) {
        writableDatabase.insertWithOnConflict("videos", null, ContentValues().apply {
            put("chat_id", video.chatId); put("message_id", video.messageId)
            put("channel_title", video.channel); put("title", video.title)
            put("published_at", video.publishedAt); put("duration_sec", video.durationSec)
            put("file_id", video.fileId); video.thumbnailFileId?.let { put("thumbnail_file_id", it) }
        }, SQLiteDatabase.CONFLICT_IGNORE)
        writableDatabase.update("videos", ContentValues().apply {
            put("channel_title", video.channel); put("title", video.title)
            put("published_at", video.publishedAt); put("duration_sec", video.durationSec)
            put("file_id", video.fileId); video.thumbnailFileId?.let { put("thumbnail_file_id", it) }
        }, "chat_id=? AND message_id=?", arrayOf(video.chatId.toString(), video.messageId.toString()))
    }

    fun progress(chatId: Long, messageId: Long): SavedWatchProgress? = readableDatabase.query(
        "videos", arrayOf("position_ms", "completed"), "chat_id=? AND message_id=?",
        arrayOf(chatId.toString(), messageId.toString()), null, null, null
    ).use { cursor -> if (!cursor.moveToFirst()) null else SavedWatchProgress(cursor.getLong(0), cursor.getInt(1) != 0) }

    fun loadVideos(): List<VideoCard> = readableDatabase.query(
        "videos", arrayOf("chat_id", "message_id", "channel_title", "title", "published_at", "duration_sec", "file_id", "thumbnail_file_id", "position_ms", "completed"),
        null, null, null, null, "published_at DESC"
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(VideoCard(
                chatId = cursor.getLong(0), messageId = cursor.getLong(1), channel = cursor.getString(2),
                title = cursor.getString(3), publishedAt = cursor.getLong(4), durationSec = cursor.getInt(5),
                fileId = cursor.getInt(6), thumbnailFileId = if (cursor.isNull(7)) null else cursor.getInt(7),
                progressMs = cursor.getLong(8), completed = cursor.getInt(9) != 0,
            ))
        }
    }

    fun saveProgress(video: VideoCard, positionMs: Long, completed: Boolean) {
        upsert(video)
        writableDatabase.update("videos", ContentValues().apply {
            put("position_ms", positionMs); put("completed", if (completed) 1 else 0)
            put("watch_state", if (completed) "COMPLETED" else if (positionMs > 0) "IN_PROGRESS" else "NEW")
            put("last_started_at", System.currentTimeMillis())
        }, "chat_id=? AND message_id=?", arrayOf(video.chatId.toString(), video.messageId.toString()))
    }
}
