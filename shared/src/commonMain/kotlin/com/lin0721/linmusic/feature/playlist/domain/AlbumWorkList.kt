package com.lin0721.linmusic.feature.playlist.domain

import com.lin0721.linmusic.core.model.Track

sealed interface AlbumWorkListItem {
    val key: String

    data class Header(
        override val key: String,
        val workIndex: Int,
        val work: AlbumWork
    ) : AlbumWorkListItem

    data class MovementRow(
        override val key: String,
        val track: Track,
        val trackIndex: Int,
        val movementName: String?
    ) : AlbumWorkListItem
}

fun albumWorkHeaderKey(workIndex: Int, work: AlbumWork): String =
    "work_${workIndex}_${work.movements.firstOrNull()?.songId ?: 0L}"

fun buildAlbumWorkList(
    tracks: List<Track>,
    works: List<AlbumWork>,
    collapsedKeys: Set<String>
): List<AlbumWorkListItem> {
    if (tracks.isEmpty()) return emptyList()
    val effectiveWorks = resolveVisibleAlbumWorks(works, tracks.map { it.id })
    if (effectiveWorks.isEmpty()) {
        return tracks.mapIndexed { index, track ->
            AlbumWorkListItem.MovementRow(
                key = "track_${track.id}",
                track = track,
                trackIndex = index,
                movementName = null
            )
        }
    }

    val items = ArrayList<AlbumWorkListItem>(tracks.size + effectiveWorks.size)
    var trackIndex = 0
    effectiveWorks.forEachIndexed { workIndex, work ->
        val headerKey = albumWorkHeaderKey(workIndex, work)
        items.add(
            AlbumWorkListItem.Header(
                key = headerKey,
                workIndex = workIndex,
                work = work
            )
        )
        val isCollapsed = headerKey in collapsedKeys
        for (movement in work.movements) {
            val track = tracks[trackIndex]
            if (!isCollapsed) {
                items.add(
                    AlbumWorkListItem.MovementRow(
                        key = "track_${track.id}",
                        track = track,
                        trackIndex = trackIndex,
                        movementName = movement.name
                    )
                )
            }
            trackIndex++
        }
    }
    return items
}

fun findAlbumWorkItemIndex(items: List<AlbumWorkListItem>, songId: Long): Int =
    items.indexOfFirst { it is AlbumWorkListItem.MovementRow && it.track.id == songId }

fun findAlbumWorkHeaderKey(works: List<AlbumWork>, songId: Long): String? {
    works.forEachIndexed { workIndex, work ->
        if (work.movements.any { it.songId == songId }) {
            return albumWorkHeaderKey(workIndex, work)
        }
    }
    return null
}
