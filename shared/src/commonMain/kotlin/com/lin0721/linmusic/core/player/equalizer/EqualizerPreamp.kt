package com.lin0721.linmusic.core.player.equalizer

import kotlin.math.abs
import kotlin.math.pow

// 按叠加后的整体频响峰值补偿：相邻频段同时提升时峰值会高于任一单段增益
object EqualizerPreamp {
    private const val DEFAULT_SAMPLE_RATE = 48_000
    private const val GRID_POINTS = 120
    private const val MIN_HZ = 20.0
    // 架形段要到转折频率之上才达到完整增益，网格止于 20kHz 会少算前级而削波
    private const val GRID_TOP_RATIO = 0.49

    fun preampDb(
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ): Float = preampDb(bandsFromLegacy(gains, frequencies, qs), sampleRate)

    fun preampDb(bands: List<EqualizerBand>, sampleRate: Int = DEFAULT_SAMPLE_RATE): Float {
        val normalizedBands = normalizeBandList(bands)
        // 负增益架形在高 Q 下也会在转折频率外侧过冲，只有全平直才能跳过
        if (normalizedBands.all { abs(it.gainDb) < 1e-4f }) return 0f
        // 低采样率下高频段会被旁通，按 48kHz 估算会多压增益
        val rate = if (sampleRate > 0) sampleRate else DEFAULT_SAMPLE_RATE
        val coeffs = bandCoeffs(normalizedBands, rate)
        val topHz = (rate * GRID_TOP_RATIO).coerceAtLeast(MIN_HZ * 1.001)
        var peak = 0.0
        fun sampleAt(freqHz: Double) {
            val db = responseDb(coeffs, freqHz.coerceIn(MIN_HZ, topHz), rate)
            if (db > peak) peak = db
        }
        val span = topHz / MIN_HZ
        for (k in 0..GRID_POINTS) {
            sampleAt(MIN_HZ * span.pow(k.toDouble() / GRID_POINTS))
        }
        // 补采段中心与架形段完整增益区，避免漏掉窄峰
        for (band in normalizedBands) {
            val freq = band.freqHz.toDouble()
            sampleAt(freq)
            if (band.type != EqualizerBandType.PEAKING) {
                sampleAt(freq * 1.1)
                sampleAt(freq * 1.5)
                sampleAt(freq * 2.0)
            }
            sampleAt(topHz)
        }
        return if (peak <= 0.0) 0f else -peak.toFloat()
    }

    fun bandCoeffs(
        gains: List<Float>,
        sampleRate: Int,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS
    ): List<BiquadCoeffs> = bandCoeffs(bandsFromLegacy(gains, frequencies, qs), sampleRate)

    fun bandCoeffs(bands: List<EqualizerBand>, sampleRate: Int): List<BiquadCoeffs> {
        val normalizedBands = normalizeBandList(bands)
        return normalizedBands.map { band ->
            BiquadDesign.designBand(
                type = band.type,
                sampleRate = sampleRate,
                gainDb = band.gainDb.toDouble(),
                freqHz = band.freqHz.toDouble(),
                q = band.q.toDouble()
            )
        }
    }

    // 不含前级的整体频响（dB），界面曲线与前级计算共用
    fun responseDb(coeffs: List<BiquadCoeffs>, freqHz: Double, sampleRate: Int): Double =
        coeffs.sumOf { BiquadDesign.magnitudeDb(it, freqHz, sampleRate) }
}
