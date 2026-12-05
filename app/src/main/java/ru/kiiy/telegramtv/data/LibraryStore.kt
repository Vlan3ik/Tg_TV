package ru.kiiy.telegramtv.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.Executors

data class SavedWatchProgress(val positionMs: Long, val completed: Boolean, val lastViewedAt: Long = 0L)

/** Local metadata and progress store. Telegram media itself is never persisted here. */
class LibraryStore(context: Context, databaseName: String = "video-library.db") : SQLiteOpenHelper(context, databaseName, null, 10) {
    private val writeExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE videos (
            chat_id INTEGER NOT NULL, message_id INTEGER NOT NULL, channel_title TEXT NOT NULL,
            title TEXT NOT NULL, published_at INTEGER NOT NULL, duration_sec INTEGER NOT NULL,
            file_id INTEGER NOT NULL, thumbnail_file_id INTEGER, folder_id INTEGER,
            watch_state TEXT NOT NULL DEFAULT 'NEW', position_ms INTEGER NOT NULL DEFAULT 0,
            completed INTEGER NOT NULL DEFAULT 0, last_started_at INTEGER,
            album_id INTEGER NOT NULL DEFAULT 0, source_file_name TEXT, source_caption TEXT, album_caption TEXT, pinned INTEGER NOT NULL DEFAULT 0,
            last_viewed_at INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(chat_id, message_id))""")
        db.execSQL("CREATE INDEX videos_by_published ON videos(published_at DESC)")
        db.execSQL("CREATE INDEX videos_by_state ON videos(watch_state, last_viewed_at DESC)")
        db.execSQL("CREATE INDEX videos_by_folder ON videos(folder_id, published_at DESC)")
        db.execSQL("CREATE TABLE video_folders (folder_id INTEGER NOT NULL, chat_id INTEGER NOT NULL, message_id INTEGER NOT NULL, PRIMARY KEY(folder_id, chat_id, message_id))")
        db.execSQL("CREATE INDEX video_folders_by_video ON video_folders(chat_id, message_id)")
        db.execSQL("CREATE TABLE favorites (account_id INTEGER NOT NULL, chat_id INTEGER NOT NULL, message_id INTEGER NOT NULL, added_at INTEGER NOT NULL, PRIMARY KEY(account_id, chat_id, message_id))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE videos ADD COLUMN folder_id INTEGER")
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE videos ADD COLUMN last_viewed_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE INDEX IF NOT EXISTS videos_by_folder ON videos(folder_id, published_at DESC)")
        }
        if (oldVersion < 4) {
            db.execSQL("CREATE TABLE IF NOT EXISTS video_folders (folder_id INTEGER NOT NULL, chat_id INTEGER NOT NULL, message_id INTEGER NOT NULL, PRIMARY KEY(folder_id, chat_id, message_id))")
            db.execSQL("CREATE INDEX IF NOT EXISTS video_folders_by_video ON video_folders(chat_id, message_id)")
            db.execSQL("INSERT OR IGNORE INTO video_folders(folder_id, chat_id, message_id) SELECT folder_id, chat_id, message_id FROM videos WHERE folder_id IS NOT NULL")
        }
        if (oldVersion < 5) db.execSQL("ALTER TABLE videos ADD COLUMN album_id INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 6) db.execSQL("ALTER TABLE videos ADD COLUMN source_caption TEXT")
        if (oldVersion < 7) db.execSQL("ALTER TABLE videos ADD COLUMN album_caption TEXT")
        if (oldVersion < 8) db.execSQL("ALTER TABLE videos ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 10) db.execSQL("ALTER TABLE videos ADD COLUMN source_file_name TEXT")
        if (oldVersion < 9) db.execSQL("CREATE TABLE IF NOT EXISTS favorites (account_id INTEGER NOT NULL, chat_id INTEGER NOT NULL, message_id INTEGER NOT NULL, added_at INTEGER NOT NULL, PRIMARY KEY(account_id, chat_id, message_id))")
    }

    @Synchronized fun upsert(video: VideoCard) {
        val values = ContentValues().apply {
            put("chat_id", video.chatId); put("message_id", video.messageId)
            put("channel_title", video.channel); put("title", video.title)
            put("published_at", video.publishedAt); put("duration_sec", video.durationSec)
            put("file_id", video.fileId); putNullable("thumbnail_file_id", video.thumbnailFileId)
            putNullable("folder_id", video.folderId)
            put("album_id", video.albumId)
            putNullable("source_file_name", video.sourceFileName)
            putNullable("source_caption", video.sourceCaption)
            putNullable("album_caption", video.albumCaption)
            put("pinned", if (video.pinned) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("videos", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        val syncValues = ContentValues(values).apply { remove("pinned") }
        writableDatabase.update("videos", syncValues, "chat_id=? AND message_id=?", arrayOf(video.chatId.toString(), video.messageId.toString()))
        video.folderId?.let { folderId ->
            writableDatabase.insertWithOnConflict("video_folders", null, ContentValues().apply {
                put("folder_id", folderId); put("chat_id", video.chatId); put("message_id", video.messageId)
            }, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    @Synchronized fun progress(chatId: Long, messageId: Long): SavedWatchProgress? = readableDatabase.query(
        "videos", arrayOf("position_ms", "completed", "last_viewed_at"), "chat_id=? AND message_id=?",
        arrayOf(chatId.toString(), messageId.toString()), null, null, null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) null else SavedWatchProgress(cursor.getLong(0), cursor.getInt(1) != 0, cursor.getLong(2))
    }

    @Synchronized fun loadVideos(folderId: Int?): List<VideoCard> = readableDatabase.query(
        "videos",
        arrayOf("chat_id", "message_id", "channel_title", "title", "published_at", "duration_sec", "file_id", "thumbnail_file_id", "folder_id", "position_ms", "completed", "last_viewed_at", "album_id", "source_caption", "album_caption", "pinned", "source_file_name"),
        folderId?.let { "EXISTS (SELECT 1 FROM video_folders vf WHERE vf.folder_id=? AND vf.chat_id=videos.chat_id AND vf.message_id=videos.message_id)" }, folderId?.let { arrayOf(it.toString()) }, null, null, "published_at DESC",
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(VideoCard(
                chatId = cursor.getLong(0), messageId = cursor.getLong(1), channel = cursor.getString(2),
                title = cursor.getString(3), publishedAt = cursor.getLong(4), durationSec = cursor.getInt(5),
                fileId = cursor.getInt(6), thumbnailFileId = cursor.getIntOrNull(7), folderId = folderId ?: cursor.getIntOrNull(8),
                progressMs = cursor.getLong(9), completed = cursor.getInt(10) != 0, lastViewedAt = cursor.getLong(11), albumId = cursor.getLong(12), sourceCaption = cursor.getStringOrNull(13), albumCaption = cursor.getStringOrNull(14), pinned = cursor.getInt(15) != 0, sourceFileName = cursor.getStringOrNull(16),
            ))
        }
    }

    fun saveProgress(video: VideoCard, positionMs: Long, completed: Boolean) {
        val now = System.currentTimeMillis()
        writeExecutor.execute {
            synchronized(this) {
                val db = writableDatabase
                db.beginTransaction()
                try {
                    upsert(video)
                    db.update("videos", ContentValues().apply {
                        put("position_ms", positionMs.coerceAtLeast(0L))
                        put("completed", if (completed) 1 else 0)
                        put("watch_state", if (completed) "COMPLETED" else if (positionMs > 0) "IN_PROGRESS" else "NEW")
                        put("last_started_at", now); put("last_viewed_at", now)
                    }, "chat_id=? AND message_id=?", arrayOf(video.chatId.toString(), video.messageId.toString()))
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            }
        }
    }

    fun deleteVideo(chatId: Long, messageId: Long) {
        writeExecutor.execute { synchronized(this) { writableDatabase.delete("videos", "chat_id=? AND message_id=?", arrayOf(chatId.toString(), messageId.toString())) } }
    }

    fun updateAlbumCaption(chatId: Long, albumId: Long, caption: String) {
        writeExecutor.execute {
            synchronized(this) {
                writableDatabase.update("videos", ContentValues().apply { put("album_caption", caption) }, "chat_id=? AND album_id=?", arrayOf(chatId.toString(), albumId.toString()))
            }
        }
    }

    fun setPinned(chatId: Long, messageId: Long, pinned: Boolean) {
        writeExecutor.execute {
            synchronized(this) {
                writableDatabase.update("videos", ContentValues().apply { put("pinned", if (pinned) 1 else 0) }, "chat_id=? AND message_id=?", arrayOf(chatId.toString(), messageId.toString()))
            }
        }
    }

    @Synchronized fun loadFavoriteKeys(accountId: Long): Set<String> = readableDatabase.query(
        "favorites", arrayOf("chat_id", "message_id"), "account_id=?", arrayOf(accountId.toString()), null, null, "added_at DESC",
    ).use { cursor ->
        buildSet { while (cursor.moveToNext()) add("${cursor.getLong(0)}:${cursor.getLong(1)}") }
    }

    fun setFavorite(accountId: Long, chatId: Long, messageId: Long, favorite: Boolean) {
        writeExecutor.execute {
            synchronized(this) {
                if (favorite) writableDatabase.insertWithOnConflict("favorites", null, ContentValues().apply {
                    put("account_id", accountId); put("chat_id", chatId); put("message_id", messageId); put("added_at", System.currentTimeMillis())
                }, SQLiteDatabase.CONFLICT_IGNORE)
                else writableDatabase.delete("favorites", "account_id=? AND chat_id=? AND message_id=?", arrayOf(accountId.toString(), chatId.toString(), messageId.toString()))
            }
        }
    }

    override fun close() {
        writeExecutor.shutdown()
        try { writeExecutor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        super.close()
    }

    private fun ContentValues.putNullable(key: String, value: Int?) { if (value == null) putNull(key) else put(key, value) }
    private fun ContentValues.putNullable(key: String, value: String?) { if (value == null) putNull(key) else put(key, value) }
    private fun android.database.Cursor.getIntOrNull(index: Int): Int? = if (isNull(index)) null else getInt(index)
    private fun android.database.Cursor.getStringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)
}
