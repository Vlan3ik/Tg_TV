package ru.kiiy.telegramtv.player

/** Pure TDLib range coverage rules, kept separate so EOF/seek behavior is testable. */
object RangeCoverage {
    fun covers(fileSize: Long, downloadOffset: Long, downloadedPrefixSize: Long, requestOffset: Long, requestLength: Long, completed: Boolean): Boolean {
        if (requestOffset < 0 || requestLength <= 0 || downloadOffset < 0 || downloadedPrefixSize < 0) return false
        val requestedEnd = requestOffset + requestLength
        if (requestedEnd <= requestOffset) return false
        val targetEnd = if (fileSize > 0) minOf(requestedEnd, fileSize) else requestedEnd
        if (targetEnd <= requestOffset) return false
        val availableStart = if (completed) 0L else downloadOffset
        val availableEnd = if (completed && fileSize > 0) fileSize else downloadOffset + downloadedPrefixSize
        return requestOffset >= availableStart && targetEnd <= availableEnd
    }
}
