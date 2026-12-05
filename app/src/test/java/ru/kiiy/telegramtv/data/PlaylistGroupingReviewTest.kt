package ru.kiiy.telegramtv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistGroupingReviewTest {
    private fun post(chatId: Long, id: Long, title: String, explicit: Boolean = true) = VideoCollection(
        key = "post:" + chatId + ":" + id,
        title = title,
        channel = "Одинаковое имя канала",
        items = listOf(VideoCard(
            chatId = chatId,
            messageId = id,
            channel = "Одинаковое имя канала",
            title = title,
            publishedAt = id,
            durationSec = 60,
            fileId = id.toInt(),
            albumId = id,
            sourceCaption = if (explicit) title else null,
        )),
        episodeSummary = "Серии " + id + "–" + (id + 1),
    )

    @Test fun mergesExplicitSeriesAcrossDatesQualityAndCase() {
        val first = post(1, 10, "Токийский гуль 01.01.2026 720p")
        val second = post(1, 20, "ТОКИЙСКИЙ ГУЛЬ 02.01.2026 1080p")
        val playlist = groupSeriesPlaylists(listOf(second, first)).single()
        assertEquals(setOf(first.key, second.key), playlist.posts.map { it.key }.toSet())
        assertEquals(setOf(first.episodeSummary, second.episodeSummary), playlist.posts.map { it.episodeSummary }.toSet())
    }

    @Test fun doesNotMergeDifferentChatsWithIdenticalDisplayNames() {
        assertTrue(groupSeriesPlaylists(listOf(
            post(1, 10, "Токийский гуль 01.01.2026 720p"),
            post(2, 20, "Токийский гуль 02.01.2026 1080p"),
        )).isEmpty())
    }

    @Test fun doesNotInventSeriesFromFallbackChannelAndDate() {
        assertTrue(groupSeriesPlaylists(listOf(
            post(1, 10, "Канал · 01.01.2026", explicit = false),
            post(1, 20, "Канал · 02.01.2026", explicit = false),
        )).isEmpty())
    }

    @Test fun keepsDifferentAnimeSeparate() {
        val playlists = groupSeriesPlaylists(listOf(
            post(1, 10, "Токийский гуль 01.01.2026 720p"),
            post(1, 20, "Токийский гуль 02.01.2026 720p"),
            post(1, 30, "Тетрадь смерти 03.01.2026 720p"),
            post(1, 40, "Тетрадь смерти 04.01.2026 720p"),
        ))
        assertEquals(2, playlists.size)
        assertTrue(playlists.all { it.posts.size == 2 })
    }
}
