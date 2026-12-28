package com.lin0721.linmusic.feature.playlist.ui

import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.collapsibleWorkKeys

// 搜索或非默认排序时退回平铺
internal fun effectiveAlbumWorks(
    works: List<AlbumWork>,
    searchQuery: String,
    sortOption: PlaylistSortOption
): List<AlbumWork> =
    if (searchQuery.isBlank() && sortOption == PlaylistSortOption.DEFAULT) works else emptyList()

internal fun toggleAllWorkCollapse(
    works: List<AlbumWork>,
    collapsedKeys: Set<String>
): Set<String> {
    val allKeys = collapsibleWorkKeys(works)
    if (allKeys.isEmpty()) return emptySet()
    return if (allKeys.all { it in collapsedKeys }) emptySet() else allKeys
}
