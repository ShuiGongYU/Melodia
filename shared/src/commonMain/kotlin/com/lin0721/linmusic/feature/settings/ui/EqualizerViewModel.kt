package com.lin0721.linmusic.feature.settings.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.EqImportedProfile
import com.lin0721.linmusic.core.player.equalizer.EqualizerMutations
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreset
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfileText
import com.lin0721.linmusic.core.player.equalizer.EqualizerRepository
import com.lin0721.linmusic.core.player.equalizer.EqualizerRuntimeSampleRate
import com.lin0721.linmusic.core.player.equalizer.bandsFromLegacy
import com.lin0721.linmusic.core.i18n.AppI18n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class EqualizerUiState(
    val enabled: Boolean = false,
    val activeDeviceKey: String? = null,
    val activeDeviceName: String? = null,
    val presetId: String = EqualizerPresets.FLAT_ID,
    val gains: List<Float> = EqualizerBands.FLAT_GAINS,
    val frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
    val qs: List<Float> = EqualizerBands.DEFAULT_QS,
    val bands: List<EqualizerBand> = bandsFromLegacy(EqualizerBands.FLAT_GAINS, EqualizerBands.FREQUENCIES_HZ, EqualizerBands.DEFAULT_QS),
    val customPresets: List<EqualizerPreset> = emptyList(),
    val savedDeviceProfiles: Map<String, EqualizerProfile> = emptyMap(),
    val isDragging: Boolean = false,
    val hiddenPresetIds: Set<String> = emptySet(),
    val pinnedPresetIds: Set<String> = emptySet(),
    // 刚由"自定义"保存出的预设，界面沿用自定义 Chip 的位置原地换名
    val chipHandoffPresetId: String? = null,
    // 前级在状态构造时计算一次，避免 Composable 每次读取都重算整条频响
    val preampDb: Float = 0f
) {
    val isUsbExclusive: Boolean
        get() = activeDeviceKey?.startsWith("usbx:") == true
}

class EqualizerViewModel(
    private val repository: EqualizerRepository
) : ViewModel() {

    private val dragGains = MutableStateFlow<List<Float>?>(null)
    private var throttleJob: Job? = null
    private var removeJob: Job? = null
    private var lastWriteTimeMs: Long = 0L
    private var dirtyAfterLastWrite: Boolean = false

    private var lastEmittedState: EqualizerUiState? = null

    // 配置与当前设备配置取自同一次发射，避免预设列表和选中项分两帧更新
    val uiState: StateFlow<EqualizerUiState> = combine(
        repository.config,
        repository.activeDeviceKey,
        repository.activeDeviceName,
        dragGains,
        EqualizerRuntimeSampleRate.hz
    ) { config, deviceKey, deviceName, previewGains, sampleRate ->
        val profile = config.profileForDevice(deviceKey).normalized()
        val effectiveGains = previewGains ?: profile.gains
        val effectivePresetId = if (previewGains != null) EqualizerPresets.CUSTOM_ID else profile.presetId
        // 异常数据可能清空频段，界面需要非空列表
        val flatBands = bandsFromLegacy(
            EqualizerBands.FLAT_GAINS,
            EqualizerBands.FREQUENCIES_HZ,
            EqualizerBands.DEFAULT_QS
        )
        val safeBands = profile.bands.ifEmpty { flatBands }
        val safeGains = effectiveGains.ifEmpty { EqualizerBands.FLAT_GAINS }
        val safeFrequencies = profile.frequencies.ifEmpty { EqualizerBands.FREQUENCIES_HZ }
        val safeQs = profile.qs.ifEmpty { EqualizerBands.DEFAULT_QS }
        // 拖动时前级读数随手势更新
        val preampBands = safeBands.mapIndexed { index, band ->
            band.copy(gainDb = safeGains.getOrElse(index) { band.gainDb })
        }
        val preampDb = EqualizerPreamp.preampDb(preampBands, sampleRate)
        val previous = lastEmittedState
        val handoffId = when {
            previous == null -> null
            previous.chipHandoffPresetId == effectivePresetId -> effectivePresetId
            previous.presetId == EqualizerPresets.CUSTOM_ID &&
                previous.customPresets.none { it.id == effectivePresetId } &&
                config.customPresets.any { it.id == effectivePresetId } -> effectivePresetId
            else -> null
        }
        EqualizerUiState(
            enabled = config.enabled,
            activeDeviceKey = deviceKey,
            activeDeviceName = deviceName,
            presetId = effectivePresetId,
            gains = safeGains,
            frequencies = safeFrequencies,
            qs = safeQs,
            bands = safeBands,
            customPresets = config.customPresets,
            savedDeviceProfiles = config.profiles,
            isDragging = previewGains != null,
            hiddenPresetIds = config.hiddenPresetIds,
            pinnedPresetIds = config.pinnedPresetIds,
            chipHandoffPresetId = handoffId,
            preampDb = preampDb
        ).also { lastEmittedState = it }
        // 前级要扫频响，不占主线程
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = EqualizerUiState()
    )

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setEnabled(enabled)
        }
    }

    fun applyPreset(presetId: String) {
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        viewModelScope.launch {
            repository.applyPreset(presetId)
        }
    }

    fun setPresetHidden(preset: EqualizerPreset, hidden: Boolean) {
        viewModelScope.launch {
            repository.setPresetVisibility(preset.id, preset.builtin, hidden)
        }
    }

    fun resetFlat() {
        applyPreset(EqualizerPresets.FLAT_ID)
    }

    fun onDragGain(bandIndex: Int, rawGainDb: Float) {
        if (bandIndex !in uiState.value.bands.indices) return
        val current = dragGains.value ?: uiState.value.gains
        val snapped = EqualizerCurveMath.snapGain(rawGainDb)
        if (current.getOrNull(bandIndex) == snapped && dragGains.value != null) return

        val updated = current.toMutableList().apply {
            this[bandIndex] = snapped
        }
        dragGains.value = updated
        dirtyAfterLastWrite = true

        val now = System.currentTimeMillis()
        val elapsed = now - lastWriteTimeMs
        if (elapsed >= DRAG_THROTTLE_MS) {
            commitDragSnapshot(updated, now)
        } else if (throttleJob?.isActive != true) {
            val waitMs = DRAG_THROTTLE_MS - elapsed
            throttleJob = viewModelScope.launch {
                delay(waitMs)
                val latest = dragGains.value ?: return@launch
                if (dirtyAfterLastWrite) {
                    commitDragSnapshot(latest, System.currentTimeMillis())
                }
            }
        }
    }

    fun onDragEnd() {
        throttleJob?.cancel()
        val finalGains = dragGains.value ?: return
        val deviceKey = repository.activeDeviceKey.value
        dirtyAfterLastWrite = false
        viewModelScope.launch {
            repository.setProfileGains(
                gains = finalGains,
                presetId = EqualizerPresets.CUSTOM_ID,
                deviceKey = deviceKey
            )
            // 等待仓库写入落盘后再释放本地预览，避免松手瞬间回弹到旧值；期间已开始新拖动则保留新预览
            if (dragGains.value === finalGains) dragGains.value = null
        }
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in uiState.value.bands.indices || !gainDb.isFinite()) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        val deviceKey = repository.activeDeviceKey.value
        // 在仓库锁内读取最新配置，连续输入多个频段时不会互相覆盖
        viewModelScope.launch {
            repository.setBandGain(bandIndex, EqualizerCurveMath.snapGain(gainDb), deviceKey)
        }
    }

    fun setBandFrequency(bandIndex: Int, freqHz: Int) {
        if (bandIndex !in uiState.value.bands.indices) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        val deviceKey = repository.activeDeviceKey.value
        viewModelScope.launch {
            repository.setBandFrequency(bandIndex, freqHz, deviceKey)
        }
    }

    fun setBandQ(bandIndex: Int, q: Float) {
        if (bandIndex !in uiState.value.bands.indices || !q.isFinite()) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        val deviceKey = repository.activeDeviceKey.value
        viewModelScope.launch {
            repository.setBandQ(bandIndex, q, deviceKey)
        }
    }

    fun setBandType(bandIndex: Int, type: EqualizerBandType) {
        if (bandIndex !in uiState.value.bands.indices) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        val deviceKey = repository.activeDeviceKey.value
        viewModelScope.launch {
            repository.setBandType(bandIndex, type, deviceKey)
        }
    }

    fun addBand() {
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        viewModelScope.launch { repository.addBand() }
    }

    fun removeBand(bandIndex: Int) {
        // 上一次删除未落库时序号已过期，连点会误删下一段
        if (bandIndex !in uiState.value.bands.indices || removeJob?.isActive == true) return
        throttleJob?.cancel()
        dirtyAfterLastWrite = false
        dragGains.value = null
        removeJob = viewModelScope.launch { repository.removeBand(bandIndex) }
    }

    fun saveCustomPreset(name: String) {
        val currentState = uiState.value
        viewModelScope.launch {
            val created = repository.saveCustomPreset(
                name = name,
                gains = currentState.gains,
                frequencies = currentState.frequencies,
                qs = currentState.qs,
                bands = currentState.bands
            )
            if (created != null) dragGains.value = null
        }
    }

    // 导出当前频段为带名字的文本配置；未命名的自定义预设沿用导入兜底名
    fun exportProfileText(): String {
        val currentState = uiState.value
        val fallbackName = AppI18n.current.player.audio.eqProfileDefaultName
        val presetName = currentState.customPresets.firstOrNull { it.id == currentState.presetId }?.name.orEmpty()
            .ifBlank { fallbackName }
        return EqualizerProfileText.format(presetName, currentState.bands)
    }

    // 解析粘贴文本，返回预览草稿；识别不到有效频段或解析异常返回 null
    fun parseImport(raw: String): EqImportedProfile? =
        try { EqualizerProfileText.parse(raw) } catch (_: Exception) { null }

    // 存为命名预设并应用，同名则覆盖
    fun applyImportedProfile(name: String, bands: List<EqualizerBand>, onDone: (Boolean) -> Unit) {
        val defaultName = AppI18n.current.player.audio.eqProfileDefaultName
        val trimmed = name.trim()
        // 未填名字时自动取不重复的名字，避免覆盖已有预设
        val presets = uiState.value.customPresets
        val cleanName = trimmed.ifBlank { EqualizerMutations.uniquePresetName(defaultName, presets.map { it.name }) }
        val existingId = presets.firstOrNull { it.name.trim() == cleanName }?.id
        viewModelScope.launch {
            val created = repository.saveCustomPreset(
                name = cleanName,
                gains = bands.map { it.gainDb },
                frequencies = bands.map { it.freqHz },
                qs = bands.map { it.q },
                bands = bands,
                existingId = existingId
            )
            if (created != null) dragGains.value = null
            onDone(created != null)
        }
    }

    fun renameCustomPreset(presetId: String, newName: String) {
        viewModelScope.launch {
            repository.renameCustomPreset(presetId, newName)
        }
    }

    fun deleteCustomPreset(presetId: String) {
        viewModelScope.launch {
            repository.deleteCustomPreset(presetId)
        }
    }

    fun clearDeviceProfile(deviceKey: String) {
        viewModelScope.launch {
            repository.clearDeviceProfile(deviceKey)
        }
    }

    private fun commitDragSnapshot(gains: List<Float>, nowMs: Long) {
        lastWriteTimeMs = nowMs
        dirtyAfterLastWrite = false
        val deviceKey = repository.activeDeviceKey.value
        viewModelScope.launch {
            repository.setProfileGains(
                gains = gains,
                presetId = EqualizerPresets.CUSTOM_ID,
                deviceKey = deviceKey
            )
        }
    }

    private companion object {
        const val DRAG_THROTTLE_MS = 150L
    }
}
