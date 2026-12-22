package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality

// QQ 音乐明文音频文件类型（不接加密 mflac/mgg，见 issue #381）
enum class QqFileType(
    val prefix: String,
    val ext: String,
    val unifiedQuality: UnifiedAudioQuality,
    val code: String
) {
    MASTER("AI00", "flac", UnifiedAudioQuality.MASTER, "AI00"),
    FLAC("F000", "flac", UnifiedAudioQuality.LOSSLESS, "F000"),
    MP3_320("M800", "mp3", UnifiedAudioQuality.EXHIGH, "M800"),
    OGG_320("O800", "ogg", UnifiedAudioQuality.EXHIGH, "O800"),
    MP3_128("M500", "mp3", UnifiedAudioQuality.STANDARD, "M500"),
    AAC_96("C400", "m4a", UnifiedAudioQuality.STANDARD, "C400");

    fun filename(mediaMid: String): String = "$prefix$mediaMid.$ext"

    companion object {
        // 按请求音质生成明文降级序列，高音质无权限时逐档回落至标准
        fun fallbackChainFor(quality: UnifiedAudioQuality): List<QqFileType> = when (quality) {
            UnifiedAudioQuality.MASTER,
            UnifiedAudioQuality.HIRES,
            UnifiedAudioQuality.SURROUND,
            UnifiedAudioQuality.IMMERSIVE,
            UnifiedAudioQuality.DOLBY -> listOf(MASTER, FLAC, MP3_320, OGG_320, MP3_128, AAC_96)
            UnifiedAudioQuality.LOSSLESS -> listOf(FLAC, MP3_320, OGG_320, MP3_128, AAC_96)
            UnifiedAudioQuality.EXHIGH -> listOf(MP3_320, OGG_320, MP3_128, AAC_96)
            UnifiedAudioQuality.STANDARD,
            UnifiedAudioQuality.HIGHER -> listOf(MP3_128, AAC_96)
        }
    }
}

// QQ 音乐歌曲详情与各档位文件尺寸
data class QqSongDetailDto(
    val songMid: String,
    val mediaMid: String,
    val songId: Long = 0L,
    val title: String = "",
    val singers: List<String> = emptyList(),
    val artists: List<UnifiedArtist> = emptyList(),
    val albumName: String = "",
    val durationMs: Long = 0L,
    val fileSizes: Map<UnifiedAudioQuality, Long> = emptyMap(),
    val highestQuality: UnifiedAudioQuality? = null
)

// QQ 音乐播放直链解析结果
data class QqSongUrlResult(
    val songMid: String,
    val mediaMid: String,
    val url: String,
    val fileType: QqFileType,
    val unifiedQuality: UnifiedAudioQuality = fileType.unifiedQuality
)
