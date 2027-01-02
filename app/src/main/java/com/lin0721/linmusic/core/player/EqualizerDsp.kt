package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.player.equalizer.BiquadDesign
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import com.lin0721.linmusic.core.player.equalizer.EqualizerRuntimeSampleRate
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.pow

internal class EqualizerSnapshot(
    val version: Long,
    val enabled: Boolean,
    val gains: FloatArray,
    val frequencies: IntArray,
    val qs: FloatArray,
    val types: List<EqualizerBandType>,
    val preampDb: Float,
    val snap: Boolean
)

// 全局参数快照：应用线程写入不可变快照，音频线程无锁读取
class EqualizerSharedState {
    private val versionGen = AtomicLong(0L)

    private companion object {
        const val DEFAULT_SAMPLE_RATE = 48_000
    }

    // 实际输出采样率：前级按它计算，低采样率下被 DSP 旁通的高频段不再参与补偿估算
    @Volatile
    private var sampleRateHz: Int = DEFAULT_SAMPLE_RATE

    @Volatile
    internal var snapshot = EqualizerSnapshot(
        version = 0L,
        enabled = false,
        gains = FloatArray(EqualizerBands.BAND_COUNT),
        frequencies = EqualizerBands.FREQUENCIES_HZ.toIntArray(),
        qs = EqualizerBands.DEFAULT_QS.toFloatArray(),
        types = List(EqualizerBands.BAND_COUNT) { EqualizerBands.bandType(it, EqualizerBands.BAND_COUNT) },
        preampDb = 0f,
        snap = true
    )
        private set

    // 前级在应用线程按整体频响算好，音频线程只做插值
    fun update(
        enabled: Boolean,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        types: List<EqualizerBandType> = emptyList(),
        snap: Boolean = false
    ) {
        val normalizedGains = EqualizerBands.normalizeGains(gains)
        val normalizedFreqs = EqualizerBands.normalizeFrequencies(frequencies)
        val normalizedQs = EqualizerBands.normalizeQs(qs)
        // 三路长度可能不一致，按最小长度对齐，按下标取值一律用 getOrElse 兜底，避免越界
        val count = minOf(normalizedGains.size, normalizedFreqs.size, normalizedQs.size)
        val normalizedTypes = if (types.size == count) {
            types
        } else {
            List(count) { EqualizerBands.bandType(it, count) }
        }
        val bands = List(count) { index ->
            EqualizerBand(
                type = normalizedTypes[index],
                freqHz = normalizedFreqs.getOrElse(index) { EqualizerBands.FREQUENCIES_HZ.getOrElse(index) { 1000 } },
                gainDb = normalizedGains[index],
                q = normalizedQs.getOrElse(index) { EqualizerBands.DEFAULT_PEAKING_Q }
            )
        }
        snapshot = EqualizerSnapshot(
            version = versionGen.incrementAndGet(),
            enabled = enabled,
            // 三路统一按对齐长度 count 截断，保证快照内 gains/frequencies/qs/types 等长，
            // 避免 DSP 段数取 gains.size 后按下标访问较短的 frequencies/qs 时越界
            gains = normalizedGains.take(count).toFloatArray(),
            frequencies = normalizedFreqs.take(count).toIntArray(),
            qs = normalizedQs.take(count).toFloatArray(),
            types = normalizedTypes,
            preampDb = if (enabled) EqualizerPreamp.preampDb(bands, sampleRateHz) else 0f,
            snap = snap
        )
    }

    // 采样率变化后按新采样率重算前级：段是否被旁通、架形完整增益落在哪里都随采样率改变
    fun updateSampleRate(rate: Int) {
        if (rate <= 0 || rate == sampleRateHz) return
        sampleRateHz = rate
        val current = snapshot
        if (!current.enabled) return
        val bands = List(current.gains.size) { index ->
            EqualizerBand(
                type = current.types.getOrElse(index) { EqualizerBands.bandType(index, current.gains.size) },
                freqHz = current.frequencies.getOrElse(index) { EqualizerBands.FREQUENCIES_HZ.getOrElse(index) { 1000 } },
                gainDb = current.gains[index],
                q = current.qs.getOrElse(index) { EqualizerBands.DEFAULT_PEAKING_Q }
            )
        }
        val preamp = EqualizerPreamp.preampDb(bands, rate)
        if (preamp == current.preampDb) return
        snapshot = EqualizerSnapshot(
            version = versionGen.incrementAndGet(),
            enabled = current.enabled,
            gains = current.gains,
            frequencies = current.frequencies,
            qs = current.qs,
            types = current.types,
            preampDb = preamp,
            snap = current.snap
        )
    }
}

// PEQ DSP：最多 MAX_BAND_COUNT 段双二阶滤波器，参数来自全局快照
internal class EqualizerDsp(
    private val sharedState: EqualizerSharedState = EqualizerSharedState(),
    private val rampMs: Long = RAMP_MS
) {
    companion object {
        const val RAMP_MS = 50L
        const val COEFF_UPDATE_INTERVAL = 64
    }

    private val maxBands = EqualizerBands.MAX_BAND_COUNT

    private var sampleRate = 0
    private var channels = 0
    private var appliedVersion = -1L

    private var bandCount = EqualizerBands.BAND_COUNT
    private var targetBandCount = EqualizerBands.BAND_COUNT
    private var targetEnabled = false
    private val currentGains = FloatArray(maxBands)
    private val rampStartGains = FloatArray(maxBands)
    private val rampTargetGains = FloatArray(maxBands)
    private val currentFreqs = FloatArray(maxBands) { EqualizerBands.FREQUENCIES_HZ.getOrElse(it) { 1000 }.toFloat() }
    private val rampStartFreqs = FloatArray(maxBands) { EqualizerBands.FREQUENCIES_HZ.getOrElse(it) { 1000 }.toFloat() }
    private val rampTargetFreqs = FloatArray(maxBands) { EqualizerBands.FREQUENCIES_HZ.getOrElse(it) { 1000 }.toFloat() }
    private val currentQs = FloatArray(maxBands) { EqualizerBands.DEFAULT_PEAKING_Q }
    private val rampStartQs = FloatArray(maxBands) { EqualizerBands.DEFAULT_PEAKING_Q }
    private val rampTargetQs = FloatArray(maxBands) { EqualizerBands.DEFAULT_PEAKING_Q }
    private val currentTypes = Array(maxBands) { EqualizerBandType.PEAKING }
    private val targetTypes = Array(maxBands) { EqualizerBandType.PEAKING }
    private var currentPreampDb = 0f
    private var rampStartPreampDb = 0f
    private var rampTargetPreampDb = 0f
    private var rampIndex = 0
    private var rampFrames = 0
    private var framesUntilCoeffUpdate = 0

    private var preamp = 1.0
    private val bandActive = BooleanArray(maxBands)
    private val b0 = DoubleArray(maxBands) { 1.0 }
    private val b1 = DoubleArray(maxBands)
    private val b2 = DoubleArray(maxBands)
    private val a1 = DoubleArray(maxBands)
    private val a2 = DoubleArray(maxBands)

    private var z1 = DoubleArray(0)
    private var z2 = DoubleArray(0)

    // 类型切换的交叉淡化链：段类型一变系数就不连续，ramp 期间保住旧系数与旧延迟线，
    // 在 RAMP_MS 内把旧段输出淡化到新段输出，避免这里出现一次性硬切（实测低架→峰值有 5.4dB 跳变）
    private val fadeActive = BooleanArray(maxBands)
    private val fadeB0 = DoubleArray(maxBands) { 1.0 }
    private val fadeB1 = DoubleArray(maxBands)
    private val fadeB2 = DoubleArray(maxBands)
    private val fadeA1 = DoubleArray(maxBands)
    private val fadeA2 = DoubleArray(maxBands)
    private var fadeZ1 = DoubleArray(0)
    private var fadeZ2 = DoubleArray(0)
    private val fadeRemaining = IntArray(maxBands)
    private val fadeTotal = IntArray(maxBands)
    private var fadeFrames = 0

    fun setParameters(
        enabled: Boolean,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        types: List<EqualizerBandType> = emptyList(),
        snap: Boolean = false
    ) {
        sharedState.update(enabled, gains, frequencies, qs, types, snap)
    }

    fun configure(sampleRate: Int, channels: Int) {
        if (sampleRate <= 0 || channels <= 0) return
        val formatChanged = this.sampleRate != sampleRate || this.channels != channels
        this.sampleRate = sampleRate
        this.channels = channels
        if (formatChanged) {
            val needed = maxBands * channels
            if (z1.size < needed) {
                z1 = DoubleArray(needed)
                z2 = DoubleArray(needed)
            } else {
                z1.fill(0.0)
                z2.fill(0.0)
            }
            if (fadeZ1.size < needed) {
                fadeZ1 = DoubleArray(needed)
                fadeZ2 = DoubleArray(needed)
            } else {
                fadeZ1.fill(0.0)
                fadeZ2.fill(0.0)
            }
            clearFades()
        }
        // 前级要按真实采样率算：低采样率下高端段会被旁通，仍按 48kHz 估算会多压增益
        sharedState.updateSampleRate(sampleRate)
        // 界面曲线/读数与 DSP 共用同一个采样率
        EqualizerRuntimeSampleRate.update(sampleRate)
        syncCommands()
        if (formatChanged) {
            recalculateCoeffs()
        }
    }

    private fun clearBandState(band: Int) {
        val start = band * channels
        val end = (start + channels).coerceAtMost(z1.size)
        for (idx in start until end) {
            z1[idx] = 0.0
            z2[idx] = 0.0
        }
    }

    // 把该段当前的系数与延迟线存进淡化链，随后主链切到新类型，两者在 RAMP_MS 内合流
    private fun beginTypeFade(band: Int, frames: Int) {
        val start = band * channels
        val end = (start + channels).coerceAtMost(fadeZ1.size)
        for (idx in start until end) {
            fadeZ1[idx] = z1.getOrElse(idx) { 0.0 }
            fadeZ2[idx] = z2.getOrElse(idx) { 0.0 }
        }
        fadeB0[band] = b0[band]
        fadeB1[band] = b1[band]
        fadeB2[band] = b2[band]
        fadeA1[band] = a1[band]
        fadeA2[band] = a2[band]
        fadeActive[band] = true
        fadeTotal[band] = frames.coerceAtLeast(1)
        fadeRemaining[band] = fadeTotal[band]
        fadeFrames = frames.coerceAtLeast(1)
    }

    private fun clearFades() {
        for (i in 0 until maxBands) {
            fadeActive[i] = false
            fadeRemaining[i] = 0
            fadeTotal[i] = 0
            fadeB0[i] = 1.0
            fadeB1[i] = 0.0
            fadeB2[i] = 0.0
            fadeA1[i] = 0.0
            fadeA2[i] = 0.0
        }
        fadeZ1.fill(0.0)
        fadeZ2.fill(0.0)
        fadeFrames = 0
    }

    // 回收超出目标段数的频段：清掉延迟线与系数，并把每个段位的增益/频率/Q/类型复位成默认值。
    // 段位复用（删段后再新增）时若不复位，新段会拿旧段的参数当 ramp 起点，
    // 表现为新增瞬间约 50ms 的过冲（实测可达 +8dB 量级）。
    private fun retireBands(from: Int) {
        for (i in from.coerceAtLeast(0) until maxBands) {
            currentGains[i] = 0f
            rampStartGains[i] = 0f
            rampTargetGains[i] = 0f
            val defaultFreq = EqualizerBands.FREQUENCIES_HZ.getOrElse(i) { 1000 }.toFloat()
            currentFreqs[i] = defaultFreq
            rampStartFreqs[i] = defaultFreq
            rampTargetFreqs[i] = defaultFreq
            currentQs[i] = EqualizerBands.DEFAULT_PEAKING_Q
            rampStartQs[i] = EqualizerBands.DEFAULT_PEAKING_Q
            rampTargetQs[i] = EqualizerBands.DEFAULT_PEAKING_Q
            currentTypes[i] = EqualizerBandType.PEAKING
            targetTypes[i] = EqualizerBandType.PEAKING
            if (bandActive[i]) clearBandState(i)
            bandActive[i] = false
            fadeActive[i] = false
            fadeRemaining[i] = 0
            fadeTotal[i] = 0
            b0[i] = 1.0
            b1[i] = 0.0
            b2[i] = 0.0
            a1[i] = 0.0
            a2[i] = 0.0
        }
    }

    fun flush() {
        z1.fill(0.0)
        z2.fill(0.0)
        clearFades()
        syncCommands()
    }

    fun isPassThrough(): Boolean {
        syncCommands()
        if (rampFrames > 0) return false
        for (i in 0 until bandCount) {
            if (abs(currentGains[i]) >= 1e-4f) return false
        }
        return !targetEnabled || abs(preamp - 1.0) < 1e-6
    }

    // input 与 output 可为同一数组；音频线程内零分配、无锁
    fun process(input: FloatArray, frames: Int, output: FloatArray) {
        if (frames <= 0 || channels <= 0) return
        syncCommands()
        var pos = 0
        for (frame in 0 until frames) {
            if (rampFrames > 0) {
                stepRamp()
            }
            if (fadeFrames > 0) {
                fadeFrames--
                for (b in 0 until bandCount) {
                    if (fadeRemaining[b] > 0) {
                        fadeRemaining[b]--
                        if (fadeRemaining[b] == 0) fadeActive[b] = false
                    }
                }
            }
            for (c in 0 until channels) {
                var x = input[pos + c].toDouble() * preamp
                for (b in 0 until bandCount) {
                    if (bandActive[b] || fadeActive[b]) {
                        val idx = b * channels + c
                        var y = x
                        if (bandActive[b]) {
                            y = b0[b] * x + z1[idx]
                            z1[idx] = b1[b] * x - a1[b] * y + z2[idx]
                            z2[idx] = b2[b] * x - a2[b] * y
                        }
                        if (fadeActive[b]) {
                            val old = fadeB0[b] * x + fadeZ1[idx]
                            fadeZ1[idx] = fadeB1[b] * x - fadeA1[b] * old + fadeZ2[idx]
                            fadeZ2[idx] = fadeB2[b] * x - fadeA2[b] * old
                            // 旧链权重从 1 线性降到 0，两条链在过渡窗口内合流
                            val weight = fadeRemaining[b].toFloat() / fadeTotal[b].coerceAtLeast(1)
                            y += (old - y) * weight
                        }
                        x = y
                    }
                }
                output[pos + c] = x.toFloat()
            }
            pos += channels
        }
    }

    private fun stepRamp() {
        rampIndex++
        if (rampIndex >= rampFrames) {
            for (i in 0 until bandCount) {
                currentGains[i] = rampTargetGains[i]
                rampStartGains[i] = rampTargetGains[i]
                currentFreqs[i] = rampTargetFreqs[i]
                rampStartFreqs[i] = rampTargetFreqs[i]
                currentQs[i] = rampTargetQs[i]
                rampStartQs[i] = rampTargetQs[i]
                currentTypes[i] = targetTypes[i]
            }
            currentPreampDb = rampTargetPreampDb
            rampStartPreampDb = rampTargetPreampDb
            rampIndex = 0
            rampFrames = 0
            framesUntilCoeffUpdate = 0
            // 被删段增益已 ramp 到 0，此刻再回收超出目标段数的频段；回收前先复位段位参数，防止下标复用继承旧值
            if (targetBandCount < bandCount) {
                retireBands(targetBandCount)
                bandCount = targetBandCount
            }
            recalculateCoeffs()
            // 过渡结束：淡化链已走完，清掉旧系数避免下次误用
            clearFades()
            return
        }
        if (framesUntilCoeffUpdate <= 0) {
            val t = rampIndex.toFloat() / rampFrames
            for (i in 0 until bandCount) {
                currentGains[i] = rampStartGains[i] + (rampTargetGains[i] - rampStartGains[i]) * t
                currentFreqs[i] = rampStartFreqs[i] + (rampTargetFreqs[i] - rampStartFreqs[i]) * t
                currentQs[i] = rampStartQs[i] + (rampTargetQs[i] - rampStartQs[i]) * t
                // 类型在 ramp 期间按新类型生效，旧类型的贡献由淡化链逐步退出（不能等 ramp 结束再硬切）
            }
            currentPreampDb = rampStartPreampDb + (rampTargetPreampDb - rampStartPreampDb) * t
            recalculateCoeffs()
            framesUntilCoeffUpdate = COEFF_UPDATE_INTERVAL
        }
        framesUntilCoeffUpdate--
    }

    private fun syncCommands() {
        val snapShot = sharedState.snapshot
        if (appliedVersion == snapShot.version) return
        appliedVersion = snapShot.version
        targetEnabled = snapShot.enabled
        targetBandCount = snapShot.gains.size.coerceAtMost(maxBands)
        // 段数收缩时先保留被删段参与平滑过渡，待 ramp 结束再回收，避免下一帧直接消失产生突变
        bandCount = bandCount.coerceAtLeast(targetBandCount)

        var changed = false
        for (i in 0 until maxBands) {
            val inRange = i < targetBandCount
            val targetGain = if (inRange && snapShot.enabled) snapShot.gains[i] else 0f
            val targetFreq = if (inRange) snapShot.frequencies[i].toFloat() else currentFreqs[i]
            val targetQ = if (inRange) snapShot.qs[i] else currentQs[i]
            val targetType = if (inRange) snapShot.types.getOrElse(i) { EqualizerBands.bandType(i, bandCount) } else currentTypes[i]
            if (targetGain != rampTargetGains[i] || targetGain != currentGains[i] ||
                targetFreq != rampTargetFreqs[i] || targetFreq != currentFreqs[i] ||
                targetQ != rampTargetQs[i] || targetQ != currentQs[i] ||
                targetType != targetTypes[i]
            ) {
                changed = true
            }
            rampTargetGains[i] = targetGain
            rampTargetFreqs[i] = targetFreq
            rampTargetQs[i] = targetQ
            targetTypes[i] = targetType
        }
        if (snapShot.preampDb != rampTargetPreampDb || snapShot.preampDb != currentPreampDb) changed = true
        rampTargetPreampDb = snapShot.preampDb

        if (snapShot.snap || sampleRate <= 0) {
            bandCount = targetBandCount
            for (i in 0 until bandCount) {
                currentGains[i] = rampTargetGains[i]
                rampStartGains[i] = rampTargetGains[i]
                currentFreqs[i] = rampTargetFreqs[i]
                rampStartFreqs[i] = rampTargetFreqs[i]
                currentQs[i] = rampTargetQs[i]
                rampStartQs[i] = rampTargetQs[i]
                currentTypes[i] = targetTypes[i]
            }
            currentPreampDb = rampTargetPreampDb
            rampStartPreampDb = rampTargetPreampDb
            rampIndex = 0
            rampFrames = 0
            framesUntilCoeffUpdate = 0
            // 首次快照/切采样率时也把超出当前段数的段位复位，避免残留旧参数被后续新增段继承
            retireBands(bandCount)
            clearFades()
            recalculateCoeffs()
        } else if (changed) {
            rampFrames = ((sampleRate * rampMs) / 1000L).toInt().coerceAtLeast(1)
            // 切类型时系数不连续：先把旧系数和旧延迟线存进淡化链，再把当前类型切到目标值，
            // 由淡化链在 RAMP_MS 内退出旧响应；否则会等到 ramp 结束才整段换滤波器，一步跳好几 dB
            for (i in 0 until bandCount) {
                if (targetTypes[i] != currentTypes[i]) {
                    beginTypeFade(i, rampFrames)
                    currentTypes[i] = targetTypes[i]
                }
            }
            // 被删段保留在链上，增益随 ramp 平滑到 0，过渡结束再由 stepRamp 统一回收。
            // 若此处直接收窄段数，被删段会整体瞬间移出滤波链，产生可闻阶跃（爆音）。
            for (i in 0 until bandCount) {
                rampStartGains[i] = currentGains[i]
                rampStartFreqs[i] = currentFreqs[i]
                rampStartQs[i] = currentQs[i]
            }
            rampStartPreampDb = currentPreampDb
            rampIndex = 0
            framesUntilCoeffUpdate = 0
        } else if (targetBandCount < bandCount && rampFrames == 0) {
            // 删除的是 0 dB 空段、参数无变化时不会进入 ramp；此处复位并回收多余频段，避免空段残留白跑 DSP
            retireBands(targetBandCount)
            bandCount = targetBandCount
            recalculateCoeffs()
        }
    }

    private fun recalculateCoeffs() {
        preamp = if (currentPreampDb == 0f) 1.0 else 10.0.pow(currentPreampDb / 20.0)

        if (sampleRate <= 0) return
        for (b in 0 until bandCount) {
            val g = currentGains[b]
            if (abs(g) < 1e-4f) {
                // 失活时清掉延迟线，重新启用时不带入旧状态
                if (bandActive[b]) clearBandState(b)
                bandActive[b] = false
                b0[b] = 1.0
                b1[b] = 0.0
                b2[b] = 0.0
                a1[b] = 0.0
                a2[b] = 0.0
            } else {
                bandActive[b] = true
                val coeffs = BiquadDesign.designBand(
                    type = currentTypes[b],
                    sampleRate = sampleRate,
                    gainDb = g.toDouble(),
                    freqHz = currentFreqs[b].toDouble(),
                    q = currentQs[b].toDouble()
                )
                b0[b] = coeffs.b0
                b1[b] = coeffs.b1
                b2[b] = coeffs.b2
                a1[b] = coeffs.a1
                a2[b] = coeffs.a2
            }
        }
        // 段数减少后，回收超出范围的旧频段状态
        for (b in bandCount until maxBands) {
            if (bandActive[b]) clearBandState(b)
            bandActive[b] = false
            b0[b] = 1.0
            b1[b] = 0.0
            b2[b] = 0.0
            a1[b] = 0.0
            a2[b] = 0.0
        }
    }
}
