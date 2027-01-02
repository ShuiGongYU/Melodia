package com.lin0721.linmusic.core.localmusic.domain

import com.lin0721.linmusic.core.localmusic.data.LocalLibraryRepository
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.MusicPlatform
import java.security.MessageDigest
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

const val LOCAL_MATCH_DURATION_TOLERANCE_MS = 2_000L

private val HEX_CHARS = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f')
private val WHITESPACE_REGEX = Regex("""\s+""")

// 对本机位置字符串生成稳定摘要，避免在歌单条目或局域网同步数据中暴露文件路径/Uri
fun localLocationHash(location: String): String {
    val normalized = location.trim()
    val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
    return buildString(32) {
        for (i in 0 until 16) {
            val b = digest[i].toInt() and 0xFF
            append(HEX_CHARS[b ushr 4])
            append(HEX_CHARS[b and 0x0F])
        }
    }
}

fun LocalTrack.toPlaylistUnifiedTrack(): UnifiedTrack {
    val cleanArtist = artist.trim()
    val artistObjects = if (cleanArtist.isBlank()) {
        emptyList()
    } else {
        splitArtists(cleanArtist)
            .filter { it.isNotBlank() && it != UNKNOWN_ARTIST_NAME }
            .map { UnifiedArtist(name = it) }
    }
    return UnifiedTrack(
        id = TrackId.local(localLocationHash(location)),
        name = title.trim(),
        artists = artistObjects,
        artistNames = cleanArtist,
        album = albumTitle?.let { UnifiedAlbum(name = it) },
        durationMs = durationMs.coerceAtLeast(0L),
        coverUrl = "",
        localUri = null,
        playable = true
    )
}

// 持久化或同步前剥离本机临时字段，避免泄露文件路径与临时封面地址
fun UnifiedTrack.sanitizeForPlaylistPersistence(): UnifiedTrack =
    if (platform == MusicPlatform.LOCAL) {
        copy(localUri = null, coverUrl = "", playable = true)
    } else {
        copy(
            localUri = localUri?.takeIf(::isRemoteUrl),
            coverUrl = coverUrl.takeIf(::isRemoteUrl).orEmpty(),
            album = album?.let { it.copy(coverUrl = it.coverUrl.takeIf(::isRemoteUrl).orEmpty()) }
        )
    }

private fun isRemoteUrl(value: String): Boolean =
    value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

private fun normalizeMatchText(raw: String): String =
    raw.trim()
        .replace('\u3000', ' ')
        .replace(WHITESPACE_REGEX, " ")
        .lowercase()

private fun normalizeArtistsKey(raw: String): String =
    splitArtists(raw)
        .filter { it.isNotBlank() && it != UNKNOWN_ARTIST_NAME }
        .map { normalizeMatchText(it) }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()
        .joinToString("|")

// 严格判定未匹配云盘歌曲：ar 为空等资料不全或带正版歌手/专辑 id 的曲目不覆盖
fun Track.isUnmatchedCloudTrack(): Boolean =
    id > 0L && ar.isNotEmpty() && ar.all { it.id == 0L } && al.id == 0L

// 仅对未匹配云盘歌曲用本机标签覆盖展示用标题/歌手/专辑，不影响 id/privilege/时长/音质
fun Track.withLocalMetadataIfUnmatchedCloud(local: LocalTrack?, coverUri: String? = null): Track {
    if (local == null || !isUnmatchedCloudTrack()) return this
    val resolvedName = local.title.trim().takeIf { it.isNotEmpty() } ?: name
    val rawArtist = local.artist.trim()
    val resolvedArtists = if (rawArtist.isNotEmpty() && rawArtist != UNKNOWN_ARTIST_NAME && rawArtist != "<unknown>") {
        splitArtists(rawArtist)
            .filter { it.isNotBlank() && it != UNKNOWN_ARTIST_NAME && it != "<unknown>" }
            .map { Artist(id = 0L, name = it) }
            .ifEmpty { ar }
    } else {
        ar
    }
    val localAlbum = local.albumTitle?.takeIf { it != UNKNOWN_ALBUM_NAME }
    val resolvedCover = coverUri?.takeIf { it.isNotBlank() }
    val resolvedAlbum = al.copy(
        name = localAlbum ?: al.name,
        picUrl = resolvedCover ?: al.picUrl
    )
    if (resolvedName == name && resolvedArtists == ar && resolvedAlbum == al) return this
    return copy(name = resolvedName, ar = resolvedArtists, al = resolvedAlbum)
}

// 播放本机文件时，未匹配云盘歌曲的详情沿用队列里的本机标签
fun Track.withQueueMetadataIfUnmatchedCloud(item: QueueItem?): Track {
    if (item == null || item.songId != id || item.localUri.isNullOrBlank() || !isUnmatchedCloudTrack()) return this
    return copy(
        name = item.title.ifBlank { name },
        ar = item.artist.takeIf { it.isNotBlank() }?.let { listOf(Artist(id = 0L, name = it)) } ?: ar,
        al = al.copy(name = item.albumName.ifBlank { al.name })
    )
}

private fun shouldReplaceMatchedLocal(existing: LocalTrack, candidate: LocalTrack): Boolean {
    val existingManual = existing.matchState == LocalMatchState.MANUAL
    val candidateManual = candidate.matchState == LocalMatchState.MANUAL
    if (candidateManual != existingManual) return candidateManual
    return candidate.location < existing.location
}

class LocalTrackLookup(
    tracks: List<LocalTrack>,
    private val coverUriOf: (LocalTrack) -> String? = { null }
) {
    private val byLocationHash: Map<String, LocalTrack>
    private val byNormalizedMeta: Map<Pair<String, String>, List<LocalTrack>>
    private val byMatchedSongId: Map<Long, LocalTrack>

    init {
        val hashMap = LinkedHashMap<String, LocalTrack>(tracks.size)
        val metaMap = LinkedHashMap<Pair<String, String>, MutableList<LocalTrack>>()
        val songIdMap = LinkedHashMap<Long, LocalTrack>()
        for (track in tracks) {
            hashMap.putIfAbsent(localLocationHash(track.location), track)
            val normTitle = normalizeMatchText(track.title)
            val normArtists = normalizeArtistsKey(track.artist)
            if (normTitle.isNotEmpty() && normArtists.isNotEmpty()) {
                metaMap.getOrPut(normTitle to normArtists) { mutableListOf() }.add(track)
            }
            val matchedId = track.matchedSongId ?: track.songId
            if (matchedId != null && matchedId > 0L) {
                val existing = songIdMap[matchedId]
                if (existing == null || shouldReplaceMatchedLocal(existing, track)) {
                    songIdMap[matchedId] = track
                }
            }
        }
        byLocationHash = hashMap
        byNormalizedMeta = metaMap
        byMatchedSongId = songIdMap
    }

    fun resolve(track: UnifiedTrack): LocalTrack? {
        if (track.platform != MusicPlatform.LOCAL) return null
        byLocationHash[track.id.rawId]?.let { return it }

        val targetDuration = track.durationMs
        if (targetDuration <= 0L) return null
        val normTitle = normalizeMatchText(track.name)
        val artistRaw = track.artistNames.ifBlank { track.artists.joinToString(" / ") { it.name } }
        val normArtists = normalizeArtistsKey(artistRaw)
        if (normTitle.isEmpty() || normArtists.isEmpty()) return null

        val candidates = byNormalizedMeta[normTitle to normArtists].orEmpty()
            .filter { candidate ->
                candidate.durationMs > 0L && abs(candidate.durationMs - targetDuration) <= LOCAL_MATCH_DURATION_TOLERANCE_MS
            }
        // 多候选存在歧义时宁可不匹配并置灰，避免误播其他版本
        return candidates.singleOrNull()
    }

    fun resolveUnified(track: UnifiedTrack): UnifiedTrack {
        if (track.platform != MusicPlatform.LOCAL) return track
        val matched = resolve(track)
        return if (matched != null) {
            track.copy(localUri = matched.location, coverUrl = coverUriOf(matched).orEmpty(), playable = true)
        } else {
            track.copy(localUri = null, coverUrl = "", playable = false)
        }
    }

    fun coverUriFor(local: LocalTrack): String? = coverUriOf(local)?.takeIf { it.isNotBlank() }

    fun localTrackForNeteaseSong(songId: Long): LocalTrack? =
        if (songId > 0L) byMatchedSongId[songId] else null

    fun hasLocalFileForNeteaseSong(songId: Long): Boolean =
        localTrackForNeteaseSong(songId) != null
}

class LocalPlaylistTrackResolver(
    private val localLibraryRepository: LocalLibraryRepository,
    private val coverUriOf: (LocalTrack) -> String? = { null }
) {
    fun observeLookup(): Flow<LocalTrackLookup> =
        localLibraryRepository.observeAllTracks()
            .map { tracks -> LocalTrackLookup(tracks, coverUriOf) }
            .flowOn(Dispatchers.Default)
}
