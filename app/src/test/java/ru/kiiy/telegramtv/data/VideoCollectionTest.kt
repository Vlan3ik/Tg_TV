package ru.kiiy.telegramtv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCollectionTest {
    @Test
    fun explicitEpisodeRangeRemainsVisibleInCollectionTitle() {
        val video = video(1L, 1L, 77L, "Тетрадь смерти\nСерии 33–37 + казино")
        val collection = groupVideoCollections(listOf(video)).single()
        assertEquals("Тетрадь смерти", collection.title)
        assertEquals("Серии 33–37 + казино", collection.episodeSummary)
    }
    private fun video(chat: Long, message: Long, album: Long, caption: String?, progress: Long = 0L) = VideoCard(
        chatId = chat,
        messageId = message,
        channel = "Канал",
        title = "Канал · дата",
        publishedAt = message,
        durationSec = 10,
        fileId = message.toInt(),
        progressMs = progress,
        albumId = album,
        sourceCaption = caption,
        albumCaption = if (caption == null) "Общая подпись" else null,
    )

    @Test fun sameAlbumIdInDifferentChatsStaysSeparate() {
        val groups = groupVideoCollections(listOf(video(1, 2, 77, "Один"), video(2, 3, 77, "Два")))
        assertEquals(2, groups.size)
    }

    @Test fun albumWithOneLoadedItemStillOpensAsAlbum() {
        val group = groupVideoCollections(listOf(video(1, 2, 77, "Подпись"))).single()
        assertTrue(group.isAlbum)
    }

    @Test fun partialAlbumKeepsAllItemsWhenShelfFiltersByProgress() {
        val groups = groupVideoCollections(listOf(video(1, 2, 77, "Общая"), video(1, 3, 77, null, 2_000)))
        val continueGroups = groups.filter { it.items.any { item -> item.progressMs > 0L && !item.completed } }
        assertEquals(2, continueGroups.single().items.size)
        assertEquals("Общая", continueGroups.single().title)
    }
    @Test fun captionFromLaterElementSurvivesOlderPage() {
        val current = latestAlbumCaption(null, AlbumCaptionPart(200, "Подпись последнего элемента"))
        val result = latestAlbumCaption(current, AlbumCaptionPart(100, "Старая подпись"))
        assertEquals("Подпись последнего элемента", result.text)
    }

    @Test fun albumCaptionDoesNotReplaceIndividualCaption() {
        val group = groupVideoCollections(listOf(video(1, 2, 77, "Своя подпись"), video(1, 3, 77, null))).single()
        assertEquals("Своя подпись", group.title)
    }
}
