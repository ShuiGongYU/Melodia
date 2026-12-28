package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.player.playSourceText
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.SwipeToSkipCover
import com.lin0721.linmusic.core.ui.icons.ChevronUp
import com.lin0721.linmusic.core.ui.icons.Fullscreen
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.skin.CoverGroup
import com.lin0721.linmusic.core.ui.skin.isCoverBackdrop
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.core.ui.theme.coverHeaderTint
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit
import kotlinx.coroutines.launch

private const val TABLET_LYRICS_KEY = "tablet_lyrics"
private const val TABLET_PORTRAIT_HERO_KEY = "tablet_portrait_hero"
private const val TABLET_BOTTOM_SPACER_KEY = "tablet_bottom_spacer"

// 整幅封面渐隐参数，与示意图 竖屏与状态.html 一一对应
private val LandscapeCoverVerticalMask = Brush.verticalGradient(
    0f to Color.Black,
    0.42f to Color.Black,
    0.58f to Color.Black.copy(alpha = 0.6f),
    0.74f to Color.Black.copy(alpha = 0.2f),
    0.90f to Color.Transparent
)

private val LandscapeCoverHorizontalMask = Brush.horizontalGradient(
    0f to Color.Black,
    0.66f to Color.Black,
    1f to Color.Transparent
)

private val PortraitCoverVerticalMaskWithLyrics = Brush.verticalGradient(
    0f to Color.Black,
    0.54f to Color.Black,
    0.72f to Color.Black.copy(alpha = 0.6f),
    0.86f to Color.Black.copy(alpha = 0.2f),
    0.97f to Color.Transparent
)

private val PortraitCoverVerticalMaskNoLyrics = Brush.verticalGradient(
    0f to Color.Black,
    0.66f to Color.Black,
    0.80f to Color.Black.copy(alpha = 0.6f),
    0.90f to Color.Black.copy(alpha = 0.2f),
    0.99f to Color.Transparent
)

// 平板整幅封面底色：深色取 base，浅色取同色相浅调，不再滑到黑或白
internal fun tabletPlayerBaseColor(base: Color, isDark: Boolean): Color =
    if (isDark) base else coverHeaderTint(base)

// 封面顶部按钮区域的浅过渡层，确保浅封面和深封面上按钮清晰
private fun topScrimBrush(baseColor: Color, isDark: Boolean): Brush {
    val startAlpha = if (isDark) 0.82f else 0.62f
    val midAlpha = if (isDark) 0.46f else 0.34f
    return Brush.verticalGradient(
        0f to baseColor.copy(alpha = startAlpha),
        0.48f to baseColor.copy(alpha = midAlpha),
        1f to Color.Transparent
    )
}

// 平板全屏播放页（当前实现「整幅封面」横屏与竖屏，后续可在同一入口按 TabletPlayerStyle 分发）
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
    aiGuideTrack: AiGuideTrack?,
    onLyricsVisibleChange: (Boolean) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    if (isLandscape) {
        FullPlayerTabletLandscape(
            parts = parts,
            statusBarTop = statusBarTop,
            navBarBottom = navBarBottom,
            showInfoCards = showInfoCards && !allCardsHidden,
            allowDragToClose = allowDragToClose,
            isPlayerVisible = isPlayerVisible,
            isLyricsFullScreen = isLyricsFullScreen,
            dynamicCoverEnabled = dynamicCoverEnabled,
            dynamicCoverUrl = dynamicCoverUrl,
            dynamicCoverCacheKey = dynamicCoverCacheKey,
            onDynamicCoverPlaybackFailed = onDynamicCoverPlaybackFailed,
            mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
            isStaticCoverInteractive = isStaticCoverInteractive,
            aiGuideTrack = aiGuideTrack,
            onLyricsVisibleChange = onLyricsVisibleChange,
            onDragStart = onDragStart,
            onDragDelta = onDragDelta,
            onDragRelease = onDragRelease,
            infoCards = infoCards,
            modifier = modifier
        )
    } else {
        FullPlayerTabletPortrait(
            parts = parts,
            listState = listState,
            statusBarTop = statusBarTop,
            navBarBottom = navBarBottom,
            allCardsHidden = allCardsHidden,
            showInfoCards = showInfoCards,
            isPlayerVisible = isPlayerVisible,
            isLyricsFullScreen = isLyricsFullScreen,
            dynamicCoverEnabled = dynamicCoverEnabled,
            dynamicCoverUrl = dynamicCoverUrl,
            dynamicCoverCacheKey = dynamicCoverCacheKey,
            onDynamicCoverPlaybackFailed = onDynamicCoverPlaybackFailed,
            mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
            isStaticCoverInteractive = isStaticCoverInteractive,
            onLyricsVisibleChange = onLyricsVisibleChange,
            infoCards = infoCards,
            modifier = modifier
        )
    }
}

@Composable
private fun FullPlayerTabletLandscape(
    parts: FullPlayerLayoutParts,
    statusBarTop: Dp,
    navBarBottom: Dp,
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
    aiGuideTrack: AiGuideTrack?,
    onLyricsVisibleChange: (Boolean) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val motion = LocalUiMotion.current
    val scope = rememberCoroutineScope()
    val hasSkinBackdrop = isCoverBackdrop(CoverGroup.PLAYER)
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val scrimColor = remember(hasSkinBackdrop, isDark) {
        if (hasSkinBackdrop) Color.Black.copy(alpha = 0.45f) else baseColor
    }
    val lyricsSettings = rememberLyricsDisplaySettings()
    val tabletLyricFontSize = remember(lyricsSettings.fontSize) {
        calculateTabletLyricFontSize(lyricsSettings.fontSize.toFloat()).toInt()
    }

    val isPureMusic = parts.songState.lyrics.size == 1 && parts.songState.lyrics[0].text == "纯音乐"
    val hasLyrics = parts.songState.lyrics.isNotEmpty() && !isPureMusic && !parts.podcast.isPodcast
    val isLyricsLoading = parts.songState.isLyricsLoading && !parts.podcast.isPodcast
    val showLyricsArea = isLyricsLoading || hasLyrics

    var showAiGuide by remember { mutableStateOf(false) }
    LaunchedEffect(showLyricsArea, parts.currentKey) {
        if (!showLyricsArea) showAiGuide = false
    }

    val columnState = rememberLazyListState()
    val showBackToLyrics by remember(showLyricsArea) {
        derivedStateOf { showLyricsArea && columnState.firstVisibleItemIndex > 0 }
    }

    // 面板宿主的横屏沿用不冒泡策略，全屏页宿主允许继续下拉收起
    val rightScrollGuard = remember(allowDragToClose) {
        if (allowDragToClose) {
            null
        } else {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
            }
        }
    }

    val leftDragModifier = if (allowDragToClose) {
        Modifier.draggable(
            orientation = Orientation.Vertical,
            state = rememberDraggableState(onDragDelta),
            onDragStarted = { onDragStart() },
            onDragStopped = { velocity -> onDragRelease(velocity) }
        )
    } else {
        Modifier
    }

    val isPersonalFm = parts.playContext == PlaybackController.CONTEXT_PERSONAL_FM
    val topBarTop = maxOf(statusBarTop, MelodiaSpacing.md) + 12.dp

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = calculateTabletLandscapeMetrics(maxWidth, maxHeight)

        // 封面层：从左上角（含状态栏下）铺满，横向与竖向渐隐
        TabletCoverLayer(
            parts = parts,
            coverSize = metrics.coverSize,
            verticalMask = LandscapeCoverVerticalMask,
            horizontalMask = LandscapeCoverHorizontalMask,
            topScrimColor = scrimColor,
            topScrimIsDark = isDark || hasSkinBackdrop,
            isPlayerVisible = isPlayerVisible,
            isLyricsFullScreen = isLyricsFullScreen,
            dynamicCoverEnabled = dynamicCoverEnabled,
            dynamicCoverUrl = dynamicCoverUrl,
            dynamicCoverCacheKey = dynamicCoverCacheKey,
            onDynamicCoverPlaybackFailed = onDynamicCoverPlaybackFailed,
            mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
            isStaticCoverInteractive = isStaticCoverInteractive,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(metrics.coverSize)
        )

        // 左下播放控件区
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = metrics.horizontalInset,
                    bottom = maxOf(navBarBottom, metrics.bottomPadding)
                )
                .width(metrics.controlsWidth)
                .then(leftDragModifier),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SongInfo(
                title = parts.title,
                artist = parts.artist,
                isLiked = parts.songState.isLiked,
                onToggleLike = parts.onToggleLike,
                onArtistClick = parts.onArtistClick,
                onAlbumClick = parts.onAlbumClick,
                podcast = parts.podcast,
                onToggleSubscribe = parts.onToggleSubscribe,
                isPersonalFm = isPersonalFm,
                personalFmMode = parts.personalFmMode,
                onPersonalFmModeClick = parts.onPersonalFmModeClick,
                topPadding = 0.dp,
                horizontalPadding = 0.dp,
                titleFontSize = 34.sp,
                artistFontSize = 17.sp,
                likeIconSize = 30.dp,
                collectedTint = MelodiaColors.TextPrimary
            )
            ProgressSection(
                currentPositionProvider = parts.currentPositionProvider,
                duration = parts.duration,
                onSeek = parts.onSeek,
                chorusStartMs = parts.songState.chorusStartMs,
                horizontalPadding = 0.dp
            )
            PlaybackControls(
                isPlaying = parts.playWhenReady,
                onTogglePlay = parts.onTogglePlay,
                onPlayNext = parts.onPlayNext,
                onPlayPrevious = parts.onPlayPrevious,
                onToggleShuffle = parts.onToggleShuffle,
                onToggleRepeat = parts.onToggleRepeat,
                playMode = parts.playMode,
                isRoaming = parts.playContext == "similar_roaming",
                onDisableRoaming = parts.onDisableRoaming,
                isIntelligence = parts.playContext == "intelligence",
                onDisableIntelligence = parts.onDisableIntelligence,
                isPersonalFm = isPersonalFm,
                onTrashFm = parts.onTrashFm,
                showModeButtons = !parts.podcast.isPodcast,
                playerButtonLayout = parts.playerButtonLayout,
                isLiked = parts.songState.isLiked,
                onToggleLike = parts.onToggleLike,
                isHeartModeAvailable = parts.isHeartModeAvailable,
                onToggleIntelligence = parts.onToggleIntelligence,
                onSeekBack = parts.onSeekBack,
                onSeekForward = parts.onSeekForward,
                sleepTimerActive = parts.sleepTimerActive,
                onSleepTimerClick = parts.onSleepTimerClick,
                onDislikeNotSupported = parts.onDislikeNotSupported,
                playButtonSize = 72.dp,
                horizontalPadding = 0.dp
            )
            ActionButtons(
                onOutputDeviceClick = parts.onOutputDeviceClick,
                onQueueClick = parts.onQueueClick,
                onShareClick = parts.onShareClick,
                connectedDevice = parts.connectedDevice,
                remoteDeviceName = parts.remoteDeviceName,
                qualityLabel = parts.qualityLabel,
                onQualityClick = parts.onQualityClick,
                showLyricsControls = showLyricsArea,
                secondaryMode = parts.secondaryMode,
                hasTranslation = parts.hasTranslation,
                hasRoma = parts.hasRoma,
                onToggleSecondaryMode = parts.onToggleSecondaryMode,
                onLyricsSettingsClick = parts.onLyricsSettingsClick,
                playerButtonLayout = parts.playerButtonLayout,
                onMoreClick = parts.onMoreClick,
                onSleepTimerClick = parts.onSleepTimerClick,
                sleepTimerActive = parts.sleepTimerActive,
                onCommentsClick = parts.onCommentsClick,
                onLyricsClick = parts.onOpenFullScreenLyrics,
                isPodcast = parts.podcast.isPodcast,
                playbackSpeed = parts.playbackSpeed,
                onSpeedClick = parts.onSpeedClick,
                bottomPadding = 0.dp,
                horizontalPadding = 0.dp,
                useTextColorAccent = true
            )
        }

        // 右栏：顶部来源一行 + 歌词/信息卡片滚动区
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = metrics.rightColumnStart,
                    end = metrics.rightColumnEnd,
                    top = topBarTop + 44.dp,
                    bottom = navBarBottom
                )
                .then(if (rightScrollGuard != null) Modifier.nestedScroll(rightScrollGuard) else Modifier)
        ) {
            LazyColumn(
                state = columnState,
                modifier = Modifier.fillMaxSize()
            ) {
                if (showLyricsArea || showAiGuide) {
                    item(key = TABLET_LYRICS_KEY) {
                        DisposableEffect(Unit) {
                            onLyricsVisibleChange(true)
                            onDispose { onLyricsVisibleChange(false) }
                        }
                        FullPlayerLyricsPane(
                            lyrics = parts.songState.lyrics,
                            isLyricsLoading = isLyricsLoading,
                            currentLyricIndex = parts.currentLyricIndex,
                            activeLyricIndices = parts.activeLyricIndices,
                            highlightColor = parts.lyricsHighlightColor,
                            lyricColors = rememberPluginLyricColors(parts.coverColors),
                            currentPositionProvider = parts.lyricPositionProvider,
                            isPlaying = parts.isPlaying,
                            onLyricClick = { line -> parts.onSeek(line.timeMs) },
                            onSeek = parts.onSeek,
                            fontSizeOverride = tabletLyricFontSize,
                            showAiGuide = showAiGuide,
                            aiGuideTrack = aiGuideTrack,
                            aiGuideViewModel = parts.aiGuideViewModel,
                            onOpenAiGuideSettings = parts.onOpenAiGuideSettings,
                            modifier = Modifier.fillParentMaxHeight()
                        )
                    }
                }
                if (showInfoCards) {
                    infoCards()
                    item(key = TABLET_BOTTOM_SPACER_KEY) {
                        Spacer(modifier = Modifier.height(MelodiaSpacing.lg))
                    }
                }
            }

            AnimatedVisibility(
                visible = showBackToLyrics && !showAiGuide,
                enter = uiEnter(fadeIn()),
                exit = uiExit(fadeOut()),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = MelodiaSpacing.sm)
            ) {
                Surface(
                    color = MelodiaColors.Overlay.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(PillRadius),
                    modifier = Modifier.pressable(MelodiaPress.Pill) {
                        scope.launch { motion.scrollToItem(columnState, 0) }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = MelodiaSpacing.md, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = MelodiaIcons.ChevronUp,
                            contentDescription = null,
                            tint = MelodiaColors.TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(MelodiaSpacing.xs))
                        Text(
                            text = S.player.lyrics.backToLyrics,
                            color = MelodiaColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // 右栏顶部来源标签
        TabletSourceText(
            playContext = parts.playContext,
            podcastRadioName = parts.podcastRadioName,
            onClick = parts.onPlaylistClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = metrics.rightColumnStart, top = topBarTop + 6.dp)
        )

        // 左上角收起与侧栏切换
        FullPlayerCollapseButtons(
            onClose = parts.onClose,
            onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
            isSidebarFullscreen = parts.isSidebarFullscreen,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = metrics.topButtonInset, top = topBarTop)
        )

        // 右上角：AI 导听、全屏歌词、更多
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = metrics.topButtonInset, top = topBarTop),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs)
        ) {
            if (showLyricsArea) {
                if (parts.aiGuideAvailable) {
                    MelodiaIconButton(
                        onClick = { showAiGuide = !showAiGuide },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = MelodiaIcons.Sparkle,
                            contentDescription = S.player.aiGuide.buttonTitle,
                            tint = if (showAiGuide) MelodiaColors.TextPrimary else MelodiaColors.TextPrimary.copy(alpha = 0.7f),
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }
                MelodiaIconButton(
                    onClick = parts.onOpenFullScreenLyrics,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = MelodiaIcons.Fullscreen,
                        contentDescription = S.player.core.fullscreenLyricsDesc,
                        tint = MelodiaColors.TextPrimary.copy(alpha = 0.88f),
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
            FullPlayerMoreButton(onMoreClick = parts.onMoreClick)
        }
    }
}

@Composable
private fun FullPlayerTabletPortrait(
    parts: FullPlayerLayoutParts,
    listState: LazyListState,
    statusBarTop: Dp,
    navBarBottom: Dp,
    allCardsHidden: Boolean,
    showInfoCards: Boolean,
    isPlayerVisible: Boolean,
    isLyricsFullScreen: Boolean,
    dynamicCoverEnabled: Boolean,
    dynamicCoverUrl: String?,
    dynamicCoverCacheKey: String?,
    onDynamicCoverPlaybackFailed: (String) -> Unit,
    mvBackgroundAlphaProvider: () -> Float,
    isStaticCoverInteractive: Boolean,
    onLyricsVisibleChange: (Boolean) -> Unit,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val hasSkinBackdrop = isCoverBackdrop(CoverGroup.PLAYER)
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val scrimColor = remember(hasSkinBackdrop, isDark) {
        if (hasSkinBackdrop) Color.Black.copy(alpha = 0.45f) else baseColor
    }
    val lyricsSettings = rememberLyricsDisplaySettings()

    val isPureMusic = parts.songState.lyrics.size == 1 && parts.songState.lyrics[0].text == "纯音乐"
    val hasLyrics = parts.songState.lyrics.isNotEmpty() && !isPureMusic && !parts.podcast.isPodcast
    val isLyricsLoading = parts.songState.isLyricsLoading && !parts.podcast.isPodcast
    val showLyricsArea = isLyricsLoading || hasLyrics
    val isPersonalFm = parts.playContext == PlaybackController.CONTEXT_PERSONAL_FM
    val topBarTop = maxOf(statusBarTop, MelodiaSpacing.md) + 12.dp

    DisposableEffect(showLyricsArea) {
        onLyricsVisibleChange(showLyricsArea)
        onDispose { onLyricsVisibleChange(false) }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            bottom = (if (allCardsHidden || !showInfoCards) 0.dp else 80.dp) + navBarBottom
        ),
        modifier = modifier.fillMaxSize()
    ) {
        item(key = TABLET_PORTRAIT_HERO_KEY) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillParentMaxHeight()
            ) {
                val metrics = calculateTabletPortraitMetrics(maxWidth, maxHeight)
                val coverMask = if (showLyricsArea) {
                    PortraitCoverVerticalMaskWithLyrics
                } else {
                    PortraitCoverVerticalMaskNoLyrics
                }

                // 封面占上面大半并往下化开
                TabletCoverLayer(
                    parts = parts,
                    coverSize = metrics.coverSize,
                    verticalMask = coverMask,
                    horizontalMask = null,
                    topScrimColor = scrimColor,
                    topScrimIsDark = isDark || hasSkinBackdrop,
                    isPlayerVisible = isPlayerVisible,
                    isLyricsFullScreen = isLyricsFullScreen,
                    dynamicCoverEnabled = dynamicCoverEnabled,
                    dynamicCoverUrl = dynamicCoverUrl,
                    dynamicCoverCacheKey = dynamicCoverCacheKey,
                    onDynamicCoverPlaybackFailed = onDynamicCoverPlaybackFailed,
                    mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
                    isStaticCoverInteractive = isStaticCoverInteractive,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .width(metrics.coverSize)
                        .height(metrics.coverSize)
                )

                // 左上收起与侧栏切换
                FullPlayerCollapseButtons(
                    onClose = parts.onClose,
                    onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
                    isSidebarFullscreen = parts.isSidebarFullscreen,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = metrics.topButtonInset, top = topBarTop)
                )

                // 右上：AI 导听（打开全屏歌词页的导听）、全屏歌词、更多
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = metrics.topButtonInset, top = topBarTop),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs)
                ) {
                    if (showLyricsArea) {
                        if (parts.aiGuideAvailable) {
                            MelodiaIconButton(
                                onClick = parts.onOpenFullScreenAiGuide,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = MelodiaIcons.Sparkle,
                                    contentDescription = S.player.aiGuide.buttonTitle,
                                    tint = MelodiaColors.TextPrimary.copy(alpha = 0.88f),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        MelodiaIconButton(
                            onClick = parts.onOpenFullScreenLyrics,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = MelodiaIcons.Fullscreen,
                                contentDescription = S.player.core.fullscreenLyricsDesc,
                                tint = MelodiaColors.TextPrimary.copy(alpha = 0.88f),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    FullPlayerMoreButton(onMoreClick = parts.onMoreClick)
                }

                // 下半部分：来源、歌名、三行歌词、进度、控件、工具行
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(
                            start = metrics.horizontalPadding,
                            end = metrics.horizontalPadding,
                            bottom = maxOf(navBarBottom, metrics.bottomPadding)
                        )
                ) {
                    SongInfo(
                        title = parts.title,
                        artist = parts.artist,
                        isLiked = parts.songState.isLiked,
                        onToggleLike = parts.onToggleLike,
                        onArtistClick = parts.onArtistClick,
                        onAlbumClick = parts.onAlbumClick,
                        podcast = parts.podcast,
                        onToggleSubscribe = parts.onToggleSubscribe,
                        isPersonalFm = isPersonalFm,
                        personalFmMode = parts.personalFmMode,
                        onPersonalFmModeClick = parts.onPersonalFmModeClick,
                        topPadding = 0.dp,
                        horizontalPadding = 0.dp,
                        titleFontSize = 44.sp,
                        artistFontSize = 20.sp,
                        likeIconSize = 34.dp,
                        collectedTint = MelodiaColors.TextPrimary,
                        header = {
                            TabletSourceText(
                                playContext = parts.playContext,
                                podcastRadioName = parts.podcastRadioName,
                                onClick = parts.onPlaylistClick
                            )
                        }
                    )
                    if (showLyricsArea) {
                        Spacer(modifier = Modifier.height(28.dp))
                        TabletPortraitLyricsPreview(
                            lyrics = parts.songState.lyrics,
                            currentIndex = parts.currentLyricIndex,
                            isLoading = isLyricsLoading,
                            showTranslation = lyricsSettings.secondaryMode == "translation",
                            onClick = parts.onOpenFullScreenLyrics
                        )
                    }
                    Spacer(modifier = Modifier.height(if (showLyricsArea) 30.dp else 44.dp))
                    ProgressSection(
                        currentPositionProvider = parts.currentPositionProvider,
                        duration = parts.duration,
                        onSeek = parts.onSeek,
                        chorusStartMs = parts.songState.chorusStartMs,
                        horizontalPadding = 0.dp
                    )
                    Spacer(modifier = Modifier.height(if (showLyricsArea) 16.dp else 26.dp))
                    PlaybackControls(
                        isPlaying = parts.playWhenReady,
                        onTogglePlay = parts.onTogglePlay,
                        onPlayNext = parts.onPlayNext,
                        onPlayPrevious = parts.onPlayPrevious,
                        onToggleShuffle = parts.onToggleShuffle,
                        onToggleRepeat = parts.onToggleRepeat,
                        playMode = parts.playMode,
                        isRoaming = parts.playContext == "similar_roaming",
                        onDisableRoaming = parts.onDisableRoaming,
                        isIntelligence = parts.playContext == "intelligence",
                        onDisableIntelligence = parts.onDisableIntelligence,
                        isPersonalFm = isPersonalFm,
                        onTrashFm = parts.onTrashFm,
                        showModeButtons = !parts.podcast.isPodcast,
                        playerButtonLayout = parts.playerButtonLayout,
                        isLiked = parts.songState.isLiked,
                        onToggleLike = parts.onToggleLike,
                        isHeartModeAvailable = parts.isHeartModeAvailable,
                        onToggleIntelligence = parts.onToggleIntelligence,
                        onSeekBack = parts.onSeekBack,
                        onSeekForward = parts.onSeekForward,
                        sleepTimerActive = parts.sleepTimerActive,
                        onSleepTimerClick = parts.onSleepTimerClick,
                        onDislikeNotSupported = parts.onDislikeNotSupported,
                        playButtonSize = 84.dp,
                        horizontalPadding = 0.dp
                    )
                    Spacer(modifier = Modifier.height(if (showLyricsArea) 32.dp else 46.dp))
                    ActionButtons(
                        onOutputDeviceClick = parts.onOutputDeviceClick,
                        onQueueClick = parts.onQueueClick,
                        onShareClick = parts.onShareClick,
                        connectedDevice = parts.connectedDevice,
                        remoteDeviceName = parts.remoteDeviceName,
                        qualityLabel = parts.qualityLabel,
                        onQualityClick = parts.onQualityClick,
                        showLyricsControls = showLyricsArea,
                        secondaryMode = parts.secondaryMode,
                        hasTranslation = parts.hasTranslation,
                        hasRoma = parts.hasRoma,
                        onToggleSecondaryMode = parts.onToggleSecondaryMode,
                        onLyricsSettingsClick = parts.onLyricsSettingsClick,
                        playerButtonLayout = parts.playerButtonLayout,
                        onMoreClick = parts.onMoreClick,
                        onSleepTimerClick = parts.onSleepTimerClick,
                        sleepTimerActive = parts.sleepTimerActive,
                        onCommentsClick = parts.onCommentsClick,
                        onLyricsClick = parts.onOpenFullScreenLyrics,
                        isPodcast = parts.podcast.isPodcast,
                        playbackSpeed = parts.playbackSpeed,
                        onSpeedClick = parts.onSpeedClick,
                        bottomPadding = 0.dp,
                        horizontalPadding = 0.dp,
                        useTextColorAccent = true
                    )
                }
            }
        }

        if (showInfoCards && !allCardsHidden) {
            infoCards()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabletCoverLayer(
    parts: FullPlayerLayoutParts,
    coverSize: Dp,
    verticalMask: Brush,
    horizontalMask: Brush?,
    topScrimColor: Color,
    topScrimIsDark: Boolean,
    isPlayerVisible: Boolean,
    isLyricsFullScreen: Boolean,
    dynamicCoverEnabled: Boolean,
    dynamicCoverUrl: String?,
    dynamicCoverCacheKey: String?,
    onDynamicCoverPlaybackFailed: (String) -> Unit,
    mvBackgroundAlphaProvider: () -> Float,
    isStaticCoverInteractive: Boolean,
    modifier: Modifier = Modifier
) {
    val motion = LocalUiMotion.current
    var isDynamicCoverReady by remember { mutableStateOf(false) }
    LaunchedEffect(dynamicCoverEnabled, dynamicCoverUrl) {
        if (!dynamicCoverEnabled || dynamicCoverUrl.isNullOrBlank()) {
            isDynamicCoverReady = false
        }
    }
    val showDynamicCover = dynamicCoverEnabled && !dynamicCoverUrl.isNullOrBlank() && isDynamicCoverReady
    val dynamicCoverAlpha by animateFloatAsState(
        targetValue = if (showDynamicCover) 1f else 0f,
        animationSpec = motion.tween(durationMillis = if (showDynamicCover) 380 else 260),
        label = "tablet_dynamic_cover_alpha"
    )
    val scrimBrush = remember(topScrimColor, topScrimIsDark) {
        topScrimBrush(topScrimColor, topScrimIsDark)
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - mvBackgroundAlphaProvider()).coerceIn(0f, 1f) }
                .coverFadeMask(
                    verticalMask = verticalMask,
                    horizontalMask = horizontalMask
                )
        ) {
            SwipeToSkipCover(
                coverUrl = parts.coverUrl,
                previousCoverUrl = parts.previousCoverUrl,
                nextCoverUrl = parts.nextCoverUrl,
                onConfirmPrevious = parts.onPlayPrevious,
                onConfirmNext = parts.onPlayNext,
                currentKey = parts.currentKey,
                previousKey = parts.previousKey,
                nextKey = parts.nextKey,
                contentScale = ContentScale.Crop,
                shape = RectangleShape,
                elevation = 0.dp,
                modifier = Modifier.fillMaxSize(),
                onCancelPending = parts.onCancelSkip,
                queueTarget = parts.queueTarget,
                onLongClick = if (isStaticCoverInteractive) parts.onCoverLongClick else null
            )
            if (dynamicCoverEnabled || dynamicCoverAlpha > 0f) {
                DynamicCoverBackground(
                    videoUrl = if (dynamicCoverEnabled) dynamicCoverUrl else null,
                    cacheKey = if (dynamicCoverEnabled) dynamicCoverCacheKey else null,
                    shouldPlay = parts.isPlaying && !isLyricsFullScreen && isPlayerVisible,
                    onVideoReadyChanged = { isDynamicCoverReady = it },
                    onPlaybackFailed = onDynamicCoverPlaybackFailed,
                    alphaProvider = { dynamicCoverAlpha },
                    showScrim = false,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 顶部按钮过渡层：保证浅封面和深封面上都能看清图标
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .width(coverSize)
                .height(190.dp)
                .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawRect(brush = scrimBrush)
                    if (horizontalMask != null) {
                        drawRect(brush = horizontalMask, blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    }
                }
        )
    }
}

@Composable
private fun TabletSourceText(
    playContext: String?,
    podcastRadioName: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val (sourceText, detailText) = playSourceText(playContext, podcastRadioName)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClick)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                } else {
                    Modifier
                }
            )
    ) {
        Text(
            text = sourceText,
            color = MelodiaColors.TextPrimary.copy(alpha = 0.56f),
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!detailText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = detailText,
                color = MelodiaColors.TextPrimary.copy(alpha = 0.85f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// 竖屏整幅封面下的三行歌词：当前句 + 后两句，越远越淡；当前句按设置带翻译
@Composable
private fun TabletPortraitLyricsPreview(
    lyrics: List<LyricLine>,
    currentIndex: Int,
    isLoading: Boolean,
    showTranslation: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeIndex = if (lyrics.isEmpty()) -1 else currentIndex.coerceIn(0, lyrics.lastIndex)
    val lines = if (safeIndex >= 0) lyrics.drop(safeIndex).take(3) else emptyList()
    val alphas = listOf(1f, 0.46f, 0.32f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (isLoading && lines.isEmpty()) {
            Spacer(modifier = Modifier.height(112.dp))
            return@Column
        }
        lines.forEachIndexed { offset, line ->
            val isCurrent = offset == 0
            Column(modifier = Modifier.graphicsLayer { alpha = alphas.getOrElse(offset) { 0.32f } }) {
                Text(
                    text = line.text,
                    color = MelodiaColors.TextPrimary,
                    fontSize = if (isCurrent) 30.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = if (isCurrent) 36.sp else 30.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val translation = line.translation
                if (isCurrent && showTranslation && !translation.isNullOrBlank()) {
                    Text(
                        text = translation,
                        color = MelodiaColors.TextPrimary.copy(alpha = 0.72f),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}
