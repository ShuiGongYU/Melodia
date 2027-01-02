package com.lin0721.linmusic.core.player.equalizer

// 文本格式（与外部 PEQ 配置互通）：
// Name: 我的 EQ
// Pre Amp: -2.00 dB
// Band 0: 105.0 Hz, Q 0.70, Gain -0.50 dB, Low Shelf
// Band 1: 40.0 Hz, Q 2.00, Gain -0.80 dB, Peaking
// Pre Amp 导入时忽略，Name 作为预设名

data class EqImportedProfile(
    val name: String,
    val bands: List<EqualizerBand>,
    // 截断前的段数，用于提示被丢弃的段
    val rawCount: Int = bands.size
)

object EqualizerProfileText {

    private val freqRegex = Regex("([-+]?\\d+(?:[.,]\\d+)?\\s*k?)\\s*Hz", RegexOption.IGNORE_CASE)
    // 排除 Freq 结尾的 q
    private val qRegex = Regex("(?<![A-Za-z])Q\\s*[:=]?\\s*([-+]?\\d+(?:[.,]\\d+)?)", RegexOption.IGNORE_CASE)
    private val gainRegex = Regex("Gain\\s*[:=]?\\s*([-+]?\\d+(?:[.,]\\d+)?)\\s*dB", RegexOption.IGNORE_CASE)

    private val highShelfRegex = Regex("high\\s*shelf|高架|\\bHSC?\\b", RegexOption.IGNORE_CASE)
    private val lowShelfRegex = Regex("low\\s*shelf|低架|\\bLSC?\\b", RegexOption.IGNORE_CASE)

    fun format(name: String, bands: List<EqualizerBand>): String {
        val normalized = normalizeBandList(bands)
        val safeName = name.trim().ifBlank { "PEQ" }
        val preamp = EqualizerPreamp.preampDb(normalized)
        val lines = mutableListOf<String>()
        lines.add("Name: $safeName")
        lines.add("Pre Amp: ${EqualizerCurveMath.formatGainDb(preamp)} dB")
        normalized.forEachIndexed { index, band ->
            lines.add(
                "Band $index: ${band.freqHz} Hz, " +
                    "Q ${EqualizerCurveMath.formatQ(band.q)}, " +
                    "Gain ${EqualizerCurveMath.formatGainDb(band.gainDb)} dB, " +
                    typeLabel(band.type)
            )
        }
        return lines.joinToString("\n")
    }

    // 解析失败（没有任何可识别频段，或内容异常）返回 null，不把异常抛到 UI 层
    fun parse(raw: String): EqImportedProfile? {
        if (raw.isBlank()) return null
        return try {
            var name = ""
            val bands = mutableListOf<EqualizerBand>()
            raw.lines().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEach
                val colon = line.indexOf(':').let { if (it >= 0) it else line.indexOf('：') }
                val label = if (colon >= 0) line.substring(0, colon).trim() else line
                val value = if (colon >= 0) line.substring(colon + 1).trim() else ""
                when {
                    label.equals("Name", true) || label.equals("名称", true) || label.equals("名字", true) -> name = value
                    label.startsWith("Pre Amp", true) || label.startsWith("前级", true) -> Unit
                    // 兼容 Band N:、Filter N: 等外部格式
                    else -> parseBandLine(line)?.let { bands.add(it) }
                }
            }
            if (bands.isEmpty()) return null
            EqImportedProfile(name.trim(), normalizeBandList(bands), rawCount = bands.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseBandLine(line: String): EqualizerBand? {
        // 显式关闭的频段不导入
        if (line.contains(" OFF", ignoreCase = true) || line.startsWith("OFF", ignoreCase = true)) return null
        val freq = freqRegex.find(line)?.groupValues?.getOrNull(1)
            ?.let { EqualizerCurveMath.parseFrequencyInput(it) } ?: return null
        // 缺 Q 时按类型取默认值，所以先解析类型
        val type = parseType(line)
        val q = qRegex.find(line)?.groupValues?.getOrNull(1)
            ?.let { EqualizerCurveMath.parseQInput(it) } ?: EqualizerBands.defaultQForType(type)
        val gain = gainRegex.find(line)?.groupValues?.getOrNull(1)
            ?.let { EqualizerCurveMath.parseGainInput(it) } ?: return null
        return EqualizerBand(
            type = type,
            freqHz = freq,
            gainDb = gain,
            q = q
        )
    }

    private fun parseType(line: String): EqualizerBandType = when {
        highShelfRegex.containsMatchIn(line) -> EqualizerBandType.HIGH_SHELF
        lowShelfRegex.containsMatchIn(line) -> EqualizerBandType.LOW_SHELF
        else -> EqualizerBandType.PEAKING
    }

    private fun typeLabel(type: EqualizerBandType): String = when (type) {
        EqualizerBandType.LOW_SHELF -> "Low Shelf"
        EqualizerBandType.PEAKING -> "Peaking"
        EqualizerBandType.HIGH_SHELF -> "High Shelf"
    }
}
