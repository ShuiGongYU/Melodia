package com.lin0721.linmusic.core.player.equalizer

import com.lin0721.linmusic.core.preferences.SettingsPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

// 均衡器状态与配置仓库，供播放引擎与后续界面层共用
class EqualizerRepository(
    private val settingsPreferences: SettingsPreferences
) {
    private val mutex = Mutex()

    private val _activeDeviceKey = MutableStateFlow<String?>(null)
    val activeDeviceKey: StateFlow<String?> = _activeDeviceKey.asStateFlow()

    private val _activeDeviceName = MutableStateFlow<String?>(null)
    val activeDeviceName: StateFlow<String?> = _activeDeviceName.asStateFlow()

    val config: Flow<EqualizerConfig> = settingsPreferences.eqConfig

    val activeProfile: Flow<EqualizerProfile> = combine(config, activeDeviceKey) { cfg, key ->
        cfg.profileForDevice(key)
    }.distinctUntilChanged()

    fun setActiveDevice(deviceKey: String?, deviceName: String? = null) {
        _activeDeviceKey.value = deviceKey?.takeIf { it.isNotBlank() }
        _activeDeviceName.value = deviceName?.takeIf { it.isNotBlank() }
    }

    suspend fun setEnabled(enabled: Boolean) {
        mutex.withLock {
            settingsPreferences.saveEqEnabled(enabled)
        }
    }

    suspend fun applyPreset(
        presetId: String,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val preset = EqualizerPresets.findPreset(presetId, cfg.customPresets) ?: return
            val normalizedPreset = preset.normalized()
            val targetProfile = EqualizerProfile(
                presetId = normalizedPreset.id,
                gains = normalizedPreset.gains,
                frequencies = normalizedPreset.frequencies,
                qs = normalizedPreset.qs,
                bands = normalizedPreset.bands
            )
            saveTargetProfileLocked(cfg, deviceKey, targetProfile)
        }
    }

    suspend fun setBandGain(
        bandIndex: Int,
        gainDb: Float,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            if (bandIndex !in current.normalized().bands.indices) return@withLock
            val updated = EqualizerMutations.updateBandGain(current, bandIndex, gainDb)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun setBandFrequency(
        bandIndex: Int,
        freqHz: Int,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            if (bandIndex !in current.normalized().bands.indices) return@withLock
            val updated = EqualizerMutations.updateBandFrequency(current, bandIndex, freqHz)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun setBandQ(
        bandIndex: Int,
        q: Float,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            if (bandIndex !in current.normalized().bands.indices) return@withLock
            val updated = EqualizerMutations.updateBandQ(current, bandIndex, q)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun setBandType(
        bandIndex: Int,
        type: EqualizerBandType,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            if (bandIndex !in current.normalized().bands.indices) return@withLock
            val updated = EqualizerMutations.updateBandType(current, bandIndex, type)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun addBand(deviceKey: String? = activeDeviceKey.value) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            val updated = EqualizerMutations.addBand(current)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun removeBand(
        bandIndex: Int,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey)
            if (bandIndex !in current.normalized().bands.indices) return@withLock
            val updated = EqualizerMutations.removeBand(current, bandIndex)
            saveTargetProfileLocked(cfg, deviceKey, updated)
        }
    }

    suspend fun setProfileGains(
        gains: List<Float>,
        presetId: String = EqualizerPresets.CUSTOM_ID,
        deviceKey: String? = activeDeviceKey.value
    ) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val current = cfg.profileForDevice(deviceKey).normalized()
            val normalizedGains = EqualizerBands.normalizeGains(gains)
            val bands = current.bands.mapIndexed { index, band ->
                band.copy(gainDb = normalizedGains.getOrElse(index) { band.gainDb })
            }
            val targetProfile = current.copy(
                presetId = presetId.ifBlank { EqualizerPresets.CUSTOM_ID },
                gains = bands.map { it.gainDb },
                bands = bands
            )
            saveTargetProfileLocked(cfg, deviceKey, targetProfile)
        }
    }

    // 保存后直接设为该设备当前预设，与预设列表同一次写入
    suspend fun saveCustomPreset(
        name: String,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        bands: List<EqualizerBand> = emptyList(),
        deviceKey: String? = activeDeviceKey.value,
        existingId: String? = null
    ): EqualizerPreset? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return null
        return mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val existingIds = cfg.customPresets.mapTo(HashSet()) { it.id }
            val reuseId = existingId?.takeIf { it in existingIds }
            var id: String = reuseId ?: run {
                var generated: String
                do {
                    generated = "custom_${Random.nextInt(100_000, 999_999)}"
                } while (generated in existingIds)
                generated
            }
            val updated = EqualizerMutations.addCustomPreset(
                presets = cfg.customPresets,
                id = id,
                name = cleanName,
                gains = gains,
                frequencies = frequencies,
                qs = qs,
                bands = bands
            )
            val created = updated.firstOrNull { it.id == id } ?: return@withLock null
            val targetProfile = EqualizerProfile(
                presetId = created.id,
                gains = created.gains,
                frequencies = created.frequencies,
                qs = created.qs,
                bands = created.bands
            )
            val cleanKey = deviceKey?.takeIf { it.isNotBlank() }
            if (cleanKey == null) {
                settingsPreferences.saveEqPresetsAndProfiles(updated, targetProfile, cfg.profiles)
            } else {
                settingsPreferences.saveEqPresetsAndProfiles(updated, cfg.defaultProfile, cfg.profiles + (cleanKey to targetProfile))
            }
            created
        }
    }

    suspend fun renameCustomPreset(presetId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val updated = EqualizerMutations.renameCustomPreset(cfg.customPresets, presetId, cleanName)
            if (updated != cfg.customPresets) {
                settingsPreferences.saveEqCustomPresets(updated)
            }
        }
    }

    suspend fun deleteCustomPreset(presetId: String) {
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val updatedPresets = EqualizerMutations.deleteCustomPreset(cfg.customPresets, presetId)
            if (updatedPresets == cfg.customPresets) return
            val updatedDefault = EqualizerMutations.detachDeletedPresetFromProfile(cfg.defaultProfile, presetId)
            val updatedProfiles = cfg.profiles.mapValues { (_, profile) ->
                EqualizerMutations.detachDeletedPresetFromProfile(profile, presetId)
            }
            settingsPreferences.saveEqPresetsAndProfiles(updatedPresets, updatedDefault, updatedProfiles)
            // 预设删掉后，收纳/置顶记录里对应的 id 也要清掉，否则 DataStore 会长期留下指向不存在预设的脏 id
            if (presetId in cfg.hiddenPresetIds || presetId in cfg.pinnedPresetIds) {
                settingsPreferences.saveEqPresetVisibility(
                    cfg.hiddenPresetIds - presetId,
                    cfg.pinnedPresetIds - presetId
                )
            }
        }
    }

    suspend fun clearDeviceProfile(deviceKey: String) {
        if (deviceKey.isBlank()) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            if (deviceKey !in cfg.profiles) return
            val updatedProfiles = cfg.profiles - deviceKey
            settingsPreferences.saveEqProfiles(cfg.defaultProfile, updatedProfiles)
        }
    }

    suspend fun setPresetVisibility(presetId: String, builtin: Boolean, hidden: Boolean) {
        if (presetId.isBlank()) return
        mutex.withLock {
            val cfg = settingsPreferences.eqConfig.first()
            val (hiddenIds, pinnedIds) = EqualizerMutations.setPresetVisibility(
                hiddenIds = cfg.hiddenPresetIds,
                pinnedIds = cfg.pinnedPresetIds,
                presetId = presetId,
                builtin = builtin,
                hidden = hidden
            )
            settingsPreferences.saveEqPresetVisibility(hiddenIds, pinnedIds)
        }
    }

    private suspend fun saveTargetProfileLocked(
        cfg: EqualizerConfig,
        deviceKey: String?,
        profile: EqualizerProfile
    ) {
        val cleanKey = deviceKey?.takeIf { it.isNotBlank() }
        if (cleanKey == null) {
            settingsPreferences.saveEqProfiles(profile, cfg.profiles)
        } else {
            val updatedProfiles = cfg.profiles + (cleanKey to profile)
            settingsPreferences.saveEqProfiles(cfg.defaultProfile, updatedProfiles)
        }
    }
}
