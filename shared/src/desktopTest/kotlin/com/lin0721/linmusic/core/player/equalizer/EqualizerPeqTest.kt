package com.lin0721.linmusic.core.player.equalizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EqualizerPeqTest {

    @Test
    fun `旧三元组迁移为 bands 且位置类型兜底正确`() {
        val profile = EqualizerProfile(
            presetId = EqualizerPresets.CUSTOM_ID,
            gains = listOf(6f, 3f, 0f, 2f, 5f),
            frequencies = listOf(60, 230, 910, 4000, 14000),
            qs = listOf(0.707f, 0.9f, 0.9f, 0.9f, 0.707f)
        ).normalized()

        assertEquals(5, profile.bands.size)
        assertEquals(EqualizerBandType.LOW_SHELF, profile.bands[0].type)
        assertEquals(EqualizerBandType.PEAKING, profile.bands[1].type)
        assertEquals(EqualizerBandType.HIGH_SHELF, profile.bands[4].type)
        // 旧字段从 bands 反向派生
        assertEquals(profile.bands.map { it.gainDb }, profile.gains)
        assertEquals(profile.bands.map { it.freqHz }, profile.frequencies)
        assertEquals(profile.bands.map { it.q }, profile.qs)
    }

    @Test
    fun `添加频段达到上限后不再增加，删除频段至少保留一段`() {
        var profile = EqualizerProfile()
        repeat(EqualizerBands.MAX_BAND_COUNT) {
            profile = EqualizerMutations.addBand(profile)
        }
        assertEquals(EqualizerBands.MAX_BAND_COUNT, profile.bands.size)
        // 已到上限，再添加保持不变
        val capped = EqualizerMutations.addBand(profile)
        assertEquals(EqualizerBands.MAX_BAND_COUNT, capped.bands.size)

        repeat(EqualizerBands.MAX_BAND_COUNT - 1) {
            profile = EqualizerMutations.removeBand(profile, 0)
        }
        assertEquals(1, profile.bands.size)
        // 仅剩一段时再删除保持不变
        val last = EqualizerMutations.removeBand(profile, 0)
        assertEquals(1, last.bands.size)
    }

    @Test
    fun `新段落在最大空档中间且不改动已有段`() {
        val before = EqualizerProfile().normalized()
        val after = EqualizerMutations.addBand(before)
        assertEquals(before.bands, after.bands.dropLast(1))
        assertEquals(1908, after.bands.last().freqHz)

        var profile = before
        repeat(5) { profile = EqualizerMutations.addBand(profile) }
        val frequencies = profile.bands.map { it.freqHz }.sorted()
        assertTrue(frequencies.zipWithNext().all { (low, high) -> high.toDouble() / low > 1.5 })
    }

    @Test
    fun `切换频段类型后系数设计按新类型响应`() {
        var profile = EqualizerProfile(
            presetId = EqualizerPresets.CUSTOM_ID,
            gains = listOf(0f),
            frequencies = listOf(1000),
            qs = listOf(EqualizerBands.DEFAULT_SHELF_Q)
        )
        profile = EqualizerMutations.updateBandType(profile, 0, EqualizerBandType.LOW_SHELF)
        assertEquals(EqualizerBandType.LOW_SHELF, profile.bands[0].type)

        profile = EqualizerMutations.updateBandGain(profile, 0, 6f)
        val coeffs = EqualizerPreamp.bandCoeffs(profile.bands, 48_000)
        // 低架在低频抬升、高频接近 0
        assertTrue(EqualizerPreamp.responseDb(coeffs, 30.0, 48_000) > 5.0)
        assertTrue(abs(EqualizerPreamp.responseDb(coeffs, 10_000.0, 48_000)) < 0.2)
    }

    @Test
    fun `显式类型滤波器幅频响应符合设定`() {
        val sr = 48_000
        val peaking = BiquadDesign.designBand(EqualizerBandType.PEAKING, sr, 6.0, 1000.0, 1.0)
        assertEquals(6.0, BiquadDesign.magnitudeDb(peaking, 1000.0, sr), 0.15)

        val highShelf = BiquadDesign.designBand(EqualizerBandType.HIGH_SHELF, sr, -6.0, 8000.0, 0.707)
        assertTrue(BiquadDesign.magnitudeDb(highShelf, 16_000.0, sr) < -5.0)
        assertTrue(abs(BiquadDesign.magnitudeDb(highShelf, 200.0, sr)) < 0.2)
    }

    @Test
    fun `超过上限的频段归一化截断到十段且三路长度一致`() {
        val profile = EqualizerProfile(
            gains = List(12) { 1f },
            frequencies = List(12) { 1000 },
            qs = List(12) { 1f }
        ).normalized()
        assertEquals(EqualizerBands.MAX_BAND_COUNT, profile.bands.size)
        assertEquals(profile.bands.size, profile.gains.size)
        assertEquals(profile.bands.size, profile.frequencies.size)
        assertEquals(profile.bands.size, profile.qs.size)
    }

    @Test
    fun `长度不一致的三元组按最小路对齐不越界`() {
        val profile = EqualizerProfile(
            gains = List(8) { 1f },
            frequencies = List(5) { 1000 },
            qs = List(5) { 1f }
        ).normalized()
        assertTrue(profile.bands.size <= EqualizerBands.MAX_BAND_COUNT)
        assertEquals(profile.bands.size, profile.gains.size)
        assertEquals(profile.bands.size, profile.frequencies.size)
        assertEquals(profile.bands.size, profile.qs.size)
    }

    @Test
    fun `前十段前级补偿随段数计算且全平直为零`() {
        val flat = List(EqualizerBands.MAX_BAND_COUNT) {
            EqualizerBand(EqualizerBandType.PEAKING, 1000 + it * 800, 0f, 0.9f)
        }
        assertEquals(0f, EqualizerPreamp.preampDb(flat), 1e-6f)

        var boosted = EqualizerProfile(bands = flat)
        boosted = EqualizerMutations.updateBandGain(boosted, 0, 12f)
        boosted = EqualizerMutations.updateBandGain(boosted, 1, 12f)
        assertTrue(EqualizerPreamp.preampDb(boosted.bands) < -13f)
    }

    @Test
    fun `含 bands 的预设 JSON 往返保留类型频率增益且与三元组一致`() {
        val bands = List(EqualizerBands.MAX_BAND_COUNT) { i ->
            val type = when (i) {
                0 -> EqualizerBandType.LOW_SHELF
                EqualizerBands.MAX_BAND_COUNT - 1 -> EqualizerBandType.HIGH_SHELF
                else -> EqualizerBandType.PEAKING
            }
            EqualizerBand(type = type, freqHz = 100 + i * 150, gainDb = (i - 5) * 0.3f, q = 0.71f)
        }
        val preset = EqualizerPreset(
            id = "custom_roundtrip",
            name = "往返",
            gains = bands.map { it.gainDb },
            frequencies = bands.map { it.freqHz },
            qs = bands.map { it.q },
            bands = bands,
            builtin = false
        )
        val raw = EqualizerJson.encodeCustomPresets(listOf(preset))
        val decoded = EqualizerJson.decodeCustomPresetsOrNull(raw)!!.first()

        assertEquals(EqualizerBands.MAX_BAND_COUNT, decoded.bands.size)
        assertEquals(EqualizerBandType.LOW_SHELF, decoded.bands[0].type)
        assertEquals(EqualizerBandType.HIGH_SHELF, decoded.bands.last().type)
        assertEquals(bands.map { it.freqHz }, decoded.bands.map { it.freqHz })
        assertEquals(bands.map { EqualizerBands.sanitizeGain(it.gainDb) }, decoded.bands.map { it.gainDb })
        assertEquals(bands.map { it.q }, decoded.bands.map { it.q })
        // 三元组与 bands 保持一致
        assertEquals(decoded.bands.map { it.gainDb }, decoded.gains)
        assertEquals(decoded.bands.map { it.freqHz }, decoded.frequencies)
        assertEquals(decoded.bands.map { it.q }, decoded.qs)
    }

    @Test
    fun `频率未变或与其他段重合时保留当前预设`() {
        val rock = EqualizerProfile(presetId = EqualizerPresets.ROCK_ID, gains = listOf(4f, 2f, -1f, 2f, 4f)).normalized()
        assertEquals(rock, EqualizerMutations.updateBandFrequency(rock, 0, 60))
        assertEquals(rock, EqualizerMutations.updateBandFrequency(rock, 0, 230))
        assertEquals(EqualizerPresets.CUSTOM_ID, EqualizerMutations.updateBandFrequency(rock, 0, 80).presetId)
    }

    @Test
    fun `自动命名跳过已占用的序号`() {
        assertEquals("EQ", EqualizerMutations.uniquePresetName("EQ", emptyList()))
        assertEquals("EQ", EqualizerMutations.uniquePresetName("EQ", listOf("EQ 2")))
        assertEquals("EQ 3", EqualizerMutations.uniquePresetName("EQ", listOf("EQ", " EQ 2 ")))
    }
}
