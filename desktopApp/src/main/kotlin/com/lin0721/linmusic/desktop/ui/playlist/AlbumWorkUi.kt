package com.lin0721.linmusic.desktop.ui.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.ChevronRight
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MoreHoriz
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.icons.Queue
import com.lin0721.linmusic.desktop.ui.components.DesktopMenu
import com.lin0721.linmusic.desktop.ui.components.DesktopTooltip
import com.lin0721.linmusic.desktop.ui.components.HoverReveal
import com.lin0721.linmusic.desktop.ui.components.MenuItem
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.AlbumWorkListItem
import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo
import com.lin0721.linmusic.feature.playlist.domain.WorkCredit
import com.lin0721.linmusic.feature.playlist.domain.findAlbumWorkItemIndex

// 核对 songId，防止切歌期间残留上一首的作品信息
internal fun resolveTrackWork(work: TrackWorkInfo?, songId: Long?): TrackWorkInfo? =
    work?.takeIf { songId != null && it.songId == songId }

internal fun formatWorkPerformers(
    performers: List<WorkCredit>,
    roleLabel: (String) -> String
): String = performers.mapNotNull { credit ->
    val name = credit.name.trim()
    if (name.isEmpty()) return@mapNotNull null
    val role = roleLabel(credit.role.trim()).trim()
    if (role.isEmpty()) name else "$role $name"
}.joinToString(" · ")

internal fun formatPlayerBarWorkSubtitle(work: TrackWorkInfo): String {
    val composer = work.composer?.trim().orEmpty()
    return if (composer.isNotEmpty()) "${work.workName} · $composer" else work.workName
}

internal fun albumWorkLazyIndex(
    items: List<AlbumWorkListItem>,
    songId: Long,
    leadingItems: Int
): Int? {
    val index = findAlbumWorkItemIndex(items, songId)
    return if (index >= 0) leadingItems + index else null
}

@Composable
internal fun AlbumWorkHeader(
    work: AlbumWork,
    collapsed: Boolean,
    selectionActive: Boolean,
    onToggleCollapse: () -> Unit,
    onPlayWork: () -> Unit,
    onPlayWorkNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }

    val title = work.name?.takeIf { it.isNotBlank() } ?: work.composer.orEmpty()
    val composer = work.composer?.takeIf { !work.name.isNullOrBlank() && it.isNotBlank() }
    val playlistStrings = S.playlist
    val performersText = remember(work.performers, playlistStrings) {
        formatWorkPerformers(work.performers, playlistStrings::workRoleLabel)
    }
    val expandDesc = if (collapsed) S.common.expand else S.common.collapse

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .hoverable(hoverSource)
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onToggleCollapse)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(start = 12.dp, end = 4.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (composer != null) {
                    Text(
                        composer,
                        color = DesktopColors.TextGray,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (performersText.isNotEmpty()) {
                    Text(
                        performersText,
                        color = DesktopColors.TextGray,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                if (!selectionActive) {
                    val actionsRevealed = hovered || menuOpen
                    HoverReveal(revealed = actionsRevealed, reserveSpace = true) {
                        DesktopTooltip(S.playlist.playWorkDesc) {
                            IconButton(
                                onClick = onPlayWork,
                                enabled = actionsRevealed,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    MelodiaIcons.Play,
                                    S.playlist.playWorkDesc,
                                    tint = DesktopColors.TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    HoverReveal(revealed = actionsRevealed, reserveSpace = true) {
                        Box {
                            DesktopTooltip(S.playlist.moreActionsDesc) {
                                IconButton(
                                    onClick = { menuOpen = true },
                                    enabled = actionsRevealed,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        MelodiaIcons.MoreHoriz,
                                        S.playlist.moreActionsDesc,
                                        tint = DesktopColors.TextGray,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            DesktopMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                                MenuItem(S.playlist.playNext, icon = MelodiaIcons.Queue, onClick = {
                                    menuOpen = false
                                    onPlayWorkNext()
                                })
                            }
                        }
                    }
                }
                DesktopTooltip(expandDesc) {
                    IconButton(onClick = onToggleCollapse, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (collapsed) MelodiaIcons.ChevronRight else MelodiaIcons.ChevronDown,
                            expandDesc,
                            tint = DesktopColors.TextGray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = DesktopColors.SurfaceLight.copy(alpha = 0.45f))
    }
}
