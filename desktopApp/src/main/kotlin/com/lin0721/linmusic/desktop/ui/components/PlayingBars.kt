package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.ui.components.PlayingEqualizerBars
import com.lin0721.linmusic.desktop.app.AppVisibility
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private const val BARS_TICK_NANOS = 33_000_000L
private const val NANOS_PER_MS = 1_000_000L

// 桌面端动一处就重绘整个窗口，音柱不跟随屏幕刷新率；对齐到整周期，几根音柱才会落在同一帧
private object BarsFrameClock : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        val untilNextTick = BARS_TICK_NANOS - Math.floorMod(System.nanoTime(), BARS_TICK_NANOS)
        delay(untilNextTick / NANOS_PER_MS + 1)
        return onFrame(System.nanoTime())
    }
}

// 当前歌曲的音柱据此走动或定格；传 Flow 而非取好的值，播放与暂停时只重组当前行
internal val LocalPlaybackRunning = staticCompositionLocalOf<StateFlow<Boolean>> { MutableStateFlow(false) }

@Composable
internal fun PlayingBars(color: Color, animate: Boolean, modifier: Modifier = Modifier) {
    val hidden by AppVisibility.uiHidden.collectAsState()
    PlayingEqualizerBars(
        color = color,
        animate = animate && !hidden && LocalUiMotion.current.enabled,
        modifier = modifier,
        frameClock = BarsFrameClock
    )
}

// 列表里当前歌曲歌名前的音柱
@Composable
internal fun CurrentTrackBars() {
    val playing by LocalPlaybackRunning.current.collectAsState()
    PlayingBars(DesktopColors.AccentText, animate = playing, modifier = Modifier.padding(end = 6.dp))
}
