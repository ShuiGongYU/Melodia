package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.QqPlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformPlaylistRepository
import com.lin0721.linmusic.core.songlike.LikeSongListRequest
import com.lin0721.linmusic.core.songlike.LikeSongListResponse
import com.lin0721.linmusic.core.songlike.LikeSongRequest
import com.lin0721.linmusic.core.songlike.LikeSongResponse
import com.lin0721.linmusic.core.songlike.SongLikeApi
import com.lin0721.linmusic.core.songlike.SongLikeRepositoryImpl
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class QqLibraryAndPlaylistTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var cgiClient: QqCgiClient
    private lateinit var playlistService: QqPlaylistService
    private lateinit var likeService: QqLikeService
    private lateinit var libraryRepo: QqPlatformLibraryRepository
    private lateinit var playlistRepo: QqPlatformPlaylistRepository
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val config = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
        )
        store = InMemoryPreferencesStore()
        userPreferences = UserPreferences(store, nowMs = { 1_700_000_000_000L })
        cgiClient = QqCgiClient(
            config = config,
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        )
        playlistService = QqPlaylistService(cgiClient, userPreferences)
        likeService = QqLikeService(playlistService, userPreferences)
        libraryRepo = QqPlatformLibraryRepository(playlistService)
        playlistRepo = QqPlatformPlaylistRepository(playlistService)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private suspend fun loginQqAccount() {
        userPreferences.upsertPlatformAccount(
            StoredAccount(
                uid = 10001L,
                platform = MusicPlatform.QQ,
                platformUid = "10001",
                nickname = "QQ测试账号",
                cookies = "",
                credentials = mapOf(
                    "musicid" to "10001",
                    "str_musicid" to "10001",
                    "musickey" to "TEST_KEY_VALUE",
                    "encryptUin" to "ENCRYPT_UIN_10001"
                )
            ),
            activate = true
        )
    }

    private fun enqueueCgiData(dataJson: String) {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"code":0,"req_0":{"code":0,"data":$dataJson}}""")
        )
    }

    @Test
    fun `曲库列表聚合自建与收藏歌单并支持关注歌手与收藏专辑`() = runTest {
        loginQqAccount()
        enqueueCgiData(
            """
            {
              "total": 3,
              "bFinish": true,
              "v_playlist": [
                {"id": 9001, "dirid": 201, "title": "我喜欢", "picurl": "https://img/like.jpg", "songnum": 12, "play_cnt": 100, "uin": "10001", "nick": "Tester", "updateTime": 1700000000, "invalid": false},
                {"id": 9002, "dirid": 5, "title": "自建歌单", "picurl": "https://img/c.jpg", "songnum": 3, "play_cnt": 20, "uin": "10001", "nick": "Tester", "updateTime": 1700000010, "invalid": false},
                {"id": 9003, "dirid": 6, "title": "无效歌单", "invalid": true}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData(
            """
            {
              "total": 1,
              "hasmore": 0,
              "v_list": [
                {"id": 8001, "dirid": 0, "title": "收藏歌单", "picurl": "https://img/fav.jpg", "songnum": 25, "uin": "20002", "nickname": "Author", "orderTime": 1700000020}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData(
            """
            {
              "Total": 1,
              "HasMore": false,
              "List": [
                {"MID": "0025NhlN2yWrP4", "Name": "周杰伦", "AvatarUrl": "https://img/jay.jpg"}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData(
            """
            {
              "total": 1,
              "hasmore": 0,
              "v_list": [
                {"id": 100, "mid": "000MkMni19ClKG", "name": "叶惠美", "pmid": "000MkMni19ClKG", "songnum": 11, "ordertime": 1700000030, "v_singer": [{"mid": "0025NhlN2yWrP4", "name": "周杰伦"}]}
              ]
            }
            """.trimIndent()
        )

        val playlists = libraryRepo.getUserPlaylists(AccountId.qq("10001")).first().getOrThrow()
        assertEquals(3, playlists.size)
        assertTrue(playlists[0].isLikedPlaylist)
        assertEquals(201L, playlists[0].listId)
        assertEquals("9002", playlists[1].id.rawId)
        assertTrue(playlists[2].isCollected)
        assertEquals("8001", playlists[2].id.rawId)

        val reqCreated = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.musicasset.PlaylistBaseRead", reqCreated["module"]!!.jsonPrimitive.content)
        assertEquals("GetPlaylistByUin", reqCreated["method"]!!.jsonPrimitive.content)

        val reqFavPl = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.musicasset.PlaylistFavRead", reqFavPl["module"]!!.jsonPrimitive.content)
        assertEquals("CgiGetPlaylistFavInfo", reqFavPl["method"]!!.jsonPrimitive.content)
        assertEquals("ENCRYPT_UIN_10001", reqFavPl["param"]!!.jsonObject["uin"]!!.jsonPrimitive.content)

        val singers = libraryRepo.getFavoriteArtists(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(1, singers.size)
        assertEquals("0025NhlN2yWrP4", singers[0].id?.rawId)
        assertEquals("周杰伦", singers[0].name)

        val reqSinger = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.concern.RelationList", reqSinger["module"]!!.jsonPrimitive.content)
        assertEquals("GetFollowSingerList", reqSinger["method"]!!.jsonPrimitive.content)

        val albums = libraryRepo.getCollectedAlbums(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(1, albums.size)
        assertEquals("000MkMni19ClKG", albums[0].id.rawId)
        assertEquals(11, albums[0].size)

        val reqAlbum = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.musicasset.AlbumFavRead", reqAlbum["module"]!!.jsonPrimitive.content)
        assertEquals("CgiGetAlbumFavInfo", reqAlbum["method"]!!.jsonPrimitive.content)
        assertEquals("ENCRYPT_UIN_10001", reqAlbum["param"]!!.jsonObject["euin"]!!.jsonPrimitive.content)
    }

    @Test
    fun `歌单详情建删改排序与收藏均发送正确 CGI 参数`() = runTest {
        loginQqAccount()
        // 1. 歌单详情
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9002, "dirid": 5, "title": "我的歌单", "picurl": "https://img/p.jpg", "songnum": 2, "creator": {"musicid": 10001, "nick": "Tester"}},
              "total_song_num": 2,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 1, "interval": 200, "singer": [{"mid": "s1", "name": "歌手1"}]},
                {"id": 222, "mid": "mid_2", "name": "歌2", "type": 5, "interval": 180, "singer": [{"mid": "s2", "name": "歌手2"}]}
              ]
            }
            """.trimIndent()
        )
        // 2. 建歌单
        enqueueCgiData("""{"retCode":0,"result":{"tid":9010,"dirId":8,"dirName":"新歌单"}}""")
        // 3. 删歌单
        enqueueCgiData("""{"retCode":0}""")
        // 4. 加歌
        enqueueCgiData("""{"retCode":0}""")
        // 5. 删歌（先查详情拿 songType，再调用 DelSonglist）
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9002, "dirid": 5, "title": "我的歌单"},
              "total_song_num": 2,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 1},
                {"id": 222, "mid": "mid_2", "name": "歌2", "type": 5}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData("""{"retCode":0}""")
        // 6. 排序（先查详情拿 songType，再调用 SeqSonglist）
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9002, "dirid": 5, "title": "我的歌单"},
              "total_song_num": 2,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 1},
                {"id": 222, "mid": "mid_2", "name": "歌2", "type": 5}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData("""{"retCode":0}""")
        // 7. 收藏歌单
        enqueueCgiData("""{"result":0,"v_failedPlaylistId":[]}""")

        val detail = playlistRepo.getPlaylistDetail(PlaylistId.of(MusicPlatform.QQ, "9002")).first().getOrThrow()
        assertEquals("我的歌单", detail.name)
        assertEquals(2, detail.tracks.size)

        val created = playlistRepo.createPlaylist(MusicPlatform.QQ, "新歌单").first().getOrThrow()
        assertEquals("9010", created.id.rawId)
        assertEquals("新歌单", created.name)

        playlistRepo.deletePlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:8")).first().getOrThrow()

        val track1 = UnifiedTrack(id = TrackId.qq("mid_1"), name = "歌1", qqSongId = 111L)
        val track2 = UnifiedTrack(id = TrackId.qq("mid_2"), name = "歌2", qqSongId = 222L)
        playlistRepo.addTracksToPlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track1)).first().getOrThrow()
        playlistRepo.removeTracksFromPlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track1)).first().getOrThrow()
        playlistRepo.sortPlaylistTracks(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track2, track1)).first().getOrThrow()
        playlistRepo.subscribePlaylist(PlaylistId.of(MusicPlatform.QQ, "8001"), subscribe = true).first().getOrThrow()

        val requests = (0 until server.requestCount).map {
            json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        }
        assertEquals("CgiGetDiss", requests[0]["method"]!!.jsonPrimitive.content)
        assertEquals("AddPlaylist", requests[1]["method"]!!.jsonPrimitive.content)
        assertEquals("DelPlaylist", requests[2]["method"]!!.jsonPrimitive.content)
        assertEquals(8, requests[2]["param"]!!.jsonObject["dirId"]!!.jsonPrimitive.int)

        val addReq = requests[3]
        assertEquals("music.musicasset.PlaylistDetailWrite", addReq["module"]!!.jsonPrimitive.content)
        assertEquals("AddSonglist", addReq["method"]!!.jsonPrimitive.content)
        assertTrue(addReq["param"]!!.jsonObject["bFmtUtf8"]!!.jsonPrimitive.boolean)
        assertEquals(111L, addReq["param"]!!.jsonObject["v_songInfo"]!!.jsonArray[0].jsonObject["songId"]!!.jsonPrimitive.long)

        val delReq = requests[5]
        assertEquals("DelSonglist", delReq["method"]!!.jsonPrimitive.content)
        // type=1 按 to_songlist_write_type 归一化为 0
        assertEquals(0, delReq["param"]!!.jsonObject["v_songInfo"]!!.jsonArray[0].jsonObject["songType"]!!.jsonPrimitive.int)

        val seqReq = requests[7]
        assertEquals("SeqSonglist", seqReq["method"]!!.jsonPrimitive.content)
        val pairs = seqReq["param"]!!.jsonObject["v_songPair"]!!.jsonArray
        assertEquals(222L, pairs[0].jsonObject["songId"]!!.jsonPrimitive.long)
        assertEquals(5, pairs[0].jsonObject["songType"]!!.jsonPrimitive.int)
        assertEquals(111L, pairs[1].jsonObject["songId"]!!.jsonPrimitive.long)
        assertEquals(0, pairs[1].jsonObject["songType"]!!.jsonPrimitive.int)

        val favReq = requests[8]
        assertEquals("music.musicasset.PlaylistFavWrite", favReq["module"]!!.jsonPrimitive.content)
        assertEquals("FavPlaylist", favReq["method"]!!.jsonPrimitive.content)
        assertEquals(8001L, favReq["param"]!!.jsonObject["v_playlistId"]!!.jsonArray[0].jsonPrimitive.long)
    }

    @Test
    fun `红心同步操作 dirid=201 并在未登录时直接返回 Unauthorized`() = runTest {
        // 未登录直接拦截，不发网络请求
        val unauthCreated = playlistService.getCreatedPlaylists()
        assertTrue(unauthCreated.exceptionOrNull() is AppError.Unauthorized)
        val unauthLike = likeService.likeTrack(songMid = "mid_1", songId = 111L)
        assertTrue(unauthLike.exceptionOrNull() is AppError.Unauthorized)
        val unauthUnlike = likeService.unlikeTrack(songMid = "mid_1", songId = 111L)
        assertTrue(unauthUnlike.exceptionOrNull() is AppError.Unauthorized)
        assertEquals(0, server.requestCount)

        loginQqAccount()
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9001, "dirid": 201, "title": "我喜欢"},
              "total_song_num": 1,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 0}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9001, "dirid": 201, "title": "我喜欢"},
              "total_song_num": 1,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 0}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData("""{"retCode":0}""")
        enqueueCgiData("""{"retCode":0}""")

        val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val songLikeRepo = SongLikeRepositoryImpl(
                apiService = FakeSongLikeApi(),
                scope = repoScope,
                userPreferences = userPreferences,
                qqLikeService = likeService,
                isQqEnabled = { true }
            )
            // 切到 QQ 平台触发自动同步，等待异步请求完成并 consume 第 1 个 CgiGetDiss
            userPreferences.setCurrentPlatform(MusicPlatform.QQ)
            val autoSynced = songLikeRepo.likedTrackIds.first { TrackId.qq("mid_1") in it }
            assertTrue(TrackId.qq("mid_1") in autoSynced)

            // 手动同步验证返回值，consume 第 2 个 CgiGetDiss
            val synced = songLikeRepo.syncQqLikedTracks().first().getOrThrow()
            assertEquals(setOf(TrackId.qq("mid_1")), synced)

            val newTrack = UnifiedTrack(id = TrackId.qq("mid_2"), name = "歌2", qqSongId = 222L)
            songLikeRepo.likeTrack(newTrack.id, like = true, track = newTrack).first().getOrThrow()
            assertTrue(TrackId.qq("mid_2") in songLikeRepo.likedTrackIds.value)

            songLikeRepo.likeTrack(newTrack.id, like = false, track = newTrack).first().getOrThrow()
            assertFalse(TrackId.qq("mid_2") in songLikeRepo.likedTrackIds.value)

            // 跳过自动同步请求，校验手动同步与红心读写请求
            val autoSyncReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
            assertEquals("CgiGetDiss", autoSyncReq["method"]!!.jsonPrimitive.content)
            assertEquals(201, autoSyncReq["param"]!!.jsonObject["dirid"]!!.jsonPrimitive.int)

            val syncReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
            assertEquals("CgiGetDiss", syncReq["method"]!!.jsonPrimitive.content)
            assertEquals(201, syncReq["param"]!!.jsonObject["dirid"]!!.jsonPrimitive.int)

            val likeReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
            assertEquals("AddSonglist", likeReq["method"]!!.jsonPrimitive.content)
            assertEquals(201, likeReq["param"]!!.jsonObject["dirId"]!!.jsonPrimitive.int)

            val unlikeReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
            assertEquals("DelSonglist", unlikeReq["method"]!!.jsonPrimitive.content)
            assertEquals(201, unlikeReq["param"]!!.jsonObject["dirId"]!!.jsonPrimitive.int)
        } finally {
            repoScope.cancel()
        }
    }

    @Test
    fun `平台关闭时曲库与歌单仓储均直接返回关闭错误`() = runTest {
        val disabledLibrary = QqPlatformLibraryRepository(playlistService, isEnabled = { false })
        val disabledPlaylist = QqPlatformPlaylistRepository(playlistService, isEnabled = { false })

        val libErr = disabledLibrary.getUserPlaylists(AccountId.qq("10001")).first().exceptionOrNull()
        assertTrue(libErr is IllegalStateException)
        assertEquals("QQ 音乐平台已关闭", libErr?.message)

        val artistErr = disabledLibrary.getFavoriteArtists(MusicPlatform.QQ).first().exceptionOrNull()
        assertEquals("QQ 音乐平台已关闭", artistErr?.message)

        val albumErr = disabledLibrary.getCollectedAlbums(MusicPlatform.QQ).first().exceptionOrNull()
        assertEquals("QQ 音乐平台已关闭", albumErr?.message)

        val plErr = disabledPlaylist.getPlaylistDetail(PlaylistId.of(MusicPlatform.QQ, "9002")).first().exceptionOrNull()
        assertTrue(plErr is IllegalStateException)
        assertEquals("QQ 音乐平台已关闭", plErr?.message)

        val createErr = disabledPlaylist.createPlaylist(MusicPlatform.QQ, "test").first().exceptionOrNull()
        assertEquals("QQ 音乐平台已关闭", createErr?.message)

        assertEquals(0, server.requestCount)
    }

    private class FakeSongLikeApi : SongLikeApi {
        override suspend fun getLikedSongIds(body: LikeSongListRequest): LikeSongListResponse =
            LikeSongListResponse(code = 200, ids = emptyList())

        override suspend fun likeSong(body: LikeSongRequest): LikeSongResponse =
            LikeSongResponse(code = 200)
    }
}
