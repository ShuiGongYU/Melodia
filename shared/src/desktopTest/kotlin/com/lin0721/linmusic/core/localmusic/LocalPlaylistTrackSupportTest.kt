package com.lin0721.linmusic.core.localmusic

import com.lin0721.linmusic.core.comment.domain.SongCommentRequests
import com.lin0721.linmusic.core.download.toDownloadTrackInfo
import com.lin0721.linmusic.core.lanlink.LanLinkConstants
import com.lin0721.linmusic.core.lanlink.LanLinkMessage
import com.lin0721.linmusic.core.lanlink.projectForProtocol
import com.lin0721.linmusic.core.localmusic.domain.LocalMatchState
import com.lin0721.linmusic.core.localmusic.domain.LocalTrack
import com.lin0721.linmusic.core.localmusic.domain.LocalTrackLookup
import com.lin0721.linmusic.core.localmusic.domain.LocalTrackSource
import com.lin0721.linmusic.core.localmusic.domain.localLocationHash
import com.lin0721.linmusic.core.localmusic.domain.toPlaylistUnifiedTrack
import com.lin0721.linmusic.core.localmusic.domain.withLocalMetadataIfUnmatchedCloud
import com.lin0721.linmusic.core.localmusic.domain.withQueueMetadataIfUnmatchedCloud
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.SongPrivilege
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.platform.toLegacyExternalTrackOrNull
import com.lin0721.linmusic.core.player.LyricsResolver
import com.lin0721.linmusic.core.player.LyricsSource
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalSnapshot
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.playlistexternal.PlaylistUnifiedEntry
import com.lin0721.linmusic.core.playlistexternal.PlaylistUnifiedTombstone
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.core.source.MusicPlatform
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalPlaylistTrackSupportTest {

    private lateinit var dir: File
    private var fakeNow = 1_000_000L
    private lateinit var store: PlaylistExternalTrackStore

    private fun localTrack(
        location: String,
        title: String,
        artist: String,
        durationMs: Long = 200_000L,
        matchedSongId: Long? = null,
        songId: Long? = null
    ) = LocalTrack(
        location = location,
        mediaStoreId = location.hashCode().toLong().let { if (it == 0L) 1L else it },
        songId = songId,
        title = title,
        artist = artist,
        album = "Test Album",
        durationMs = durationMs,
        sizeBytes = 1024L,
        path = location.takeIf { it.startsWith("/") },
        dateAddedMs = 1L,
        dateModifiedMs = 1L,
        source = LocalTrackSource.EXTERNAL,
        matchState = if (matchedSongId != null) LocalMatchState.AUTO else LocalMatchState.NOT_FOUND,
        matchedSongId = matchedSongId
    )

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-local-playlist-test").toFile()
        fakeNow = 1_000_000L
        store = PlaylistExternalTrackStore(
            dataStore = PreferencesStores.get(File(dir, "playlist_external.preferences_pb")),
            nowMs = { fakeNow }
        )
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun multipleLocalTracksHaveUniqueStableNegativeIds() {
        val t1 = localTrack("content://media/external/audio/media/1", "Song A", "Artist A").toPlaylistUnifiedTrack()
        val t2 = localTrack("content://media/external/audio/media/2", "Song B", "Artist B").toPlaylistUnifiedTrack()

        val id1First = QueueItem.fromUnified(t1).songId
        val id1Second = QueueItem.fromUnified(t1).songId
        val id2 = QueueItem.fromUnified(t2).songId

        assertTrue(id1First < 0L)
        assertTrue(id2 < 0L)
        assertEquals(id1First, id1Second)
        assertEquals(id1First, t1.toDisplayTrack().id)
        assertEquals(id2, t2.toDisplayTrack().id)
        assertNotEquals(id1First, id2)
        assertNull(t1.toLegacyExternalTrackOrNull())
        assertNull(t1.localUri)
        assertEquals("", t1.coverUrl)
        assertFalse(t1.id.rawId.contains("content://"))
    }

    @Test
    fun storeDeduplicatesLocalTracksAndStripsTransientFields() = runBlocking {
        val playlistId = PlaylistId.netease(1001L)
        val raw = localTrack("/music/demo.flac", "Demo", "Singer").toPlaylistUnifiedTrack()
        val leaked = raw.copy(localUri = "/secret/path/demo.flac", coverUrl = "content://temp/cover/1")

        assertEquals(1, store.add(playlistId, listOf(leaked)))
        assertEquals(0, store.add(playlistId, listOf(raw)))

        val saved = store.entriesOf(playlistId).first().single().track
        assertEquals(TrackId.local(localLocationHash("/music/demo.flac")), saved.id)
        assertNull(saved.localUri)
        assertEquals("", saved.coverUrl)
        assertFalse(saved.id.rawId.contains("/music/"))
    }

    @Test
    fun lookupMatchesByHashThenNormalizedMetaAndRejectsAmbiguity() {
        val exact = localTrack("content://media/10", "My Song", "Alice / Bob", durationMs = 180_000L)
        val moved = localTrack("/desktop/music/other.flac", "  Another   Song ", "Bob, Alice", durationMs = 181_500L)
        val dup1 = localTrack("/music/dup1.mp3", "Dup", "Solo", durationMs = 200_000L)
        val dup2 = localTrack("/music/dup2.mp3", "Dup", "Solo", durationMs = 200_500L)
        val onlineMatched = localTrack("/music/matched.flac", "Online", "Star", durationMs = 210_000L, matchedSongId = 8888L)

        val lookup = LocalTrackLookup(listOf(exact, moved, dup1, dup2, onlineMatched))

        // 位置哈希精确命中
        val exactEntry = exact.toPlaylistUnifiedTrack()
        assertEquals(exact, lookup.resolve(exactEntry))

        // 元数据归一化 + 时长容差 2s 内命中
        val movedEntry = localTrack("content://other-device/99", "another song", "Alice & Bob", durationMs = 180_000L)
            .toPlaylistUnifiedTrack()
        assertEquals(moved, lookup.resolve(movedEntry))

        // 时长超出 2s 容差不匹配（moved=181500ms，差异 2500ms）
        val wrongDuration = localTrack("content://other-device/100", "another song", "Alice / Bob", durationMs = 184_000L)
            .toPlaylistUnifiedTrack()
        assertNull(lookup.resolve(wrongDuration))

        // 时长未知不匹配
        val unknownDuration = localTrack("content://other-device/101", "another song", "Alice / Bob", durationMs = 0L)
            .toPlaylistUnifiedTrack()
        assertNull(lookup.resolve(unknownDuration))

        // 多候选歧义时不误配，宁可置灰
        val ambiguousEntry = localTrack("content://other-device/102", "Dup", "Solo", durationMs = 200_200L)
            .toPlaylistUnifiedTrack()
        assertNull(lookup.resolve(ambiguousEntry))
        assertFalse(lookup.resolveUnified(ambiguousEntry).playable)

        // 已匹配在线歌曲存在本地文件
        assertTrue(lookup.hasLocalFileForNeteaseSong(8888L))
        assertEquals(onlineMatched, lookup.localTrackForNeteaseSong(8888L))
        assertFalse(lookup.hasLocalFileForNeteaseSong(9999L))
        assertNull(lookup.localTrackForNeteaseSong(9999L))
    }

    @Test
    fun unmatchedCloudTrackUsesLocalMetadataWhileKeepingOfficialAndMissingValuesIntact() {
        val privilege = SongPrivilege(id = 500L, maxBrLevel = "lossless", st = 0)
        val unmatchedCloud = Track(
            id = 500L,
            name = "错误歌名",
            ar = listOf(Artist(id = 0L, name = "Apple Music")),
            al = Album(id = 0L, name = "旧专辑", picUrl = "https://example.com/default.jpg"),
            dt = 215_000L,
            privilege = privilege
        )
        val localGood = localTrack("/music/good.flac", "正确歌名", "歌手A / 歌手B", durationMs = 215_000L, matchedSongId = 500L)
            .copy(album = "正确专辑")
        val overridden = unmatchedCloud.withLocalMetadataIfUnmatchedCloud(localGood)
        assertEquals("正确歌名", overridden.name)
        assertEquals(listOf("歌手A", "歌手B"), overridden.ar.map { it.name })
        assertTrue(overridden.ar.all { it.id == 0L })
        assertEquals("正确专辑", overridden.al.name)
        assertEquals("https://example.com/default.jpg", overridden.al.picUrl)
        assertEquals(0L, overridden.al.id)
        assertEquals(500L, overridden.id)
        assertEquals(215_000L, overridden.dt)
        assertEquals(privilege, overridden.privilege)

        // 正版歌曲（歌手 id 非 0 或专辑 id 非 0）绝不覆盖
        val officialArtist = unmatchedCloud.copy(ar = listOf(Artist(id = 42L, name = "官方歌手")))
        val officialAlbum = unmatchedCloud.copy(al = unmatchedCloud.al.copy(id = 99L))
        val incompleteAr = unmatchedCloud.copy(ar = emptyList())
        assertEquals(officialArtist, officialArtist.withLocalMetadataIfUnmatchedCloud(localGood))
        assertEquals(officialAlbum, officialAlbum.withLocalMetadataIfUnmatchedCloud(localGood))
        assertEquals(incompleteAr, incompleteAr.withLocalMetadataIfUnmatchedCloud(localGood))

        // 本地字段为空或为未知值时保留服务器原值
        val sparseLocal = localGood.copy(title = "  ", artist = "未知艺术家", album = "<unknown>")
        assertEquals(unmatchedCloud, unmatchedCloud.withLocalMetadataIfUnmatchedCloud(sparseLocal))

        // 无本地文件时不变
        assertEquals(unmatchedCloud, unmatchedCloud.withLocalMetadataIfUnmatchedCloud(null))

        // 同一 id 多个本地文件时结果稳定，不受输入顺序影响
        val fileA = localTrack("/music/a.flac", "A", "Artist", matchedSongId = 700L)
        val fileB = localTrack("/music/b.flac", "B", "Artist", matchedSongId = 700L)
        val manualB = fileB.copy(matchState = LocalMatchState.MANUAL)
        assertEquals(fileA, LocalTrackLookup(listOf(fileB, fileA)).localTrackForNeteaseSong(700L))
        assertEquals(fileA, LocalTrackLookup(listOf(fileA, fileB)).localTrackForNeteaseSong(700L))
        assertEquals(manualB, LocalTrackLookup(listOf(fileA, manualB)).localTrackForNeteaseSong(700L))

        // 传入 coverUri 时展示对象使用本机封面，但下载信息过滤 file:/// 与 content://
        val withLocalCover = unmatchedCloud.withLocalMetadataIfUnmatchedCloud(localGood, "file:///tmp/cover.jpg")
        assertEquals("file:///tmp/cover.jpg", withLocalCover.al.picUrl)
        assertNull(withLocalCover.toDownloadTrackInfo().coverUrl)
        assertEquals("https://example.com/default.jpg", overridden.toDownloadTrackInfo().coverUrl)
    }

    @Test
    fun localCoverUriShownAfterResolveAndStrippedOnPersistence() = runBlocking {
        val local = localTrack("/music/cover.flac", "Cover Song", "Artist")
        val persisted = local.toPlaylistUnifiedTrack()
        val lookup = LocalTrackLookup(listOf(local), coverUriOf = { "file:///cache/thumb.jpg" })

        val resolved = lookup.resolveUnified(persisted)
        assertEquals("file:///cache/thumb.jpg", resolved.coverUrl)
        assertEquals("/music/cover.flac", resolved.localUri)
        assertNull(resolved.toDownloadTrackInfo().coverUrl)

        val pid = PlaylistId.netease(901L)
        store.add(pid, listOf(resolved))
        val stored = store.entriesOf(pid).first().single().track
        assertEquals("", stored.coverUrl)
        assertNull(stored.localUri)
    }

    @Test
    fun resolvedLocalQueueItemNeverUsesExternalFallbackAndReadsLocalLyrics() = runBlocking {
        val local = localTrack("content://media/audio/77", "Local Tune", "Local Artist", durationMs = 195_000L)
        val entry = local.toPlaylistUnifiedTrack()
        val lookup = LocalTrackLookup(listOf(local))

        val queueItem = QueueItem.fromUnified(lookup.resolveUnified(entry))
        assertTrue(queueItem.songId < 0L)
        assertEquals(local.location, queueItem.localUri)
        assertNull(queueItem.external)
        assertEquals(entry.id, queueItem.trackId)

        val stubPlaybackRepo = Proxy.newProxyInstance(
            PlaybackRepository::class.java.classLoader,
            arrayOf(PlaybackRepository::class.java)
        ) { _, method, _ ->
            if (method.name == "getLyrics") flowOf(Result.failure<List<Any>>(AssertionError("不应查询在线歌词")))
            else null
        } as PlaybackRepository

        val resolver = LyricsResolver(
            playbackRepository = stubPlaybackRepo,
            readLocalLyrics = { uri -> if (uri == local.location) "[00:01.00]本地歌词" else null },
            localUriOf = { id -> if (id == queueItem.songId) queueItem.localUri else null },
            externalOf = { id -> if (id == queueItem.songId) queueItem.external else null }
        )

        val resolved = resolver.lyricsWithSourceFor(queueItem.songId).first().getOrThrow()
        assertEquals(LyricsSource.LOCAL, resolved.source)
        assertEquals("本地歌词", resolved.lines.single().text)
    }

    @Test
    fun lanLinkProjectionStripsLocalForOlderProtocolsAndMergesWithoutDataLoss() = runBlocking {
        val playlistId = PlaylistId.netease(500L)
        val localEntry = localTrack("/music/local_only.flac", "Local Only", "Me").toPlaylistUnifiedTrack()
        val kugouEntry = UnifiedTrack(
            id = TrackId.kugou("kugouhash1"),
            name = "Kugou Song",
            artists = listOf(UnifiedArtist(name = "KG Artist"))
        )
        val qqEntry = UnifiedTrack(
            id = TrackId.qq("qqmid1"),
            name = "QQ Song",
            artists = listOf(UnifiedArtist(name = "QQ Artist"))
        )

        val snapshot = PlaylistExternalSnapshot(
            unifiedEntries = mapOf(
                playlistId.canonical to listOf(
                    PlaylistUnifiedEntry(localEntry, addedAt = 3000L),
                    PlaylistUnifiedEntry(kugouEntry, addedAt = 2000L),
                    PlaylistUnifiedEntry(qqEntry, addedAt = 1000L)
                )
            ),
            unifiedTombstones = listOf(
                PlaylistUnifiedTombstone(playlistId, "${MusicPlatform.LOCAL.key}:oldhash", 2500L),
                PlaylistUnifiedTombstone(playlistId, "kugou:oldhash", 2500L)
            )
        )

        val msg = LanLinkMessage.SyncSnapshot(snapshot, sentAtMs = 5000L)

        // v1：全部 unified 剥离
        val v1 = (msg.projectForProtocol(LanLinkConstants.PROTOCOL_VERSION_V1) as LanLinkMessage.SyncSnapshot).snapshot
        assertTrue(v1.unifiedEntries.isEmpty())
        assertTrue(v1.unifiedTombstones.isEmpty())

        // v2：保留酷狗/QQ，仅剥离 LOCAL 条目与墓碑
        val v2 = (msg.projectForProtocol(LanLinkConstants.PROTOCOL_VERSION_V2) as LanLinkMessage.SyncSnapshot).snapshot
        assertEquals(listOf(kugouEntry.id, qqEntry.id), v2.unifiedEntries[playlistId.canonical]?.map { it.track.id })
        assertEquals(listOf("kugou:oldhash"), v2.unifiedTombstones.map { it.trackKey })

        // v3：完整保留 LOCAL 与酷狗/QQ
        val v3 = (msg.projectForProtocol(LanLinkConstants.PROTOCOL_VERSION) as LanLinkMessage.SyncSnapshot).snapshot
        assertEquals(3, v3.unifiedEntries[playlistId.canonical]?.size)
        assertEquals(2, v3.unifiedTombstones.size)

        // 本机合并来自旧版本（不含 LOCAL）的快照时，不误删本机 LOCAL；再次合并返回 false 不触发回推循环
        store.add(playlistId, listOf(localEntry, kugouEntry, qqEntry), now = 3000L)
        // 首次合并会吸收远端新增的酷狗墓碑，但绝不会删掉本机 LOCAL 条目
        assertTrue(store.applyMergedRemoteSnapshot(v2, now = 6000L))
        assertTrue(store.contains(playlistId, localEntry.id))
        assertFalse(store.applyMergedRemoteSnapshot(v2, now = 6000L))
        assertTrue(store.contains(playlistId, localEntry.id))
        assertFalse(store.applyMergedRemoteSnapshot(v1, now = 6000L))
        assertTrue(store.contains(playlistId, localEntry.id))
    }

    @Test
    fun onlineTrackPersistenceDropsLocalAddressesOnly() = runBlocking {
        val pid = PlaylistId.netease(77L)
        val remote = "https://example.com/a.jpg"
        store.add(
            pid,
            listOf(
                UnifiedTrack(id = TrackId.netease(1L), name = "a", localUri = "/music/a.flac", coverUrl = "file:///cache/a.jpg"),
                UnifiedTrack(id = TrackId.netease(2L), name = "b", coverUrl = remote)
            )
        )
        val saved = store.entriesOf(pid).first().associate { it.track.id to it.track }
        assertNull(saved.getValue(TrackId.netease(1L)).localUri)
        assertEquals("", saved.getValue(TrackId.netease(1L)).coverUrl)
        assertEquals(remote, saved.getValue(TrackId.netease(2L)).coverUrl)
    }

    @Test
    fun localEntryHasNoCommentRequest() {
        val unified = UnifiedTrack(id = TrackId.local("hash"), name = "Song")
        assertNull(SongCommentRequests.fromTrack(unified.toDisplayTrack(), unified = unified))
    }

    @Test
    fun songDetailUsesQueueMetadataOnlyForLocalUnmatchedCloudTrack() {
        val cloud = Track(
            id = 500L,
            name = "Song",
            ar = listOf(Artist(id = 0L, name = "Apple Music")),
            al = Album(id = 0L, name = "旧专辑")
        )
        val item = QueueItem(500L, "Song", "妹尾武", "", localUri = "/music/a.m4a", albumName = "FORTUNE")
        val resolved = cloud.withQueueMetadataIfUnmatchedCloud(item)
        assertEquals("FORTUNE", resolved.al.name)
        assertEquals("妹尾武", resolved.ar.single().name)

        val official = cloud.copy(al = cloud.al.copy(id = 9L))
        assertEquals(official, official.withQueueMetadataIfUnmatchedCloud(item))
        assertEquals(cloud, cloud.withQueueMetadataIfUnmatchedCloud(item.copy(localUri = null)))
        assertEquals(cloud, cloud.withQueueMetadataIfUnmatchedCloud(item.copy(songId = 501L)))
        assertEquals("旧专辑", cloud.withQueueMetadataIfUnmatchedCloud(item.copy(albumName = "")).al.name)
    }
}
