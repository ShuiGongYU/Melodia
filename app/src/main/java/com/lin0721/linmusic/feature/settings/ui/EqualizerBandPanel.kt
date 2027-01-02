package com.lin0721.linmusic.feature.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.ui.EqualizerEditorState
import com.lin0721.linmusic.core.player.equalizer.ui.revealItem
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.icons.Delete
import com.lin0721.linmusic.core.ui.icons.Edit
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing

// 无描边实底药丸，与 FilterChipsRow 的配色一致
@Composable
internal fun equalizerPillColors(
    selectedContainerColor: Color = MelodiaColors.Accent,
    selectedContentColor: Color = MelodiaColors.OnAccent
) = FilterChipDefaults.filterChipColors(
    containerColor = MelodiaColors.Overlay.copy(alpha = 0.1f),
    labelColor = MelodiaColors.PillContent,
    iconColor = MelodiaColors.PillContent,
    disabledContainerColor = MelodiaColors.Overlay.copy(alpha = 0.06f),
    disabledSelectedContainerColor = MelodiaColors.Overlay.copy(alpha = 0.16f),
    selectedContainerColor = selectedContainerColor,
    selectedLabelColor = selectedContentColor
)

// 选中段的参数面板：选段与增删、滤波类型、三个数值格共用一根滑杆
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
    var activeField by remember { mutableStateOf(EqualizerBandField.GAIN) }
    var editing by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)) {
        val chipListState = rememberLazyListState()
        val chipColors = equalizerPillColors(
            selectedContainerColor = MelodiaColors.TextPrimary,
            selectedContentColor = MelodiaColors.Background
        )
        LaunchedEffect(index, editor.bands.size) {
            // 选中末段时连同后面的添加按钮一起露出
            chipListState.revealItem(if (index == editor.bands.lastIndex) index + 1 else index)
        }
        LazyRow(
            state = chipListState,
            contentPadding = PaddingValues(horizontal = MelodiaSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            items(editor.bands.size) { bandIndex ->
                val description = audio.eqBandLabel(bandIndex)
                FilterChip(
                    selected = bandIndex == index,
                    onClick = { editor.select(bandIndex) },
                    enabled = enabled,
                    label = {
                        Text(
                            text = "${bandIndex + 1}",
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(min = 16.dp)
                        )
                    },
                    shape = CircleShape,
                    colors = chipColors,
                    border = null,
                    modifier = Modifier.semantics { contentDescription = description }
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
                    label = { Icon(MelodiaIcons.Plus, contentDescription = audio.eqAddBand, modifier = Modifier.size(16.dp)) },
                    shape = CircleShape,
                    colors = chipColors,
                    border = null
                )
            }
        }

        Row(
            modifier = Modifier.padding(start = MelodiaSpacing.md, end = MelodiaSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BandTypeSelector(
                selected = band.type,
                enabled = enabled,
                onSelect = { viewModel.setBandType(index, it) },
                modifier = Modifier.weight(1f)
            )
            MelodiaIconButton(onClick = { viewModel.removeBand(index) }, enabled = enabled && editor.canRemove) {
                Icon(MelodiaIcons.Delete, contentDescription = audio.eqRemoveBand, modifier = Modifier.size(20.dp))
            }
        }

        Row(
            modifier = Modifier.padding(horizontal = MelodiaSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            EqualizerBandField.entries.forEach { field ->
                ValueTile(
                    label = field.label(audio),
                    value = field.valueText(band),
                    unit = field.unit,
                    selected = field == activeField,
                    enabled = enabled,
                    // 再点一次选中的格子可直接输入数值
                    onClick = { if (field == activeField) editing = true else activeField = field },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        ThinSlider(
            value = activeField.ratio(band),
            enabled = enabled,
            onValueChange = { activeField.slide(it, editor, viewModel) },
            onValueChangeFinished = { activeField.finishSlide(editor, viewModel) },
            modifier = Modifier.padding(horizontal = MelodiaSpacing.md)
        )
    }

    if (editing) {
        EqualizerInputDialog(
            title = activeField.label(audio),
            initialText = activeField.inputText(band),
            placeholder = activeField.unit,
            confirmLabel = audio.eqConfirmAction,
            cancelLabel = audio.eqCancelAction,
            isValid = activeField::isValid,
            // 频率可输入 1.2k，增益可为负，纯数字键盘打不出来
            keyboardOptions = KeyboardOptions(
                keyboardType = if (activeField == EqualizerBandField.Q) KeyboardType.Decimal else KeyboardType.Ascii
            ),
            onConfirm = {
                activeField.commitText(it, editor, viewModel)
                editing = false
            },
            onDismiss = { editing = false }
        )
    }
}

@Composable
private fun BandTypeSelector(
    selected: EqualizerBandType,
    enabled: Boolean,
    onSelect: (EqualizerBandType) -> Unit,
    modifier: Modifier = Modifier
) {
    val audio = S.player.audio
    val colors = SegmentedButtonDefaults.colors(
        activeContainerColor = MelodiaColors.Overlay.copy(alpha = 0.2f),
        activeContentColor = MelodiaColors.TextPrimary,
        activeBorderColor = Color.Transparent,
        inactiveContainerColor = MelodiaColors.Overlay.copy(alpha = 0.08f),
        inactiveContentColor = MelodiaColors.TextSecondary,
        inactiveBorderColor = Color.Transparent,
        disabledActiveContainerColor = MelodiaColors.Overlay.copy(alpha = 0.12f),
        disabledActiveContentColor = MelodiaColors.TextDisabled,
        disabledActiveBorderColor = Color.Transparent,
        disabledInactiveContainerColor = MelodiaColors.Overlay.copy(alpha = 0.04f),
        disabledInactiveContentColor = MelodiaColors.TextDisabled,
        disabledInactiveBorderColor = Color.Transparent
    )
    // 半透明底色叠在一起会露出竖线
    SingleChoiceSegmentedButtonRow(modifier = modifier, space = 0.dp) {
        EqualizerBandType.entries.forEachIndexed { typeIndex, type ->
            SegmentedButton(
                selected = selected == type,
                onClick = { onSelect(type) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = typeIndex, count = EqualizerBandType.entries.size),
                colors = colors,
                icon = {}
            ) {
                Text(bandTypeLabel(type, audio), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ValueTile(
    label: String,
    value: String,
    unit: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MelodiaColors.Overlay.copy(alpha = 0.12f) else Color.Transparent,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = MelodiaSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.xxs)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (unit.isEmpty()) label else "$label $unit",
                    color = if (enabled) MelodiaColors.TextSecondary else MelodiaColors.TextDisabled,
                    fontSize = 12.sp,
                    maxLines = 1
                )
                if (selected) {
                    Icon(
                        MelodiaIcons.Edit,
                        contentDescription = null,
                        tint = if (enabled) MelodiaColors.TextSecondary else MelodiaColors.TextDisabled,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            Text(
                text = value,
                color = when {
                    !enabled -> MelodiaColors.TextDisabled
                    selected -> MelodiaColors.TextPrimary
                    else -> MelodiaColors.TextSecondary
                },
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThinSlider(
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fraction = value.coerceIn(0f, 1f)
    Slider(
        value = fraction,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(40.dp),
        thumb = {
            Box(
                Modifier
                    .size(18.dp)
                    .background(if (enabled) MelodiaColors.TextPrimary else MelodiaColors.TextDisabled, CircleShape)
            )
        },
        track = {
            Box(Modifier.fillMaxWidth().height(4.dp).background(MelodiaColors.Overlay.copy(alpha = 0.14f), CircleShape)) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(4.dp)
                        .background(if (enabled) MelodiaColors.Accent else MelodiaColors.TextDisabled, CircleShape)
                )
            }
        }
    )
}
