package com.lin0721.linmusic.feature.playlist.domain

import com.lin0721.linmusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumWorkListTest {

    private val tracks = listOf(
        Track(id = 1L, name = "W1: M1"),
        Track(id = 2L, name = "W1: M2"),
        Track(id = 3L, name = "W2: M1")
    )

    private val works = listOf(
        AlbumWork(
            name = "Work 1",
            composer = "Composer A",
            performers = emptyList(),
            movements = listOf(
                AlbumMovement(1L, "M1"),
                AlbumMovement(2L, "M2")
            )
        ),
        AlbumWork(
            name = "Work 2",
            composer = "Composer B",
            performers = emptyList(),
            movements = listOf(AlbumMovement(3L, "M1"))
        )
    )

    @Test
    fun emptyWorksReturnsPlainTrackRows() {
        val items = buildAlbumWorkList(tracks, emptyList(), emptySet())
        assertEquals(3, items.size)
        items.forEachIndexed { index, item ->
            assertTrue(item is AlbumWorkListItem.MovementRow)
            val row = item as AlbumWorkListItem.MovementRow
            assertEquals(tracks[index].id, row.track.id)
            assertEquals(index, row.trackIndex)
            assertNull(row.movementName)
        }
        assertEquals(2, findAlbumWorkItemIndex(items, 3L))
        assertEquals(-1, findAlbumWorkItemIndex(items, 99L))
        assertNull(findAlbumWorkHeaderKey(emptyList(), 1L))
    }

    @Test
    fun expandedAndCollapsedIndicesAndHeaderLookup() {
        val expanded = buildAlbumWorkList(tracks, works, emptySet())
        assertEquals(5, expanded.size)
        assertTrue(expanded[0] is AlbumWorkListItem.Header)
        assertEquals(1, findAlbumWorkItemIndex(expanded, 1L))
        assertEquals(2, findAlbumWorkItemIndex(expanded, 2L))
        assertEquals(4, findAlbumWorkItemIndex(expanded, 3L))
        assertEquals("M1", (expanded[1] as AlbumWorkListItem.MovementRow).movementName)

        val firstHeaderKey = findAlbumWorkHeaderKey(works, 2L)!!
        assertEquals(expanded[0].key, firstHeaderKey)

        val collapsed = buildAlbumWorkList(tracks, works, setOf(firstHeaderKey))
        assertEquals(3, collapsed.size)
        assertEquals(-1, findAlbumWorkItemIndex(collapsed, 2L))
        val track3Row = collapsed[2] as AlbumWorkListItem.MovementRow
        assertEquals(2, track3Row.trackIndex)
        assertEquals(2, findAlbumWorkItemIndex(collapsed, 3L))
    }
}
