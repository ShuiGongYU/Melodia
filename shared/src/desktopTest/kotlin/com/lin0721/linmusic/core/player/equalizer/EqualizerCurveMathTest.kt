package com.lin0721.linmusic.core.player.equalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerCurveMathTest {

    @Test
    fun `frequencyToX 按对数刻度正确映射边界与中心频点`() {
        val left = 40f
        val right = 340f
        assertEquals(left, EqualizerCurveMath.frequencyToX(20.0, left, right), 1e-4f)
        assertEquals(right, EqualizerCurveMath.frequencyToX(20_000.0, left, right), 1e-4f)
        // 2000 Hz 处于 20..20000 之间对数 2/3 处
        val expected2k = left + (2f / 3f) * (right - left)
        assertEquals(expected2k, EqualizerCurveMath.frequencyToX(2_000.0, left, right), 1e-3f)
        // 越界频率钳制
        assertEquals(left, EqualizerCurveMath.frequencyToX(5.0, left, right), 1e-4f)
        assertEquals(right, EqualizerCurveMath.frequencyToX(40_000.0, left, right), 1e-4f)
    }

    @Test
    fun `xToFrequency 是 frequencyToX 的逆映射并钳制边界`() {
        val left = 40f
        val right = 340f
        assertEquals(20, EqualizerCurveMath.xToFrequency(left, left, right))
        assertEquals(20_000, EqualizerCurveMath.xToFrequency(right, left, right))
        // 2000 Hz 对数 2/3 处，逆映射回到 2000
        val x2k = EqualizerCurveMath.frequencyToX(2_000.0, left, right)
        assertEquals(2_000.0, EqualizerCurveMath.xToFrequency(x2k, left, right).toDouble(), 1.0)
        // 越界水平位置钳制到 20 / 20000
        assertEquals(20, EqualizerCurveMath.xToFrequency(left - 100f, left, right))
        assertEquals(20_000, EqualizerCurveMath.xToFrequency(right + 100f, left, right))
    }

    @Test
    fun `findNearestBandIndex 命中水平距离最近的频点`() {
        val left = 40f
        val right = 340f
        val freqs = listOf(60, 230, 910, 4000, 14000)
        assertEquals(0, EqualizerCurveMath.findNearestBandIndex(left, left, right, freqs))
        assertEquals(4, EqualizerCurveMath.findNearestBandIndex(right, left, right, freqs))
        val x2k = EqualizerCurveMath.frequencyToX(2_000.0, left, right)
        assertEquals(3, EqualizerCurveMath.findNearestBandIndex(x2k, left, right, freqs))
        // 空列表兜底返回 0
        assertEquals(0, EqualizerCurveMath.findNearestBandIndex(100f, left, right, emptyList()))
    }

    @Test
    fun `crossedZero 识别经过或到达 0 dB`() {
        assertTrue(EqualizerCurveMath.crossedZero(1f, 0f))
        assertTrue(EqualizerCurveMath.crossedZero(-0.5f, 0f))
        assertTrue(EqualizerCurveMath.crossedZero(-1f, 1f))
        assertTrue(EqualizerCurveMath.crossedZero(1f, -1f))
        assertFalse(EqualizerCurveMath.crossedZero(1f, 2f))
        assertFalse(EqualizerCurveMath.crossedZero(-1f, -2f))
        assertFalse(EqualizerCurveMath.crossedZero(0.5f, 0.5f))
    }

    @Test
    fun `gainToY 线性映射且越界钳制`() {
        val top = 10f
        val bottom = 210f
        assertEquals(110f, EqualizerCurveMath.gainToY(0f, top, bottom), 1e-4f)
        assertEquals(30f, EqualizerCurveMath.gainToY(12f, top, bottom), 1e-4f)
        assertEquals(190f, EqualizerCurveMath.gainToY(-12f, top, bottom), 1e-4f)
        assertEquals(top, EqualizerCurveMath.gainToY(40f, top, bottom), 1e-4f)
        assertEquals(bottom, EqualizerCurveMath.gainToY(-40f, top, bottom), 1e-4f)
    }

    @Test
    fun `采样点包含各段中心频率且按频率递增`() {
        val bands = listOf(
            EqualizerBand(EqualizerBandType.LOW_SHELF, 83, 6f, 0.7f),
            EqualizerBand(EqualizerBandType.PEAKING, 1_234, 12f, EqualizerBands.MAX_Q),
            EqualizerBand(EqualizerBandType.HIGH_SHELF, 20_000, -6f, 0.7f)
        )
        val points = EqualizerCurveMath.sampleResponseCurve(bands)
        bands.forEach { band ->
            assertTrue("缺少 ${band.freqHz} Hz", points.any { it.first == band.freqHz.toDouble() })
        }
        assertTrue(points.zipWithNext().all { (a, b) -> a.first <= b.first })
        assertTrue(points.all { it.first in EqualizerCurveMath.MIN_FREQ_HZ..EqualizerCurveMath.MAX_FREQ_HZ })
        assertEquals(12f, points.maxOf { it.second }, 0.3f)
    }

    @Test
    fun `knobGainRatio 与架形段转折频率的半增益一致`() {
        EqualizerBandType.entries.forEach { type ->
            val bands = listOf(EqualizerBand(type, 1_000, 8f, 0.7f))
            val db = EqualizerCurveMath.sampleResponseCurve(bands).first { it.first == 1_000.0 }.second
            assertEquals(8f, db * EqualizerCurveMath.knobGainRatio(type), 0.05f)
        }
    }

    @Test
    fun `snapGain 保留两位小数并钳制至正负 12 dB`() {
        assertEquals(0.2f, EqualizerCurveMath.snapGain(0.2f), 1e-6f)
        assertEquals(-0.2f, EqualizerCurveMath.snapGain(-0.2f), 1e-6f)
        assertEquals(2.3f, EqualizerCurveMath.snapGain(2.3f), 1e-6f)
        assertEquals(-4.6f, EqualizerCurveMath.snapGain(-4.6f), 1e-6f)
        assertEquals(0.81f, EqualizerCurveMath.snapGain(0.81f), 1e-6f)
        assertEquals(12f, EqualizerCurveMath.snapGain(14.8f), 1e-6f)
        assertEquals(-12f, EqualizerCurveMath.snapGain(-18f), 1e-6f)
        assertEquals(0f, EqualizerCurveMath.snapGain(Float.NaN), 1e-6f)
    }

    @Test
    fun `parseGainInput 兼容常见写法并钳制取整`() {
        assertEquals(3.4f, EqualizerCurveMath.parseGainInput(" +3.4 "))
        assertEquals(-6f, EqualizerCurveMath.parseGainInput("－6dB"))
        assertEquals(2.5f, EqualizerCurveMath.parseGainInput("2,5"))
        assertEquals(12f, EqualizerCurveMath.parseGainInput("99"))
        assertEquals(-12f, EqualizerCurveMath.parseGainInput("-40"))
        assertEquals(null, EqualizerCurveMath.parseGainInput(""))
        assertEquals(null, EqualizerCurveMath.parseGainInput("abc"))
        assertEquals(null, EqualizerCurveMath.parseGainInput("NaN"))
    }

    @Test
    fun `formatGainDb 格式化符号与小数位`() {
        assertEquals("0.00", EqualizerCurveMath.formatGainDb(0f))
        assertEquals("0.00", EqualizerCurveMath.formatGainDb(-0f))
        assertEquals("+4.50", EqualizerCurveMath.formatGainDb(4.5f))
        assertEquals("-3.00", EqualizerCurveMath.formatGainDb(-3f))
        assertEquals("+0.81", EqualizerCurveMath.formatGainDb(0.81f))
    }

    @Test
    fun `parseFrequencyInput 与 formatFrequencyHz 正确解析和格式化频率`() {
        assertEquals(1200, EqualizerCurveMath.parseFrequencyInput("1.2k"))
        assertEquals(1200, EqualizerCurveMath.parseFrequencyInput("1200"))
        assertEquals(1200, EqualizerCurveMath.parseFrequencyInput("1200Hz"))
        assertEquals(1500, EqualizerCurveMath.parseFrequencyInput(" 1.5 kHz "))
        assertEquals(20, EqualizerCurveMath.parseFrequencyInput("5"))
        assertEquals(20000, EqualizerCurveMath.parseFrequencyInput("30k"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("-50"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("0"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput(""))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("abc"))
        assertEquals(null, EqualizerCurveMath.parseFrequencyInput("NaN"))

        assertEquals("60", EqualizerCurveMath.formatFrequencyHz(60))
        assertEquals("230", EqualizerCurveMath.formatFrequencyHz(230))
        assertEquals("1.2k", EqualizerCurveMath.formatFrequencyHz(1200))
        assertEquals("1.25k", EqualizerCurveMath.formatFrequencyHz(1250))
        assertEquals("14k", EqualizerCurveMath.formatFrequencyHz(14000))
    }

    @Test
    fun `parseQInput 与 formatQ 正确解析和格式化 Q 值`() {
        assertEquals(0.707f, EqualizerCurveMath.parseQInput("0.707")!!, 1e-6f)
        assertEquals(1.5f, EqualizerCurveMath.parseQInput("1,5")!!, 1e-6f)
        assertEquals(0.2f, EqualizerCurveMath.parseQInput("0.1")!!, 1e-6f)
        assertEquals(9.5f, EqualizerCurveMath.parseQInput("9.5")!!, 1e-6f)
        assertEquals(null, EqualizerCurveMath.parseQInput("0"))
        assertEquals(null, EqualizerCurveMath.parseQInput("-1"))
        assertEquals(null, EqualizerCurveMath.parseQInput("abc"))

        assertEquals("0.707", EqualizerCurveMath.formatQ(0.707f))
        assertEquals("0.900", EqualizerCurveMath.formatQ(0.9f))
        assertEquals("5.000", EqualizerCurveMath.formatQ(5.0f))
        // 0.707 格式化后再解析，往返不丢精度
        val roundTripped = EqualizerCurveMath.parseQInput(EqualizerCurveMath.formatQ(0.707f))
        assertEquals(0.707f, roundTripped!!, 1e-6f)
    }
}
