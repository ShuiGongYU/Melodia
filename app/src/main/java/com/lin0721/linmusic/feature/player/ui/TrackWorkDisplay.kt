package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo

data class ResolvedTrackWorkDisplay(
    val primaryTitle: String,
    val workName: String?,
    val miniSubtitle: String
)

// 核对 songId 后才启用乐章名与作品名，避免切歌瞬间串歌
internal fun resolveTrackWorkDisplay(
    songId: Long?,
    fullTitle: String,
    artist: String,
    trackWork: TrackWorkInfo?
): ResolvedTrackWorkDisplay {
    val matched = trackWork?.takeIf { songId != null && it.songId == songId }
    if (matched == null) {
        return ResolvedTrackWorkDisplay(
            primaryTitle = fullTitle,
            workName = null,
            miniSubtitle = artist
        )
    }
    val movement = matched.movementName.ifBlank { fullTitle }
    val work = matched.workName.takeIf { it.isNotBlank() }
    val composer = matched.composer?.takeIf { it.isNotBlank() }
    val miniSubtitle = when {
        work == null -> artist
        composer != null -> "$work · $composer"
        else -> work
    }
    return ResolvedTrackWorkDisplay(
        primaryTitle = movement,
        workName = work,
        miniSubtitle = miniSubtitle
    )
}
