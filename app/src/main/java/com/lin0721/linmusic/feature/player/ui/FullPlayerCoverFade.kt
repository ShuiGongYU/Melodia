package com.lin0721.linmusic.feature.player.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.util.lerp

// 封面主色已压过明度上限，按实际分布归一成 0（深）到 1（浅）
internal fun coverLightness(base: Color): Float = ((base.luminance() - 0.05f) / 0.13f).coerceIn(0f, 1f)

// 封面上直接压字时用：深色外观压暗浅封面，浅色外观提亮深封面
internal fun coverScrim(base: Color, isDark: Boolean): Color {
    val lightness = coverLightness(base)
    return if (isDark) {
        Color.Black.copy(alpha = lerp(0.08f, 0.42f, lightness))
    } else {
        Color.White.copy(alpha = lerp(0.42f, 0.08f, lightness))
    }
}

// 离屏合成后依次叠加可选遮罩色、横向渐隐与竖向渐隐
internal fun Modifier.coverFadeMask(
    verticalMask: () -> Brush,
    horizontalMask: Brush? = null,
    scrimColor: Color = Color.Transparent
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        if (scrimColor.alpha > 0f) {
            drawRect(color = scrimColor)
        }
        if (horizontalMask != null) {
            drawRect(brush = horizontalMask, blendMode = BlendMode.DstIn)
        }
        drawRect(brush = verticalMask(), blendMode = BlendMode.DstIn)
    }
