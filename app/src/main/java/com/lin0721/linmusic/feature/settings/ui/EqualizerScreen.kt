package com.lin0721.linmusic.feature.settings.ui

import android.content.ActivityNotFoundException
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.i18n.strings.PlayerAudioStrings
import com.lin0721.linmusic.core.player.SystemAudioEffectHelper
import com.lin0721.linmusic.core.player.equalizer.EqImportedProfile
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreset
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.ui.AnimatedChipLabel
import com.lin0721.linmusic.core.player.equalizer.ui.EqualizerCurveEditor
import com.lin0721.linmusic.core.player.equalizer.ui.presetChipKey
import com.lin0721.linmusic.core.player.equalizer.ui.revealItem
import com.lin0721.linmusic.core.ui.components.MelodiaSwitch
import com.lin0721.linmusic.core.ui.components.MelodiaTextButton
import com.lin0721.linmusic.core.ui.components.PlaceholderTextField
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import org.koin.androidx.compose.koinViewModel

private data class PresetChipEntry(
    val id: String,
    val label: String,
    val isCustomMarker: Boolean = false,
    val preset: EqualizerPreset? = null
)

@Composable
fun EqualizerSettingsView(
    viewModel: EqualizerViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val audio = S.player.audio
    val colorScheme = MaterialTheme.colorScheme

    var showDeviceProfilesDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showFolderDialog by remember { mutableStateOf(false) }
    var renamingPreset by remember { mutableStateOf<EqualizerPreset?>(null) }
    var deletingPreset by remember { mutableStateOf<EqualizerPreset?>(null) }
    val clipboard = LocalClipboardManager.current

    val systemAudioEffectAvailable = remember(context) {
        SystemAudioEffectHelper.isSystemAudioEffectAvailable(context)
    }

    val builtinPresets = remember(audio) { EqualizerPresets.builtins() }
    // 自定义预设平铺在前，内置预设排在其后；被收纳的预设不进入平铺行，统一收进文件夹
    val chipEntries = remember(state.presetId, builtinPresets, state.customPresets, state.hiddenPresetIds, state.pinnedPresetIds, audio) {
        // 被收纳的内置预设默认不进入平铺行；但当前正在使用的内置预设必须保留一个 chip，
        // 否则选中态会随收纳一起消失，用户无法辨认当前选的是哪一个。
        val selectedBuiltin = builtinPresets.firstOrNull { it.id == state.presetId }
        val visibleBuiltins = builtinPresets
            .filter { it.id in state.pinnedPresetIds }
            .let { list ->
                if (selectedBuiltin != null && list.none { it.id == selectedBuiltin.id }) list + selectedBuiltin else list
            }
        val selectedCustom = state.customPresets.firstOrNull { it.id == state.presetId }
        // 与内置预设同一规则：当前正在用的自定义预设即使被收纳也要保留 chip，否则选中态会随收纳一起消失
        val visibleCustoms = state.customPresets
            .filter { it.id !in state.hiddenPresetIds }
            .let { list ->
                if (selectedCustom != null && list.none { it.id == selectedCustom.id }) {
                    list + selectedCustom
                } else {
                    list
                }
            }
        buildList {
            visibleCustoms.forEach { preset ->
                add(PresetChipEntry(id = preset.id, label = preset.name, preset = preset))
            }
            visibleBuiltins.forEach { preset ->
                add(PresetChipEntry(id = preset.id, label = preset.name, preset = preset))
            }
            // 放在末尾，出现或消失时不挤动前面的预设
            if (state.presetId == EqualizerPresets.CUSTOM_ID) {
                add(
                    PresetChipEntry(
                        id = EqualizerPresets.CUSTOM_ID,
                        label = audio.eqPresetCustom,
                        isCustomMarker = true
                    )
                )
            }
        }
    }

    val selectedUserPreset = state.customPresets.firstOrNull { it.id == state.presetId }?.takeIf { state.enabled }

    val chipListState = rememberLazyListState()
    LaunchedEffect(state.presetId, chipEntries.size) {
        chipListState.revealItem(chipEntries.indexOfFirst { it.id == state.presetId })
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = MelodiaSpacing.md,
            end = MelodiaSpacing.md,
            top = MelodiaSpacing.sm,
            bottom = LocalBottomOverlayInset.current + MelodiaSpacing.lg
        ),
        verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.md)
    ) {
        // 顶部总开关
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = audio.eqTitle,
                    color = colorScheme.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                MelodiaSwitch(
                    checked = state.enabled,
                    onCheckedChange = viewModel::setEnabled
                )
            }
        }

        // 当前设备与设备配置管理入口
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = audio.eqCurrentDeviceLabel,
                            color = colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                        Text(
                            text = state.activeDeviceName ?: audio.eqDefaultDeviceName,
                            color = colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    MelodiaTextButton(onClick = { showDeviceProfilesDialog = true }) {
                        Text(audio.eqManageDevices)
                    }
                }
            }
        }

        // USB 独占输出提示
        if (state.isUsbExclusive) {
            item {
                Text(
                    text = audio.eqUsbExclusiveHint,
                    color = colorScheme.tertiary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        // 交互式频响曲线控件
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth()
            ) {
                EqualizerCurveEditor(
                    bands = state.bands,
                    enabled = state.enabled,
                    curveColor = colorScheme.primary,
                    gridColor = colorScheme.outlineVariant,
                    zeroLineColor = colorScheme.outline,
                    labelColor = colorScheme.onSurfaceVariant,
                    knobFillColor = colorScheme.surface,
                    valueTextColor = colorScheme.onSurface,
                    onDragGain = viewModel::onDragGain,
                    onDragEnd = viewModel::onDragEnd,
                    onGainInput = viewModel::setBandGain,
                    onFrequencyInput = viewModel::setBandFrequency,
                    onQInput = viewModel::setBandQ,
                    onTypeInput = viewModel::setBandType,
                    onAddBand = viewModel::addBand,
                    onRemoveBand = viewModel::removeBand,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                )
            }
        }

        // 预设 Chip 横向滚动
        item {
            LazyRow(
                state = chipListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (state.enabled) 1f else 0.45f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(chipEntries, key = { _, item -> presetChipKey(item.id, state.chipHandoffPresetId) }) { _, entry ->
                    FilterChip(
                        selected = entry.id == state.presetId,
                        onClick = { if (!entry.isCustomMarker) viewModel.applyPreset(entry.id) },
                        enabled = state.enabled,
                        label = { AnimatedChipLabel(entry.label) { Text(it, fontSize = 13.sp) } },
                        modifier = Modifier.animateItem()
                    )
                }
                item(key = "preset_folder_action") {
                    AssistChip(
                        onClick = { showFolderDialog = true },
                        enabled = state.enabled,
                        label = { Text(audio.eqPresetFolderAction, fontSize = 13.sp) },
                        leadingIcon = { Icon(MelodiaIcons.Library, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.animateItem()
                    )
                }
                item(key = "save_preset_action") {
                    AssistChip(
                        onClick = { showSaveDialog = true },
                        enabled = state.enabled,
                        label = { Text(audio.eqSaveAsPreset, fontSize = 13.sp) },
                        leadingIcon = { Icon(MelodiaIcons.Plus, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.animateItem()
                    )
                }
                item(key = "export_action") {
                    AssistChip(
                        onClick = {
                            clipboard.setText(AnnotatedString(viewModel.exportProfileText()))
                            ToastManager.showToast(audio.eqExportCopied)
                        },
                        enabled = state.enabled,
                        label = { Text(audio.eqExportAction, fontSize = 13.sp) },
                        modifier = Modifier.animateItem()
                    )
                }
                item(key = "import_action") {
                    AssistChip(
                        onClick = { showImportDialog = true },
                        enabled = state.enabled,
                        label = { Text(audio.eqImportAction, fontSize = 13.sp) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }

        // 自动前级与恢复平直
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = audio.eqAutoPreamp(EqualizerCurveMath.formatGainDb(state.preampDb)),
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // FilterChip 不支持长按，自定义预设的管理放在选中后的操作按钮里
                    AnimatedVisibility(visible = selectedUserPreset != null, enter = fadeIn(), exit = fadeOut()) {
                        Row {
                            MelodiaTextButton(onClick = { renamingPreset = selectedUserPreset }) {
                                Text(audio.eqRenameAction)
                            }
                            MelodiaTextButton(onClick = { deletingPreset = selectedUserPreset }) {
                                Text(audio.eqDeleteAction, color = colorScheme.error)
                            }
                        }
                    }
                    MelodiaTextButton(
                        onClick = viewModel::resetFlat,
                        enabled = state.enabled
                    ) {
                        Text(audio.eqResetFlat)
                    }
                }
            }
        }

        // 系统音效入口（仅 Android 且系统可用时显示）
        if (systemAudioEffectAvailable) {
            item {
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsRow(
                    title = audio.eqSystemAudioEffectTitle,
                    subtitle = if (state.isUsbExclusive) {
                        audio.eqSystemAudioEffectUsbHint
                    } else {
                        audio.eqSystemAudioEffectSubtitle
                    },
                    onClick = {
                        val intent = SystemAudioEffectHelper.buildSystemAudioEffectIntent(
                            packageName = context.packageName
                        )
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            ToastManager.showToast(audio.eqSystemAudioEffectUnavailable)
                        }
                    }
                )
            }
        }
    }

    if (showDeviceProfilesDialog) {
        DeviceProfilesDialog(
            profiles = state.savedDeviceProfiles,
            activeDeviceKey = state.activeDeviceKey,
            activeDeviceName = state.activeDeviceName,
            customPresets = state.customPresets,
            onClear = viewModel::clearDeviceProfile,
            onDismiss = { showDeviceProfilesDialog = false }
        )
    }

    if (showFolderDialog) {
        PresetFolderDialog(
            builtinPresets = builtinPresets,
            customPresets = state.customPresets,
            hiddenIds = state.hiddenPresetIds,
            pinnedIds = state.pinnedPresetIds,
            onToggleHidden = { preset, hidden -> viewModel.setPresetHidden(preset, hidden) },
            onApply = { preset ->
                viewModel.applyPreset(preset.id)
                showFolderDialog = false
            },
            onDismiss = { showFolderDialog = false }
        )
    }

    if (showSaveDialog) {
        PresetNameDialog(
            title = audio.eqSavePresetTitle,
            initialName = "",
            placeholder = audio.eqPresetNameHint,
            confirmLabel = audio.eqSavePresetAction,
            cancelLabel = audio.eqCancelAction,
            onConfirm = { name ->
                viewModel.saveCustomPreset(name)
                showSaveDialog = false
            },
            onDismiss = { showSaveDialog = false }
        )
    }

    if (showImportDialog) {
        ImportProfileDialog(
            clipboardText = clipboard.getText()?.text.orEmpty(),
            existingNames = state.customPresets.map { it.name.trim() },
            onParse = { raw -> viewModel.parseImport(raw) },
            onApply = { name, bands ->
                viewModel.applyImportedProfile(name, bands) { ok ->
                    ToastManager.showToast(if (ok) audio.eqImportSuccess else audio.eqImportFailed)
                    if (ok) showImportDialog = false
                }
            },
            onDismiss = { showImportDialog = false }
        )
    }

    renamingPreset?.let { target ->
        PresetNameDialog(
            title = audio.eqRenamePresetTitle,
            initialName = target.name,
            placeholder = audio.eqPresetNameHint,
            confirmLabel = audio.eqConfirmAction,
            cancelLabel = audio.eqCancelAction,
            onConfirm = { newName ->
                viewModel.renameCustomPreset(target.id, newName)
                renamingPreset = null
            },
            onDismiss = { renamingPreset = null }
        )
    }

    deletingPreset?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingPreset = null },
            title = { Text(audio.eqDeletePresetTitle, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
            text = { Text(audio.eqDeletePresetConfirm(target.name), color = colorScheme.onSurfaceVariant, fontSize = 14.sp) },
            confirmButton = {
                MelodiaTextButton(
                    onClick = {
                        viewModel.deleteCustomPreset(target.id)
                        deletingPreset = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.error)
                ) {
                    Text(audio.eqDeleteAction, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                MelodiaTextButton(onClick = { deletingPreset = null }) {
                    Text(audio.eqCancelAction, color = colorScheme.onSurface)
                }
            },
            containerColor = colorScheme.surface,
            shape = MaterialTheme.shapes.medium
        )
    }
}

@Composable
private fun DeviceProfilesDialog(
    profiles: Map<String, com.lin0721.linmusic.core.player.equalizer.EqualizerProfile>,
    activeDeviceKey: String?,
    activeDeviceName: String?,
    customPresets: List<EqualizerPreset>,
    onClear: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val audio = S.player.audio
    val colorScheme = MaterialTheme.colorScheme
    val entries = profiles.entries.toList()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(audio.eqManageDevicesTitle, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
        text = {
            if (entries.isEmpty()) {
                Text(
                    text = audio.eqManageDevicesEmpty,
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    entries.forEach { (key, profile) ->
                        val title = if (key == activeDeviceKey && !activeDeviceName.isNullOrBlank()) {
                            "$activeDeviceName ($key)"
                        } else {
                            key
                        }
                        val presetName = EqualizerPresets.displayName(profile.presetId, customPresets)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = title,
                                    color = colorScheme.onSurface,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = presetName,
                                    color = colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp
                                )
                            }
                            MelodiaTextButton(
                                onClick = { onClear(key) },
                                colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.error)
                            ) {
                                Text(audio.eqClearDeviceProfile)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MelodiaTextButton(onClick = onDismiss) {
                Text(audio.eqCloseAction, color = colorScheme.onSurface)
            }
        },
        containerColor = colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    )
}

@Composable
private fun PresetNameDialog(
    title: String,
    initialName: String,
    placeholder: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    val trimmed = text.trim()
    val colorScheme = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
        text = {
            PlaceholderTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = placeholder
            )
        },
        confirmButton = {
            MelodiaTextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.primary)
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            MelodiaTextButton(onClick = onDismiss) {
                Text(cancelLabel, color = colorScheme.onSurface)
            }
        },
        containerColor = colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    )
}

@Composable
private fun PresetFolderDialog(
    builtinPresets: List<EqualizerPreset>,
    customPresets: List<EqualizerPreset>,
    hiddenIds: Set<String>,
    pinnedIds: Set<String>,
    onToggleHidden: (EqualizerPreset, Boolean) -> Unit,
    onApply: (EqualizerPreset) -> Unit,
    onDismiss: () -> Unit
) {
    val audio = S.player.audio
    val colorScheme = MaterialTheme.colorScheme

    fun isHidden(preset: EqualizerPreset): Boolean =
        if (preset.builtin) preset.id !in pinnedIds else preset.id in hiddenIds

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(audio.eqPresetFolderTitle, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (customPresets.isNotEmpty()) {
                    Text(audio.eqPresetCustomGroup, color = colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    customPresets.forEach { preset ->
                        FolderPresetRow(
                            preset = preset,
                            hidden = isHidden(preset),
                            hideLabel = audio.eqPresetHide,
                            unhideLabel = audio.eqPresetUnhide,
                            applyLabel = audio.eqConfirmAction,
                            onToggleHidden = { onToggleHidden(preset, it) },
                            onApply = { onApply(preset) }
                        )
                    }
                }
                if (builtinPresets.isNotEmpty()) {
                    Text(audio.eqPresetBuiltinGroup, color = colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    builtinPresets.forEach { preset ->
                        FolderPresetRow(
                            preset = preset,
                            hidden = isHidden(preset),
                            hideLabel = audio.eqPresetHide,
                            unhideLabel = audio.eqPresetUnhide,
                            applyLabel = audio.eqConfirmAction,
                            onToggleHidden = { onToggleHidden(preset, it) },
                            onApply = { onApply(preset) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            MelodiaTextButton(onClick = onDismiss) {
                Text(audio.eqCloseAction, color = colorScheme.onSurface)
            }
        },
        containerColor = colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    )
}

@Composable
private fun FolderPresetRow(
    preset: EqualizerPreset,
    hidden: Boolean,
    hideLabel: String,
    unhideLabel: String,
    applyLabel: String,
    onToggleHidden: (Boolean) -> Unit,
    onApply: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = preset.name,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        MelodiaTextButton(onClick = { onToggleHidden(!hidden) }) {
            Text(if (hidden) unhideLabel else hideLabel, fontSize = 12.sp)
        }
        MelodiaTextButton(onClick = onApply) {
            Text(applyLabel, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ImportProfileDialog(
    clipboardText: String,
    existingNames: List<String>,
    onParse: (String) -> EqImportedProfile?,
    onApply: (String, List<EqualizerBand>) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(clipboardText) }
    var preview by remember { mutableStateOf<EqImportedProfile?>(null) }
    var name by remember { mutableStateOf("") }
    var bands by remember { mutableStateOf<List<EqualizerBand>>(emptyList()) }
    var parseError by remember { mutableStateOf(false) }
    var expandedBand by remember { mutableStateOf<Int?>(null) }
    var overwritePending by remember { mutableStateOf(false) }
    val audio = S.player.audio
    val colorScheme = MaterialTheme.colorScheme
    val trimmedName = name.trim()
    val isDuplicate = trimmedName.isNotEmpty() && trimmedName in existingNames

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (preview == null) audio.eqImportTitle else audio.eqImportPreviewTitle,
                color = colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (preview == null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaceholderTextField(
                        value = text,
                        onValueChange = { text = it; parseError = false },
                        placeholder = audio.eqImportHint,
                        singleLine = false,
                        minLines = 8,
                        modifier = Modifier.heightIn(max = 320.dp)
                    )
                    if (parseError) {
                        Text(audio.eqImportParseFailed, color = colorScheme.error, fontSize = 12.sp)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlaceholderTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = audio.eqImportNameLabel,
                        singleLine = true
                    )
                    if (preview != null && preview!!.rawCount > EqualizerBands.MAX_BAND_COUNT) {
                        Text(
                            text = audio.eqImportTruncatedNote(preview!!.rawCount, EqualizerBands.MAX_BAND_COUNT),
                            color = colorScheme.tertiary,
                            fontSize = 12.sp
                        )
                    }
                    bands.forEachIndexed { index, band ->
                        val expanded = expandedBand == index
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = bandSummary(band, bandTypeLabel(band.type, audio)),
                                    color = colorScheme.onSurface,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                MelodiaTextButton(onClick = { expandedBand = if (expanded) null else index }) {
                                    Text(if (expanded) audio.eqCloseAction else audio.eqEditAction, fontSize = 12.sp)
                                }
                            }
                            if (expanded) {
                                BandEditor(
                                    band = band,
                                    onChange = { updated ->
                                        bands = bands.mapIndexed { j, b -> if (j == index) updated else b }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (preview == null) {
                MelodiaTextButton(
                    onClick = {
                        val parsed = runCatching { onParse(text.trim()) }.getOrNull()
                        if (parsed != null) {
                            preview = parsed
                            name = parsed.name
                            bands = parsed.bands
                            parseError = false
                            expandedBand = null
                        } else {
                            parseError = true
                        }
                    },
                    enabled = text.isNotBlank(),
                    colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.primary)
                ) {
                    Text(audio.eqImportParseAction, fontWeight = FontWeight.Bold)
                }
            } else {
                MelodiaTextButton(
                    onClick = {
                        if (isDuplicate) overwritePending = true else onApply(name, bands)
                    },
                    enabled = bands.isNotEmpty(),
                    colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.primary)
                ) {
                    Text(audio.eqImportPreviewApply, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (preview != null) {
                    MelodiaTextButton(onClick = { preview = null }) {
                        Text(audio.eqCancelAction, color = colorScheme.onSurface)
                    }
                }
                MelodiaTextButton(onClick = onDismiss) {
                    Text(
                        if (preview == null) audio.eqCloseAction else audio.eqImportPreviewIgnore,
                        color = colorScheme.onSurface
                    )
                }
            }
        },
        containerColor = colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    )

    if (overwritePending) {
        AlertDialog(
            onDismissRequest = { overwritePending = false },
            title = { Text(audio.eqImportTitle, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
            text = { Text(audio.eqImportOverwriteConfirm(trimmedName), color = colorScheme.onSurfaceVariant, fontSize = 14.sp) },
            confirmButton = {
                MelodiaTextButton(
                    onClick = {
                        overwritePending = false
                        onApply(name, bands)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.primary)
                ) {
                    Text(audio.eqConfirmAction, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                MelodiaTextButton(onClick = { overwritePending = false }) {
                    Text(audio.eqCancelAction, color = colorScheme.onSurface)
                }
            },
            containerColor = colorScheme.surface,
            shape = MaterialTheme.shapes.medium
        )
    }
}

@Composable
private fun BandEditor(
    band: EqualizerBand,
    onChange: (EqualizerBand) -> Unit
) {
    val audio = S.player.audio
    // 文本状态不绑定取值做 key：逐字输入时若父组件回写会把输入框重置为格式化值，
    // 导致无法连续输入；失焦/外部切换类型时再由格式化值覆盖。
    var freqText by remember { mutableStateOf(EqualizerCurveMath.formatFrequencyHz(band.freqHz)) }
    var qText by remember { mutableStateOf(EqualizerCurveMath.formatQ(band.q)) }
    var gainText by remember { mutableStateOf(EqualizerCurveMath.formatGainDb(band.gainDb)) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlaceholderTextField(
                value = freqText,
                onValueChange = {
                    freqText = it
                    EqualizerCurveMath.parseFrequencyInput(it)?.let { f -> onChange(band.copy(freqHz = f)) }
                },
                placeholder = audio.eqPlaceholderHz,
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            PlaceholderTextField(
                value = qText,
                onValueChange = {
                    qText = it
                    EqualizerCurveMath.parseQInput(it)?.let { q -> onChange(band.copy(q = q)) }
                },
                placeholder = audio.eqPlaceholderQ,
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            PlaceholderTextField(
                value = gainText,
                onValueChange = {
                    gainText = it
                    EqualizerCurveMath.parseGainInput(it)?.let { g -> onChange(band.copy(gainDb = g)) }
                },
                placeholder = audio.eqPlaceholderDb,
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EqualizerBandType.entries.forEach { type ->
                FilterChip(
                    selected = band.type == type,
                    onClick = { onChange(band.copy(type = type)) },
                    label = { Text(bandTypeLabel(type, audio), fontSize = 12.sp) }
                )
            }
        }
    }
}

private fun bandSummary(band: EqualizerBand, typeLabel: String): String {
    val freq = EqualizerCurveMath.formatFrequencyHz(band.freqHz)
    val q = EqualizerCurveMath.formatQ(band.q)
    val gain = EqualizerCurveMath.formatGainDb(band.gainDb)
    return "$typeLabel · $freq Hz · Q $q · $gain dB"
}

private fun bandTypeLabel(type: EqualizerBandType, audio: PlayerAudioStrings): String = when (type) {
    EqualizerBandType.LOW_SHELF -> audio.eqBandTypeLowShelf
    EqualizerBandType.PEAKING -> audio.eqBandTypePeaking
    EqualizerBandType.HIGH_SHELF -> audio.eqBandTypeHighShelf
}
