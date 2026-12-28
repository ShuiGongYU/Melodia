package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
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
import com.lin0721.linmusic.core.ui.font.LocalMelodiaFonts
import com.lin0721.linmusic.core.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.core.ui.theme.coverHeaderTint
import com.lin0721.linmusic.core.ui.theme.immersiveMidFill
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit
import com.lin0721.linmusic.feature.player.presentation.hasDisplayableLyrics
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val TABLET_LYRICS_KEY = "tablet_lyrics"
private const val LYRICS_AREA_MS = 360
// 封面取的歌词色在同色底上对比不稳，未唱的字直接用半透明文字色
private const val UNSUNG_LYRIC_ALPHA = 0.72f

// 工具行图标自带的点按留白，其余控件缩进同样的量，图形左右边对齐
private val ActionIconInset = 8.dp

internal const val TABLET_PORTRAIT_HERO_KEY = "tablet_portrait_hero"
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

// 没有歌词时内容更靠下，封面多露一截
private fun portraitCoverVerticalMask(lyricsProgress: Float): Brush = Brush.verticalGradient(
    0f to Color.Black,
    lerp(0.66f, 0.54f, lyricsProgress) to Color.Black,
    lerp(0.80f, 0.72f, lyricsProgress) to Color.Black.copy(alpha = 0.6f),
    lerp(0.90f, 0.86f, lyricsProgress) to Color.Black.copy(alpha = 0.2f),
    lerp(0.99f, 0.97f, lyricsProgress) to Color.Transparent
)

// 皮肤背景图上没有封面底色可用，按钮区压一层浅黑
private val SkinBackdropScrim = Color.Black.copy(alpha = 0.55f)

// 平板整幅封面底色：深色取 base，浅色取同色相浅调，不再滑到黑或白
internal fun tabletPlayerBaseColor(base: Color, isDark: Boolean): Color {
    if (!isDark) return coverHeaderTint(base)
    // 黄绿这类亮封面直接铺满整屏托不住白字，压到中调
    val capped = immersiveMidFill(base)
    return if (base.luminance() > capped.luminance()) capped else base
}

// 封面顶部按钮区域的过渡层；浅色外观下封面越深提得越亮，深色图标才看得清
private fun topScrimBrush(color: Color, coverBase: Color, isDark: Boolean): Brush {
    val lightness = coverLightness(coverBase)
    val startAlpha = if (isDark) 0.82f else lerp(0.8f, 0.5f, lightness)
    val midAlpha = if (isDark) 0.46f else lerp(0.58f, 0.28f, lightness)
    return Brush.verticalGradient(
        0f to color.copy(alpha = color.alpha * startAlpha),
        0.48f to color.copy(alpha = color.alpha * midAlpha),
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
    val isDark = MelodiaColors.IsDark
    // 深色下次要文字和图标按整块底色调亮
    ImmersiveTheme(backgrounds = listOf(tabletPlayerBaseColor(parts.colors.base, isDark = true)), fraction = if (isDark) 1f else 0f) {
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
                onMvFitCenterYChange = onMvFitCenterYChange,
                onLyricsVisibleChange = onLyricsVisibleChange,
                infoCards = infoCards,
                modifier = modifier
            )
        }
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

    val columnState = rememberLazyListState()
    val showBackToLyrics by remember(showLyricsArea) {
        derivedStateOf { showLyricsArea && columnState.firstVisibleItemIndex > 0 }
    }

    val isScrolled by remember { derivedStateOf { columnState.canScrollBackward } }
    // 歌词和各张卡片先后到达并插在前面，停在顶部时要留在顶部，否则会跟着旧卡片往下滚
    SideEffect {
        val isAtTop = columnState.firstVisibleItemIndex == 0 && columnState.firstVisibleItemScrollOffset == 0
        if (isAtTop && !columnState.isScrollInProgress) columnState.requestScrollToItem(0)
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
            verticalMask = { LandscapeCoverVerticalMask },
            horizontalMask = LandscapeCoverHorizontalMask,
            topScrimColor = scrimColor,
            topScrimIsDark = isDark,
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
                .then(leftDragModifier)
        )

        // 左下播放控件区
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = metrics.horizontalInset - ActionIconInset,
                    bottom = maxOf(navBarBottom, metrics.bottomPadding)
                )
                .width(metrics.controlsWidth + ActionIconInset * 2)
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
                horizontalPadding = ActionIconInset,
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
                horizontalPadding = ActionIconInset,
                trackColor = MelodiaColors.TextPrimary.copy(alpha = 0.2f)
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
                horizontalPadding = ActionIconInset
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
                    // 歌词行和卡片各自带一档左右留白，这里先扣掉，文字才能和上方来源对齐
                    start = metrics.rightColumnStart - MelodiaSpacing.md,
                    end = metrics.rightColumnEnd - MelodiaSpacing.md,
                    top = topBarTop + 44.dp
                )
                .then(if (rightScrollGuard != null) Modifier.nestedScroll(rightScrollGuard) else Modifier)
        ) {
            LazyColumn(
                state = columnState,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalEdgeFade(top = if (isScrolled) 28.dp else 0.dp, bottom = 0.dp)
            ) {
                if (showLyricsArea || showAiGuide) {
                    item(key = TABLET_LYRICS_KEY) {
                        DisposableEffect(Unit) {
                            onLyricsVisibleChange(true)
                            onDispose { onLyricsVisibleChange(false) }
                        }
                        FullPlayerLyricsPane(
                            lyrics = parts.songState.lyrics,
                            isLyricsLoading = !hasDisplayableLyrics(parts.songState.lyrics),
                            currentLyricIndex = parts.currentLyricIndex,
                            activeLyricIndices = parts.activeLyricIndices,
                            highlightColor = MelodiaColors.TextPrimary.copy(alpha = UNSUNG_LYRIC_ALPHA),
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
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = motion.tween(LYRICS_AREA_MS),
                                    placementSpec = null,
                                    fadeOutSpec = motion.tween(LYRICS_AREA_MS / 2)
                                )
                                .fillParentMaxHeight()
                                .padding(bottom = navBarBottom)
                        )
                    }
                }
                if (showInfoCards) {
                    infoCards()
                    item(key = TABLET_BOTTOM_SPACER_KEY) {
                        Spacer(modifier = Modifier.height(MelodiaSpacing.lg + navBarBottom))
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
                    // 浮在卡片上，用不透明色避免和底下内容叠在一起
                    color = MelodiaColors.TextPrimary.copy(alpha = 0.18f).compositeOver(baseColor),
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
    onMvFitCenterYChange: (Float) -> Unit,
    onLyricsVisibleChange: (Boolean) -> Unit,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val hasSkinBackdrop = isCoverBackdrop(CoverGroup.PLAYER)
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val scrimColor = if (hasSkinBackdrop) SkinBackdropScrim else baseColor
    val showLyricsArea = rememberLyricsAreaVisible(parts.songState, parts.podcast.isPodcast)
    val isPersonalFm = parts.playContext == PlaybackController.CONTEXT_PERSONAL_FM
    val topBarTop = maxOf(statusBarTop, MelodiaSpacing.md) + 12.dp

    val lyricsProgress = animateFloatAsState(
        targetValue = if (showLyricsArea) 1f else 0f,
        animationSpec = LocalUiMotion.current.tween(LYRICS_AREA_MS),
        label = "tablet_lyrics_area"
    )
    val isLyricsAreaComposed by remember { derivedStateOf { lyricsProgress.value > 0f } }
    val coverMask by remember { derivedStateOf { portraitCoverVerticalMask(lyricsProgress.value) } }

    DisposableEffect(showLyricsArea) {
        onLyricsVisibleChange(showLyricsArea)
        onDispose { onLyricsVisibleChange(false) }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val metrics = calculateTabletPortraitMetrics(maxWidth, maxHeight)
        val sidePadding = metrics.horizontalPadding - MelodiaSpacing.md
        LazyColumn(
            state = listState,
            // 卡片自带一档左右留白，这里补到和首屏文字同宽；首屏那一项再向两侧铺回整屏
            contentPadding = PaddingValues(horizontal = sidePadding),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = TABLET_PORTRAIT_HERO_KEY) {
                Box(
                    modifier = Modifier
                        .fillParentMaxHeight()
                        .extendHorizontally(start = sidePadding, end = sidePadding)
                        .fillMaxWidth()
                ) {
                    PortraitHeroLayout(
                        modifier = Modifier.fillMaxSize(),
                        cover = {
                            TabletCoverLayer(
                                parts = parts,
                                verticalMask = { coverMask },
                                horizontalMask = null,
                                topScrimColor = scrimColor,
                                topScrimIsDark = isDark,
                                isPlayerVisible = isPlayerVisible,
                                isLyricsFullScreen = isLyricsFullScreen,
                                dynamicCoverEnabled = dynamicCoverEnabled,
                                dynamicCoverUrl = dynamicCoverUrl,
                                dynamicCoverCacheKey = dynamicCoverCacheKey,
                                onDynamicCoverPlaybackFailed = onDynamicCoverPlaybackFailed,
                                mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
                                isStaticCoverInteractive = isStaticCoverInteractive,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { onMvFitCenterYChange(it.height / 2f) }
                            )
                        },
                        controls = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = metrics.horizontalPadding - ActionIconInset,
                                        end = metrics.horizontalPadding - ActionIconInset,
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
                                    horizontalPadding = ActionIconInset,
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
                                if (isLyricsAreaComposed) {
                                    TabletPortraitLyricsPreview(
                                        lyrics = parts.songState.lyrics.takeIf(::hasDisplayableLyrics).orEmpty(),
                                        currentIndex = parts.currentLyricIndex,
                                        secondaryMode = parts.secondaryMode,
                                        onClick = parts.onOpenFullScreenLyrics,
                                        modifier = Modifier
                                            .revealHeight { lyricsProgress.value }
                                            .padding(start = ActionIconInset, end = ActionIconInset, top = 28.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.heightBetween(44.dp, 30.dp) { lyricsProgress.value })
                                ProgressSection(
                                    currentPositionProvider = parts.currentPositionProvider,
                                    duration = parts.duration,
                                    onSeek = parts.onSeek,
                                    chorusStartMs = parts.songState.chorusStartMs,
                                    horizontalPadding = ActionIconInset,
                                    trackColor = MelodiaColors.TextPrimary.copy(alpha = 0.2f)
                                )
                                Spacer(modifier = Modifier.heightBetween(26.dp, 16.dp) { lyricsProgress.value })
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
                                    horizontalPadding = ActionIconInset
                                )
                                Spacer(modifier = Modifier.heightBetween(46.dp, 32.dp) { lyricsProgress.value })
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
                }
            }

            // 底部留白用独立项，写进 contentPadding 会让首屏那一项变矮
            if (showInfoCards && !allCardsHidden) {
                infoCards()
                item(key = TABLET_BOTTOM_SPACER_KEY) {
                    Spacer(modifier = Modifier.height(80.dp + navBarBottom))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabletCoverLayer(
    parts: FullPlayerLayoutParts,
    verticalMask: () -> Brush,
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
    val coverBase = parts.colors.base
    val scrimBrush = remember(topScrimColor, coverBase, topScrimIsDark) {
        topScrimBrush(topScrimColor, coverBase, topScrimIsDark)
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
                onConfirmPrevious = parts.onSwipeToPrevious,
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
                .fillMaxWidth()
                .height(190.dp)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawRect(brush = scrimBrush)
                    if (horizontalMask != null) {
                        drawRect(brush = horizontalMask, blendMode = BlendMode.DstIn)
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
                        .padding(vertical = 2.dp)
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

// 封面满宽，高度不超过下方内容顶边能盖住渐隐段的范围；窗口变矮时先收封面，避免歌名压在未化开的画面上
@Composable
private fun PortraitHeroLayout(
    cover: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Layout(contents = listOf(cover, controls), modifier = modifier) { (coverMeasurables, controlMeasurables), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val controlPlaceables = controlMeasurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val contentTop = (height - (controlPlaceables.maxOfOrNull { it.height } ?: 0)).coerceAtLeast(0)
        val coverHeight = portraitCoverHeight(width, height, contentTop)
        val coverPlaceables = coverMeasurables.map { it.measure(Constraints.fixed(width, coverHeight)) }
        layout(width, height) {
            coverPlaceables.forEach { it.place(0, 0) }
            controlPlaceables.forEach { it.place((width - it.width) / 2, height - it.height) }
        }
    }
}

// 读歌词期间沿用上一首的排版，读完再换，否则连续播纯音乐时歌词区会冒出来又收起
@Composable
private fun rememberLyricsAreaVisible(songState: PlayerSongDetailState, isPodcast: Boolean): Boolean {
    // 首个来源没有歌词时别的来源可能还有，全部返回才算真没有
    val isLoading = songState.isLyricsLoading || songState.isMiniLyricLoading
    return rememberSettled(
        value = !isPodcast && hasDisplayableLyrics(songState.lyrics),
        isSettled = isPodcast || songState.lyrics.isNotEmpty() || !isLoading,
        initial = !isPodcast
    )
}

@Composable
private fun rememberSettled(value: Boolean, isSettled: Boolean, initial: Boolean = value): Boolean {
    val held = remember { mutableStateOf(initial) }
    if (isSettled) held.value = value
    return held.value
}

// 内容按完整高度排版，只露出进度对应的比例
private fun Modifier.revealHeight(progress: () -> Float): Modifier = clipToBounds()
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = (placeable.height * progress()).roundToInt()
        layout(placeable.width, height) { placeable.place(0, 0) }
    }
    .graphicsLayer { alpha = progress() }

private fun Modifier.heightBetween(start: Dp, stop: Dp, progress: () -> Float): Modifier = layout { measurable, constraints ->
    val height = lerp(start, stop, progress()).roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(placeable.width, height) { placeable.place(0, 0) }
}

// 竖屏整幅封面下的歌词：当前句在最上，后面几句越远越淡，换句时整体往上滚一行
@Composable
private fun TabletPortraitLyricsPreview(
    lyrics: List<LyricLine>,
    currentIndex: Int,
    secondaryMode: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalUiMotion.current
    val listState = rememberLazyListState()
    val hasSecondary = remember(lyrics, secondaryMode) { lyrics.any { !it.secondaryText(secondaryMode).isNullOrBlank() } }
    // 切歌读歌词时先留着上一首的翻译行高度
    val reservesSecondary = rememberSettled(hasSecondary, isSettled = lyrics.isNotEmpty())
    // 高度固定为「当前句 + 后三句」，当前句折两行时少露一句，换句时歌名不会跟着上下移
    val previewHeight by animateDpAsState(
        targetValue = with(LocalDensity.current) {
            PreviewCurrentLineHeight.toDp() + (PreviewNextLineHeight.toDp() + PreviewLineGap) * 3 +
                if (reservesSecondary) PreviewSecondaryLineHeight.toDp() + PreviewSecondaryGap else 0.dp
        },
        animationSpec = motion.tween(LYRICS_AREA_MS),
        label = "preview_height"
    )
    val firstIndex = currentIndex.coerceIn(0, lyrics.lastIndex.coerceAtLeast(0))
    var isCurrentWrapped by remember(lyrics, firstIndex) { mutableStateOf(false) }
    val visibleCount = if (isCurrentWrapped) PREVIEW_MAX_LINES - 1 else PREVIEW_MAX_LINES
    val songKey = remember(lyrics) { System.identityHashCode(lyrics) }

    // 往回跳时列表会按旧的首行锚定，固定回第一项
    SideEffect { listState.requestScrollToItem(0) }

    LazyColumn(
        state = listState,
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(PreviewLineGap),
        modifier = modifier
            .fillMaxWidth()
            .height(previewHeight + PreviewLineGap / 2)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        val lastIndex = (firstIndex + visibleCount - 1).coerceAtMost(lyrics.lastIndex)
        items(count = lastIndex - firstIndex + 1, key = { "$songKey-${firstIndex + it}" }) { offset ->
            val line = lyrics[firstIndex + offset]
            TabletPreviewLine(
                text = line.text,
                // 只有正在唱的这句带翻译或音译
                secondary = if (offset == 0) line.secondaryText(secondaryMode) else null,
                isFirst = offset == 0,
                alpha = when {
                    offset == 0 && currentIndex >= 0 -> 1f
                    offset <= 1 -> 0.46f
                    else -> 0.32f
                },
                onWrapped = { if (offset == 0) isCurrentWrapped = it },
                modifier = Modifier.animateItem(
                    fadeInSpec = motion.tween(PREVIEW_SCROLL_MS),
                    placementSpec = motion.tween(PREVIEW_SCROLL_MS),
                    fadeOutSpec = motion.tween(PREVIEW_SCROLL_MS / 2)
                )
            )
        }
    }
}

private const val PREVIEW_MAX_LINES = 4
private const val PREVIEW_SCROLL_MS = 360
private const val PREVIEW_CURRENT_SIZE = 30f
private const val PREVIEW_NEXT_SIZE = 24f
private val PreviewCurrentLineHeight = 36.sp
private val PreviewNextLineHeight = 30.sp
private val PreviewSecondaryLineHeight = 24.sp
private val PreviewSecondaryGap = 4.dp
private val PreviewLineGap = 14.dp

private fun LyricLine.secondaryText(mode: String): String? = when (mode) {
    "translation" -> translation
    "roma" -> roma
    else -> null
}

@Composable
private fun TabletPreviewLine(
    text: String,
    secondary: String?,
    isFirst: Boolean,
    alpha: Float,
    onWrapped: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalUiMotion.current
    val lyricsFont = LocalMelodiaFonts.current.lyrics
    val lineHeight = if (isFirst) PreviewCurrentLineHeight else PreviewNextLineHeight
    val animatedAlpha by animateFloatAsState(alpha, motion.tween(PREVIEW_SCROLL_MS), label = "preview_line_alpha")
    // 排版直接用目标字号，大小变化只走缩放，避免逐帧重排文字
    val targetSize = if (isFirst) PREVIEW_CURRENT_SIZE else PREVIEW_NEXT_SIZE
    val animatedSize by animateFloatAsState(targetSize, motion.tween(PREVIEW_SCROLL_MS), label = "preview_line_size")
    // 等下一句让开位置再淡入，否则翻译会压在下一句上
    val secondaryAlpha by animateFloatAsState(
        if (isFirst) 1f else 0f,
        motion.tween(PREVIEW_SCROLL_MS / 2, delayMillis = PREVIEW_SCROLL_MS / 2),
        label = "preview_secondary_alpha"
    )
    Column(
        modifier = modifier.graphicsLayer {
            this.alpha = animatedAlpha
            scaleX = animatedSize / targetSize
            scaleY = animatedSize / targetSize
            transformOrigin = TransformOrigin(0f, 0f)
        }
    ) {
        Text(
            text = text,
            color = MelodiaColors.TextPrimary,
            fontSize = targetSize.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = lyricsFont,
            lineHeight = lineHeight,
            maxLines = if (isFirst) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { onWrapped(it.lineCount > 1) },
            modifier = Modifier.snapToLineHeight(lineHeight)
        )
        if (!secondary.isNullOrBlank()) {
            Text(
                text = secondary,
                color = MelodiaColors.TextPrimary.copy(alpha = 0.72f),
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = lyricsFont,
                lineHeight = PreviewSecondaryLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = PreviewSecondaryGap)
                    .graphicsLayer { this.alpha = secondaryAlpha }
                    .snapToLineHeight(PreviewSecondaryLineHeight)
            )
        }
    }
}

// 中文回退字体的行盒比设定行高大几个像素，按行高整数倍占位，中英文行距才一致
private fun Modifier.snapToLineHeight(lineHeight: TextUnit): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val linePx = lineHeight.toPx()
    val height = ((placeable.height / linePx).roundToInt().coerceAtLeast(1) * linePx).roundToInt()
    layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
}
