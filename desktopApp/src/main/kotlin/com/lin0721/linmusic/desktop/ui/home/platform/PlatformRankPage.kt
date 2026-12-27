package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.home.HomeTabError
import com.lin0721.linmusic.desktop.ui.home.HomeTabLoading
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformRankUiState

private const val RANK_STATE_FADE_MS = 180

@Composable
fun PlatformRankPage(
    platform: MusicPlatform,
    uiState: PlatformRankUiState,
    listState: LazyListState,
    onRetry: () -> Unit,
    onSelectGroup: (Int) -> Unit,
    onSelectFeatured: (Long) -> Unit,
    onRetryFeatured: () -> Unit,
    onOpenRank: (UnifiedRank) -> Unit,
    onPlayRank: (rank: UnifiedRank, startIndex: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val fade = uiTween<Float>(RANK_STATE_FADE_MS)
    AnimatedContent(
        targetState = uiState,
        contentKey = { it::class },
        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
        label = "platform_rank_state",
        modifier = modifier.fillMaxSize()
    ) { state ->
        when (state) {
            PlatformRankUiState.Loading -> HomeTabLoading()
            PlatformRankUiState.Disabled -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(PlatformMessages.searchDisabledError(platform), color = DesktopColors.TextGray)
            }
            PlatformRankUiState.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(S.home.emptyContent, color = DesktopColors.TextGray)
            }
            is PlatformRankUiState.Error -> HomeTabError(state.message, onRetry)
            is PlatformRankUiState.Success -> {
                val featured = state.featured
                if (platform == MusicPlatform.QQ && featured != null) {
                    QqRankContent(
                        featured = featured,
                        otherGroups = state.groups,
                        listState = listState,
                        onSelectFeatured = onSelectFeatured,
                        onRetryFeatured = onRetryFeatured,
                        onOpenRank = onOpenRank,
                        onPlayRank = onPlayRank
                    )
                } else {
                    KugouRankContent(
                        groups = state.groups,
                        selectedGroupKey = state.selectedGroupKey,
                        listState = listState,
                        onSelectGroup = onSelectGroup,
                        onOpenRank = onOpenRank,
                        onPlayRank = onPlayRank
                    )
                }
            }
        }
    }
}
