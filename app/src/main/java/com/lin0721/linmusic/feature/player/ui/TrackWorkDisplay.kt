package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo
import com.lin0721.linmusic.feature.playlist.domain.formatPlayerBarWorkSubtitle
import com.lin0721.linmusic.feature.playlist.domain.resolveTrackWork

data class ResolvedTrackWorkDisplay(
    val primaryTitle: String,
    val workName: String?,
    val miniSubtitle: String
)

internal fun resolveTrackWorkDisplay(
    songId: Long?,
    fullTitle: String,
    artist: String,
    trackWork: TrackWorkInfo?
): ResolvedTrackWorkDisplay {
    val work = resolveTrackWork(trackWork, songId)
    return ResolvedTrackWorkDisplay(
        primaryTitle = work?.movementName ?: fullTitle,
        workName = work?.workName,
        miniSubtitle = work?.let(::formatPlayerBarWorkSubtitle) ?: artist
    )
}
