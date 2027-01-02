package com.lin0721.linmusic.core.playlistexternal

import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.PlaylistTrackId
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.ExternalTrack

fun ExternalTrack.toPlaylistTrack(): Track = Track(
    id = queueSongId,
    name = name,
    ar = artistList.ifEmpty { listOf(artists) }.filter { it.isNotBlank() }.map { Artist(name = it) },
    al = Album(name = albumName, picUrl = coverUrl),
    dt = durationMs
)

fun ExternalTrack.toQueueItem(): QueueItem = QueueItem(
    songId = queueSongId,
    title = name,
    artist = artists,
    coverUrl = coverUrl,
    external = this
)

// 外部歌曲插到第一首比它更早加入的网易云曲目之前，与网易云新加歌曲置顶的顺序一致；
// 插入点还在未加载部分时先不显示，等分页加载到那里，避免先出现在末尾再跳走
fun mergeExternalTracks(
    neteaseTracks: List<Track>,
    trackIds: List<PlaylistTrackId>,
    entries: List<PlaylistExternalEntry>,
    unifiedEntries: List<PlaylistUnifiedEntry> = emptyList(),
    fullyLoaded: Boolean
): List<Track> {
    val pending = mixedDisplayTracks(entries, unifiedEntries).sortedByDescending { it.first }
    if (pending.isEmpty()) return neteaseTracks
    val addedAt = trackIds.associate { it.id to it.at }
    val result = ArrayList<Track>(neteaseTracks.size + pending.size)
    var next = 0
    for (track in neteaseTracks) {
        val at = addedAt[track.id] ?: 0L
        while (next < pending.size && pending[next].first > at) result.add(pending[next++].second)
        result.add(track)
    }
    if (fullyLoaded) while (next < pending.size) result.add(pending[next++].second)
    return result
}

fun mixedTrackIds(
    entries: List<PlaylistExternalEntry>,
    unifiedEntries: List<PlaylistUnifiedEntry>
): List<PlaylistTrackId> =
    mixedDisplayTracks(entries, unifiedEntries).map { (addedAt, track) -> PlaylistTrackId(id = track.id, at = addedAt) }

// 新旧两套存储可能有同一首歌，旧条目优先
private fun mixedDisplayTracks(
    entries: List<PlaylistExternalEntry>,
    unifiedEntries: List<PlaylistUnifiedEntry>
): List<Pair<Long, Track>> =
    (entries.map { it.addedAt to it.track.toPlaylistTrack() } +
        unifiedEntries.map { it.addedAt to it.track.toDisplayTrack() })
        .distinctBy { it.second.id }

// 跨平台歌单统一混排合并：支持任意平台歌单混入任意平台 UnifiedTrack
fun mergeUnifiedPlaylistTracks(
    baseTracks: List<UnifiedTrack>,
    trackAddedAt: Map<TrackId, Long> = emptyMap(),
    entries: List<PlaylistUnifiedEntry>,
    fullyLoaded: Boolean = true
): List<UnifiedTrack> {
    if (entries.isEmpty()) return baseTracks
    val seenIds = baseTracks.mapTo(HashSet()) { it.id }
    val pending = entries
        .filter { it.track.id !in seenIds }
        .sortedByDescending { it.addedAt }
        .toMutableList()
    if (pending.isEmpty()) return baseTracks

    val result = ArrayList<UnifiedTrack>(baseTracks.size + pending.size)
    for (track in baseTracks) {
        val at = trackAddedAt[track.id] ?: 0L
        while (pending.isNotEmpty() && pending.first().addedAt > at) {
            result.add(pending.removeAt(0).track)
        }
        result.add(track)
    }
    if (fullyLoaded) {
        pending.forEach { result.add(it.track) }
    }
    return result
}
