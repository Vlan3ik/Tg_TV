package ru.kiiy.telegramtv.data

data class VideoCard(
    val chatId: Long,
    val messageId: Long,
    val channel: String,
    val title: String,
    val publishedAt: Long,
    val durationSec: Int,
    val fileId: Int,
    val progressMs: Long = 0L,
    val completed: Boolean = false,
    val thumbnailFileId: Int? = null,
    val folderId: Int? = null,
    val lastViewedAt: Long = 0L,
    val albumId: Long = 0L,
    val sourceCaption: String? = null,
    val albumCaption: String? = null,
    val pinned: Boolean = false,
)

data class VideoCollection(
    val key: String,
    val title: String,
    val channel: String,
    val items: List<VideoCard>,
    val episodeSummary: String? = null,
) {
    val cover: VideoCard get() = items.first()
    val isAlbum: Boolean get() = cover.albumId != 0L
}

data class AlbumCaptionPart(val messageId: Long, val text: String)

fun latestAlbumCaption(current: AlbumCaptionPart?, incoming: AlbumCaptionPart): AlbumCaptionPart =
    if (current == null || incoming.messageId >= current.messageId) incoming else current

fun groupVideoCollections(videos: List<VideoCard>): List<VideoCollection> = videos
    .groupBy { video -> if (video.albumId > 0L) "album:${video.chatId}:${video.albumId}" else "video:${video.chatId}:${video.messageId}" }
    .map { (key, items) ->
        val ordered = items.sortedBy { it.messageId }
        VideoCollection(
            key = key,
            title = ordered.firstNotNullOfOrNull { VideoTitleFormatter.clean(it.sourceCaption).takeIf(String::isNotBlank) }
                ?: ordered.firstNotNullOfOrNull { VideoTitleFormatter.clean(it.albumCaption).takeIf(String::isNotBlank) }
                ?: ordered.first().title,
            channel = ordered.first().channel,
            items = ordered,
            episodeSummary = ordered.firstNotNullOfOrNull { VideoTitleFormatter.episodeSummary(it.sourceCaption) }
                ?: ordered.firstNotNullOfOrNull { VideoTitleFormatter.episodeSummary(it.albumCaption) },
        )
    }
    .sortedByDescending { it.items.maxOf { item -> item.publishedAt } }

enum class WatchState { NEW, IN_PROGRESS, COMPLETED }

/** Pure title rules; this is deliberately testable independently of TDLib. */
object VideoTitleFormatter {
    fun title(ownCaption: String?, repliedText: String?, linkTitle: String?, fileName: String?, channel: String, date: String): String {
        val readableFileName = fileName?.substringBeforeLast('.')?.trim().orEmpty()
        return clean(ownCaption).ifBlank { clean(repliedText) }.ifBlank { clean(linkTitle) }
            .ifBlank { readableFileName.takeUnless { it.matches(Regex("-?\\d{7,}")) }.orEmpty() }
            .ifBlank { "$channel · $date" }
    }

    fun clean(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val kept = value.lineSequence().map { line ->
            line.replace(Regex("https?://\\S+"), "")
                .replace(Regex("(?<!\\S)[#@][\\p{L}\\p{N}_]+"), "")
                .replace(Regex("[👉⬇️⭐🔥]+"), "")
                .trim()
        }.firstOrNull { it.isNotBlank() } ?: return ""
        return kept.replace(Regex("\\s+"), " ").trim().take(120)
    }

    fun episodeSummary(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val lines = value.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        return lines.drop(1).firstOrNull { line ->
            line.contains(Regex("(?i)сер(и|ия|ии|ий)|эпизод|часть|\\d+\\s*[-–—]\\s*\\d+"))
        }?.let(::clean)?.takeIf(String::isNotBlank)
    }
}
