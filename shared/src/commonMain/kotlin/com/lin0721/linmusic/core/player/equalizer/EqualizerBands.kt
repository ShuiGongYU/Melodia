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
    // 相邻频段最小对数间距比：两段中心频率落入该比例内视为重合，避免曲面上只命中一段
    const val FREQ_NEIGHBOR_RATIO = 1.02

    const val MIN_Q = 0.2f
    const val MAX_Q = 20.0f
    // 峰值段默认 Q：沿用旧版五段均衡器的默认值 0.9（PEQ 改造时曾临时取 0.71）。
    // 保持该值是为了让内置预设与未显式保存 Q 的档位沿用原始带宽与默认音效听感，避免音色随本次改造发生漂移。
    const val DEFAULT_PEAKING_Q = 0.9f
    // 架形段默认 Q：0.707 为标准二阶架形带宽，与旧版一致。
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

    // 位置兜底类型：首段低架、末段高架、其余峰值；PEQ 每段类型以 bands 自带为准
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
        // 保留两位小数，不再按固定步进吸附，允许 0.81 这类精细增益
        val stepped = (clamped * 100f).roundToInt() / 100f
        return if (abs(stepped) < 1e-4f) 0f else stepped
    }

    fun normalizeGains(gains: List<Float>): List<Float> {
        if (gains.isEmpty()) return FLAT_GAINS
        return gains.take(MAX_BAND_COUNT).map { sanitizeGain(it) }
    }

    // 无类型上下文的旧重载：默认按峰值段兜底；新代码请优先使用 sanitizeQForType 并传入显式类型
    fun sanitizeQ(q: Float, bandIndex: Int = 1): Float = sanitizeQForType(q, bandType(bandIndex))

    fun sanitizeQForType(q: Float, type: EqualizerBandType): Float {
        if (!q.isFinite() || q <= 0f) return defaultQForType(type)
        val clamped = q.coerceIn(MIN_Q, MAX_Q)
        // 保留三位小数以精确维持 0.707 默认架形 Q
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
        // 只做 20Hz–20kHz 边界钳制，不强制相邻频段递增，也不按频率重排；段顺序固定。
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
