package com.lin0721.linmusic.core.player.equalizer

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

enum class EqualizerBandType {
    LOW_SHELF,
    PEAKING,
    HIGH_SHELF
}

// 均衡器频段、频率、Q 与增益约束常量
object EqualizerBands {
    // 旧版固定五段；PEQ 最多支持的频段数
    const val BAND_COUNT = 5
    const val MAX_BAND_COUNT = 10
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f

    const val MIN_FREQ_HZ = 20
    const val MAX_FREQ_HZ = 20_000
    // 两段频率比小于该值视为重合
    const val FREQ_NEIGHBOR_RATIO = 1.02

    const val MIN_Q = 0.2f
    const val MAX_Q = 20.0f
    // 架形 Q 的上限远低于峰值段：100Hz 低架 +12dB 在 Q=20 时峰值约 35dB，
    // 前级跟着压到 -33dB，整首歌几乎听不见，瞬态还会削波
    const val MIN_SHELF_Q = 0.5f
    const val MAX_SHELF_Q = 2.0f
    // 沿用旧版默认值，改动会让老配置音色变化
    const val DEFAULT_PEAKING_Q = 0.9f
    const val DEFAULT_SHELF_Q = 0.707f
    const val NYQUIST_RATIO = 0.45

    val FREQUENCIES_HZ: List<Int> = listOf(60, 230, 910, 4000, 14000)
    val DEFAULT_QS: List<Float> = listOf(
        DEFAULT_SHELF_Q,
        DEFAULT_PEAKING_Q,
        DEFAULT_PEAKING_Q,
        DEFAULT_PEAKING_Q,
        DEFAULT_SHELF_Q
    )
    val FLAT_GAINS: List<Float> = List(BAND_COUNT) { 0f }

    // 旧数据没有类型，按位置推断
    fun bandType(index: Int, count: Int): EqualizerBandType = when {
        index == 0 -> EqualizerBandType.LOW_SHELF
        count > 0 && index == count - 1 -> EqualizerBandType.HIGH_SHELF
        else -> EqualizerBandType.PEAKING
    }

    fun bandType(index: Int): EqualizerBandType = bandType(index, BAND_COUNT)

    fun defaultQForType(type: EqualizerBandType): Float = when (type) {
        EqualizerBandType.LOW_SHELF, EqualizerBandType.HIGH_SHELF -> DEFAULT_SHELF_Q
        EqualizerBandType.PEAKING -> DEFAULT_PEAKING_Q
    }

    fun defaultQForBand(index: Int, count: Int): Float = defaultQForType(bandType(index, count))

    fun defaultQForBand(index: Int): Float = defaultQForBand(index, BAND_COUNT)

    fun sanitizeGain(gainDb: Float): Float {
        if (!gainDb.isFinite()) return 0f
        val clamped = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        // 保留两位小数，允许 0.81 这类精细增益
        val stepped = (clamped * 100f).roundToInt() / 100f
        return if (abs(stepped) < 1e-4f) 0f else stepped
    }

    fun normalizeGains(gains: List<Float>): List<Float> {
        if (gains.isEmpty()) return FLAT_GAINS
        return gains.take(MAX_BAND_COUNT).map { sanitizeGain(it) }
    }

    fun sanitizeQForType(q: Float, type: EqualizerBandType): Float {
        if (!q.isFinite() || q <= 0f) return defaultQForType(type)
        val range = when (type) {
            EqualizerBandType.LOW_SHELF, EqualizerBandType.HIGH_SHELF -> MIN_SHELF_Q..MAX_SHELF_Q
            EqualizerBandType.PEAKING -> MIN_Q..MAX_Q
        }
        val clamped = q.coerceIn(range.start, range.endInclusive)
        // 保留三位小数，0.707 不丢精度
        return (clamped * 1000f).roundToInt() / 1000f
    }

    fun normalizeQs(qs: List<Float>, types: List<EqualizerBandType> = emptyList()): List<Float> {
        if (qs.isEmpty()) return DEFAULT_QS
        val count = qs.size.coerceAtMost(MAX_BAND_COUNT)
        return List(count) { index ->
            sanitizeQForType(qs[index], types.getOrElse(index) { bandType(index, count) })
        }
    }

    fun normalizeFrequencies(frequencies: List<Int>): List<Int> {
        val count = frequencies.size.coerceAtMost(MAX_BAND_COUNT)
        if (count == 0) return FREQUENCIES_HZ
        // 只限范围，不重排
        return List(count) { index ->
            val raw = frequencies.getOrElse(index) { FREQUENCIES_HZ.getOrElse(index) { 1000 } }
            val safe = if (raw > 0) raw else FREQUENCIES_HZ.getOrElse(index) { 1000 }
            safe.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
        }
    }

    fun isFlat(gains: List<Float>): Boolean =
        normalizeGains(gains).all { abs(it) < 1e-4f }

    // 采样率过低时将中心频率钳制在奈奎斯特频率以下，避免滤波器失稳
    fun clampedFrequencyHz(nominalHz: Double, sampleRate: Int): Double {
        if (sampleRate <= 0) return nominalHz
        return min(nominalHz, sampleRate * NYQUIST_RATIO)
    }
}
