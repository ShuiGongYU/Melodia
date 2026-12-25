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

}
