package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.PlatformCapabilities
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.QqPlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.QQCommentApi
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class QqDiscoverAndCommentTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var cgiClient: QqCgiClient
    private lateinit var discoverService: QqDiscoverService
    private lateinit var commentService: QqCommentService
    private lateinit var qqCommentApi: QQCommentApi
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
        discoverService = QqDiscoverService(cgiClient, userPreferences)
        commentService = QqCommentService(cgiClient, userPreferences)
        qqCommentApi = QQCommentApi(baseUrl = "$baseUrl/fcgi-bin/music_global_comment.fcg")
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
                    "musickey" to "TEST_KEY_VALUE"
                )
            ),
            activate = true
        )
    }

    @Test
    fun `日推未登录直接返回 Unauthorized 且不发起网络请求`() = runTest {
        val repo = QqPlatformDiscoverRepository(discoverService)
        val result = repo.getDailyRecommendSongs(MusicPlatform.QQ).first()
        assertTrue(result.exceptionOrNull() is AppError.Unauthorized)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `日推已登录携带 dirid 202 并转换歌曲`() = runTest {
        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "songlist": [
                        {
                          "id": 97773,
                          "mid": "0039MnYb0qxYhV",
                          "name": "晴天",
                          "interval": 269,
                          "singer": [{"id": 4558, "mid": "0025NhlN2yWrP4", "name": "周杰伦"}],
                          "album": {"id": 8220, "mid": "000MkMni19ClKG", "name": "叶惠美"}
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val daily = repo.getDailyRecommendSongs(MusicPlatform.QQ).first().getOrThrow()

        assertEquals(1, daily.size)
        assertEquals(TrackId.qq("0039MnYb0qxYhV"), daily[0].track.id)
        assertEquals("晴天", daily[0].track.name)
        assertEquals("周杰伦", daily[0].track.artistNames)

        val reqJson = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val req0 = reqJson["req_0"]!!.jsonObject
        assertEquals("music.srfDissInfo.aiDissInfo", req0["module"]!!.jsonPrimitive.content)
        assertEquals("uniform_get_Dissinfo", req0["method"]!!.jsonPrimitive.content)
        assertEquals(202, req0["param"]!!.jsonObject["dirid"]!!.jsonPrimitive.int)
    }

    @Test
    fun `私人电台请求并解析曲目列表`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "tracks": [
                        {
                          "id": 1001,
                          "mid": "00RADIO1",
                          "title": "电台曲目",
                          "interval": 210,
                          "singer": [{"mid": "00S1", "name": "歌手甲"}],
                          "album": {"mid": "00A1", "name": "专辑甲"}
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val tracks = repo.getPersonalFmSongs(MusicPlatform.QQ).first().getOrThrow()

        assertEquals(1, tracks.size)
        assertEquals("00RADIO1", tracks[0].id.rawId)
        assertEquals("电台曲目", tracks[0].name)

        val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.radioProxy.MbTrackRadioSvr", req0["module"]!!.jsonPrimitive.content)
        assertEquals("get_radio_track", req0["method"]!!.jsonPrimitive.content)
    }

    @Test
    fun `推荐歌单解析嵌套封面与分页标记`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "HasMore": true,
                      "FromLimit": 20,
                      "List": [
                        {
                          "Playlist": {
                            "basic": {
                              "tid": 789123,
                              "title": "华语精选",
                              "cover": {"default_url": "https://example.com/pl.jpg"},
                              "song_cnt": 50,
                              "play_cnt": 123456,
                              "creator": {"nick": "歌单达人", "encrypt_uin": "owvK"}
                            }
                          }
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val page = repo.getRecommendedPlaylists(MusicPlatform.QQ, page = 2, pageSize = 10).first().getOrThrow()

        assertTrue(page.hasMore)
        assertEquals(1, page.playlists.size)
        assertEquals(PlaylistId.of(MusicPlatform.QQ, "789123"), page.playlists[0].id)
        assertEquals("华语精选", page.playlists[0].name)
        assertEquals("https://example.com/pl.jpg", page.playlists[0].coverUrl)
        assertEquals("歌单达人", page.playlists[0].creator?.nickname)
        assertEquals(50, page.playlists[0].trackCount)

        val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.playlist.PlaylistSquare", req0["module"]!!.jsonPrimitive.content)
        assertEquals("GetRecommendFeed", req0["method"]!!.jsonPrimitive.content)
        assertEquals(10, req0["param"]!!.jsonObject["From"]!!.jsonPrimitive.int)
        assertEquals(10, req0["param"]!!.jsonObject["Size"]!!.jsonPrimitive.int)
    }

    @Test
    fun `新歌与新碟及首页卡片正确请求并解析`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "songlist": [
                        {"id": 11, "mid": "00NEWSONG", "name": "新歌一", "interval": 180, "singer": [{"name": "歌手"}]}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val newSongs = discoverService.getNewSongs(type = 5).getOrThrow()
        assertEquals(1, newSongs.size)
        assertEquals("00NEWSONG", newSongs[0].id.rawId)
        val songReq0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("newsong.NewSongServer", songReq0["module"]!!.jsonPrimitive.content)
        assertEquals("get_new_song_info", songReq0["method"]!!.jsonPrimitive.content)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "total": 42,
                      "albums": [
                        {"id": 22, "mid": "00NEWALBUM", "name": "新专辑", "release_time": "2026-12-01", "singers": [{"name": "专辑歌手"}]}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val newAlbums = discoverService.getNewAlbums(area = 1, page = 1, num = 20).getOrThrow()
        assertEquals(42, newAlbums.total)
        assertEquals(1, newAlbums.albums.size)
        assertEquals(AlbumId.of(MusicPlatform.QQ, "00NEWALBUM"), newAlbums.albums[0].id)
        val albumReq0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("newalbum.NewAlbumServer", albumReq0["module"]!!.jsonPrimitive.content)
        assertEquals("get_new_album_info", albumReq0["method"]!!.jsonPrimitive.content)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "v_shelf": [
                        {
                          "id": 1,
                          "title_content": "为你推荐",
                          "v_niche": [
                            {
                              "id": 10,
                              "v_card": [
                                {"songInfo": {"id": 33, "mid": "00FEEDSONG", "name": "推荐歌"}}
                              ]
                            }
                          ]
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val homeFeed = discoverService.getHomeFeed().getOrThrow()
        assertEquals(1, homeFeed.shelves.size)
        assertEquals("为你推荐", homeFeed.shelves[0].title)
        assertEquals(1, homeFeed.tracks.size)
        assertEquals("00FEEDSONG", homeFeed.tracks[0].id.rawId)
        val feedReq0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.recommend.RecommendFeed", feedReq0["module"]!!.jsonPrimitive.content)
        assertEquals("get_recommend_feed", feedReq0["method"]!!.jsonPrimitive.content)
    }

    @Test
    fun `评论发送未登录返回 Unauthorized，已登录可发送与删除`() = runTest {
        val repo = QqPlatformCommentRepository(qqCommentApi, commentService, ZoneId.of("Asia/Shanghai"))
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"), qqSongId = 97773L)

        val unauth = repo.addComment(target, "好听").first()
        assertTrue(unauth.exceptionOrNull() is AppError.Unauthorized)
        assertEquals(0, server.requestCount)

        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "SubCode": 0,
                      "Msg": "",
                      "AddedCmId": "cm_new_1",
                      "ParentCmId": "",
                      "VerifyUrl": ""
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val added = repo.addComment(target, "经典").first().getOrThrow()
        assertEquals("cm_new_1", added?.id)
        assertEquals("经典", added?.content)
        val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.globalComment.CommentWriteServer", req0["module"]!!.jsonPrimitive.content)
        assertEquals("AddComment", req0["method"]!!.jsonPrimitive.content)
        assertEquals("97773", req0["param"]!!.jsonObject["BizId"]!!.jsonPrimitive.content)
        assertEquals(1, req0["param"]!!.jsonObject["BizType"]!!.jsonPrimitive.int)

        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"req_0":{"code":0,"data":{"SubCode":0,"AddedCmId":"","VerifyUrl":"https://verify.test/"}}}"""
            )
        )
        assertTrue(repo.addComment(target, "触发验证").first().exceptionOrNull() is AppError.BizError)

        server.takeRequest()

        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{"Subcode":0}}}"""))
        assertTrue(repo.deleteComment(target, "cm_new_1").first().isSuccess)
        val deleteReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.globalComment.CommentWriteServer", deleteReq["module"]!!.jsonPrimitive.content)
        assertEquals("DelComment", deleteReq["method"]!!.jsonPrimitive.content)
        assertEquals("cm_new_1", deleteReq["param"]!!.jsonObject["CommentId"]!!.jsonPrimitive.content)

        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{"Subcode":1001,"Msg":"无权限"}}}"""))
        assertTrue(repo.deleteComment(target, "cm_other").first().exceptionOrNull() is AppError.BizError)

        val kuwoTarget = CommentTarget.TrackTarget(TrackId.of(MusicPlatform.KUWO, "123"), qqSongId = 97773L)
        val crossPlatformRes = repo.addComment(kuwoTarget, "不允许").first()
        assertTrue(crossPlatformRes.exceptionOrNull() is UnsupportedOperationException)
        assertTrue(repo.deleteComment(kuwoTarget, "cm1").first().exceptionOrNull() is UnsupportedOperationException)
    }

    @Test
    fun `平台关闭时发现与写评论拦截，QQ 评论仍可读`() = runTest {
        loginQqAccount()
        val discoverRepo = QqPlatformDiscoverRepository(discoverService) { false }
        val commentRepo = QqPlatformCommentRepository(qqCommentApi, commentService) { false }
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"), qqSongId = 97773L)

        assertTrue(discoverRepo.getDailyRecommendSongs(MusicPlatform.QQ).first().isFailure)
        assertTrue(discoverRepo.getPersonalFmSongs(MusicPlatform.QQ).first().isFailure)
        assertTrue(discoverRepo.getRecommendedPlaylists(MusicPlatform.QQ).first().isFailure)
        assertTrue(discoverRepo.getDiscoverFeed(MusicPlatform.QQ).first().isFailure)
        assertTrue(commentRepo.addComment(target, "hi").first().isFailure)
        assertTrue(commentRepo.replyComment(target, "cm1", "reply").first().isFailure)
        assertTrue(commentRepo.deleteComment(target, "cm1").first().isFailure)
        assertEquals(0, server.requestCount)

        // QQ 关闭时读评论不拦截，正常发起公开评论接口请求
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "comment": {
                    "commenttotal": 1,
                    "commentlist": [
                      {"commentid": "c_read_1", "nick": "路人", "rootcommentcontent": "关闭也可读", "time": 1700000000, "praisenum": 3}
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val page = commentRepo.getComments(target, 1, 20, "0", CommentSortType.LATEST).first().getOrThrow()
        assertEquals("关闭也可读", page.comments.single().content)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `PlatformCapabilities QQ 声明与当前能力一致`() {
        val caps = PlatformCapabilities.of(MusicPlatform.QQ)
        assertTrue(caps.supportsSearch)
        assertTrue(caps.supportsPlayback)
        assertTrue(caps.supportsLogin)
        assertTrue(caps.supportsQrLogin)
        assertFalse(caps.supportsPhoneLogin)
        assertTrue(caps.supportsPersonalFm)
        assertTrue(caps.supportsDailyRecommend)
        assertFalse(caps.supportsCloudDisk)
        assertTrue(caps.supportsCommentRead)
        assertTrue(caps.supportsCommentSend)
        assertTrue(caps.supportsCommentDelete)
        assertTrue(caps.supportsPlaylistCreateEdit)
        assertTrue(caps.supportsPlaylistSort)
        assertTrue(caps.supportsLikeSync)
        assertTrue(caps.supportsDownload)
        assertTrue(caps.supportsLyrics)
    }
}
