package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QqEncryptedPlaybackTest {

    private class FakeDecryptor(override var isAvailable: Boolean = true) : EncryptedAudioDecryptor {
        override fun open(ekey: String): DecryptSession? = null
    }

    private lateinit var server: MockWebServer
    private lateinit var userPreferences: UserPreferences
    private lateinit var service: QqPlaybackService
    private val decryptor = FakeDecryptor()
    private val json = Json { ignoreUnknownKeys = true }
    private val requests = mutableListOf<Pair<String, JsonObject>>()

    // 文件名到 midurlinfo 条目其余字段
    private var plainGrants = emptyMap<String, String>()
    private var encryptedGrants = emptyMap<String, String>()
    private var encryptedCode = 0

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val req0 = json.parseToJsonElement(request.body.readUtf8()).jsonObject["req_0"]!!.jsonObject
                val method = req0["method"]!!.jsonPrimitive.content
                val param = req0["param"]!!.jsonObject
                requests += method to param
                return when (method) {
                    "get_song_detail_yqq" -> reply(
                        0,
                        """{"track_info":{"mid":"SONG","file":{"media_mid":"MEDIA"},"vs":${vsJson()}}}"""
                    )
                    "UrlGetVkey" -> reply(0, grants(param, plainGrants))
                    "CgiGetEVkey" -> reply(encryptedCode, grants(param, encryptedGrants))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        userPreferences = UserPreferences(InMemoryPreferencesStore(), nowMs = { 1_700_000_000_000L })
        val cgiClient = QqCgiClient(
            config = QqConfig(cgiUrl = "$baseUrl/cgi-bin/musicu.fcg"),
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient()
        )
        service = QqPlaybackService(cgiClient, userPreferences, decryptor, guidProvider = { "1234567890" })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun vsJson(): String {
        val vs = MutableList(31) { "" }
        vs[3] = "VS_MASTER"
        vs[29] = "VS_ATMOS"
        return vs.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
    }

    private fun reply(code: Int, data: String) =
        MockResponse().setBody("""{"code":0,"req_0":{"code":$code,"data":$data}}""")

    private fun grants(param: JsonObject, granted: Map<String, String>): String {
        val items = param["filename"]!!.jsonArray.map { it.jsonPrimitive.content }.joinToString(",") { name ->
            """{"filename":"$name",${granted[name] ?: "\"purl\":\"\",\"result\":104003"}}"""
        }
        return """{"sip":["https://cdn.example.com/"],"midurlinfo":[$items]}"""
    }

    private fun plain(name: String) = name to """"purl":"$name?vkey=V","result":0"""

    private fun encrypted(name: String, ekey: String = "SECRET_EKEY", result: Int = 0) =
        name to """"purl":"$name?vkey=E","result":$result,"ekey":"$ekey""""

    private suspend fun login() {
        userPreferences.upsertPlatformAccount(
            StoredAccount(
                uid = 10001L,
                platform = MusicPlatform.QQ,
                platformUid = "10001",
                nickname = "QQ测试账号",
                cookies = "",
                credentials = mapOf("musicid" to "10001", "musickey" to "TEST_KEY_VALUE")
            ),
            activate = true
        )
    }

    private fun methods() = requests.map { it.first }

    private fun filenames(method: String, key: String = "filename") =
        requests.first { it.first == method }.second[key]!!.jsonArray.map { it.jsonPrimitive.content }

    private suspend fun songUrl(quality: UnifiedAudioQuality) =
        service.getSongUrl("SONG", quality, mediaMid = "MEDIA")

    @Test
    fun `首档明文命中时不请求加密链接`() = runTest {
        login()
        plainGrants = mapOf(plain("F000MEDIA.flac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.FLAC, result.fileType)
        assertFalse(result.encrypted)
        assertNull(result.ekey)
        assertEquals(listOf("UrlGetVkey"), methods())
    }

    @Test
    fun `明文全空且组件可用时走加密链接`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("O8M0MEDIA.mgg"), encrypted("O6M0MEDIA.mgg"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.OGG_320_ENCRYPTED, result.fileType)
        assertTrue(result.encrypted)
        assertEquals("SECRET_EKEY", result.ekey)
        assertEquals("https://cdn.example.com/O8M0MEDIA.mgg?vkey=E", result.url)
        assertEquals(listOf("UrlGetVkey", "CgiGetEVkey"), methods())
        assertEquals(
            listOf("F0M0MEDIA.mflac", "O8M0MEDIA.mgg", "O6M0MEDIA.mgg", "O4M0MEDIA.mgg"),
            filenames("CgiGetEVkey")
        )
        val param = requests.last().second
        assertEquals(1, param["ctx"]!!.jsonPrimitive.int)
        assertEquals("10001", param["uin"]!!.jsonPrimitive.content)
    }

    @Test
    fun `同档加密优先于下一档明文`() = runTest {
        login()
        plainGrants = mapOf(plain("M800MEDIA.mp3"))
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.FLAC_ENCRYPTED, result.fileType)
        assertEquals(listOf("F0M0MEDIA.mflac"), filenames("CgiGetEVkey"))
    }

    @Test
    fun `母带与全景声使用 vs 专用 ID 并以 media_mid 填写 musicfile`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("AIM0VS_MASTER.mflac"))

        val result = songUrl(UnifiedAudioQuality.MASTER).getOrThrow()

        assertEquals(QqFileType.MASTER_ENCRYPTED, result.fileType)
        assertEquals("AIM0VS_MASTER.mflac", filenames("CgiGetEVkey").first())
        assertEquals("AIM0MEDIA.mflac", filenames("CgiGetEVkey", "musicfile").first())
        assertEquals(listOf("UrlGetVkey", "get_song_detail_yqq", "CgiGetEVkey"), methods())
    }

    @Test
    fun `沉浸环绕声依次尝试 Q0M1 与 Q0M0`() = runTest {
        login()
        plainGrants = mapOf(plain("RS01MEDIA.flac"))
        encryptedGrants = mapOf(encrypted("Q0M0VS_ATMOS.mflac"))

        val result = songUrl(UnifiedAudioQuality.IMMERSIVE).getOrThrow()

        assertEquals(QqFileType.SURROUND_ENCRYPTED, result.fileType)
        assertEquals(listOf("Q0M1MEDIA.mflac", "Q0M0VS_ATMOS.mflac"), filenames("CgiGetEVkey").take(2))
    }

    @Test
    fun `组件不可用时不请求加密链接`() = runTest {
        login()
        decryptor.isAvailable = false
        plainGrants = mapOf(plain("RS01MEDIA.flac"))
        encryptedGrants = mapOf(encrypted("AIM0VS_MASTER.mflac"))

        val result = songUrl(UnifiedAudioQuality.MASTER).getOrThrow()

        assertEquals(QqFileType.HIRES, result.fileType)
        assertEquals(listOf("UrlGetVkey"), methods())
        assertEquals(
            listOf("AI00", "RS01", "F000", "M800", "O800", "M500", "C400"),
            filenames("UrlGetVkey").map { it.substringBefore("MEDIA") }
        )
    }

    @Test
    fun `未登录不发起任何请求`() = runTest {
        val result = songUrl(UnifiedAudioQuality.MASTER)

        assertEquals(AppError.Unauthorized, result.exceptionOrNull())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `ekey 为空或 result 非零的加密链接视为不可用`() = runTest {
        login()
        plainGrants = mapOf(plain("M500MEDIA.mp3"))
        encryptedGrants = mapOf(
            encrypted("F0M0MEDIA.mflac", ekey = ""),
            encrypted("O8M0MEDIA.mgg", result = 104003)
        )

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.MP3_128, result.fileType)
        assertFalse(result.encrypted)
    }

    @Test
    fun `加密接口报错时回退已取得的明文链接`() = runTest {
        login()
        plainGrants = mapOf(plain("M500MEDIA.mp3"))
        encryptedCode = 500

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.MP3_128, result.fileType)
    }

    @Test
    fun `明文与加密均无链接时返回失败`() = runTest {
        login()

        val result = songUrl(UnifiedAudioQuality.STANDARD)

        assertTrue(result.exceptionOrNull() is AppError.BizError)
    }

    @Test
    fun `播放信息透传 ekey 且 toString 脱敏`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val urlResult = service.getSongUrl("SONG", UnifiedAudioQuality.LOSSLESS).getOrThrow()
        val info = QqPlaybackProvider(service)
            .resolvePlayback(TrackId.qq("SONG"), UnifiedAudioQuality.LOSSLESS, null)
            .getOrThrow()

        assertTrue(info.encrypted)
        assertEquals("SECRET_EKEY", info.ekey)
        assertEquals("lossless", info.level)
        assertFalse(urlResult.toString().contains("SECRET_EKEY"))
        assertFalse(info.toString().contains("SECRET_EKEY"))
    }
}
