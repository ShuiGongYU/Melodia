package com.lin0721.linmusic.core.player.equalizer

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

// 均衡器频响曲线绘制与交互的纯数学换算
object EqualizerCurveMath {
    const val MIN_FREQ_HZ = 20.0
    const val MAX_FREQ_HZ = 20_000.0
    const val Y_RANGE_DB = 15f
    // 曲线采样点数：兼顾平滑度与拖动帧率；点数过高会在每帧重算双二阶响应，低端机易掉帧
    const val CURVE_STEPS = 96
    private const val DEFAULT_SAMPLE_RATE = 48_000
    private const val NARROW_Q = 2f

    val GRID_LINES_DB: List<Float> = listOf(12f, 6f, 0f, -6f, -12f)

    // 频率轴刻度：对数轴上等听感间隔的一组频点，让用户能直接看出每段落在哪个频段
    val GRID_FREQ_HZ: List<Int> = listOf(50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000)

    private val LOG_MIN = log10(MIN_FREQ_HZ)
    private val LOG_SPAN = log10(MAX_FREQ_HZ) - LOG_MIN

    fun frequencyToX(freqHz: Double, left: Float, right: Float): Float {
        if (right <= left) return left
        val safeFreq = freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
        val ratio = ((log10(safeFreq) - LOG_MIN) / LOG_SPAN).toFloat().coerceIn(0f, 1f)
        return left + ratio * (right - left)
    }

    fun gainToY(gainDb: Float, top: Float, bottom: Float, yRangeDb: Float = Y_RANGE_DB): Float {
        if (bottom <= top || yRangeDb <= 0f) return top
        val clamped = gainDb.coerceIn(-yRangeDb, yRangeDb)
        return top + ((yRangeDb - clamped) / (2f * yRangeDb)) * (bottom - top)
    }

    fun snapGain(gainDb: Float): Float = EqualizerBands.sanitizeGain(gainDb)

    // frequencyToX 的逆映射：把曲面上的水平像素位置换算回频率（对数刻度）
    fun xToFrequency(x: Float, left: Float, right: Float): Int {
        if (right <= left) return EqualizerBands.MIN_FREQ_HZ
        val ratio = ((x - left) / (right - left)).coerceIn(0f, 1f)
        val freq = 10.0.pow(LOG_MIN + ratio * LOG_SPAN)
        return freq.roundToInt().coerceIn(EqualizerBands.MIN_FREQ_HZ, EqualizerBands.MAX_FREQ_HZ)
    }

    // 曲面拖拽时按水平位置选中距离最近的频段
    fun findNearestBandIndex(
        x: Float,
        left: Float,
        right: Float,
        frequencies: List<Int>
    ): Int {
        if (frequencies.isEmpty()) return 0
        var bestIndex = 0
        var bestDistance = Float.MAX_VALUE
        frequencies.forEachIndexed { index, freq ->
            val bandX = frequencyToX(freq.toDouble(), left, right)
            val dist = abs(bandX - x)
            if (dist < bestDistance) {
                bestDistance = dist
                bestIndex = index
            }
        }
        return bestIndex
    }

    // 增益拖动越过 0 dB（含到达 0）时用于触发震动反馈
    fun crossedZero(previousGain: Float, newGain: Float): Boolean {
        val prev = snapGain(previousGain)
        val next = snapGain(newGain)
        if (prev == next) return false
        return (prev != 0f && next == 0f) || (prev < 0f && next > 0f) || (prev > 0f && next < 0f)
    }

    // 圆点上下移动 1 dB 对应的增益变化：架形段在转折频率处只达到一半增益
    fun knobGainRatio(type: EqualizerBandType): Float = if (type == EqualizerBandType.PEAKING) 1f else 2f

    // 采样整体频响（dB），采样率要与 DSP 一致，否则会画出实际被旁通的段
    fun sampleResponseCurve(
        bands: List<EqualizerBand>,
        steps: Int = CURVE_STEPS,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ): List<Pair<Double, Float>> {
        val rate = if (sampleRate > 0) sampleRate else DEFAULT_SAMPLE_RATE
        val coeffs = EqualizerPreamp.bandCoeffs(bands, rate)
        val safeSteps = steps.coerceAtLeast(2)
        val grid = List(safeSteps + 1) { k -> MIN_FREQ_HZ * (MAX_FREQ_HZ / MIN_FREQ_HZ).pow(k.toDouble() / safeSteps) }
        // 补上各段中心附近的点，否则高 Q 窄峰会漏采，圆点悬在曲线外
        val peaks = bands.flatMap { band ->
            val quarterWidth = band.freqHz / band.q.coerceAtLeast(EqualizerBands.MIN_Q).toDouble() / 4
            if (band.q <= NARROW_Q) listOf(band.freqHz.toDouble()) else List(9) { band.freqHz + (it - 4) * quarterWidth }
        }.filter { it in MIN_FREQ_HZ..MAX_FREQ_HZ }
        return (grid + peaks).sorted().map { it to EqualizerPreamp.responseDb(coeffs, it, rate).toFloat() }
    }

    // 键盘输入的增益文本，兼容全角符号、逗号小数点与 dB 后缀；无法解析返回 null
    fun parseGainInput(text: String): Float? {
        val normalized = text.trim()
            .replace("db", "", ignoreCase = true)
            .replace('＋', '+')
            .replace('－', '-')
            .replace('−', '-')
            .replace('，', '.')
            .replace(',', '.')
            .replace('。', '.')
            .trim()
        val value = normalized.toFloatOrNull() ?: return null
        if (!value.isFinite()) return null
        return snapGain(value)
    }

    fun formatGainDb(gainDb: Float): String {
        val hundredths = (gainDb * 100f).roundToInt()
        if (hundredths == 0) return "0.00"
        val sign = if (hundredths > 0) "+" else "-"
        val absH = abs(hundredths)
        val whole = absH / 100
        val frac = absH % 100
        return "$sign$whole.${if (frac < 10) "0$frac" else frac}"
    }

    // 解析频率输入，支持 "1.2k"、"1200"、"1200Hz"、"1.2 kHz"；无法解析返回 null
    fun parseFrequencyInput(text: String): Int? {
        val normalized = normalizeNumericText(text)
            .replace(" ", "")
            .replace('ｋ', 'k')
            .replace('Ｋ', 'k')
            .replace('ｈ', 'h')
            .replace('Ｈ', 'h')
            .replace('ｚ', 'z')
            .replace('Ｚ', 'z')
        if (normalized.isEmpty()) return null
        val lower = normalized.lowercase()
        val (numPart, multiplier) = when {
            lower.endsWith("khz") -> lower.dropLast(3) to 1000.0
            lower.endsWith("k") -> lower.dropLast(1) to 1000.0
            lower.endsWith("hz") -> lower.dropLast(2) to 1.0
            else -> lower to 1.0
        }
        if (numPart.isEmpty()) return null
        val value = numPart.toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0.0) return null
        return (value * multiplier)
            .coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
            .roundToInt()
    }

    fun formatFrequencyHz(freqHz: Int): String {
        val safe = freqHz.coerceIn(EqualizerBands.MIN_FREQ_HZ, EqualizerBands.MAX_FREQ_HZ)
        if (safe < 1000) return safe.toString()
        val hundredthsK = (safe / 10.0).roundToInt()
        val whole = hundredthsK / 100
        val frac = hundredthsK % 100
        return when {
            frac == 0 -> "${whole}k"
            frac % 10 == 0 -> "$whole.${frac / 10}k"
            else -> "$whole.${if (frac < 10) "0$frac" else "$frac"}k"
        }
    }

    // 频率轴标签：短格式，避免 10 个刻度挤在一起
    fun formatFrequencyAxisLabel(freqHz: Int): String = when {
        freqHz >= 1000 -> "${freqHz / 1000}k"
        else -> freqHz.toString()
    }

    fun parseQInput(text: String): Float? {
        val normalized = normalizeNumericText(text)
            .replace("q", "", ignoreCase = true)
            .replace("=", "")
            .trim()
        val value = normalized.toFloatOrNull() ?: return null
        if (!value.isFinite() || value <= 0f) return null
        return EqualizerBands.sanitizeQForType(value, EqualizerBandType.PEAKING)
    }

    fun formatQ(q: Float): String {
        val safe = if (q.isFinite()) {
            q.coerceIn(EqualizerBands.MIN_Q, EqualizerBands.MAX_Q)
        } else {
            EqualizerBands.DEFAULT_PEAKING_Q
        }
        // 保留三位小数，避免 0.707 导出后丢精度
        val thousandths = (safe * 1000f).roundToInt()
        val whole = thousandths / 1000
        val frac = thousandths % 1000
        val fracText = frac.toString().padStart(3, '0')
        return "$whole.$fracText"
    }

    // Q 值按对数刻度映射到滑杆行程：0.2–1 这段常用区间不再被挤到行程最左端
    fun logToRatio(value: Float, min: Float, max: Float): Float {
        if (max <= min || min <= 0f || value <= 0f) return 0f
        val v = value.coerceIn(min, max)
        return (log10(v / min) / log10(max / min)).coerceIn(0f, 1f)
    }

    fun ratioToLog(ratio: Float, min: Float, max: Float): Float {
        if (max <= min || min <= 0f) return min
        val t = ratio.coerceIn(0f, 1f).toDouble()
        return (min.toDouble() * (max.toDouble() / min.toDouble()).pow(t)).toFloat()
    }

    private fun normalizeNumericText(text: String): String = text.trim()
        .replace('＋', '+')
        .replace('－', '-')
        .replace('−', '-')
        .replace('，', '.')
        .replace(',', '.')
        .replace('。', '.')
}
