package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleSongsState
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

// 收起时单列 6 首、双列 10 首，两种排法都和右侧私人 FM 差不多高
private const val KUGOU_DAILY_COLLAPSED_SINGLE = 6
private const val KUGOU_DAILY_COLLAPSED_DOUBLE = 10

// 内容区达到此宽度时每日推荐排两列，扣掉右侧私人 FM 后每列仍有约 310dp
internal val KugouTwoColumnBreakpoint = 1000.dp

@Composable
internal fun KugouHeroSection(
    isWide: Boolean,
    dailyColumns: Int,
    dailySongs: List<UnifiedDailySong>,
    styleState: PlatformStyleRecommendUiState,
    fmState: PlatformPersonalFmUiState,
    isFmLiked: Boolean,
    positionFlow: StateFlow<Long>?,
    durationFlow: StateFlow<Long>?,
    onOpenDaily: () -> Unit,
    onPlayDaily: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    onPlayOrToggleFm: () -> Unit,
    onDislikeFm: () -> Unit,
    onToggleLikeFm: () -> Unit,
    onNextFm: () -> Unit,
    onSkipFmTo: (Int) -> Unit,
    onSelectFmMode: (PersonalFmMode) -> Unit,
    modifier: Modifier = Modifier
) {
    var isDailyExpanded by rememberSaveable { mutableStateOf(false) }
    val onToggleExpanded = { isDailyExpanded = !isDailyExpanded }
    if (isWide) {
        Row(
            modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            KugouDailySection(
                isWide = true,
                columns = dailyColumns,
                dailySongs = dailySongs,
                styleState = styleState,
                expanded = isDailyExpanded,
                onToggleExpanded = onToggleExpanded,
                onOpenDaily = onOpenDaily,
                onPlayDaily = onPlayDaily,
                onSelectStyleTag = onSelectStyleTag,
                onRetryStyle = onRetryStyle,
                onPlayStyleSong = onPlayStyleSong,
                modifier = Modifier.weight(1f)
            )
            PlatformFmVerticalCard(
                state = fmState,
                isLiked = isFmLiked,
                positionFlow = positionFlow,
                durationFlow = durationFlow,
                onPlayOrToggle = onPlayOrToggleFm,
                onDislike = onDislikeFm,
                onToggleLike = onToggleLikeFm,
                onNext = onNextFm,
                onSkipTo = onSkipFmTo,
                onSelectMode = onSelectFmMode,
                modifier = Modifier.width(300.dp).then(rememberFmCardHeight(isDailyExpanded))
            )
        }
    } else {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PlatformSectionGap)) {
            KugouDailySection(
                isWide = false,
                columns = 1,
                dailySongs = dailySongs,
                styleState = styleState,
                expanded = isDailyExpanded,
                onToggleExpanded = onToggleExpanded,
                onOpenDaily = onOpenDaily,
                onPlayDaily = onPlayDaily,
                onSelectStyleTag = onSelectStyleTag,
                onRetryStyle = onRetryStyle,
                onPlayStyleSong = onPlayStyleSong,
                modifier = Modifier.fillMaxWidth()
            )
            PlatformFmCompactBanner(
                title = S.home.personalFmTitle,
                subtitle = S.home.guessYouLikeSubtitle,
                state = fmState,
                showModes = true,
                onPlayOrToggle = onPlayOrToggleFm,
                onNext = onNextFm,
                onSkipTo = onSkipFmTo,
                onSelectMode = onSelectFmMode
            )
        }
    }
}

// 每日推荐展开后竖卡保持收起时的高度，不跟着整张列表拉长
@Composable
private fun rememberFmCardHeight(isDailyExpanded: Boolean): Modifier {
    val density = LocalDensity.current
    var collapsedHeight by remember { mutableStateOf<Dp?>(null) }
    if (isDailyExpanded) {
        return collapsedHeight?.let { Modifier.height(it) } ?: Modifier.height(IntrinsicSize.Min)
    }
    return Modifier.fillMaxHeight().onSizeChanged { collapsedHeight = with(density) { it.height.toDp() } }
}

@Composable
private fun KugouDailySection(
    isWide: Boolean,
    columns: Int,
    dailySongs: List<UnifiedDailySong>,
    styleState: PlatformStyleRecommendUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayDaily: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember(dailySongs) { LocalDate.now() }
    val successStyle = styleState as? PlatformStyleRecommendUiState.Success
    val selectedTagId = successStyle?.selectedTagId
    val styleSongsState = successStyle?.songsState
    val isStyleMode = selectedTagId != null
    val activeSongs = if (isStyleMode) {
        (styleSongsState as? PlatformStyleSongsState.Success)?.tracks.orEmpty().map { UnifiedDailySong(track = it) }
    } else {
        dailySongs
    }
    val collapsedCount = if (columns > 1) KUGOU_DAILY_COLLAPSED_DOUBLE else KUGOU_DAILY_COLLAPSED_SINGLE
    val subtitle = S.home.dailyDateWeekdayCount(
        today.monthValue,
        today.dayOfMonth,
        S.home.weekdayShort(today.dayOfWeek.value),
        dailySongs.size
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f).clickable(onClick = onOpenDaily),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = S.home.dailyRecommendTitle,
                    color = DesktopColors.TextPrimary,
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = DesktopColors.TextGray,
                    fontSize = 13.sp,
                    maxLines = 1
                )
            }
            PlatformAccentPlayButton(
                size = 48.dp,
                description = S.home.playDailyRecommendDesc,
                onClick = {
                    if (isStyleMode) onPlayStyleSong(0) else onPlayDaily(0)
                }
            )
        }

        val tags = successStyle?.tags.orEmpty()
        if (tags.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                PlatformTabHeading(
                    text = S.home.dailyForYouToday,
                    selected = selectedTagId == null,
                    onClick = { onSelectStyleTag(null) },
                    fontSize = 15.sp
                )
                tags.forEach { tag ->
                    PlatformTabHeading(
                        text = tag.name,
                        selected = selectedTagId == tag.id,
                        onClick = { onSelectStyleTag(tag.id) },
                        fontSize = 15.sp
                    )
                }
            }
        }

        Box(Modifier.fillMaxWidth().heightIn(min = 290.dp)) {
            when {
                isStyleMode && styleSongsState is PlatformStyleSongsState.Loading -> {
                    Box(Modifier.fillMaxWidth().height(290.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DesktopColors.Accent)
                    }
                }
                isStyleMode && styleSongsState is PlatformStyleSongsState.Error -> {
                    PlatformInlineError(styleSongsState.message, onRetryStyle)
                }
                activeSongs.isEmpty() -> {
                    PlatformInlineEmpty(S.home.emptyContent)
                }
                else -> {
                    val visibleSongs = if (expanded) activeSongs else activeSongs.take(collapsedCount)
                    Column(
                        modifier = Modifier.offset(x = -PlatformSongRowInset),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        visibleSongs.chunked(columns).forEachIndexed { rowIndex, rowSongs ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                rowSongs.forEachIndexed { columnIndex, song ->
                                    val index = rowIndex * columns + columnIndex
                                    PlatformSongRow(
                                        coverUrl = song.track.coverUrl,
                                        title = song.track.name,
                                        artist = song.subtitle(withSubReason = isWide),
                                        track = song.track,
                                        onPlay = { if (isStyleMode) onPlayStyleSong(index) else onPlayDaily(index) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(columns - rowSongs.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        if (activeSongs.size > collapsedCount) {
                            TextButton(
                                onClick = onToggleExpanded,
                                contentPadding = PaddingValues(horizontal = PlatformSongRowInset)
                            ) {
                                Text(
                                    text = if (expanded) S.home.collapse else S.home.expandAllSongs(activeSongs.size),
                                    color = DesktopColors.TextGray,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
