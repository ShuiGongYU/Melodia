package com.lin0721.linmusic.core.player.equalizer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.bandsFromLegacy
import com.lin0721.linmusic.core.player.equalizer.normalizeBandList
import kotlinx.coroutines.delay

private const val DRAFT_TIMEOUT_MS = 320L

// 曲线与参数面板共用：选中段，以及选中段尚未落库的本地预览
@Stable
class EqualizerEditorState internal constructor(initialBands: List<EqualizerBand>) {
    private var savedBands by mutableStateOf(initialBands)
    private var selected by mutableIntStateOf(0)
    private var draft by mutableStateOf<EqualizerBand?>(null)
    private var adjusting by mutableStateOf(false)
    private var countBeforeAdd = -1

    val bands: List<EqualizerBand> by derivedStateOf {
        val preview = draft ?: return@derivedStateOf savedBands
        savedBands.mapIndexed { index, band -> if (index == selectedIndex) preview else band }
    }
    val selectedIndex: Int get() = selected.coerceIn(0, savedBands.lastIndex)
    val selectedBand: EqualizerBand get() = bands[selectedIndex]
    val canAdd: Boolean get() = savedBands.size < EqualizerBands.MAX_BAND_COUNT
    val canRemove: Boolean get() = savedBands.size > 1
    internal val hasDraft: Boolean get() = draft != null

    fun select(index: Int) {
        if (index == selectedIndex) return
        selected = index
        draft = null
    }

    // 拖动中的预览，结束时调 finish 等待落库
    fun preview(band: EqualizerBand) {
        adjusting = true
        draft = band
    }

    fun finish() {
        adjusting = false
    }

    // 新段落库后自动选中它
    fun selectNextAdded() {
        countBeforeAdd = savedBands.size
    }

    internal fun sync(bands: List<EqualizerBand>) {
        if (bands == savedBands) return
        if (bands.size != savedBands.size) {
            draft = null
            selected = if (countBeforeAdd in 0 until bands.size) bands.lastIndex else selected.coerceIn(0, bands.lastIndex)
            countBeforeAdd = -1
        }
        savedBands = bands
    }

    // 落库值与预览一致即释放；频率与其他段重合会被拒绝，超时后退回原值
    @Composable
    internal fun ReleaseDraftWhenSaved() {
        LaunchedEffect(savedBands, draft, adjusting) {
            if (adjusting || draft == null) return@LaunchedEffect
            if (draft != savedBands[selectedIndex]) delay(DRAFT_TIMEOUT_MS)
            draft = null
        }
    }
}

@Composable
fun rememberEqualizerEditorState(bands: List<EqualizerBand>): EqualizerEditorState {
    val normalized = remember(bands) {
        // 配置加载完成前可能是空列表
        normalizeBandList(bands).ifEmpty {
            bandsFromLegacy(EqualizerBands.FLAT_GAINS, EqualizerBands.FREQUENCIES_HZ, EqualizerBands.DEFAULT_QS)
        }
    }
    val state = remember { EqualizerEditorState(normalized) }
    state.sync(normalized)
    state.ReleaseDraftWhenSaved()
    return state
}
