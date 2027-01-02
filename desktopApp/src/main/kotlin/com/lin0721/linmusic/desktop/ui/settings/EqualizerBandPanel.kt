package com.lin0721.linmusic.desktop.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.ui.EqualizerEditorState
import com.lin0721.linmusic.core.player.equalizer.ui.revealItem
import com.lin0721.linmusic.core.ui.icons.Delete
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.desktop.ui.player.PlayerSlider
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.settings.ui.EqualizerBandField
import com.lin0721.linmusic.feature.settings.ui.EqualizerViewModel

// 选中段的参数面板：选段、滤波类型与删除一行，三个参数并排各带一根滑杆
@Composable
internal fun EqualizerBandPanel(
    editor: EqualizerEditorState,
    enabled: Boolean,
    viewModel: EqualizerViewModel,
    modifier: Modifier = Modifier
) {
    val audio = S.player.audio
    val index = editor.selectedIndex
    val band = editor.selectedBand
    var editingField by remember { mutableStateOf<EqualizerBandField?>(null) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 鼠标操作不需要触控最小尺寸，去掉后一行放得下
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val chipListState = rememberLazyListState()
                val chipColors = equalizerChipColors()
                LaunchedEffect(index, editor.bands.size) {
                    // 选中末段时连同后面的添加按钮一起露出
                    chipListState.revealItem(if (index == editor.bands.lastIndex) index + 1 else index)
                }
                LazyRow(
                    state = chipListState,
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(editor.bands.size) { bandIndex ->
                        val description = audio.eqBandLabel(bandIndex)
                        FilterChip(
                            selected = bandIndex == index,
                            onClick = { editor.select(bandIndex) },
                            enabled = enabled,
                            label = { Text("${bandIndex + 1}", fontSize = 12.sp) },
                            shape = CircleShape,
                            colors = chipColors,
                            border = null,
                            modifier = Modifier
                                .semantics { contentDescription = description }
                                .pointerHoverIcon(PointerIcon.Hand)
                        )
                    }
                    item {
                        FilterChip(
                            selected = false,
                            onClick = {
                                editor.selectNextAdded()
                                viewModel.addBand()
                            },
                            enabled = enabled && editor.canAdd,
                            label = { Icon(MelodiaIcons.Plus, contentDescription = audio.eqAddBand, modifier = Modifier.size(14.dp)) },
                            shape = CircleShape,
                            colors = chipColors,
                            border = null,
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)
                        )
                    }
                }

                val typeColors = equalizerChipColors(
                    selectedContainerColor = DesktopColors.SurfaceLight,
                    selectedLabelColor = DesktopColors.TextPrimary
                )
                EqualizerBandType.entries.forEach { type ->
                    FilterChip(
                        selected = band.type == type,
                        onClick = { viewModel.setBandType(index, type) },
                        enabled = enabled,
                        label = {
                            Text(
                                text = when (type) {
                                    EqualizerBandType.LOW_SHELF -> audio.eqBandTypeLowShelf
                                    EqualizerBandType.PEAKING -> audio.eqBandTypePeaking
                                    EqualizerBandType.HIGH_SHELF -> audio.eqBandTypeHighShelf
                                },
                                fontSize = 12.sp
                            )
                        },
                        shape = CircleShape,
                        colors = typeColors,
                        border = null,
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)
                    )
                }
                IconButton(
                    onClick = { viewModel.removeBand(index) },
                    enabled = enabled && editor.canRemove,
                    modifier = Modifier.size(32.dp).pointerHoverIcon(PointerIcon.Hand),
                    colors = IconButtonDefaults.iconButtonColors(
                        contentColor = DesktopColors.TextGray,
                        disabledContentColor = DesktopColors.TextGray.copy(alpha = 0.35f)
                    )
                ) {
                    Icon(MelodiaIcons.Delete, contentDescription = audio.eqRemoveBand, modifier = Modifier.size(18.dp))
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            EqualizerBandField.entries.forEach { field ->
                FieldColumn(
                    label = field.label(audio),
                    value = field.valueText(band),
                    unit = field.unit,
                    ratio = field.ratio(band),
                    enabled = enabled,
                    onValueChange = { field.slide(it, editor, viewModel) },
                    onValueChangeFinished = { field.finishSlide(editor, viewModel) },
                    onEdit = { editingField = field },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    editingField?.let { field ->
        EqualizerInputDialog(
            title = field.label(audio),
            initialText = field.inputText(band),
            placeholder = field.unit,
            confirmLabel = audio.eqConfirmAction,
            cancelLabel = audio.eqCancelAction,
            isValid = field::isValid,
            onConfirm = {
                field.commitText(it, editor, viewModel)
                editingField = null
            },
            onDismiss = { editingField = null }
        )
    }
}

@Composable
private fun FieldColumn(
    label: String,
    value: String,
    unit: String,
    ratio: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentAlpha = if (enabled) 1f else 0.45f
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (unit.isEmpty()) label else "$label $unit",
                color = DesktopColors.TextGray.copy(alpha = contentAlpha),
                fontSize = 12.sp
            )
            Text(
                text = value,
                color = DesktopColors.TextPrimary.copy(alpha = contentAlpha),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(enabled = enabled, onClick = onEdit)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        PlayerSlider(
            value = ratio,
            onValueChange = onValueChange,
            enabled = enabled,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
