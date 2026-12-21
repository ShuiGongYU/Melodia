package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.qq.QqDiscoverService
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class QqPlatformDiscoverRepository(
    private val discoverService: QqDiscoverService,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformDiscoverRepository {

    override fun getDailyRecommendSongs(platform: MusicPlatform): Flow<Result<List<UnifiedDailySong>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getDailyRecommendSongs().map { tracks ->
                tracks.map { UnifiedDailySong(track = it) }
            }
        )
    }

    override fun getPersonalFmSongs(
        platform: MusicPlatform,
        mode: PersonalFmMode
    ): Flow<Result<List<UnifiedTrack>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(discoverService.getRadioTracks())
    }

    override fun trashFmSong(
        platform: MusicPlatform,
        track: UnifiedTrack,
        playedSeconds: Long
    ): Flow<Result<Unit>> = flow {
        emit(Result.success(Unit))
    }

    override fun getRecommendedPlaylists(
        platform: MusicPlatform,
        page: Int,
        pageSize: Int,
        categoryId: Int,
        sort: Int
    ): Flow<Result<UnifiedDiscoverPlaylistPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(
            discoverService.getRecommendedPlaylists(page = page, size = pageSize).map { res ->
                UnifiedDiscoverPlaylistPage(
                    playlists = res.playlists,
                    page = page.coerceAtLeast(1),
                    hasMore = res.hasMore
                )
            }
        )
    }

    override fun getRankList(platform: MusicPlatform): Flow<Result<List<UnifiedRank>>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(Result.success(emptyList()))
    }

    override fun getRankTracks(
        rank: UnifiedRank,
        page: Int,
        pageSize: Int
    ): Flow<Result<UnifiedRankTracksPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(Result.failure(UnsupportedOperationException("QQ 音乐暂不支持榜单详情")))
    }

    override fun getDiscoverFeed(
        platform: MusicPlatform,
        refresh: Boolean
    ): Flow<Result<UnifiedDiscoverFeed>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val result = runCatchingCancellable {
            coroutineScope {
                val dailyDeferred = async { discoverService.getDailyRecommendSongs() }
                val playlistDeferred = async { discoverService.getRecommendedPlaylists(page = 1, size = 25) }
                val newSongsDeferred = async { discoverService.getNewSongs() }
                val newAlbumsDeferred = async { discoverService.getNewAlbums(page = 1, num = 20) }
                val homeFeedDeferred = async { discoverService.getHomeFeed() }

                val dailyRes = dailyDeferred.await()
                val playlistRes = playlistDeferred.await()
                val newSongsRes = newSongsDeferred.await()
                val newAlbumsRes = newAlbumsDeferred.await()
                val homeFeedRes = homeFeedDeferred.await()

                val allFailed = dailyRes.isFailure &&
                    playlistRes.isFailure &&
                    newSongsRes.isFailure &&
                    newAlbumsRes.isFailure &&
                    homeFeedRes.isFailure
                if (allFailed) {
                    throw (playlistRes.exceptionOrNull()
                        ?: newSongsRes.exceptionOrNull()
                        ?: newAlbumsRes.exceptionOrNull()
                        ?: homeFeedRes.exceptionOrNull()
                        ?: dailyRes.exceptionOrNull()
                        ?: IllegalStateException("获取 QQ 音乐发现页数据失败"))
                }

                val homeFeed = homeFeedRes.getOrNull()
                UnifiedDiscoverFeed(
                    platform = MusicPlatform.QQ,
                    dailySongs = dailyRes.getOrNull().orEmpty().map { UnifiedDailySong(track = it) },
                    recommendPlaylists = playlistRes.getOrNull()?.playlists.orEmpty()
                        .ifEmpty { homeFeed?.playlists.orEmpty() },
                    discoverTracks = homeFeed?.tracks.orEmpty(),
                    newSongs = newSongsRes.getOrNull().orEmpty(),
                    newAlbums = newAlbumsRes.getOrNull()?.albums.orEmpty()
                        .ifEmpty { homeFeed?.albums.orEmpty() },
                    recommendPlaylistsHasMore = playlistRes.getOrNull()?.hasMore ?: false
                )
            }
        }
        emit(result)
    }
}
