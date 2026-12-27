package com.lin0721.linmusic.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.lin0721.linmusic.core.source.MusicPlatform

// 酷狗与 QQ 首页的平台强调色，只用于选中态、播放键等小面积元素，页面底色不带平台色
@Immutable
data class PlatformHomeColors(
    val accent: Color,
    val onAccent: Color,
    val accentText: Color
) {
    fun applyTo(palette: MelodiaPalette): MelodiaPalette =
        palette.withAccent(accent).copy(onAccent = onAccent, accentText = accentText)

    companion object {
        private val KUGOU_DARK = PlatformHomeColors(
            accent = Color(0xFF1F6BF2),
            onAccent = Color.White,
            accentText = Color(0xFF6BA4FF)
        )
        private val KUGOU_LIGHT = KUGOU_DARK.copy(accentText = Color(0xFF1561C2))
        private val QQ_DARK = PlatformHomeColors(
            accent = Color(0xFF31C27C),
            onAccent = Color(0xFF06281A),
            accentText = Color(0xFF31C27C)
        )
        private val QQ_LIGHT = QQ_DARK.copy(accentText = Color(0xFF0F7A4B))

        // 其他平台沿用当前主题，返回 null
        fun of(platform: MusicPlatform, isDark: Boolean): PlatformHomeColors? = when (platform) {
            MusicPlatform.KUGOU -> if (isDark) KUGOU_DARK else KUGOU_LIGHT
            MusicPlatform.QQ -> if (isDark) QQ_DARK else QQ_LIGHT
            else -> null
        }
    }
}
