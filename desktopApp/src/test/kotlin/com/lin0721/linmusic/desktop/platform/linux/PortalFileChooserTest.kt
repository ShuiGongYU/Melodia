package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.desktop.platform.ensureFileExtension
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PortalFileChooserTest {

    @Test
    fun buildsCaseInsensitiveGlobPatterns() {
        assertEquals("*.[mM][pP]3", buildCaseInsensitiveGlobPattern("mp3"))
        assertEquals("*.[fF][lL][aA][cC]", buildCaseInsensitiveGlobPattern("flac"))
        assertEquals("*.7[zZ]", buildCaseInsensitiveGlobPattern("7z"))
        assertEquals("*.[tT][aA][rR].[gG][zZ]", buildCaseInsensitiveGlobPattern("tar.gz"))
    }

    @Test
    fun buildsPortalFileFiltersWithExpectedDbusVariantSignature() {
        val filters = buildPortalFileFilters("*.mp3;*.flac;*.MP3")
        assertEquals(1, filters.size)
        val entry = filters.first()
        assertEquals("*.mp3, *.flac", entry.name)
        assertEquals(2, entry.rules.size)
        assertEquals(UInt32(0), entry.rules[0].type)
        assertEquals("*.[mM][pP]3", entry.rules[0].pattern)
        assertEquals(UInt32(0), entry.rules[1].type)
        assertEquals("*.[fF][lL][aA][cC]", entry.rules[1].pattern)

        assertEquals("a(sa(us))", Variant(filters, "a(sa(us))").sig)
        assertEquals("(sa(us))", Variant(entry, "(sa(us))").sig)

        assertTrue(buildPortalFileFilters("").isEmpty())
        assertTrue(buildPortalFileFilters("*").isEmpty())
        assertTrue(buildPortalFileFilters("*.*").isEmpty())
    }

    @Test
    fun encodesCurrentFolderAsNullTerminatedUtf8() {
        val path = "/home/user/音乐 目录"
        val encoded = encodePortalPathBytes(path)
        val expected = path.toByteArray(Charsets.UTF_8) + 0.toByte()
        assertArrayEquals(expected, encoded)
        assertEquals(0.toByte(), encoded.last())
    }

    @Test
    fun parsesFileUrisWithUnicodeAndSpecialCharacters() {
        assertEquals(
            File("/home/user/中文 音乐/100%#a+b+c.mp3"),
            parsePortalFileUri("file:///home/user/%E4%B8%AD%E6%96%87%20%E9%9F%B3%E4%B9%90/100%25%23a%2Bb+c.mp3")
        )
        assertEquals(
            File("/tmp/localhost file.flac"),
            parsePortalFileUri("file://localhost/tmp/localhost%20file.flac")
        )
        assertNull(parsePortalFileUri("http://example.com/a.mp3"))
        assertNull(parsePortalFileUri("content://media/external/audio/1"))
        assertNull(parsePortalFileUri("file://remotehost/share/a.mp3"))
        assertNull(parsePortalFileUri("file:///tmp/bad%2"))
        assertNull(parsePortalFileUri("file:///tmp/bad%ZZ"))
        assertNull(parsePortalFileUri("file:///tmp/null%00byte.mp3"))
        assertNull(parsePortalFileUri("not a valid uri"))
    }

    @Test
    fun mapsResponseCodesAndUrisToResultStates() {
        val ok = mapPortalFileChooserResponse(
            0,
            mapOf("uris" to Variant(arrayOf("file:///a/b.mp3", "http://ignore/x", "file:///a/%E6%AD%8C.flac"), "as"))
        )
        assertEquals(
            PortalFileChooserResult.Selected(listOf(File("/a/b.mp3"), File("/a/歌.flac"))),
            ok
        )

        val okList = mapPortalFileChooserResponse(
            0,
            mapOf("uris" to Variant(listOf("file:///only/one.wav"), "as"))
        )
        assertEquals(
            PortalFileChooserResult.Selected(listOf(File("/only/one.wav"))),
            okList
        )

        assertEquals(
            PortalFileChooserResult.Cancelled,
            mapPortalFileChooserResponse(0, mapOf("uris" to Variant(emptyArray<String>(), "as")))
        )
        assertEquals(
            PortalFileChooserResult.Unavailable,
            mapPortalFileChooserResponse(0, emptyMap())
        )
        assertEquals(
            PortalFileChooserResult.Unavailable,
            mapPortalFileChooserResponse(0, mapOf("uris" to Variant(arrayOf("http://only/invalid"), "as")))
        )
        assertEquals(
            PortalFileChooserResult.Cancelled,
            mapPortalFileChooserResponse(1, emptyMap())
        )
        assertEquals(
            PortalFileChooserResult.Unavailable,
            mapPortalFileChooserResponse(2, emptyMap())
        )
        assertEquals(
            PortalFileChooserResult.Unavailable,
            mapPortalFileChooserResponse(99, emptyMap())
        )
    }

    @Test
    fun checksPortalFeatureVersionsAndNormalizesSaveExtension() {
        assertFalse(supportsPortalDirectoryChooser(2))
        assertTrue(supportsPortalDirectoryChooser(3))
        assertTrue(supportsPortalDirectoryChooser(4))

        assertFalse(supportsPortalOpenCurrentFolder(3))
        assertTrue(supportsPortalOpenCurrentFolder(4))
        assertTrue(supportsPortalOpenCurrentFolder(5))

        assertEquals(4, parsePortalVersion(Variant(UInt32(4))))
        assertEquals(3, parsePortalVersion(UInt32(3)))
        assertNull(parsePortalVersion("4"))
        assertNull(parsePortalVersion(null))

        assertEquals(File("/a/cover.png"), ensureFileExtension(File("/a/cover"), "png"))
        assertEquals(File("/a/cover.PNG"), ensureFileExtension(File("/a/cover.PNG"), "png"))
    }
}
