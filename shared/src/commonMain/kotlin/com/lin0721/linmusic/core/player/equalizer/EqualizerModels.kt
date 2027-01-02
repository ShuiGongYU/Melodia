package com.lin0721.linmusic.core.player.equalizer

import com.lin0721.linmusic.core.i18n.AppI18n
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt
import kotlin.math.sqrt

// PEQ 单个频段：类型、中心频率、增益、Q 值
@Serializable
data class EqualizerBand(
    @SerialName("type") val type: EqualizerBandType = EqualizerBandType.PEAKING,
    @SerialName("freqHz") val freqHz: Int = 1000,
    @SerialName("gainDb") val gainDb: Float = 0f,
    @SerialName("q") val q: Float = EqualizerBands.DEFAULT_PEAKING_Q
)

// 由旧版 gains/frequencies/qs 三元组迁移出 bands；位置类型按旧五段兜底规则推断
internal fun bandsFromLegacy(
    gains: List<Float>,
    frequencies: List<Int>,
    qs: List<Float>,
    types: List<EqualizerBandType> = emptyList()
): List<EqualizerBand> {
    val count = maxOf(gains.size, frequencies.size, qs.size).coerceAtMost(EqualizerBands.MAX_BAND_COUNT)
    if (count == 0) return emptyList()
    return List(count) { index ->
        EqualizerBand(
            type = types.getOrElse(index) { EqualizerBands.bandType(index, count) },
            freqHz = frequencies.getOrElse(index) { EqualizerBands.FREQUENCIES_HZ.getOrElse(index) { 1000 } },
            gainDb = gains.getOrElse(index) { 0f },
            q = qs.getOrElse(index) { EqualizerBands.defaultQForBand(index, count) }
        )
    }
}

internal fun normalizeBandList(
    bands: List<EqualizerBand>,
    legacyGains: List<Float> = emptyList(),
    legacyFrequencies: List<Int> = emptyList(),
    legacyQs: List<Float> = emptyList()
): List<EqualizerBand> {
    val source = if (bands.isNotEmpty()) bands else bandsFromLegacy(legacyGains, legacyFrequencies, legacyQs)
    if (source.isEmpty()) return emptyList()
    // 先截断到上限，保证后续增益 / 频率 / Q 归一化结果长度一致，避免按下标访问越界
    val capped = source.take(EqualizerBands.MAX_BAND_COUNT)
    val types = capped.map { it.type }
    val gains = EqualizerBands.normalizeGains(capped.map { it.gainDb })
    val freqs = EqualizerBands.normalizeFrequencies(capped.map { it.freqHz })
    val qs = EqualizerBands.normalizeQs(capped.map { it.q }, types)
    return capped.mapIndexed { index, band ->
        band.copy(
            type = types[index],
            freqHz = freqs[index],
            gainDb = gains[index],
            q = qs[index]
        )
    }
}

@Serializable
data class EqualizerPreset(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("gains") val gains: List<Float>,
    @SerialName("frequencies") val frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
    @SerialName("qs") val qs: List<Float> = EqualizerBands.DEFAULT_QS,
    // PEQ 频段列表；旧版本读不到该字段，仍使用上面的三元组
    @SerialName("bands") val bands: List<EqualizerBand> = emptyList(),
    @SerialName("builtin") val builtin: Boolean = false
) {
    fun normalized(): EqualizerPreset {
        val normalizedBands = normalizeBandList(bands, gains, frequencies, qs)
        return copy(
            id = id.trim(),
            name = name.trim(),
            gains = normalizedBands.map { it.gainDb },
            frequencies = normalizedBands.map { it.freqHz },
            qs = normalizedBands.map { it.q },
            bands = normalizedBands
        )
    }
}

@Serializable
data class EqualizerProfile(
    @SerialName("presetId") val presetId: String = EqualizerPresets.FLAT_ID,
    @SerialName("gains") val gains: List<Float> = EqualizerBands.FLAT_GAINS,
    @SerialName("frequencies") val frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
    @SerialName("qs") val qs: List<Float> = EqualizerBands.DEFAULT_QS,
    @SerialName("bands") val bands: List<EqualizerBand> = emptyList()
) {
    fun normalized(): EqualizerProfile {
        val normalizedBands = normalizeBandList(bands, gains, frequencies, qs)
        return copy(
            presetId = presetId.ifBlank { EqualizerPresets.CUSTOM_ID },
            gains = normalizedBands.map { it.gainDb },
            frequencies = normalizedBands.map { it.freqHz },
            qs = normalizedBands.map { it.q },
            bands = normalizedBands
        )
    }

    val isFlat: Boolean
        get() = EqualizerBands.isFlat(gains)
}

data class EqualizerConfig(
    val enabled: Boolean = false,
    val customPresets: List<EqualizerPreset> = emptyList(),
    val profiles: Map<String, EqualizerProfile> = emptyMap(),
    val defaultProfile: EqualizerProfile = EqualizerProfile(),
    // 自定义预设被显式收纳（隐藏）的 id 集合；内置预设默认收纳，pinnedPresetIds 为被显式移出收纳（显示）的 id
    val hiddenPresetIds: Set<String> = emptySet(),
    val pinnedPresetIds: Set<String> = emptySet()
) {
    fun profileForDevice(deviceKey: String?): EqualizerProfile {
        if (deviceKey.isNullOrBlank()) return defaultProfile
        return profiles[deviceKey] ?: defaultProfile
    }

    // 内置默认收纳、显式 pinned 后显示；自定义默认平铺、被显式收纳后隐藏
    fun isPresetHidden(preset: EqualizerPreset): Boolean =
        if (preset.builtin) preset.id !in pinnedPresetIds
        else preset.id in hiddenPresetIds
}

@Serializable
internal data class EqualizerProfilesPayload(
    @SerialName("defaultProfile") val defaultProfile: EqualizerProfile = EqualizerProfile(),
    @SerialName("profiles") val profiles: Map<String, EqualizerProfile> = emptyMap()
)

object EqualizerPresets {
    const val CUSTOM_ID = "custom"
    const val FLAT_ID = "flat"
    const val POP_ID = "pop"
    const val ROCK_ID = "rock"
    const val CLASSICAL_ID = "classical"
    const val JAZZ_ID = "jazz"
    const val DANCE_ID = "dance"
    const val VOCAL_ID = "vocal"
    const val BASS_BOOST_ID = "bass_boost"
    const val TREBLE_BOOST_ID = "treble_boost"

    private data class BuiltinSpec(
        val id: String,
        val gains: List<Float>,
        val labelProvider: () -> String
    )

    private val builtinSpecs: List<BuiltinSpec> = listOf(
        BuiltinSpec(FLAT_ID, listOf(0f, 0f, 0f, 0f, 0f)) { AppI18n.current.player.audio.eqPresetFlat },
        BuiltinSpec(POP_ID, listOf(-1f, 2f, 4f, 2f, -1f)) { AppI18n.current.player.audio.eqPresetPop },
        BuiltinSpec(ROCK_ID, listOf(4f, 2f, -1f, 2f, 4f)) { AppI18n.current.player.audio.eqPresetRock },
        BuiltinSpec(CLASSICAL_ID, listOf(3f, 1f, 0f, 1f, 3f)) { AppI18n.current.player.audio.eqPresetClassical },
        BuiltinSpec(JAZZ_ID, listOf(3f, 1f, -1f, 1f, 3f)) { AppI18n.current.player.audio.eqPresetJazz },
        BuiltinSpec(DANCE_ID, listOf(5f, 3f, 0f, 1f, 3f)) { AppI18n.current.player.audio.eqPresetDance },
        BuiltinSpec(VOCAL_ID, listOf(-2f, 0f, 3f, 3f, 1f)) { AppI18n.current.player.audio.eqPresetVocal },
        BuiltinSpec(BASS_BOOST_ID, listOf(6f, 4f, 0f, 0f, 0f)) { AppI18n.current.player.audio.eqPresetBassBoost },
        BuiltinSpec(TREBLE_BOOST_ID, listOf(0f, 0f, 0f, 3f, 6f)) { AppI18n.current.player.audio.eqPresetTrebleBoost }
    )

    fun builtins(): List<EqualizerPreset> = builtinSpecs.map { spec ->
        EqualizerPreset(
            id = spec.id,
            name = spec.labelProvider(),
            gains = spec.gains,
            builtin = true
        )
    }

    fun findBuiltin(presetId: String): EqualizerPreset? =
        builtinSpecs.firstOrNull { it.id == presetId }?.let { spec ->
            EqualizerPreset(spec.id, spec.labelProvider(), spec.gains, builtin = true)
        }

    fun findPreset(presetId: String, customPresets: List<EqualizerPreset>): EqualizerPreset? =
        findBuiltin(presetId) ?: customPresets.firstOrNull { it.id == presetId }

    fun displayName(presetId: String, customPresets: List<EqualizerPreset>): String =
        findPreset(presetId, customPresets)?.name ?: AppI18n.current.player.audio.eqPresetCustom
}

// 预设与配置纯函数操作
object EqualizerMutations {
    fun addCustomPreset(
        presets: List<EqualizerPreset>,
        id: String,
        name: String,
        gains: List<Float>,
        frequencies: List<Int> = EqualizerBands.FREQUENCIES_HZ,
        qs: List<Float> = EqualizerBands.DEFAULT_QS,
        bands: List<EqualizerBand> = emptyList()
    ): List<EqualizerPreset> {
        val cleanName = name.trim()
        val cleanId = id.trim()
        if (cleanId.isEmpty() || cleanName.isEmpty()) return presets
        if (EqualizerPresets.findBuiltin(cleanId) != null || cleanId == EqualizerPresets.CUSTOM_ID) return presets
        val created = EqualizerPreset(
            id = cleanId,
            name = cleanName,
            gains = EqualizerBands.normalizeGains(gains),
            frequencies = EqualizerBands.normalizeFrequencies(frequencies),
            qs = EqualizerBands.normalizeQs(qs),
            bands = normalizeBandList(bands, gains, frequencies, qs),
            builtin = false
        )
        // 同名覆盖时保留其在列表中的原位置，避免跳转到末尾
        val existingIndex = presets.indexOfFirst { it.id == cleanId }
        if (existingIndex < 0) return presets + created
        return buildList {
            addAll(presets.take(existingIndex))
            add(created)
            addAll(presets.drop(existingIndex + 1).filterNot { it.id == cleanId })
        }
    }

    fun renameCustomPreset(
        presets: List<EqualizerPreset>,
        id: String,
        newName: String
    ): List<EqualizerPreset> {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return presets
        return presets.map { preset ->
            if (preset.id == id && !preset.builtin) preset.copy(name = cleanName) else preset
        }
    }

    fun deleteCustomPreset(
        presets: List<EqualizerPreset>,
        id: String
    ): List<EqualizerPreset> = presets.filterNot { it.id == id && !it.builtin }

    // 更新某个预设的收纳状态；返回 (hiddenPresetIds, pinnedPresetIds)。
    // 内置默认收纳：hidden=true 表示留在收纳（移出 pinned），hidden=false 表示移出收纳（加入 pinned）。
    // 自定义默认平铺：hidden=true 表示收纳（加入 hidden），hidden=false 表示平铺（移出 hidden）。
    fun setPresetVisibility(
        hiddenIds: Set<String>,
        pinnedIds: Set<String>,
        presetId: String,
        builtin: Boolean,
        hidden: Boolean
    ): Pair<Set<String>, Set<String>> {
        if (builtin) {
            return if (hidden) {
                hiddenIds to (pinnedIds - presetId)
            } else {
                hiddenIds to (pinnedIds + presetId)
            }
        }
        return if (hidden) {
            (hiddenIds + presetId) to pinnedIds
        } else {
            (hiddenIds - presetId) to pinnedIds
        }
    }

    fun detachDeletedPresetFromProfile(profile: EqualizerProfile, deletedPresetId: String): EqualizerProfile =
        if (profile.presetId == deletedPresetId) profile.copy(presetId = EqualizerPresets.CUSTOM_ID) else profile

    private fun profileWithBand(profile: EqualizerProfile, index: Int, transform: (EqualizerBand) -> EqualizerBand): EqualizerProfile {
        val normalized = profile.normalized()
        if (index !in normalized.bands.indices) return normalized
        val updatedBands = normalized.bands.mapIndexed { i, band -> if (i == index) transform(band) else band }
        return normalized.copy(
            bands = updatedBands,
            gains = updatedBands.map { it.gainDb },
            frequencies = updatedBands.map { it.freqHz },
            qs = updatedBands.map { it.q }
        )
    }

    fun updateBandGain(profile: EqualizerProfile, bandIndex: Int, gainDb: Float): EqualizerProfile {
        if (bandIndex !in profile.normalized().bands.indices) return profile
        val updated = profileWithBand(profile, bandIndex) { band ->
            band.copy(gainDb = EqualizerBands.sanitizeGain(gainDb))
        }
        return updated.copy(presetId = EqualizerPresets.CUSTOM_ID)
    }

    fun updateBandFrequency(profile: EqualizerProfile, bandIndex: Int, freqHz: Int): EqualizerProfile {
        val normalized = profile.normalized()
        if (bandIndex !in normalized.bands.indices) return profile
        // 保持段顺序固定，不按频率重排；频率只受 20Hz–20kHz 边界约束
        val clamped = freqHz.coerceIn(EqualizerBands.MIN_FREQ_HZ, EqualizerBands.MAX_FREQ_HZ)
        // 与其他段落在约 2% 对数间隔内视为重合：重合会导致曲面上只命中其中一段、另一段拖不到，此时保留原频率
        val collides = normalized.bands.filterIndexed { i, _ -> i != bandIndex }.any { other ->
            other.freqHz > 0 && clamped.toDouble() / other.freqHz in
                1.0 / EqualizerBands.FREQ_NEIGHBOR_RATIO..EqualizerBands.FREQ_NEIGHBOR_RATIO
        }
        val targetFreq = if (collides) normalized.bands[bandIndex].freqHz else clamped
        val updatedBands = normalized.bands.mapIndexed { index, band ->
            if (index == bandIndex) {
                band.copy(freqHz = targetFreq)
            } else {
                band
            }
        }
        return normalized.copy(
            presetId = EqualizerPresets.CUSTOM_ID,
            bands = updatedBands,
            gains = updatedBands.map { it.gainDb },
            frequencies = updatedBands.map { it.freqHz },
            qs = updatedBands.map { it.q }
        )
    }

    fun updateBandQ(profile: EqualizerProfile, bandIndex: Int, q: Float): EqualizerProfile {
        if (bandIndex !in profile.normalized().bands.indices) return profile
        val updated = profileWithBand(profile, bandIndex) { band ->
            band.copy(q = EqualizerBands.sanitizeQForType(q, band.type))
        }
        return updated.copy(presetId = EqualizerPresets.CUSTOM_ID)
    }

    fun updateBandType(profile: EqualizerProfile, bandIndex: Int, type: EqualizerBandType): EqualizerProfile {
        if (bandIndex !in profile.normalized().bands.indices) return profile
        val updated = profileWithBand(profile, bandIndex) { band ->
            band.copy(type = type, q = EqualizerBands.sanitizeQForType(band.q, type))
        }
        return updated.copy(presetId = EqualizerPresets.CUSTOM_ID)
    }

    // 新段追加到末尾，不改动已有段的序号；达到上限时原样返回
    fun addBand(profile: EqualizerProfile): EqualizerProfile {
        val normalized = profile.normalized()
        if (normalized.bands.size >= EqualizerBands.MAX_BAND_COUNT) return normalized
        val inserted = EqualizerBand(
            type = EqualizerBandType.PEAKING,
            freqHz = widestGapCenterHz(normalized.bands.map { it.freqHz }),
            gainDb = 0f,
            q = EqualizerBands.DEFAULT_PEAKING_Q
        )
        val updatedBands = normalized.bands + inserted
        return normalized.copy(
            presetId = EqualizerPresets.CUSTOM_ID,
            bands = updatedBands,
            gains = updatedBands.map { it.gainDb },
            frequencies = updatedBands.map { it.freqHz },
            qs = updatedBands.map { it.q }
        )
    }

    // 新段取对数轴上最大空档的中点，避免与已有圆点重叠
    private fun widestGapCenterHz(frequencies: List<Int>): Int {
        val edges = (frequencies + EqualizerBands.MIN_FREQ_HZ + EqualizerBands.MAX_FREQ_HZ).sorted()
        val (low, high) = edges.zipWithNext().maxBy { (low, high) -> high.toDouble() / low }
        return sqrt(low.toDouble() * high).roundToInt()
    }

    fun removeBand(profile: EqualizerProfile, bandIndex: Int): EqualizerProfile {
        val normalized = profile.normalized()
        if (bandIndex !in normalized.bands.indices || normalized.bands.size <= 1) return normalized
        val updatedBands = normalized.bands.filterIndexed { i, _ -> i != bandIndex }
        return normalized.copy(
            presetId = EqualizerPresets.CUSTOM_ID,
            bands = updatedBands,
            gains = updatedBands.map { it.gainDb },
            frequencies = updatedBands.map { it.freqHz },
            qs = updatedBands.map { it.q }
        )
    }
}

object EqualizerJson {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val presetListSerializer = ListSerializer(EqualizerPreset.serializer())
    private val stringListSerializer = ListSerializer(String.serializer())

    fun encodeStringList(values: Collection<String>): String =
        json.encodeToString(stringListSerializer, values.distinct())

    fun decodeStringList(raw: String?): List<String> = raw?.let { text ->
        try {
            json.decodeFromString(stringListSerializer, text).filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    } ?: emptyList()

    fun encodeCustomPresets(presets: List<EqualizerPreset>): String {
        val normalized = presets.filter { !it.builtin && it.id.isNotBlank() && it.name.isNotBlank() }
            .map { it.normalized().copy(builtin = false) }
        return json.encodeToString(presetListSerializer, normalized)
    }

    fun decodeCustomPresetsOrNull(raw: String): List<EqualizerPreset>? = try {
        json.decodeFromString(presetListSerializer, raw)
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .map { it.normalized().copy(builtin = false) }
    } catch (_: Exception) {
        null
    }

    internal fun encodeProfilesPayload(
        defaultProfile: EqualizerProfile,
        profiles: Map<String, EqualizerProfile>
    ): String {
        val payload = EqualizerProfilesPayload(
            defaultProfile = defaultProfile.normalized(),
            profiles = profiles.entries
                .filter { it.key.isNotBlank() }
                .associate { it.key to it.value.normalized() }
        )
        return json.encodeToString(EqualizerProfilesPayload.serializer(), payload)
    }

    internal fun decodeProfilesPayloadOrNull(raw: String): EqualizerProfilesPayload? = try {
        val decoded = json.decodeFromString(EqualizerProfilesPayload.serializer(), raw)
        EqualizerProfilesPayload(
            defaultProfile = decoded.defaultProfile.normalized(),
            profiles = decoded.profiles.entries
                .filter { it.key.isNotBlank() }
                .associate { it.key to it.value.normalized() }
        )
    } catch (_: Exception) {
        null
    }
}
