package com.lin0721.linmusic.core.player.equalizer

import kotlin.math.abs
import kotlin.math.pow

// 按叠加后的整体频响峰值补偿：相邻频段同时提升时峰值会高于任一单段增益
object EqualizerPreamp {
    private const val REFERENCE_SAMPLE_RATE = 48_000
    private const val GRID_POINTS = 120
    private const val MIN_HZ = 20.0
    private const val MAX_HZ = 20_000.0

    fun preampDb(
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS
    ): Float = preampDb(bandsFromLegacy(gains, frequencies, qs))

    fun preampDb(bands: List<EqualizerBand>): Float {
        val normalizedBands = normalizeBandList(bands)
        // 负增益架形在高 Q 下也会在转折频率外侧过冲，只有全平直才能跳过
        if (normalizedBands.all { abs(it.gainDb) < 1e-4f }) return 0f
        val coeffs = bandCoeffs(normalizedBands, REFERENCE_SAMPLE_RATE)
        var peak = 0.0
        for (k in 0..GRID_POINTS) {
            val freq = MIN_HZ * (MAX_HZ / MIN_HZ).pow(k.toDouble() / GRID_POINTS)
            val db = responseDb(coeffs, freq, REFERENCE_SAMPLE_RATE)
            if (db > peak) peak = db
        }
        // 高 Q 时峰值较窄，补充精确中心频点避免网格漏采
        for (band in normalizedBands) {
            val db = responseDb(coeffs, band.freqHz.toDouble(), REFERENCE_SAMPLE_RATE)
            if (db > peak) peak = db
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
