package com.lin0721.linmusic.core.player.equalizer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// 当前输出采样率：DSP 写入，界面按它画曲线和算前级，与实际生效的滤波一致
object EqualizerRuntimeSampleRate {
    private const val DEFAULT_HZ = 48_000

    private val _hz = MutableStateFlow(DEFAULT_HZ)
    val hz: StateFlow<Int> = _hz.asStateFlow()

    fun update(rate: Int) {
        if (rate > 0) _hz.value = rate
    }
}
