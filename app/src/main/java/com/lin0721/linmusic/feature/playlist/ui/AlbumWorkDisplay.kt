package com.lin0721.linmusic.feature.playlist.ui

import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.WorkCredit
import com.lin0721.linmusic.feature.playlist.domain.albumWorkHeaderKey

// 搜索或非默认排序时退回平铺
internal fun effectiveAlbumWorks(
    works: List<AlbumWork>,
    searchQuery: String,
    sortOption: PlaylistSortOption
): List<AlbumWork> =
    if (searchQuery.isBlank() && sortOption == PlaylistSortOption.DEFAULT) works else emptyList()

internal fun allWorkHeaderKeys(works: List<AlbumWork>): Set<String> =
    works.mapIndexedTo(LinkedHashSet()) { index, work -> albumWorkHeaderKey(index, work) }

internal fun toggleAllWorkCollapse(
    works: List<AlbumWork>,
    collapsedKeys: Set<String>
): Set<String> {
    val allKeys = allWorkHeaderKeys(works)
    if (allKeys.isEmpty()) return emptySet()
    return if (allKeys.all { it in collapsedKeys }) emptySet() else allKeys
}

internal fun formatWorkPerformers(
    performers: List<WorkCredit>,
    roleLabel: (String) -> String
): String = performers.joinToString(" · ") { "${roleLabel(it.role)} ${it.name}" }
