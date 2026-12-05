package ru.kiiy.telegramtv.data

import java.util.Locale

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
    val sourceFileName: String? = null,
)

data class VideoCollection(
    val key: String,
    val title: String,
    val channel: String,
    val items: List<VideoCard>,
    val episodeSummary: String? = null,
    val forceCollection: Boolean = false,
    val sourcePosts: List<VideoCollection> = emptyList(),
) {
    val cover: VideoCard get() = items.first()
    val isAlbum: Boolean get() = forceCollection || cover.albumId != 0L
}

data class VideoPlaylist(val key: String, val title: String, val channel: String, val posts: List<VideoCollection>) {
    fun asCollection(): VideoCollection = VideoCollection(
        key = key,
        title = title,
        channel = channel,
        items = posts.flatMap { it.items }.sortedBy { it.messageId },
        episodeSummary = "${posts.size} публикации",
        forceCollection = true,
        sourcePosts = posts,
    )
}

data class AlbumCaptionPart(val messageId: Long, val text: String)

fun latestAlbumCaption(current: AlbumCaptionPart?, incoming: AlbumCaptionPart): AlbumCaptionPart =
    if (current == null || incoming.messageId >= current.messageId) incoming else current

fun groupSeriesPlaylists(collections: List<VideoCollection>): List<VideoPlaylist> = collections
    .mapNotNull { collection ->
        val normalized = canonicalSeriesTitle(collection.title)
        if (normalized.isBlank() || collection.items.none { !it.sourceCaption.isNullOrBlank() || !it.albumCaption.isNullOrBlank() }) null else normalized to collection
    }
    .groupBy({ it.first.lowercase(Locale.ROOT) to it.second.cover.chatId }, { it.second })
    .mapNotNull { (key, posts) ->
        if (posts.size < 2) null else VideoPlaylist("playlist:${key.second}:${key.first}", posts.first().let { canonicalSeriesTitle(it.title) }, posts.first().channel, posts.sortedBy { it.items.minOf { item -> item.messageId } })
    }
    .sortedBy { it.title }

private fun canonicalSeriesTitle(value: String): String = value
    .replace(Regex("\\b\\d{1,2}[./-]\\d{1,2}[./-]\\d{2,4}\\b"), " ")
    .replace(Regex("(?i)\\b(?:2160p|1440p|1080p|720p|480p|4k|web[- ]?dl|hdtv)\\b"), " ")
    .replace(Regex("(?i)\\b(?:серии?|эпизоды?|часть)\\s*\\d+(?:\\s*[-–—+]\\s*\\d+)*"), " ")
    .replace(Regex("\\s+"), " ")
    .trim(' ', '·', '-', '–', '—')

fun groupVideoCollections(videos: List<VideoCard>): List<VideoCollection> = videos
    .groupBy { video -> if (video.albumId > 0L) "album:${video.chatId}:${video.albumId}" else "video:${video.chatId}:${video.messageId}" }
    .map { (key, items) ->
        val ordered = items.sortedBy { it.messageId }
        VideoCollection(
            key = key,
            title = ordered.firstNotNullOfOrNull { VideoTitleFormatter.clean(it.sourceCaption).takeIf(String::isNotBlank) }
                ?.let(VideoTitleFormatter::heading)
                ?: ordered.firstNotNullOfOrNull { VideoTitleFormatter.clean(it.albumCaption).takeIf(String::isNotBlank) }
                    ?.let(VideoTitleFormatter::heading)
                ?: VideoTitleFormatter.displayTitle(ordered.first()),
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
    private val quality = Regex("(?i)\b(?:2160p|1440p|1080p|720p|480p|4k)\b")
    private val date = Regex("\b\d{1,2}[./-]\d{1,2}[./-]\d{2,4}\b")
    private val episode = Regex("(?i)(?:серии?\s+\d+(?:\s*[-–—]\s*\d+)?|\d+(?:\s*[-–—]\s*\d+)?\s+сер(?:ия|ии|ий))")
    private val serviceLine = Regex("(?i)^(?:таймкоды?|timecodes?|timestamps?|описание|ссылки)\s*[:：]?$|^\d{1,2}:\d{2}(?::\d{2})?.*")

    fun title(ownCaption: String?, repliedText: String?, linkTitle: String?, fileName: String?, channel: String, date: String): String =
        clean(ownCaption).ifBlank { clean(repliedText) }.ifBlank { clean(linkTitle) }
            .ifBlank { readableFileName(fileName) }.ifBlank { "$channel · $date" }

    fun clean(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return value.replace('\u00a0', ' ').lineSequence().map { line ->
            line.replace(Regex("(?i)(?:https?://|t\.me/)\S+"), "")
                .replace(Regex("(?<!\S)[#@][\p{L}\p{N}_]+(?:@[\p{L}\p{N}_]+)?"), "")
                .replace(Regex("[👉⬇⭐🔥\uFE0F]+"), "")
                .replace(Regex("\s+"), " ").trim()
        }.firstOrNull { it.isNotBlank() && !serviceLine.matches(it) }.orEmpty().take(120)
    }

    /** Keep meaningful words; never display machine identifiers as a film title. */
    fun readableFileName(value: String?): String {
        val raw = value.orEmpty().replace(Regex("(?i)\.(?:mp4|mkv|webm|mov|avi|m4v)$"), "").trim()
        if (raw.isBlank() || raw.matches(Regex("-?\d+(?: \(\d+\))?")) ||
            raw.matches(Regex("(?i)[a-f0-9]{24,}")) ||
            raw.matches(Regex("(?i)(?:IMG|VID|video|ScreenRecording|recording|part)[_ -].*")) ||
            raw.matches(Regex("\d{8}_[A-Za-z0-9_-]+"))) return ""
        return raw.replace(Regex("@[\p{L}\p{N}_]+"), "")
            .replace('_', ' ').replace(Regex("\s+"), " ").trim().take(120)
    }

    fun heading(value: String): String {
        val cleaned = clean(value)
        return quality.replace(date.replace(episode.replace(cleaned, ""), ""), "")
            .replace(Regex("(?i)^.{1,30}\sсмотрит:\s*"), "")
            .replace(Regex("\s*\|\s*"), " · ")
            .replace(Regex("\s+"), " ").trim(' ', '·', ',', '|', '-', '–', '—')
            .ifBlank { cleaned }
    }

    fun displayTitle(video: VideoCard): String {
        val caption = clean(video.sourceCaption).ifBlank { clean(video.albumCaption) }
        if (caption.isNotBlank()) return heading(caption)
        val oldFallback = video.title == video.channel || video.title.startsWith("${video.channel} ·") || serviceLine.matches(video.title)
        return readableFileName(video.sourceFileName ?: video.title.takeUnless { oldFallback }).ifBlank {
            "Видео · " + java.text.SimpleDateFormat("d MMM, HH:mm", Locale.forLanguageTag("ru")).format(java.util.Date(video.publishedAt))
        }
    }

    fun episodeSummary(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val line = value.replace('\u00a0', ' ').lineSequence().firstOrNull { episode.containsMatchIn(it) } ?: return null
        val match = episode.find(line) ?: return null
        val suffix = if (line.substring(match.range.last + 1).contains("казино", true)) " + казино" else ""
        return match.value.replace(Regex("\s*[-–—]\s*"), "–") + suffix
    }

    fun metadata(video: VideoCard): String? {
        val caption = video.sourceCaption ?: video.albumCaption ?: video.sourceFileName ?: video.title
        return listOfNotNull(episodeSummary(caption), date.find(caption)?.value, quality.find(caption)?.value)
            .distinct().joinToString(" · ").takeIf { it.isNotBlank() }
    }

    fun itemTitle(video: VideoCard, index: Int, inCollection: Boolean): String {
        if (!inCollection) return displayTitle(video)
        val file = readableFileName(video.sourceFileName ?: video.title)
        episode.find(file)?.let { return it.value.replaceFirstChar { c -> c.titlecase(Locale.forLanguageTag("ru")) } }
        Regex("(?i)казино(?:\s+(\d+))?").find(file)?.let { return it.value.replaceFirstChar { c -> c.titlecase() } }
        Regex("(?i)часть\s+\d+").find(file)?.let { return it.value.replaceFirstChar { c -> c.titlecase() } }
        return if (file.isNotBlank() && clean(video.sourceCaption).isBlank()) heading(file) else "Видео ${index + 1}"
    }
}
