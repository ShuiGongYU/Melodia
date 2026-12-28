package com.lin0721.linmusic.feature.playlist.ui

import com.lin0721.linmusic.feature.playlist.domain.AlbumMovement
import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.WorkCredit
import com.lin0721.linmusic.feature.playlist.domain.albumWorkHeaderKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumWorkDisplayTest {
    private val sampleWorks = listOf(
        AlbumWork(
            name = "Sonata No.1",
            composer = "Beethoven",
            performers = listOf(WorkCredit("钢琴家", "Barenboim")),
            movements = listOf(AlbumMovement(1L, "1. Allegro"))
        ),
        AlbumWork(
            name = "Sonata No.2",
            composer = "Beethoven",
            performers = emptyList(),
            movements = listOf(AlbumMovement(2L, "1. Allegro vivace"))
        )
    )

    @Test
    fun effectiveAlbumWorksReturnsWorksOnlyForDefaultUnsortedEmptySearch() {
        assertEquals(sampleWorks, effectiveAlbumWorks(sampleWorks, "", PlaylistSortOption.DEFAULT))
        assertEquals(sampleWorks, effectiveAlbumWorks(sampleWorks, "   ", PlaylistSortOption.DEFAULT))
        assertTrue(effectiveAlbumWorks(sampleWorks, "Allegro", PlaylistSortOption.DEFAULT).isEmpty())
        assertTrue(effectiveAlbumWorks(sampleWorks, "", PlaylistSortOption.TITLE).isEmpty())
    }

    @Test
    fun toggleAllWorkCollapseCollapsesThenExpandsAll() {
        val firstKey = albumWorkHeaderKey(0, sampleWorks[0])
        val secondKey = albumWorkHeaderKey(1, sampleWorks[1])

        assertEquals(setOf(firstKey, secondKey), toggleAllWorkCollapse(sampleWorks, emptySet()))
        assertEquals(setOf(firstKey, secondKey), toggleAllWorkCollapse(sampleWorks, setOf(firstKey)))
        assertEquals(emptySet<String>(), toggleAllWorkCollapse(sampleWorks, setOf(firstKey, secondKey)))
        assertEquals(emptySet<String>(), toggleAllWorkCollapse(emptyList(), setOf(firstKey)))
    }

    @Test
    fun formatWorkPerformersUsesRoleLabelAndMiddleDot() {
        val performers = listOf(
            WorkCredit("指挥家", "Karajan"),
            WorkCredit("管弦乐团", "Berliner Philharmoniker")
        )
        val formatted = formatWorkPerformers(performers) { role ->
            when (role) {
                "指挥家" -> "Conductor"
                "管弦乐团" -> "Orchestra"
                else -> role
            }
        }
        assertEquals("Conductor Karajan · Orchestra Berliner Philharmoniker", formatted)
    }
}
