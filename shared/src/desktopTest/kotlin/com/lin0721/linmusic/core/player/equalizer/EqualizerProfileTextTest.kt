package com.lin0721.linmusic.core.player.equalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EqualizerProfileTextTest {

    private val sample = """
        Pre Amp: -2.00 dB
        Band 0: 105.0 Hz, Q 0.70, Gain -0.50 dB, Low Shelf
        Band 1: 40.0 Hz, Q 2.00, Gain -0.80 dB, Peaking
        Band 2: 90.0 Hz, Q 1.40, Gain -1.20 dB, Peaking
        Band 3: 180.0 Hz, Q 1.40, Gain -2.00 dB, Peaking
        Band 4: 375.0 Hz, Q 1.40, Gain -0.70 dB, Peaking
        Band 5: 750.0 Hz, Q 1.40, Gain 1.50 dB, Peaking
        Band 6: 1500.0 Hz, Q 1.40, Gain 0.00 dB, Peaking
        Band 7: 3000.0 Hz, Q 1.40, Gain 1.80 dB, Peaking
        Band 8: 6000.0 Hz, Q 1.40, Gain 1.70 dB, Peaking
        Band 9: 10000.0 Hz, Q 2.00, Gain -2.00 dB, Peaking
    """.trimIndent()

    @Test
    fun `解析示例文本得到全部频段并钳制类型与数值`() {
        val parsed = EqualizerProfileText.parse(sample)
        assertEquals(10, parsed!!.bands.size)

        val first = parsed.bands.first()
        assertEquals(EqualizerBandType.LOW_SHELF, first.type)
        assertEquals(105, first.freqHz)
        assertEquals(0.7f, first.q, 1e-6f)
        assertEquals(-0.5f, first.gainDb, 1e-6f)

        val last = parsed.bands.last()
        assertEquals(EqualizerBandType.PEAKING, last.type)
        assertEquals(10000, last.freqHz)
        assertEquals(2f, last.q, 1e-6f)
        assertEquals(-2f, last.gainDb, 1e-6f)
    }

    @Test
    fun `解析 Name 行作为预设名`() {
        val raw = "Name: 我的低音增强\n$sample"
        val parsed = EqualizerProfileText.parse(raw)
        assertEquals("我的低音增强", parsed!!.name)
    }

    @Test
    fun `format 与 parse 往返保留名字与小数增益`() {
        val bands = listOf(
            EqualizerBand(EqualizerBandType.LOW_SHELF, 105, -0.5f, 0.707f),
            EqualizerBand(EqualizerBandType.PEAKING, 750, 0.81f, 1.4f),
            EqualizerBand(EqualizerBandType.HIGH_SHELF, 10000, 1.7f, 2f)
        )
        val text = EqualizerProfileText.format("我的 EQ", bands)
        val parsed = EqualizerProfileText.parse(text)!!
        assertEquals("我的 EQ", parsed.name)
        assertEquals(3, parsed.bands.size)
        assertEquals(0.81f, parsed.bands[1].gainDb, 1e-6f)
        assertEquals(EqualizerBandType.HIGH_SHELF, parsed.bands[2].type)
    }

    @Test
    fun `十二段文本解析截断到十段且不抛异常`() {
        val lines = List(12) { index ->
            "Band $index: ${1000 + index * 500}.0 Hz, Q 1.40, Gain 1.00 dB, Peaking"
        }
        val parsed = EqualizerProfileText.parse(lines.joinToString("\n"))
        assertEquals(EqualizerBands.MAX_BAND_COUNT, parsed!!.bands.size)
    }

    @Test
    fun `兼容 AutoEQ 缩写行（Filter、PK、LSC、Fc）`() {
        val raw = """
            Filter 1: ON PK Fc 105 Hz Gain -0.5 dB Q 0.7
            Filter 2: ON LSC Fc 100 Hz Gain -1.2 dB Q 1.4
        """.trimIndent()
        val parsed = EqualizerProfileText.parse(raw)!!
        assertEquals(2, parsed.bands.size)
        assertEquals(105, parsed.bands[0].freqHz)
        assertEquals(EqualizerBandType.PEAKING, parsed.bands[0].type)
        assertEquals(100, parsed.bands[1].freqHz)
        assertEquals(EqualizerBandType.LOW_SHELF, parsed.bands[1].type)
    }

    @Test
    fun `兼容 Freq 标签、带空格的 kHz 与 LS HS 缩写`() {
        val raw = """
            Band 0: Freq 105 Hz, Q 0.70, Gain -3 dB, Peaking
            Band 1: 1.2 kHz, Q 1.0, Gain 3 dB, Peaking
            Filter 3: ON LS Fc 105 Hz Gain 6 dB
            Filter 4: ON HS Fc 8000 Hz Gain 2 dB
        """.trimIndent()
        val bands = EqualizerProfileText.parse(raw)!!.bands
        assertEquals(listOf(105, 1200, 105, 8000), bands.map { it.freqHz })
        assertEquals(0.7f, bands[0].q, 1e-6f)
        assertEquals(
            listOf(EqualizerBandType.PEAKING, EqualizerBandType.PEAKING, EqualizerBandType.LOW_SHELF, EqualizerBandType.HIGH_SHELF),
            bands.map { it.type }
        )
        assertEquals(EqualizerBands.DEFAULT_SHELF_Q, bands[2].q, 1e-6f)
    }

    @Test
    fun `无效文本返回 null`() {
        assertNull(EqualizerProfileText.parse(""))
        assertNull(EqualizerProfileText.parse("这里没有任何频段"))
    }
}
