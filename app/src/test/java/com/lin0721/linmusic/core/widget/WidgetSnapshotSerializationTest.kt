package com.lin0721.linmusic.core.widget

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetSnapshotSerializationTest {

    @Test
    fun `legacy lyric snapshot without cover fields deserializes with defaults`() {
        val legacyJson = """
            {
                "title": "夜曲",
                "artist": "周杰伦",
                "isPlaying": true,
                "previous": "上一句",
                "current": "当前句",
                "next": "下一句",
                "afterNext": "下下句",
                "tone": {"fill": -1, "highlight": -1}
            }
        """.trimIndent()

        val decoded = widgetJson.decodeFromString<LyricSnapshot>(legacyJson)

        assertEquals("夜曲", decoded.title)
        assertEquals("周杰伦", decoded.artist)
        assertEquals("", decoded.coverUrl)
        assertNull(decoded.coverPath)
        assertEquals("当前句", decoded.current)
    }

    @Test
    fun `lyric snapshot with cover fields round trips`() {
        val original = LyricSnapshot(
            title = "晴天",
            artist = "周杰伦",
            coverUrl = "https://example.com/cover.jpg",
            coverPath = "/cache/cover_320.png",
            isPlaying = true,
            current = "故事的小黄花",
            next = "从出生那年就飘着"
        )

        val encoded = widgetJson.encodeToString(original)
        val decoded = widgetJson.decodeFromString<LyricSnapshot>(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun `recognition snapshot defaults and round trip`() {
        val decodedDefaults = widgetJson.decodeFromString<RecognitionWidgetSnapshot>("{}")
        assertEquals(RecognitionWidgetPhase.IDLE, decodedDefaults.phase)
        assertEquals(0L, decodedDefaults.songId)
        assertEquals("", decodedDefaults.title)
        assertEquals("", decodedDefaults.artist)
        assertEquals("", decodedDefaults.coverUrl)
        assertNull(decodedDefaults.coverPath)

        val original = RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.FOUND,
            songId = 123456L,
            title = "七里香",
            artist = "周杰伦",
            coverUrl = "https://example.com/qilixiang.jpg",
            coverPath = "/cache/qilixiang.png",
            recognizedAtMs = 1_700_000_000_000L,
            tone = WidgetTone(fill = 0xFF334455.toInt(), highlight = 0xFFAABBCC.toInt())
        )
        val decoded = widgetJson.decodeFromString<RecognitionWidgetSnapshot>(widgetJson.encodeToString(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `normalize recognition snapshot downgrades stale listening and expired found`() {
        val now = 2_000_000_000L
        val listening = RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.LISTENING,
            title = "稻香",
            artist = "周杰伦"
        )
        val normalizedListening = normalizeRecognitionSnapshot(listening, now, isRunning = false) { true }
        assertEquals(RecognitionWidgetPhase.IDLE, normalizedListening.phase)
        assertEquals("稻香", normalizedListening.title)

        val expiredFound = RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.FOUND,
            songId = 1L,
            title = "晴天",
            artist = "周杰伦",
            coverPath = "/cache/a.png",
            recognizedAtMs = now - RECENT_FOUND_WINDOW_MS - 1_000L,
            tone = WidgetTone(fill = 0xFF112233.toInt(), highlight = 0xFF445566.toInt())
        )
        val normalizedExpired = normalizeRecognitionSnapshot(expiredFound, now, isRunning = false) { true }
        assertEquals(RecognitionWidgetPhase.IDLE, normalizedExpired.phase)
        assertNull(normalizedExpired.coverPath)
        assertEquals("晴天", normalizedExpired.title)

        val freshMissingCover = expiredFound.copy(recognizedAtMs = now - 60_000L)
        val normalizedMissingCover = normalizeRecognitionSnapshot(freshMissingCover, now, isRunning = false) { false }
        assertEquals(RecognitionWidgetPhase.FOUND, normalizedMissingCover.phase)
        assertNull(normalizedMissingCover.coverPath)
    }
}
