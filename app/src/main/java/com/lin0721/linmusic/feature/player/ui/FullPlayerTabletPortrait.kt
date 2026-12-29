package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.ui.font.LocalMelodiaFonts
import com.lin0721.linmusic.core.ui.skin.CoverGroup
import com.lin0721.linmusic.core.ui.skin.isCoverBackdrop
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.player.presentation.hasDisplayableLyrics
import kotlin.math.roundToInt

// 没有歌词时内容更靠下，封面多露一截
private fun portraitCoverVerticalMask(lyricsProgress: Float): Brush = Brush.verticalGradient(
    *smoothFadeStops(lerp(0.62f, 0.50f, lyricsProgress), lerp(0.99f, 0.97f, lyricsProgress))
)

@Composable
internal fun FullPlayerTabletPortraitCover(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    listState: LazyListState,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val hasSkinBackdrop = isCoverBackdrop(CoverGroup.PLAYER)
    val baseColor = remember(parts.colors.base, isDark) { tabletPlayerBaseColor(parts.colors.base, isDark) }
    val scrimColor = if (hasSkinBackdrop) SkinBackdropScrim else baseColor
    val showLyricsArea = rememberLyricsAreaVisible(parts.songState, parts.podcast.isPodcast)
    val topBarTop = maxOf(env.statusBarTop, MelodiaSpacing.md) + 12.dp

    val lyricsProgress = animateFloatAsState(
        targetValue = if (showLyricsArea) 1f else 0f,
        animationSpec = LocalUiMotion.current.tween(LYRICS_AREA_MS),
        label = "tablet_lyrics_area"
    )
    val isLyricsAreaComposed by remember { derivedStateOf { lyricsProgress.value > 0f } }
    val coverMask by remember { derivedStateOf { portraitCoverVerticalMask(lyricsProgress.value) } }

    DisposableEffect(showLyricsArea) {
        env.onLyricsVisibleChange(showLyricsArea)
        onDispose { env.onLyricsVisibleChange(false) }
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
                                env = env,
                                verticalMask = { coverMask },
                                horizontalMask = null,
                                topScrimColor = scrimColor,
                                topScrimIsDark = isDark,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { env.onMvFitCenterYChange(it.height / 2f) }
                            )
                        },
                        controls = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = metrics.horizontalPadding - ActionIconInset,
                                        end = metrics.horizontalPadding - ActionIconInset,
                                        bottom = maxOf(env.navBarBottom, metrics.bottomPadding)
                                    )
                            ) {
                                TabletSongInfo(
                                    parts = parts,
                                    titleFontSize = 44.sp,
                                    artistFontSize = 20.sp,
                                    likeIconSize = 34.dp,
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
                                TabletProgress(parts = parts)
                                Spacer(modifier = Modifier.heightBetween(26.dp, 16.dp) { lyricsProgress.value })
                                TabletControls(parts = parts, playButtonSize = 84.dp)
                                Spacer(modifier = Modifier.heightBetween(46.dp, 32.dp) { lyricsProgress.value })
                                TabletActions(parts = parts, showLyricsControls = showLyricsArea)
                            }
                        }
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
                        aiGuideActive = false,
                        onAiGuideClick = parts.onOpenFullScreenAiGuide,
                        onOpenFullScreenLyrics = parts.onOpenFullScreenLyrics,
                        onMoreClick = parts.onMoreClick,
                        iconSize = 24.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = metrics.topButtonInset, top = topBarTop)
                    )
                }
            }

            // 底部留白用独立项，写进 contentPadding 会让首屏那一项变矮
            if (env.showInfoCards && !env.allCardsHidden) {
                infoCards()
                item(key = TABLET_BOTTOM_SPACER_KEY) {
                    Spacer(modifier = Modifier.height(80.dp + env.navBarBottom))
                }
            }
        }
    }
}

// 封面满宽，高度不超过下方内容顶边能盖住渐隐段的范围；窗口变矮时先收封面，避免歌名压在未化开的画面上
@Composable
internal fun PortraitHeroLayout(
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
