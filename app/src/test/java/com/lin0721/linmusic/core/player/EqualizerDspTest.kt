package com.lin0721.linmusic.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

class EqualizerDspTest {

    private val sampleRate = 48_000
    private val channels = 2

    private fun sine(frames: Int, freqHz: Double, amplitude: Float = 0.5f, sr: Int = sampleRate): FloatArray {
        val out = FloatArray(frames * channels)
        for (i in 0 until frames) {
            val v = (amplitude * sin(2.0 * PI * freqHz * i / sr)).toFloat()
            for (c in 0 until channels) out[i * channels + c] = v
        }
        return out
    }

    private fun runAll(dsp: EqualizerDsp, input: FloatArray, chunkFrames: Int = 480): FloatArray {
        val out = FloatArray(input.size)
        val total = input.size / channels
        var pos = 0
        while (pos < total) {
            val n = minOf(chunkFrames, total - pos)
            val chunk = input.copyOfRange(pos * channels, (pos + n) * channels)
            val buf = FloatArray(n * channels)
            dsp.process(chunk, n, buf)
            buf.copyInto(out, pos * channels)
            pos += n
        }
        return out
    }

    @Test
    fun `关闭或全平直时直通且采样数据不变`() {
        val dsp = EqualizerDsp().apply { configure(sampleRate, channels) }
        assertTrue(dsp.isPassThrough())

        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 0f, 0f, 0f), snap = true)
        assertTrue(dsp.isPassThrough())

        val input = sine(2400, 1000.0)
        val out = runAll(dsp, input)
        for (i in input.indices) assertEquals(input[i], out[i], 0f)
    }

    @Test
    fun `参数平滑过渡无突变`() {
        val dsp = EqualizerDsp(rampMs = 50L).apply { configure(sampleRate, channels) }
        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 0f, 0f, 0f), snap = true)
        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 12f, 0f, 0f), snap = false)
        assertFalse(dsp.isPassThrough())

        val frames = 4800
        val input = FloatArray(frames * channels) { 0.5f }
        val out = runAll(dsp, input, chunkFrames = 256)

        var maxStep = 0f
        for (i in 1 until frames) {
            val diff = abs(out[i * channels] - out[(i - 1) * channels])
            if (diff > maxStep) maxStep = diff
        }
        assertTrue("平滑过渡不应出现跳变，maxStep=$maxStep", maxStep < 0.05f)
    }

    @Test
    fun `采样率切换时清空状态并重算系数`() {
        val dsp = EqualizerDsp().apply { configure(48_000, channels) }
        dsp.setParameters(enabled = true, gains = listOf(6f, 0f, 0f, 0f, 0f), snap = true)
        runAll(dsp, sine(2400, 60.0))

        dsp.configure(44_100, channels)
        val silentOut = runAll(dsp, FloatArray(256 * channels))
        for (v in silentOut) {
            assertEquals(0f, v, 1e-6f)
        }
    }

    @Test
    fun `低采样率下 14kHz 频段钳制后输出有限无 NaN`() {
        val dsp = EqualizerDsp().apply { configure(22_050, channels) }
        dsp.setParameters(enabled = true, gains = listOf(0f, 0f, 0f, 0f, 12f), snap = true)
        val out = runAll(dsp, sine(2048, 4000.0, sr = 22_050))
        assertTrue(out.all { it.isFinite() })
    }

    @Test
    fun `十段设置后输出有限，收缩段数后过渡完成且不崩溃`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        val gains = List(10) { if (it % 2 == 0) 6f else 0f }
        val freqs = List(10) { 1000 + it * 1500 }
        val qs = List(10) { 1f }
        dsp.setParameters(enabled = true, gains = gains, frequencies = freqs, qs = qs, snap = true)
        var out = runAll(dsp, sine(2048, 1000.0))
        assertTrue(out.all { it.isFinite() })

        // 收缩到 3 段：被删段先 ramp 到 0，过渡完成后回收，过程中不得出现 NaN/崩溃
        dsp.setParameters(
            enabled = true,
            gains = listOf(3f, -2f, 1f),
            frequencies = listOf(200, 1000, 5000),
            qs = listOf(1f, 1f, 1f),
            snap = false
        )
        out = runAll(dsp, sine(2048, 1000.0))
        assertTrue(out.all { it.isFinite() })
    }

    @Test
    fun `删除带增益的频段不产生阶跃`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        // 末段是 60Hz 低架 +12dB：直流输入会被抬高，前级同时压低，稳态电平仍约等于输入幅度
        val freqs = List(9) { 60 + it * 1400 } + listOf(60)
        val types = List(9) { EqualizerBandType.PEAKING } + listOf(EqualizerBandType.LOW_SHELF)
        dsp.setParameters(
            enabled = true,
            gains = List(9) { 0f } + listOf(12f),
            frequencies = freqs,
            qs = List(10) { 1f },
            types = types,
            snap = true
        )
        val before = runAll(dsp, FloatArray(4800 * channels) { 0.5f })

        // 删除该段：被删段必须先 ramp 到 0 再回收，不能整段瞬移出滤波链
        dsp.setParameters(
            enabled = true,
            gains = List(9) { 0f },
            frequencies = freqs.take(9),
            qs = List(9) { 1f },
            types = types.take(9),
            snap = false
        )
        val out = runAll(dsp, FloatArray(4800 * channels) { 0.5f })

        // 跨删除边界的那一步也要算进来：整段瞬移出链的话跳变就发生在这里
        var maxStep = abs(out[0] - before[before.size - channels])
        for (i in channels until out.size step channels) {
            val diff = abs(out[i] - out[i - channels])
            if (diff > maxStep) maxStep = diff
        }
        assertTrue("删段不应产生阶跃，maxStep=$maxStep", maxStep < 0.05f)
    }

    @Test
    fun `删段后新增段不复用旧段参数`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        val freqs = List(9) { 60 + it * 1400 } + listOf(60)
        val types = List(9) { EqualizerBandType.PEAKING } + listOf(EqualizerBandType.LOW_SHELF)
        dsp.setParameters(
            enabled = true,
            gains = List(9) { 0f } + listOf(12f),
            frequencies = freqs,
            qs = List(10) { 1f },
            types = types,
            snap = true
        )
        runAll(dsp, FloatArray(4800 * channels) { 0.5f })
        dsp.setParameters(
            enabled = true,
            gains = List(9) { 0f },
            frequencies = freqs.take(9),
            qs = List(9) { 1f },
            types = types.take(9),
            snap = false
        )
        // 跑完整个 ramp，让被删段完成回收
        val settled = runAll(dsp, FloatArray(4800 * channels) { 0.5f })
        val steadyLevel = abs(settled[settled.size - channels])

        // 新增一段（固定落在 20Hz、0dB）：段位复用 index 9，不得继承被删段的 +12dB 低架
        dsp.setParameters(
            enabled = true,
            gains = List(9) { 0f } + listOf(0f),
            frequencies = freqs.take(9) + listOf(EqualizerBands.MIN_FREQ_HZ),
            qs = List(9) { 1f } + listOf(EqualizerBands.DEFAULT_PEAKING_Q),
            types = List(10) { EqualizerBandType.PEAKING },
            snap = false
        )
        val out = runAll(dsp, FloatArray(4800 * channels) { 0.5f })
        var peak = 0f
        for (v in out) {
            if (abs(v) > peak) peak = abs(v)
        }
        assertTrue(
            "新增段不应出现瞬时过冲：peak=$peak steady=$steadyLevel",
            peak <= steadyLevel * 1.15f
        )
    }

    @Test
    fun `三路长度不一致时处理音频帧不越界且输出有限`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        // gains 比 frequencies/qs 长：快照按最小路对齐截断，音频线程按下标取值不得越界
        dsp.setParameters(
            enabled = true,
            gains = List(8) { 1f },
            frequencies = List(5) { 1000 },
            qs = List(5) { 1f },
            snap = true
        )
        val out = runAll(dsp, sine(2048, 1000.0))
        assertTrue(out.all { it.isFinite() })
    }

    @Test
    fun `显式类型切换后对应频段幅频响应方向正确`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        dsp.setParameters(
            enabled = true,
            gains = listOf(6f, 0f, 0f),
            frequencies = listOf(100, 1000, 10000),
            qs = listOf(0.707f, 1f, 0.707f),
            types = listOf(EqualizerBandType.LOW_SHELF, EqualizerBandType.PEAKING, EqualizerBandType.HIGH_SHELF),
            snap = true
        )
        val out = runAll(dsp, sine(2400, 200.0))
        assertTrue(out.all { it.isFinite() })
        // 名字承诺方向，就得量方向：低架 +6dB 应抬高低频、几乎不动高频
        fun steadyRms(freqHz: Double): Double {
            val y = runAll(dsp, sine(4800, freqHz)).drop(2400 * channels)
            var sum = 0.0
            for (v in y) sum += v.toDouble() * v.toDouble()
            return kotlin.math.sqrt(sum / y.size)
        }
        val rmsLow = steadyRms(50.0)
        val rmsHigh = steadyRms(8_000.0)
        assertTrue(
            "低架应抬高转折频率以下的 50Hz：rms50=$rmsLow rms8k=$rmsHigh",
            rmsLow > rmsHigh * 1.2
        )
    }

    @Test
    fun `自定义频率与 Q 生效且仅修改频率时也平滑更新系数`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        val gains = listOf(0f, 0f, -12f, 0f, 0f)
        // 默认 910 Hz 衰减，对 2500 Hz 影响很小
        dsp.setParameters(
            enabled = true,
            gains = gains,
            frequencies = listOf(60, 230, 910, 4000, 14000),
            qs = listOf(0.707f, 0.9f, 4.0f, 0.9f, 0.707f),
            snap = true
        )
        val input = sine(4800, 2500.0)
        val beforeOut = runAll(dsp, input)
        val beforePeak = beforeOut.drop(2400 * channels).maxOf { abs(it) }

        // 仅将中频改到 2500 Hz（gains 与 preampDb 均不变），对 2500 Hz 产生显著衰减
        dsp.setParameters(
            enabled = true,
            gains = gains,
            frequencies = listOf(60, 230, 2500, 4000, 14000),
            qs = listOf(0.707f, 0.9f, 4.0f, 0.9f, 0.707f),
            snap = false
        )
        val afterOut = runAll(dsp, input)
        val afterPeak = afterOut.drop(2400 * channels).maxOf { abs(it) }

        assertTrue("2500Hz 处应明显衰减: before=$beforePeak, after=$afterPeak", afterPeak < beforePeak * 0.4f)
    }

    @Test
    fun `切换段类型不产生阶跃`() {
        val dsp = EqualizerDsp(rampMs = 20L).apply { configure(sampleRate, channels) }
        // 末段 60Hz 低架 +12dB：直流输入下整链净增益约 0dB，稳态电平约等于输入幅度
        val freqs = List(9) { 60 + it * 1400 } + listOf(60)
        val qs = List(10) { 1f }
        val initialTypes = List(9) { EqualizerBandType.PEAKING } + listOf(EqualizerBandType.LOW_SHELF)
        dsp.setParameters(
            enabled = true,
            gains = List(9) { 0f } + listOf(12f),
            frequencies = freqs,
            qs = qs,
            types = initialTypes,
            snap = true
        )
        val before = runAll(dsp, FloatArray(4800 * channels) { 0.5f })

        // 只切类型（频率/增益/Q 全不变）：低架与峰值在同频点响应差 5dB 以上，
        // 旧实现会把类型压到 ramp 结束才一次性换掉，过渡末尾就是一次硬切
        dsp.setParameters(
            enabled = true,
            gains = List(9) { 0f } + listOf(12f),
            frequencies = freqs,
            qs = qs,
            types = List(10) { EqualizerBandType.PEAKING },
            snap = false
        )
        val out = runAll(dsp, FloatArray(4800 * channels) { 0.5f })

        var maxStep = abs(out[0] - before[before.size - channels])
        for (i in channels until out.size step channels) {
            val diff = abs(out[i] - out[i - channels])
            if (diff > maxStep) maxStep = diff
        }
        assertTrue("切类型不应产生阶跃，maxStep=$maxStep", maxStep < 0.05f)
        // 峰值段在直流处增益为 0dB，整链只剩前级（低架 +12dB 时前级压 −12dB），
        // 因此稳态电平 = 输入幅度 × 前级线性增益，而不是输入幅度本身
        val peakBand = EqualizerBand(EqualizerBandType.PEAKING, 60, 12f, 1f)
        val preampDb = EqualizerPreamp.preampDb(listOf(peakBand), sampleRate)
        val expected = 0.5f * 10.0.pow(preampDb / 20.0).toFloat()
        val steady = out[out.size - channels]
        assertTrue("切类型后稳态电平异常：$steady，期望约 $expected", abs(steady - expected) < 0.05f)
    }

    @Test
    fun `高频架形段的前级补偿覆盖转折频率之上`() {
        // 20kHz 高架 +12dB：网格止于 20kHz 时只采到 +6dB，前级就会少压 6dB，正增益段叠加后仍削波
        val shelfBand = EqualizerBand(
            type = EqualizerBandType.HIGH_SHELF,
            freqHz = 20_000,
            gainDb = 12f,
            q = 0.707f
        )
        val at48k = EqualizerPreamp.preampDb(listOf(shelfBand), 48_000)
        assertTrue("20kHz 高架 +12dB 前级应压不少于 10dB，实际 $at48k", at48k <= -10f)
        // 44.1kHz 下 20kHz 段被 DSP 旁通（超过 0.45*fs），前级不应再压
        val at44k = EqualizerPreamp.preampDb(listOf(shelfBand), 44_100)
        assertEquals(0f, at44k, 1e-3f)
    }
}
