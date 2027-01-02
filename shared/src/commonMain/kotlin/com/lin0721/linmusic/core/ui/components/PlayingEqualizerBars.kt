package com.lin0721.linmusic.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.EmptyCoroutineContext

private val BarWidth = 3.dp
private val BarGap = 2.dp
private val BarsHeight = 16.dp

// 起止高度（dp）与单程时长，三根错开节奏
private class BarMotion(val from: Float, val to: Float, val durationMs: Int)

private val BarMotions = listOf(
    BarMotion(4f, 14f, 600),
    BarMotion(13f, 6f, 750),
    BarMotion(8f, 15f, 500)
)

// 播放中标识：歌名前的三根音柱。animate 为 false（暂停）时，各自定格在暂停那一刻的高度上，而不是跳到另一套固定姿态；
// 用 Animatable 手动循环而非 InfiniteTransition，是因为暂停时需要保留 value 原地冻结，恢复播放时也从当前高度接着动。
// frameClock 为 null 时跟随屏幕刷新率
@Composable
fun PlayingEqualizerBars(
    color: Color,
    animate: Boolean,
    modifier: Modifier = Modifier,
    frameClock: MonotonicFrameClock? = null
) {
    val heights = remember { BarMotions.map { Animatable(it.from) } }

    LaunchedEffect(animate, frameClock) {
        if (!animate) return@LaunchedEffect
        BarMotions.forEachIndexed { index, motion ->
            launch(frameClock ?: EmptyCoroutineContext) {
                while (isActive) {
                    heights[index].animateTo(motion.to, tween(motion.durationMs, easing = FastOutSlowInEasing))
                    heights[index].animateTo(motion.from, tween(motion.durationMs, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    // 高度只在绘制阶段读取，避免逐帧重组与重新布局
    Canvas(modifier.size(BarWidth * BarMotions.size + BarGap * (BarMotions.size - 1), BarsHeight)) {
        val barWidth = BarWidth.toPx()
        heights.forEachIndexed { index, height ->
            val barHeight = height.value.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(index * (barWidth + BarGap.toPx()), size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(1.dp.toPx())
            )
        }
    }
}
