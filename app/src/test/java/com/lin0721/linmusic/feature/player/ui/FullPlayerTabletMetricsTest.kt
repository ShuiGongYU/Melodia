package com.lin0721.linmusic.feature.player.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullPlayerTabletMetricsTest {

    @Test
    fun `横屏标准平板尺寸对齐示意图`() {
        val metrics = calculateTabletLandscapeMetrics(width = 1280.dp, height = 800.dp)
        assertEquals(660f, metrics.coverSize.value, 1f)
        assertEquals(48f, metrics.horizontalInset.value, 1f)
        assertEquals(524f, metrics.controlsWidth.value, 1f)
        assertEquals(716f, metrics.rightColumnStart.value, 1f)
        assertEquals(44f, metrics.rightColumnEnd.value, 1f)
        assertEquals(40f, metrics.bottomPadding.value, 1f)
    }

    @Test
    fun `竖屏标准平板尺寸对齐示意图`() {
        val metrics = calculateTabletPortraitMetrics(width = 800.dp, height = 1280.dp)
        assertEquals(56f, metrics.horizontalPadding.value, 1f)
        assertEquals(48f, metrics.topButtonInset.value, 1f)
        assertEquals(52f, metrics.bottomPadding.value, 1f)
    }

    @Test
    fun `窗口接近方形或变矮时先缩小封面`() {
        val square = calculateTabletLandscapeMetrics(width = 800.dp, height = 800.dp)
        val shortLand = calculateTabletLandscapeMetrics(width = 1280.dp, height = 560.dp)

        assertTrue(square.coverSize < 660.dp)
        assertTrue(shortLand.coverSize < 500.dp)
        assertTrue(square.controlsWidth + square.horizontalInset < square.rightColumnStart)
    }

    @Test
    fun `竖屏封面默认等于屏宽且不盖到下方内容`() {
        assertEquals(1600, portraitCoverHeight(width = 1600, height = 2560, contentTop = 1380))
        assertEquals(1000, portraitCoverHeight(width = 1600, height = 1700, contentTop = 800))
        assertEquals(0, portraitCoverHeight(width = 1600, height = 900, contentTop = 0))
    }

    @Test
    fun `歌词字号按用户设置等比放大并受上限约束`() {
        assertEquals(32f, calculateTabletLyricFontSize(22f), 0.1f)
        assertEquals(43.6f, calculateTabletLyricFontSize(30f), 0.5f)
        assertEquals(56f, calculateTabletLyricFontSize(50f), 0.1f)
        assertEquals(32f, calculateTabletLyricFontSize(0f), 0.1f)
        assertEquals(32f, calculateTabletLyricFontSize(Float.NaN), 0.1f)
    }
}
