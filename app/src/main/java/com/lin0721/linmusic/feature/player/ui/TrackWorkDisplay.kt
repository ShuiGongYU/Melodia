package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo
import com.lin0721.linmusic.feature.playlist.domain.formatPlayerBarWorkSubtitle
import com.lin0721.linmusic.feature.playlist.domain.movementTranslation
import com.lin0721.linmusic.feature.playlist.domain.resolveTrackWork

data class ResolvedTrackWorkDisplay(
    val primaryTitle: String,
    val workName: String?,
    val miniSubtitle: String,
    val translatedName: String? = null
)

internal fun resolveTrackWorkDisplay(
    songId: Long?,
    fullTitle: String,
    artist: String,
    trackWork: TrackWorkInfo?,
    songDetail: Track? = null
): ResolvedTrackWorkDisplay {
    val work = resolveTrackWork(trackWork, songId)
    val rawTranslation = songDetail?.takeIf { songId != null && it.id == songId }?.translatedName
    val displayTranslation = when {
        rawTranslation.isNullOrBlank() -> null
        work != null -> movementTranslation(rawTranslation).takeIf { it.isNotBlank() }
        else -> rawTranslation
    }
    return ResolvedTrackWorkDisplay(
        primaryTitle = work?.movementName ?: fullTitle,
        workName = work?.workName,
        miniSubtitle = work?.let(::formatPlayerBarWorkSubtitle) ?: artist,
        translatedName = displayTranslation
    )
}
