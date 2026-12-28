package com.lin0721.linmusic.feature.player.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val DEFAULT_LYRIC_FONT_SIZE = 22f
private const val LANDSCAPE_FULL_COVER_LYRIC_SIZE = 32f
private const val MAX_TABLET_LYRIC_FONT_SIZE = 56f
private const val MIN_TABLET_LYRIC_FONT_SIZE = 18f

private const val LANDSCAPE_COVER_HEIGHT_FRACTION = 660f / 800f
private const val LANDSCAPE_COVER_MAX_WIDTH_FRACTION = 660f / 1280f + 0.04f
private const val LANDSCAPE_LEFT_RATIO = 716f / 1280f
private const val LANDSCAPE_CONTROLS_MAX_WIDTH_DP = 524f
private const val LANDSCAPE_SIDE_MARGIN_DP = 48f
private const val LANDSCAPE_TOP_HORIZONTAL_DP = 44f
private const val LANDSCAPE_RIGHT_END_DP = 44f
private const val LANDSCAPE_COLUMN_MIN_GAP_DP = 32f

// 封面渐隐到这个高度时，下面的文字已经压在底色上
private const val PORTRAIT_COVER_FADE_START_FRACTION = 0.8f
private const val PORTRAIT_HORIZONTAL_PADDING_DP = 56f
private const val PORTRAIT_MIN_HORIZONTAL_PADDING_DP = 24f
private const val PORTRAIT_TOP_HORIZONTAL_DP = 48f
private const val PORTRAIT_BOTTOM_PADDING_DP = 52f
private const val PORTRAIT_MIN_BOTTOM_PADDING_DP = 24f

// 平板横屏整幅封面布局尺寸
internal data class TabletLandscapeMetrics(
    val coverSize: Dp,
    val horizontalInset: Dp,
    val topButtonInset: Dp,
    val controlsWidth: Dp,
    val rightColumnStart: Dp,
    val rightColumnEnd: Dp,
    val bottomPadding: Dp
)

// 平板竖屏整幅封面布局尺寸
internal data class TabletPortraitMetrics(
    val horizontalPadding: Dp,
    val topButtonInset: Dp,
    val bottomPadding: Dp
)

// 按用户歌词字号等比放大，默认 22 时横屏整幅封面为 32，上限 56
internal fun calculateTabletLyricFontSize(
    userFontSize: Float,
    targetDefaultSize: Float = LANDSCAPE_FULL_COVER_LYRIC_SIZE
): Float {
    val safeUserSize = if (userFontSize.isFinite() && userFontSize > 0f) userFontSize else DEFAULT_LYRIC_FONT_SIZE
    val scale = targetDefaultSize / DEFAULT_LYRIC_FONT_SIZE
    return (safeUserSize * scale).coerceIn(MIN_TABLET_LYRIC_FONT_SIZE, MAX_TABLET_LYRIC_FONT_SIZE)
}

internal fun calculateTabletLandscapeMetrics(
    width: Dp,
    height: Dp
): TabletLandscapeMetrics {
    val safeW = width.value.coerceAtLeast(320f)
    val safeH = height.value.coerceAtLeast(320f)
    val horizontalInset = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
        .let { 24f + (LANDSCAPE_SIDE_MARGIN_DP - 24f) * it }
    val topButtonInset = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
        .let { 20f + (LANDSCAPE_TOP_HORIZONTAL_DP - 20f) * it }
    val rightEnd = ((safeW - 600f) / (1280f - 600f)).coerceIn(0f, 1f)
        .let { 20f + (LANDSCAPE_RIGHT_END_DP - 20f) * it }
    val bottomPadding = ((safeH - 480f) / (800f - 480f)).coerceIn(0f, 1f)
        .let { 20f + (40f - 20f) * it }

    // 接近方形或矮屏时优先缩封面，避免挤压左下控件和右栏歌词
    val maxControlsWidth = (safeW * 0.46f - horizontalInset).coerceAtLeast(240f)
    val controlsWidth = LANDSCAPE_CONTROLS_MAX_WIDTH_DP.coerceAtMost(maxControlsWidth)
    val rightColumnStart = maxOf(
        safeW * LANDSCAPE_LEFT_RATIO,
        horizontalInset + controlsWidth + LANDSCAPE_COLUMN_MIN_GAP_DP
    ).coerceAtMost((safeW - rightEnd - 220f).coerceAtLeast(horizontalInset + controlsWidth))

    val coverByHeight = safeH * LANDSCAPE_COVER_HEIGHT_FRACTION
    val coverByWidth = safeW * LANDSCAPE_COVER_MAX_WIDTH_FRACTION
    val coverSize = minOf(coverByHeight, coverByWidth).coerceAtLeast(240f)

    return TabletLandscapeMetrics(
        coverSize = coverSize.dp,
        horizontalInset = horizontalInset.dp,
        topButtonInset = topButtonInset.dp,
        controlsWidth = controlsWidth.dp,
        rightColumnStart = rightColumnStart.dp,
        rightColumnEnd = rightEnd.dp,
        bottomPadding = bottomPadding.dp
    )
}

internal fun calculateTabletPortraitMetrics(
    width: Dp,
    height: Dp
): TabletPortraitMetrics {
    val safeW = width.value.coerceAtLeast(320f)
    val safeH = height.value.coerceAtLeast(480f)
    val wideFactor = ((safeW - 420f) / (800f - 420f)).coerceIn(0f, 1f)
    val horizontalPadding = PORTRAIT_MIN_HORIZONTAL_PADDING_DP +
        (PORTRAIT_HORIZONTAL_PADDING_DP - PORTRAIT_MIN_HORIZONTAL_PADDING_DP) * wideFactor
    val topButtonInset = 24f + (PORTRAIT_TOP_HORIZONTAL_DP - 24f) * wideFactor
    val tallFactor = ((safeH - 640f) / (1280f - 640f)).coerceIn(0f, 1f)
    val bottomPadding = PORTRAIT_MIN_BOTTOM_PADDING_DP +
        (PORTRAIT_BOTTOM_PADDING_DP - PORTRAIT_MIN_BOTTOM_PADDING_DP) * tallFactor

    return TabletPortraitMetrics(
        horizontalPadding = horizontalPadding.dp,
        topButtonInset = topButtonInset.dp,
        bottomPadding = bottomPadding.dp
    )
}

// 竖屏封面高度：默认等于屏宽，下方内容占得多时按内容顶边收短
internal fun portraitCoverHeight(width: Int, height: Int, contentTop: Int): Int {
    val byContent = (contentTop / PORTRAIT_COVER_FADE_START_FRACTION).roundToInt()
    return minOf(width, byContent, height).coerceAtLeast(0)
}
