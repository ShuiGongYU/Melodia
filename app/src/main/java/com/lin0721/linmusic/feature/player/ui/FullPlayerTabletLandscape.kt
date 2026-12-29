package com.lin0721.linmusic.feature.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.ui.skin.CoverGroup
import com.lin0721.linmusic.core.ui.skin.isCoverBackdrop
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing

// 整幅封面往歌名和歌词方向渐隐
private val LandscapeCoverVerticalMask = Brush.verticalGradient(*smoothFadeStops(0.36f, 0.88f))
private val LandscapeCoverHorizontalMask = Brush.horizontalGradient(*smoothFadeStops(0.60f, 1f))

@Composable
internal fun FullPlayerTabletLandscapeCover(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val hasSkinBackdrop = isCoverBackdrop(CoverGroup.PLAYER)
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val scrimColor = if (hasSkinBackdrop) SkinBackdropScrim else baseColor
    val lyricsSettings = rememberLyricsDisplaySettings()
    val tabletLyricFontSize = remember(lyricsSettings.fontSize) {
        calculateTabletLyricFontSize(lyricsSettings.fontSize.toFloat()).toInt()
    }
    val showLyricsArea = rememberLyricsAreaVisible(parts.songState, parts.podcast.isPodcast)
    var showAiGuide by remember { mutableStateOf(false) }
    LaunchedEffect(showLyricsArea, parts.currentKey) {
        if (!showLyricsArea) showAiGuide = false
    }
    val dragModifier = rememberTabletDragModifier(env)
    val topBarTop = maxOf(env.statusBarTop, MelodiaSpacing.md) + 12.dp

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = calculateTabletLandscapeMetrics(maxWidth, maxHeight)

        TabletCoverLayer(
            parts = parts,
            env = env,
            verticalMask = { LandscapeCoverVerticalMask },
            horizontalMask = LandscapeCoverHorizontalMask,
            topScrimColor = scrimColor,
            topScrimIsDark = isDark,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(metrics.coverSize)
                .then(dragModifier)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = metrics.horizontalInset - ActionIconInset,
                    bottom = maxOf(env.navBarBottom, metrics.bottomPadding)
                )
                .width(metrics.controlsWidth + ActionIconInset * 2)
                .then(dragModifier),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TabletSongInfo(
                parts = parts,
                titleFontSize = 34.sp,
                artistFontSize = 17.sp,
                likeIconSize = 30.dp
            )
            TabletProgress(parts = parts)
            TabletControls(parts = parts, playButtonSize = 72.dp)
            TabletActions(parts = parts, showLyricsControls = showLyricsArea)
        }

        TabletLyricsCardsColumn(
            parts = parts,
            env = env,
            baseColor = baseColor,
            showLyricsArea = showLyricsArea,
            showInfoCards = env.showInfoCards && !env.allCardsHidden,
            showAiGuide = showAiGuide,
            fontSizeOverride = tabletLyricFontSize,
            infoCards = infoCards,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    // 歌词行和卡片各自带一档左右留白，这里先扣掉，文字才能和上方来源对齐
                    start = metrics.rightColumnStart - MelodiaSpacing.md,
                    end = metrics.rightColumnEnd - MelodiaSpacing.md,
                    top = topBarTop + 44.dp
                )
        )

        TabletSourceText(
            playContext = parts.playContext,
            podcastRadioName = parts.podcastRadioName,
            onClick = parts.onPlaylistClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = metrics.rightColumnStart, top = topBarTop + 6.dp)
        )

        FullPlayerCollapseButtons(
            onClose = parts.onClose,
            onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
            isSidebarFullscreen = parts.isSidebarFullscreen,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = metrics.topButtonInset, top = topBarTop)
        )

        TabletTopEndButtons(
            showLyricsArea = showLyricsArea,
            aiGuideAvailable = parts.aiGuideAvailable,
            aiGuideActive = showAiGuide,
            onAiGuideClick = { showAiGuide = !showAiGuide },
            onOpenFullScreenLyrics = parts.onOpenFullScreenLyrics,
            onMoreClick = parts.onMoreClick,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = metrics.topButtonInset, top = topBarTop)
        )
    }
}
