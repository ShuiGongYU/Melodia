package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackWorkDisplayTest {
    private val sampleWork = TrackWorkInfo(
        songId = 100L,
        movementName = "1. Allegro",
        workName = "Piano Sonata No.1",
        composer = "Ludwig van Beethoven",
        performers = emptyList()
    )

    @Test
    fun returnsFullTitleAndArtistWhenWorkMissingOrSongIdMismatched() {
        val missing = resolveTrackWorkDisplay(100L, "Full Title", "Artist", null)
        assertEquals("Full Title", missing.primaryTitle)
        assertNull(missing.workName)
        assertEquals("Artist", missing.miniSubtitle)

        val mismatched = resolveTrackWorkDisplay(200L, "Full Title", "Artist", sampleWork)
        assertEquals("Full Title", mismatched.primaryTitle)
        assertNull(mismatched.workName)
        assertEquals("Artist", mismatched.miniSubtitle)

        val nullSongId = resolveTrackWorkDisplay(null, "Full Title", "Artist", sampleWork)
        assertEquals("Full Title", nullSongId.primaryTitle)
        assertNull(nullSongId.workName)
        assertEquals("Artist", nullSongId.miniSubtitle)
    }

    @Test
    fun usesMovementAndWorkWithComposerWhenMatched() {
        val resolved = resolveTrackWorkDisplay(100L, "Full Title", "Artist", sampleWork)
        assertEquals("1. Allegro", resolved.primaryTitle)
        assertEquals("Piano Sonata No.1", resolved.workName)
        assertEquals("Piano Sonata No.1 · Ludwig van Beethoven", resolved.miniSubtitle)
    }

    @Test
    fun omitsComposerFromMiniSubtitleWhenComposerBlank() {
        val noComposer = sampleWork.copy(composer = "  ")
        val resolved = resolveTrackWorkDisplay(100L, "Full Title", "Artist", noComposer)
        assertEquals("Piano Sonata No.1", resolved.miniSubtitle)
    }

    @Test
    fun fallsBackToFullTitleWhenMovementNameBlank() {
        val blankMovement = sampleWork.copy(movementName = "")
        val resolved = resolveTrackWorkDisplay(100L, "Full Title", "Artist", blankMovement)
        assertEquals("Full Title", resolved.primaryTitle)
        assertEquals("Piano Sonata No.1", resolved.workName)
    }
}
