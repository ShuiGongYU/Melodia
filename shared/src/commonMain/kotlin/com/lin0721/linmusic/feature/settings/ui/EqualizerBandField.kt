package com.lin0721.linmusic.feature.settings.ui

import com.lin0721.linmusic.core.i18n.strings.PlayerAudioStrings
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.ui.EqualizerEditorState
import kotlin.math.roundToInt

private const val MIN_FREQ = EqualizerBands.MIN_FREQ_HZ.toFloat()
private const val MAX_FREQ = EqualizerBands.MAX_FREQ_HZ.toFloat()
private const val GAIN_SPAN = EqualizerBands.MAX_GAIN_DB - EqualizerBands.MIN_GAIN_DB

// 频段的三个可调参数，两端参数面板共用取值、滑杆刻度与写入逻辑
enum class EqualizerBandField {
    FREQUENCY, GAIN, Q;

    fun label(audio: PlayerAudioStrings): String = when (this) {
        FREQUENCY -> audio.eqCaptionFrequency
        GAIN -> audio.eqCaptionGain
        Q -> audio.eqCaptionQ
    }

    fun valueText(band: EqualizerBand): String = when (this) {
        FREQUENCY -> EqualizerCurveMath.formatFrequencyHz(band.freqHz)
        GAIN -> EqualizerCurveMath.formatGainDb(band.gainDb)
        Q -> EqualizerCurveMath.formatQ(band.q)
    }

    val unit: String
        get() = when (this) {
            FREQUENCY -> "Hz"
            GAIN -> "dB"
            Q -> ""
        }

    fun isValid(text: String): Boolean = when (this) {
        FREQUENCY -> EqualizerCurveMath.parseFrequencyInput(text) != null
        GAIN -> EqualizerCurveMath.parseGainInput(text) != null
        Q -> EqualizerCurveMath.parseQInput(text) != null
    }

    // 滑杆位置 0..1，频率与 Q 用对数刻度
    fun ratio(band: EqualizerBand): Float = when (this) {
        FREQUENCY -> EqualizerCurveMath.logToRatio(band.freqHz.toFloat(), MIN_FREQ, MAX_FREQ)
        GAIN -> (band.gainDb - EqualizerBands.MIN_GAIN_DB) / GAIN_SPAN
        Q -> EqualizerCurveMath.logToRatio(band.q, EqualizerBands.MIN_Q, EqualizerBands.MAX_Q)
    }

    fun slide(ratio: Float, editor: EqualizerEditorState, viewModel: EqualizerViewModel) {
        val band = editor.selectedBand
        when (this) {
            FREQUENCY -> editor.preview(band.copy(freqHz = EqualizerCurveMath.ratioToLog(ratio, MIN_FREQ, MAX_FREQ).roundToInt()))
            GAIN -> {
                val gain = EqualizerCurveMath.snapGain(EqualizerBands.MIN_GAIN_DB + ratio * GAIN_SPAN)
                editor.preview(band.copy(gainDb = gain))
                viewModel.onDragGain(editor.selectedIndex, gain)
            }
            Q -> {
                val q = EqualizerCurveMath.ratioToLog(ratio, EqualizerBands.MIN_Q, EqualizerBands.MAX_Q)
                editor.preview(band.copy(q = EqualizerBands.sanitizeQForType(q, band.type)))
            }
        }
    }

    fun finishSlide(editor: EqualizerEditorState, viewModel: EqualizerViewModel) {
        val band = editor.selectedBand
        editor.finish()
        when (this) {
            FREQUENCY -> viewModel.setBandFrequency(editor.selectedIndex, band.freqHz)
            GAIN -> viewModel.onDragEnd()
            Q -> viewModel.setBandQ(editor.selectedIndex, band.q)
        }
    }

    // 显示值会取整，输入框里放精确频率，否则直接确定就会改掉原值
    fun inputText(band: EqualizerBand): String = if (this == FREQUENCY) band.freqHz.toString() else valueText(band)

    fun commitText(text: String, editor: EqualizerEditorState, viewModel: EqualizerViewModel) {
        if (text == inputText(editor.selectedBand)) return
        val index = editor.selectedIndex
        when (this) {
            FREQUENCY -> EqualizerCurveMath.parseFrequencyInput(text)?.let { viewModel.setBandFrequency(index, it) }
            GAIN -> EqualizerCurveMath.parseGainInput(text)?.let { viewModel.setBandGain(index, it) }
            Q -> EqualizerCurveMath.parseQInput(text)?.let { viewModel.setBandQ(index, it) }
        }
    }
}
