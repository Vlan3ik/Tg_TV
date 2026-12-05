package ru.kiiy.telegramtv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTitleFormatterTest {
    @Test
    fun usesCaptionBeforeFallbacks() {
        assertEquals(
            "Главный выпуск",
            VideoTitleFormatter.title("Главный выпуск\nhttps://t.me/example", "Ответ", "Ссылка", "clip.mp4", "Канал", "2026"),
        )
    }

    @Test
    fun fallsBackToFileNameAndChannel() {
        assertEquals("clip", VideoTitleFormatter.title(null, null, null, "clip.mp4", "Канал", "2026"))
        assertEquals("Канал · 2026", VideoTitleFormatter.title(null, null, null, null, "Канал", "2026"))
    }

    @Test
    fun ignoresTelegramNumericFileNames() {
        assertEquals("Канал · 2026", VideoTitleFormatter.title(null, null, null, "-2074093001299697385.mp4", "Канал", "2026"))
    }

    @Test
    fun limitsLongTitles() {
        val title = VideoTitleFormatter.clean("x".repeat(200))
        assertEquals(120, title.length)
        assertTrue(title.all { it == 'x' })
    }
}
