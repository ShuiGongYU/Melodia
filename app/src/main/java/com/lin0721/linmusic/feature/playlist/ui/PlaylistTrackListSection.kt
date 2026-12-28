package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.SongRow
import com.lin0721.linmusic.core.ui.components.SongRowData
import com.lin0721.linmusic.core.ui.components.TrackSelectionUi
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.uiSpec
import com.lin0721.linmusic.feature.home.ui.platform.PlatformHomeDensity
import com.lin0721.linmusic.feature.home.ui.platform.rememberPlatformHomeDensity
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.components.CollectToggleButton
import com.lin0721.linmusic.core.ui.icons.MoreVert

// 切歌单排序方式时的行位移动画：与 Library 筛选胶囊的增删动效同一套规格
private val trackPlacementSpec = spring<IntOffset>(
    dampingRatio = Spring.DampingRatioLowBouncy,
    stiffness = Spring.StiffnessMediumLow
)
private val trackFadeInSpec = spring<Float>(stiffness = Spring.StiffnessMedium)
private val trackFadeOutSpec = spring<Float>(stiffness = Spring.StiffnessMedium)

// ────────────────────────────────────────────────
// 歌曲列表：调用方需要按搜索关键字过滤好再传进来
// ────────────────────────────────────────────────
fun LazyListScope.playlistTrackItems(
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    likedSongIds: Set<Long> = emptySet(),
    isLoggedIn: Boolean = false,
    onPlaySong: (Track) -> Unit,
    onLikeClick: (Long) -> Unit = {},
    onQuickLike: (Long) -> Unit = {},
    showLikedBadge: Boolean = true,
    onOpenCollectSheet: (Long) -> Unit = {},
    onToggleLike: (Long, Boolean) -> Unit = { _, _ -> },
    onMoreClick: (Track) -> Unit,
    trackPlayCounts: Map<Long, Int> = emptyMap(),
    unplayableIds: Set<Long> = emptySet(),
    selectionUi: TrackSelectionUi = TrackSelectionUi(),
    // 混排进歌单的外部平台歌曲，歌名后显示来源角标
    externalPlatforms: Map<Long, MusicPlatform> = emptyMap(),
    showIndex: Boolean = false,
    showCover: Boolean = true,
    rank: PlaylistRankState? = null,
    animateItems: Boolean = false,
    onSwipeToQueue: ((Track) -> Unit)? = null
) {
    val activeTrackId = currentTrackId?.toLongOrNull()
    // 筛选后名次可能大于列表长度
    val maxIndex = maxOf(tracks.size, rank?.positions?.values?.maxOrNull() ?: 0)
    // 涨幅带百分号，位数多时把序号列撑宽，免得贴到封面
    val surgeDigits = rank?.trends?.values?.filter { it.trend == RankTrend.SURGE }?.maxOfOrNull { it.value.length + 1 } ?: 0
    val indexDigits = maxOf(maxIndex.toString().length, surgeDigits)
    // 序号与歌手页保持一致：显示的是歌曲在当前列表里的位置（搜索过滤后同样生效）
    itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
        val selecting = selectionUi.active
        val platform = externalPlatforms[track.id]
        val rowData = remember(track, platform) {
            SongRowData(
                id = track.id,
                title = track.name,
                artist = track.ar.joinToString(" • ") { it.name },
                coverUrl = track.al.picUrl,
                isVip = track.fee == 1,
                platform = platform,
                qualitySongId = track.id.takeIf { platform == null && track.id > 0L },
                maxBrLevel = track.privilege?.maxBrLevel,
                privilegeSt = track.privilege?.st
            )
        }
        // 仅切排序时挂载 animateItem，避免搜索清空与跨屏定位并发时动画层重叠
        val rowModifier = if (animateItems) {
            Modifier.animateItem(uiSpec(trackFadeInSpec), uiSpec(trackPlacementSpec), uiSpec(trackFadeOutSpec))
        } else {
            Modifier
        }
        Box(modifier = rowModifier) {
            // 筛选或搜索后仍显示榜上的名次
            val rankPosition = rank?.let { it.positions[track.id] ?: (index + 1) }
            SongRow(
                data = rowData,
                isActive = activeTrackId == track.id,
                isPlaying = isPlaying,
                index = rankPosition ?: if (showIndex) index + 1 else null,
                indexDigits = indexDigits,
                indexSubLabel = rank?.trends?.get(track.id)?.shortLabel(S),
                highlightTopIndex = rank != null,
                showCover = showCover,
                // 多选态下不可播放的歌曲也能勾选
                enabled = selecting || track.id !in unplayableIds,
                copyable = !selecting,
                selectionChecked = if (selecting) track.id in selectionUi.selectedIds else null,
                onClick = { if (selecting) selectionUi.onToggle(track.id) else onPlaySong(track) },
                onSwipeToQueue = onSwipeToQueue?.let { cb -> { cb(track) } },
                trailingSlot = trailing@{
                    if (selecting) return@trailing
                    val p = S.playlist
                    val playCount = trackPlayCounts[track.id]
                    rank?.daysOnRank?.get(track.id)?.takeIf { it > 0 }?.let { days ->
                        val wide = rememberPlatformHomeDensity() == PlatformHomeDensity.ExpandedLandscape
                        Text(
                            text = if (wide) p.rankDaysOnChart(days) else p.rankDaysShort(days),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(end = MelodiaSpacing.xs)
                        )
                    }
                    if (playCount != null) {
                        Text(
                            text = p.playTimesCount(playCount),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(end = MelodiaSpacing.xs)
                        )
                    } else if (isLoggedIn && showLikedBadge) {
                        val isLiked = track.id in likedSongIds
                        CollectToggleButton(
                            collected = isLiked,
                            onClick = {
                                if (isLiked) {
                                    onOpenCollectSheet(track.id)
                                    onLikeClick(track.id)
                                } else {
                                    onQuickLike(track.id)
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    MelodiaIconButton(
                        onClick = { onMoreClick(track) },
                        onLongClick = { selectionUi.onEnter(track.id) },
                        modifier = Modifier.size(32.dp).padding(end = MelodiaSpacing.xs)
                    ) {
                        Icon(
                            imageVector = MelodiaIcons.MoreVert,
                            contentDescription = p.moreActionsDesc,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        }
    }
}
