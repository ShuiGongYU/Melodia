package com.lin0721.linmusic.core.player.equalizer

// 当前音频输出采样率的只读镜像：DSP 在 configure 时写入，界面据此绘制曲线与估算前级。
// 曲线和读数必须和真正生效的双二阶系数用同一个采样率，否则 44.1kHz 输出下被旁通的高频段
// 仍会画出一道实际上并不存在的凸起。
object EqualizerRuntimeSampleRate {
    const val DEFAULT_HZ = 48_000

    @Volatile
    var hz: Int = DEFAULT_HZ
        private set

    fun update(rate: Int) {
        if (rate > 0) hz = rate
    }
}
