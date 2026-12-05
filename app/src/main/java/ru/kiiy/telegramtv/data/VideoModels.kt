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
)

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
}
