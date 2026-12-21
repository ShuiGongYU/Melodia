package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random

private const val TAG = "QqPlaybackService"

// QQ 音乐播放直链（UrlGetVkey）与歌曲详情/可用音质服务
class QqPlaybackService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences,
    private val guidProvider: () -> String = { Random.nextLong(1_000_000_000L, 9_999_999_999L).toString() }
) {
    suspend fun hasActiveAccount(): Boolean = activeCredential() != null

    // 查询歌曲详情以获取 mediaMid 与各档文件尺寸
    suspend fun getSongDetail(songMid: String): Result<QqSongDetailDto> = runCatchingCancellable {
        val cleanMid = songMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌曲 songmid" }

        val response = cgiClient.executeCgi(
            module = "music.pf_song_detail_svr",
            method = "get_song_detail_yqq",
            param = buildJsonObject {
                put("song_mid", cleanMid)
            }
        )
        val trackInfo = response.data["track_info"] as? JsonObject ?: throw AppError.ParseError
        parseSongDetail(cleanMid, trackInfo)
    }

    // 获取明文播放直链，按表逐档降级；未登录直接返回 Unauthorized
    suspend fun getSongUrl(
        songMid: String,
        quality: UnifiedAudioQuality = UnifiedAudioQuality.EXHIGH,
        mediaMid: String? = null
    ): Result<QqSongUrlResult> = runCatchingCancellable {
        val cleanMid = songMid.trim()
        require(cleanMid.isNotEmpty()) { "缺少 QQ 歌曲 songmid" }

        val credential = activeCredential() ?: throw AppError.Unauthorized

        val resolvedMediaMid = mediaMid?.trim()?.takeIf { it.isNotEmpty() }
            ?: getSongDetail(cleanMid).getOrNull()?.mediaMid?.takeIf { it.isNotEmpty() }
            ?: cleanMid

        val candidates = QqFileType.fallbackChainFor(quality)
        val filenames = candidates.map { it.filename(resolvedMediaMid) }

        val response = cgiClient.executeCgi(
            module = "music.vkey.GetVkey",
            method = "UrlGetVkey",
            param = buildJsonObject {
                put("uin", credential.effectiveMusicId)
                put("filename", buildJsonArray { filenames.forEach { add(JsonPrimitive(it)) } })
                put("guid", guidProvider())
                put("songmid", buildJsonArray { repeat(candidates.size) { add(JsonPrimitive(cleanMid)) } })
                put("songtype", buildJsonArray { repeat(candidates.size) { add(JsonPrimitive(0)) } })
                put("ctx", 0)
            },
            // Phase 0 实测：Web ct=24 免费曲目仅给 128/AAC，桌面 ct=19 可返回 320/OGG
            commOverrides = mapOf(
                "ct" to JsonPrimitive(QqConfig.DESKTOP_CT),
                "cv" to JsonPrimitive(QqConfig.DESKTOP_CV)
            ),
            credentialOverride = credential
        )

        val sipDomain = resolveSipDomain(response.data["sip"] as? JsonArray)
        val midUrlInfo = (response.data["midurlinfo"] as? JsonArray).orEmpty()
            .filterIsInstance<JsonObject>()

        val infoByFilename = LinkedHashMap<String, JsonObject>(midUrlInfo.size)
        midUrlInfo.forEach { item ->
            val fn = item.qqString("filename")
            if (fn.isNotBlank()) {
                infoByFilename[fn] = item
            }
        }

        for ((index, fileType) in candidates.withIndex()) {
            val expectedName = filenames[index]
            // 服务端带回 filename 时只按文件名匹配，避免跳档后按下标错配音质
            val item = (if (infoByFilename.isNotEmpty()) infoByFilename[expectedName] else midUrlInfo.getOrNull(index))
                ?: continue
            val purl = item.qqString("purl").trim()
            if (purl.isNotEmpty()) {
                val url = joinStreamUrl(sipDomain, purl)
                return@runCatchingCancellable QqSongUrlResult(
                    songMid = cleanMid,
                    mediaMid = resolvedMediaMid,
                    url = url,
                    fileType = fileType
                )
            }
        }

        AppLogger.w(TAG, "QQ 音乐暂无可用明文直链 songMid=$cleanMid candidates=${candidates.size}")
        throw AppError.BizError(-1, "QQ 音乐暂无可用播放直链")
    }

    private suspend fun activeCredential(): QqCredential? {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first() ?: return null
        return QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
            .takeIf { it.isValid }
    }

    companion object {
        internal fun parseSongDetail(fallbackMid: String, trackInfo: JsonObject): QqSongDetailDto {
            val fileObj = trackInfo["file"] as? JsonObject
            val mediaMid = fileObj?.qqString("media_mid")?.trim().orEmpty()
                .ifBlank { trackInfo.qqString("mid").trim() }
                .ifBlank { fallbackMid }
            val songMid = trackInfo.qqString("mid").trim().ifBlank { fallbackMid }
            val title = trackInfo.qqString("title").ifBlank { trackInfo.qqString("name") }
            val singers = (trackInfo["singer"] as? JsonArray).orEmpty()
                .filterIsInstance<JsonObject>()
                .mapNotNull { it.qqString("name").trim().takeIf { name -> name.isNotEmpty() } }
            val albumName = (trackInfo["album"] as? JsonObject)
                ?.let { it.qqString("title").ifBlank { it.qqString("name") } }
                .orEmpty()
            val durationMs = trackInfo.qqLong("interval").takeIf { it > 0L }?.times(1000L) ?: 0L

            val fileSizes = LinkedHashMap<UnifiedAudioQuality, Long>()
            if (fileObj != null) {
                putPositiveSize(fileSizes, UnifiedAudioQuality.HIRES, fileObj.qqLong("size_hires"))
                putPositiveSize(fileSizes, UnifiedAudioQuality.LOSSLESS, fileObj.qqLong("size_flac"))
                putPositiveSize(
                    fileSizes,
                    UnifiedAudioQuality.EXHIGH,
                    maxOf(fileObj.qqLong("size_320mp3"), fileObj.qqLong("size_192ogg"))
                )
                putPositiveSize(
                    fileSizes,
                    UnifiedAudioQuality.STANDARD,
                    maxOf(fileObj.qqLong("size_128mp3"), fileObj.qqLong("size_96aac"))
                )
            }
            val highestQuality = fileSizes.keys.maxByOrNull { it.rank }

            return QqSongDetailDto(
                songMid = songMid,
                mediaMid = mediaMid,
                songId = trackInfo.qqLong("id"),
                title = title,
                singers = singers,
                albumName = albumName,
                durationMs = durationMs,
                fileSizes = fileSizes,
                highestQuality = highestQuality
            )
        }

        internal fun resolveSipDomain(sipArray: JsonArray?): String {
            val first = sipArray.orEmpty()
                .firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            return first ?: QqConfig.DEFAULT_STREAM_DOMAIN
        }

        internal fun joinStreamUrl(sipDomain: String, purl: String): String {
            if (purl.startsWith("http://", ignoreCase = true) || purl.startsWith("https://", ignoreCase = true)) {
                return purl
            }
            val base = sipDomain.ifBlank { QqConfig.DEFAULT_STREAM_DOMAIN }.trimEnd('/')
            val path = purl.trimStart('/')
            return "$base/$path"
        }

        private fun putPositiveSize(
            target: MutableMap<UnifiedAudioQuality, Long>,
            quality: UnifiedAudioQuality,
            size: Long
        ) {
            if (size > 0L) {
                target[quality] = size
            }
        }
    }
}
