package com.lin0721.linmusic.feature.player.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.coverHeaderTint
import com.lin0721.linmusic.core.ui.theme.immersiveMidFill

internal const val TABLET_PORTRAIT_HERO_KEY = "tablet_portrait_hero"

// 平板整幅封面底色：深色取 base，浅色取同色相浅调，不再滑到黑或白
internal fun tabletPlayerBaseColor(base: Color, isDark: Boolean): Color {
    if (!isDark) return coverHeaderTint(base)
    // 黄绿这类亮封面直接铺满整屏托不住白字，压到中调
    val capped = immersiveMidFill(base)
    return if (base.luminance() > capped.luminance()) capped else base
}

// 平板全屏播放页入口，按方向分发到横竖屏各样式
@Composable
fun FullPlayerTabletLayout(
    isLandscape: Boolean,
    parts: FullPlayerLayoutParts,
    listState: LazyListState,
    statusBarTop: Dp,
    navBarBottom: Dp,
    allCardsHidden: Boolean,
    showInfoCards: Boolean,
    allowDragToClose: Boolean,
    isPlayerVisible: Boolean,
    isLyricsFullScreen: Boolean,
    dynamicCoverEnabled: Boolean,
    dynamicCoverUrl: String?,
    dynamicCoverCacheKey: String?,
    onDynamicCoverPlaybackFailed: (String) -> Unit,
    mvBackgroundAlphaProvider: () -> Float,
    isStaticCoverInteractive: Boolean,
    onMvFitCenterYChange: (Float) -> Unit,
    aiGuideTrack: AiGuideTrack?,
    onLyricsVisibleChange: (Boolean) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    // 横屏视频居中，竖屏由封面高度决定
    LaunchedEffect(isLandscape) {
        if (isLandscape) onMvFitCenterYChange(-1f)
    }
    val env = TabletPlayerEnv(
        statusBarTop = statusBarTop,
        navBarBottom = navBarBottom,
        allCardsHidden = allCardsHidden,
        showInfoCards = showInfoCards,
        allowDragToClose = allowDragToClose,
        isPlayerVisible = isPlayerVisible,
        isLyricsFullScreen = isLyricsFullScreen,
        dynamicCoverEnabled = dynamicCoverEnabled,
        dynamicCoverUrl = dynamicCoverUrl,
        dynamicCoverCacheKey = dynamicCoverCacheKey,
        onDynamicCoverPlaybackFailed = onDynamicCoverPlaybackFailed,
        mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
        isStaticCoverInteractive = isStaticCoverInteractive,
        onMvFitCenterYChange = onMvFitCenterYChange,
        aiGuideTrack = aiGuideTrack,
        onLyricsVisibleChange = onLyricsVisibleChange,
        onDragStart = onDragStart,
        onDragDelta = onDragDelta,
        onDragRelease = onDragRelease
    )
    val isDark = MelodiaColors.IsDark
    // 深色下次要文字和图标按整块底色调亮
    ImmersiveTheme(
        backgrounds = listOf(tabletPlayerBaseColor(parts.colors.base, isDark = true)),
        fraction = if (isDark) 1f else 0f
    ) {
        if (isLandscape) {
            FullPlayerTabletLandscapeCover(
                parts = parts,
                env = env,
                infoCards = infoCards,
                modifier = modifier
            )
        } else {
            FullPlayerTabletPortraitCover(
                parts = parts,
                env = env,
                listState = listState,
                infoCards = infoCards,
                modifier = modifier
            )
        }
    }
}
