package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.repository.RankFilter
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.PlatformBadge
import com.lin0721.linmusic.core.ui.components.SelectionAction
import com.lin0721.linmusic.core.ui.components.ShortSplitBackdrop
import com.lin0721.linmusic.core.ui.components.ShortSplitDetailScaffold
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneActions
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneTitle
import com.lin0721.linmusic.core.ui.components.ShortSplitTabsTop
import com.lin0721.linmusic.core.ui.components.TrackSelectionUi
import com.lin0721.linmusic.core.ui.components.TrackSelectionOverlay
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.components.LoadMoreError
import com.lin0721.linmusic.core.ui.components.platformScopedLabel
import com.lin0721.linmusic.core.ui.components.rememberSelectionBottomPadding
import com.lin0721.linmusic.core.ui.components.showsPlatformBadge
import com.lin0721.linmusic.core.ui.icons.CheckCircle
import com.lin0721.linmusic.core.ui.icons.Locate
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MoreVert
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit
import kotlin.math.max

// 矮屏详情页分栏内容：歌单、专辑、榜单共用状态，仅切换呈现骨架
@Composable
internal fun PlaylistShortSplitContent(
    playlist: PlaylistDetail,
    isAlbum: Boolean,
    isDailyRecommend: Boolean,
    totalTrackCount: Int,
    filteredTracks: List<Track>,
    listState: LazyListState,
    currentTrackId: String?,
    isPlaying: Boolean,
    likedSongIds: Set<Long>,
    unplayableIds: Set<Long>,
    externalPlatforms: Map<Long, MusicPlatform>,
    showTrackIndex: Boolean,
    showLikedBadge: Boolean,
    isLoggedIn: Boolean,
    recommendedSongs: List<Track>,
    dominantColor: Color,
    onColorCalculated: (Color) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchBarRevealState: SearchBarRevealState,
    sortOption: PlaylistSortOption,
    onSortOptionReset: () -> Unit,
    onOpenSortSheet: () -> Unit,
    onBack: () -> Unit,
    onPlaySong: (Track) -> Unit,
    onPlayRecommendedSong: (Track) -> Unit,
    onAddToPlayNext: (Track) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleToggle: () -> Unit,
    isShuffleActive: Boolean,
    isCurrentlyPlayingThis: Boolean,
    onLikeClick: (Long) -> Unit,
    onQuickLike: (Long) -> Unit,
    onOpenCollectSheet: (Long) -> Unit,
    onToggleLike: (Long, Boolean) -> Unit,
    onMoreSongClick: (Track) -> Unit,
    isSubscribed: Boolean,
    onSubscribeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onMoreClick: () -> Unit,
    isLikedSongsPlaylistView: Boolean,
    canRemoveFromPlaylist: Boolean,
    onShareClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onCreatorClick: (Long) -> Unit,
    onArtistClick: (Long) -> Unit,
    artistEntityIds: Map<Long, String>,
    onArtistEntityClick: ((String) -> Unit)?,
    historyDates: List<String>,
    historySongsLoading: Boolean,
    showHistoryDatePicker: Boolean,
    selectedHistoryDate: String,
    onSelectedHistoryDateChange: (String) -> Unit,
    onLoadHistoryDetail: (String) -> Unit,
    onLoadDailyRecommend: () -> Unit,
    onAddMusicClick: () -> Unit,
    onEditOrderClick: () -> Unit,
    onEditInfoClick: () -> Unit,
    isLoadingMoreTracks: Boolean,
    loadMoreTracksError: String?,
    onLoadMoreTracks: () -> Unit,
    showLocateButton: Boolean,
    onLocateClick: () -> Unit,
    trackPlayCounts: Map<Long, Int>,
    selectionUi: TrackSelectionUi,
    selectionActions: List<SelectionAction>,
    onToggleSelectAll: (List<Long>) -> Unit,
    onExitSelection: () -> Unit,
    canSubscribe: Boolean,
    canComment: Boolean,
    canShare: Boolean,
    isKugou: Boolean,
    platform: MusicPlatform,
    overlayLikedHeart: Boolean,
    rank: PlaylistRankState?,
    onSelectRankPeriod: (UnifiedRankPeriod) -> Unit,
    onSelectRankFilter: (RankFilter) -> Unit,
    onRetryRankSwitch: () -> Unit,
    animateItems: Boolean,
    onRefreshRecommendations: () -> Unit,
    onAddRecommendSong: (Track) -> Unit
) {
    val density = LocalDensity.current
    val searchFullyRevealed = searchBarRevealState.isOpen
    val rankSwitching = rank != null && (rank.isSwitching || rank.switchError != null)
    var showDescriptionSheet by remember { mutableStateOf(false) }

    val backdrop = when {
        rank != null -> ShortSplitBackdrop.Solid(url = playlist.coverImgUrl)
        isAlbum -> ShortSplitBackdrop.FullSquareCover(url = playlist.coverImgUrl, title = playlist.name)
        else -> ShortSplitBackdrop.Image(
            url = playlist.coverImgUrl,
            title = playlist.name,
            overlayLikedHeart = overlayLikedHeart
        )
    }

    // 专辑播放键在右栏内随滚动停靠到右上角
    val rightPaneCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var albumPlayBaselineYPx by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val albumDockedYPx = with(density) { 12.dp.toPx() }
    val onAlbumPlayButtonPositioned: (LayoutCoordinates) -> Unit = { button ->
        val pane = rightPaneCoords[0]
        if (pane?.isAttached == true && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            albumPlayBaselineYPx = pane.localPositionOf(button).y
        }
    }

    val actionsRow: @Composable () -> Unit = {
        PlaylistHeaderActionsRow(
            isSubscribed = isSubscribed,
            onSubscribeClick = onSubscribeClick,
            onCommentsClick = onCommentsClick,
            onShareClick = onShareClick,
            onDownloadClick = onDownloadClick,
            onMoreClick = onMoreClick,
            onShuffleToggle = onShuffleToggle,
            isShuffleActive = isShuffleActive,
            isCurrentlyPlayingThis = isCurrentlyPlayingThis,
            onPlayAll = onPlayAll,
            canSubscribe = canSubscribe,
            canComment = canComment,
            canShare = canShare,
            isLikedSongsPlaylistView = isLikedSongsPlaylistView,
            isOwnedPlaylist = canRemoveFromPlaylist,
            compact = true,
            showPlayButton = !isAlbum,
            onPlayButtonPositioned = onAlbumPlayButtonPositioned,
            modifier = Modifier.fillMaxWidth()
        )
    }

    ShortSplitDetailScaffold(
        backdrop = backdrop,
        initialColor = dominantColor,
        onColorCalculated = onColorCalculated,
        onBack = {
            if (searchBarRevealState.isOpen) searchBarRevealState.close() else onBack()
        },
        onSearchClick = if (isDailyRecommend) {
            null
        } else {
            { if (searchBarRevealState.isOpen) searchBarRevealState.close() else searchBarRevealState.open() }
        },
        leftPaneContent = {
            when {
                rank != null -> ShortRankLeftPane(
                    playlist = playlist,
                    rank = rank,
                    isShuffleActive = isShuffleActive,
                    isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                    onShuffleToggle = onShuffleToggle,
                    onMoreClick = onMoreClick,
                    onPlayAll = onPlayAll,
                    onSelectPeriod = onSelectRankPeriod,
                    onOpenDescription = { showDescriptionSheet = true }
                )

                !isAlbum -> ShortPlaylistLeftPane(
                    playlist = playlist,
                    totalTrackCount = totalTrackCount,
                    selectedHistoryDate = selectedHistoryDate,
                    isKugou = isKugou,
                    platform = platform,
                    onCreatorClick = onCreatorClick,
                    onOpenDescription = { showDescriptionSheet = true },
                    actions = actionsRow
                )
            }
        },
        rightPaneContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onPlaced { rightPaneCoords[0] = it }
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (rank != null && rank.filters.size > 1) {
                        UnderlineTabRow(
                            items = rank.filters.map { it.label(S) },
                            selectedIndex = rank.filters.indexOf(rank.selectedFilter),
                            onSelected = { onSelectRankFilter(rank.filters[it]) },
                            counts = rank.filters.map { rank.filterCounts[it] ?: 0 },
                            modifier = Modifier.padding(top = ShortSplitTabsTop)
                        )
                    }
                    if (playlist.id == -1L && showHistoryDatePicker) {
                        PlaylistHistoryDateRow(
                            historyDates = historyDates,
                            selectedHistoryDate = selectedHistoryDate,
                            onSelectedHistoryDateChange = onSelectedHistoryDateChange,
                            onLoadHistoryDetail = onLoadHistoryDetail,
                            onLoadDailyRecommend = onLoadDailyRecommend
                        )
                    }
                    if (playlist.id == -2L) {
                        PlaylistRecordFilterRow(
                            selectedHistoryDate = selectedHistoryDate,
                            onSelectedHistoryDateChange = onSelectedHistoryDateChange,
                            onLoadHistoryDetail = onLoadHistoryDetail
                        )
                    }

                    // 搜索栏收起时藏在顶边之上，要裁掉才不会盖住上面的标签
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                top = if (isAlbum) MelodiaSpacing.md else 0.dp,
                                bottom = LocalBottomOverlayInset.current + 16.dp + rememberSelectionBottomPadding(selectionUi.active)
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { translationY = searchBarRevealState.revealPx }
                                .nestedScroll(searchBarRevealState.connection)
                        ) {
                            if (isAlbum) {
                                item(key = "album_header") {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = !searchFullyRevealed,
                                        enter = uiEnter(fadeIn() + expandVertically(expandFrom = Alignment.Top)),
                                        exit = uiExit(fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top))
                                    ) {
                                        ShortAlbumRightHeader(
                                            playlist = playlist,
                                            totalTrackCount = totalTrackCount,
                                            onOpenDescription = { showDescriptionSheet = true },
                                            onArtistClick = onArtistClick,
                                            artistEntityIds = artistEntityIds,
                                            onArtistEntityClick = onArtistEntityClick,
                                            actions = actionsRow
                                        )
                                    }
                                }
                            }

                            if (canRemoveFromPlaylist && !isDailyRecommend) {
                                item(key = "action_pills") {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = !searchFullyRevealed,
                                        enter = uiEnter(fadeIn() + expandVertically(expandFrom = Alignment.Top)),
                                        exit = uiExit(fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top))
                                    ) {
                                        PlaylistActionPillsRow(
                                            isOwnedPlaylist = canRemoveFromPlaylist,
                                            isTracksEmpty = playlist.tracks.isEmpty(),
                                            currentSortOption = sortOption,
                                            onAddMusicClick = onAddMusicClick,
                                            onEditOrderClick = {
                                                onSortOptionReset()
                                                onEditOrderClick()
                                            },
                                            onSortClick = onOpenSortSheet,
                                            onEditInfoClick = onEditInfoClick,
                                            modifier = Modifier.padding(top = 12.dp)
                                        )
                                    }
                                }
                            }

                            if (historySongsLoading) {
                                item(key = "history_songs_loading") {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().height(180.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            } else if (rank != null && rankSwitching) {
                                rankSwitchItem(rank, onRetryRankSwitch)
                            } else {
                                playlistTrackItems(
                                    tracks = filteredTracks,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    likedSongIds = likedSongIds,
                                    isLoggedIn = isLoggedIn,
                                    onPlaySong = onPlaySong,
                                    onLikeClick = onLikeClick,
                                    onQuickLike = onQuickLike,
                                    showLikedBadge = showLikedBadge,
                                    onOpenCollectSheet = onOpenCollectSheet,
                                    onToggleLike = onToggleLike,
                                    onMoreClick = onMoreSongClick,
                                    trackPlayCounts = trackPlayCounts,
                                    unplayableIds = unplayableIds,
                                    selectionUi = selectionUi,
                                    externalPlatforms = externalPlatforms,
                                    showIndex = isAlbum || showTrackIndex,
                                    showCover = !isAlbum,
                                    rank = rank,
                                    animateItems = animateItems,
                                    onSwipeToQueue = onAddToPlayNext
                                )

                                if (isLoadingMoreTracks) {
                                    item(key = "track_load_more") {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                                loadMoreTracksError?.let { message ->
                                    item(key = "track_load_more_error") { LoadMoreError(message, onLoadMoreTracks) }
                                }
                            }

                            if (recommendedSongs.isNotEmpty() && !searchFullyRevealed) {
                                playlistRecommendItems(
                                    recommendedSongs = recommendedSongs,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    onRefreshRecommendations = onRefreshRecommendations,
                                    onPlaySong = onPlayRecommendedSong,
                                    onAddRecommendSong = onAddRecommendSong,
                                    showIndex = isAlbum || showTrackIndex,
                                    onSwipeToQueue = onAddToPlayNext
                                )
                            }

                            searchRevealBottomSpacer(searchBarRevealState)
                        }

                        if (!isDailyRecommend) {
                            SearchBarItem(
                                query = searchQuery,
                                onQueryChange = onSearchQueryChange,
                                topPadding = 0.dp,
                                backgroundColor = dominantColor,
                                modifier = Modifier
                                    .onSizeChanged { searchBarRevealState.searchBarHeightPx = it.height.toFloat() }
                                    .graphicsLayer {
                                        translationY = searchBarRevealState.revealPx - searchBarRevealState.searchBarHeightPx
                                    }
                            )
                        }
                    }
                }

                // 专辑播放键跟手滚动并在右栏右上角锁停
                if (isAlbum && !searchFullyRevealed && !selectionUi.active) {
                    PlaylistDockedPlayButton(
                        dockedOffsetYProvider = {
                            val naturalY = if (listState.firstVisibleItemIndex == 0) {
                                albumPlayBaselineYPx - listState.firstVisibleItemScrollOffset
                            } else {
                                -Float.MAX_VALUE
                            }
                            max(naturalY, albumDockedYPx)
                        },
                        isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                        onPlayAll = onPlayAll
                    )
                }

                val visibleTrackIds = remember(filteredTracks) { filteredTracks.map { it.id } }
                TrackSelectionOverlay(
                    selectionUi = selectionUi,
                    actions = selectionActions,
                    visibleIds = visibleTrackIds,
                    headerColor = MelodiaColors.Background,
                    onToggleSelectAll = onToggleSelectAll,
                    onExit = onExitSelection
                )

                if (showLocateButton && !selectionUi.active) {
                    FloatingActionButton(
                        onClick = onLocateClick,
                        containerColor = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = LocalBottomOverlayInset.current + 16.dp)
                            .size(48.dp)
                    ) {
                        if (isLoadingMoreTracks) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = MelodiaIcons.Locate,
                                contentDescription = S.playlist.locatePlayingDesc,
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
        }
    )

    if (showDescriptionSheet) {
        PlaylistDescriptionSheet(
            playlist = playlist,
            overlayLikedHeart = overlayLikedHeart,
            onDismiss = { showDescriptionSheet = false }
        )
    }
}

@Composable
private fun ShortPlaylistLeftPane(
    playlist: PlaylistDetail,
    totalTrackCount: Int,
    selectedHistoryDate: String,
    isKugou: Boolean,
    platform: MusicPlatform,
    onCreatorClick: (Long) -> Unit,
    onOpenDescription: () -> Unit,
    actions: @Composable () -> Unit
) {
    val p = S.playlist
    when (playlist.id) {
        -1L -> ShortSplitPaneTitle(title = playlist.name, subtitle = rememberHistoryDateLabel(selectedHistoryDate))
        -2L -> ShortSplitPaneTitle(
            title = playlist.name,
            subtitle = platformScopedLabel(MusicPlatform.NETEASE, p.recordStatsSubtitle)
        )
        else -> {
            ShortSplitPaneTitle(title = playlist.name, subtitle = "")
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val creator = playlist.creator
                val creatorClickable = !isKugou && creator != null && creator.userId > 0L
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(if (creatorClickable) Modifier.clickable { onCreatorClick(creator.userId) } else Modifier)
                ) {
                    if (creator == null) {
                        Icon(
                            MelodiaIcons.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    } else if (creator.avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = if (isKugou) creator.avatarUrl else "${creator.avatarUrl}?param=50y50",
                            contentDescription = null,
                            modifier = Modifier.size(18.dp).clip(CircleShape)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    ShortPaneMetaText(
                        text = creator?.nickname
                            ?: if (isKugou) platformScopedLabel(platform, S.artist.tabMusic) else p.madeForYouLabel,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isKugou && showsPlatformBadge(platform)) {
                        Spacer(Modifier.width(6.dp))
                        PlatformBadge(platform)
                    }
                }
                ShortPaneMetaText(" · ${trackCountSummary(playlist, totalTrackCount)}")
            }
            ShortPaneDescription(playlist.description, onOpenDescription)
            Spacer(Modifier.height(10.dp))
            actions()
        }
    }
}

@Composable
private fun ShortAlbumRightHeader(
    playlist: PlaylistDetail,
    totalTrackCount: Int,
    onOpenDescription: () -> Unit,
    onArtistClick: (Long) -> Unit,
    artistEntityIds: Map<Long, String>,
    onArtistEntityClick: ((String) -> Unit)?,
    actions: @Composable () -> Unit
) {
    val firstArtist = playlist.tracks.firstOrNull()?.ar?.firstOrNull()
    val artistName = playlist.creator?.nickname?.takeIf { it.isNotBlank() } ?: firstArtist?.name.orEmpty()
    val artistEntityId = firstArtist?.id?.let { artistEntityIds[it] }
    val openArtist: (() -> Unit)? = when {
        artistEntityId != null && onArtistEntityClick != null -> { { onArtistEntityClick(artistEntityId) } }
        firstArtist != null && firstArtist.id > 0L -> { { onArtistClick(firstArtist.id) } }
        else -> null
    }

    Column(modifier = Modifier.padding(horizontal = MelodiaSpacing.md)) {
        ShortSplitPaneTitle(title = playlist.name, subtitle = "")
        Spacer(Modifier.height(MelodiaSpacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (artistName.isNotBlank()) {
                ShortPaneMetaText(
                    text = artistName,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(if (openArtist != null) Modifier.clickable(onClick = openArtist) else Modifier)
                )
                ShortPaneMetaText(" · ")
            }
            ShortPaneMetaText(trackCountSummary(playlist, totalTrackCount))
        }
        ShortPaneDescription(playlist.description, onOpenDescription)
        Spacer(Modifier.height(MelodiaSpacing.sm))
        actions()
        Spacer(Modifier.height(MelodiaSpacing.xs))
    }
}

@Composable
private fun trackCountSummary(playlist: PlaylistDetail, totalTrackCount: Int): String {
    val p = S.playlist
    return p.trackCountSummary(totalTrackCount, playlist.playCount.takeIf { it > 0 }?.let { p.formatCompactPlayCount(it) })
}

@Composable
private fun ShortPaneMetaText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

// 一行简介，点开看全文
@Composable
private fun ShortPaneDescription(description: String?, onClick: () -> Unit) {
    if (description.isNullOrBlank()) return
    Text(
        text = remember(description) { description.trim().replace(Regex("\\s*\\n\\s*"), " ") },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .padding(top = MelodiaSpacing.xs)
            .clickable(onClick = onClick)
    )
}

@Composable
private fun ShortRankLeftPane(
    playlist: PlaylistDetail,
    rank: PlaylistRankState,
    isShuffleActive: Boolean,
    isCurrentlyPlayingThis: Boolean,
    onShuffleToggle: () -> Unit,
    onMoreClick: () -> Unit,
    onPlayAll: () -> Unit,
    onSelectPeriod: (UnifiedRankPeriod) -> Unit,
    onOpenDescription: () -> Unit
) {
    val summary = remember(playlist.description, rank.updateNote) { rankIntroSummary(playlist.description, rank.updateNote) }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseTextStyle = LocalTextStyle.current

    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val availableWidthPx = with(density) { maxWidth.toPx() }
            val layout = remember(playlist.name, availableWidthPx, baseTextStyle) {
                resolveRankTitleLayout(availableWidthPx = availableWidthPx) { fontSizeSp ->
                    textMeasurer.measure(
                        text = playlist.name,
                        style = baseTextStyle.copy(
                            fontSize = fontSizeSp.sp,
                            fontWeight = FontWeight.Black
                        ),
                        maxLines = 1,
                        softWrap = false
                    ).size.width.toFloat()
                }
            }
            Text(
                text = playlist.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = layout.fontSizeSp.sp,
                lineHeight = (layout.fontSizeSp * 1.06f).sp,
                fontWeight = FontWeight.Black,
                maxLines = layout.maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        ShortPaneDescription(summary, onOpenDescription)
        Spacer(Modifier.height(MelodiaSpacing.xs))
        // 抵掉期号按钮自带的内边距，与标题左缘对齐
        Box(modifier = Modifier.offset(x = -MelodiaSpacing.sm)) {
            RankPeriodPicker(rank = rank, onSelect = onSelectPeriod)
        }
        ShortSplitPaneActions(
            isPlaying = isCurrentlyPlayingThis,
            onPlay = onPlayAll,
            onShuffle = onShuffleToggle,
            isShuffleActive = isShuffleActive
        ) {
            MelodiaIconButton(onClick = onMoreClick) {
                Icon(
                    imageVector = MelodiaIcons.MoreVert,
                    contentDescription = S.playlist.moreDesc,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
