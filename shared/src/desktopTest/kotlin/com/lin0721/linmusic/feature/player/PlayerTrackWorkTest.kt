package com.lin0721.linmusic.feature.player

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.cache.FakeOnlineState
import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.cache.testMetadataCache
import com.lin0721.linmusic.core.comment.data.CommentRepository
import com.lin0721.linmusic.core.download.SongDownloader
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.EmptyBody
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.NetworkStateProvider
import com.lin0721.linmusic.core.player.LyricsResolver
import com.lin0721.linmusic.core.player.NowPlaying
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlayMode
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.playlistexternal.ExternalSongLikes
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.playlistmutation.PlaylistMutationBus
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.songlike.LoadLikedSongIdsUseCase
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.QQSongIdResolver
import com.lin0721.linmusic.feature.artist.data.ArtistRepository
import com.lin0721.linmusic.feature.player.data.PlayerRepository
import com.lin0721.linmusic.feature.player.domain.SongWikiData
import com.lin0721.linmusic.feature.player.ui.PlayerViewModel
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailResponse
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailV3Request
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailV3Response
import com.lin0721.linmusic.feature.playlist.data.AlbumSubscribeRequest
import com.lin0721.linmusic.feature.playlist.data.AlbumSubscribeResponse
import com.lin0721.linmusic.feature.playlist.data.AlbumWorkRepository
import com.lin0721.linmusic.feature.playlist.data.PlaylistApi
import com.lin0721.linmusic.feature.playlist.data.PlaylistDeleteRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistDeleteResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistDetailRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistDetailResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistSubscribeRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistSubscribeResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistTracksManipulateRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistTracksManipulateResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateCoverRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateCoverResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateDescRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateDescResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateNameRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateNameResponse
import com.lin0721.linmusic.feature.playlist.data.ShowreelDto
import com.lin0721.linmusic.feature.playlist.data.ShowreelSongDto
import com.lin0721.linmusic.feature.playlist.domain.CreatePlaylistAndAddSongUseCase
import com.lin0721.linmusic.feature.playlist.domain.FakeCreateRepository
import com.lin0721.linmusic.feature.playlist.domain.FakePlaylistRepository
import com.lin0721.linmusic.feature.playlist.domain.FakeSongLikeRepository
import com.lin0721.linmusic.feature.playlist.domain.FakeUserPlaylistRepository
import com.lin0721.linmusic.feature.playlist.domain.SongCollectDelegate
import com.lin0721.linmusic.feature.podcast.data.PodcastRepository
import com.lin0721.linmusic.feature.podcast.ui.PodcastPlayerController
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.reflect.KClass

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerTrackWorkTest {

    private lateinit var scheduler: TestCoroutineScheduler
    private lateinit var testDispatcher: kotlinx.coroutines.test.TestDispatcher
    private lateinit var storeScope: CoroutineScope
    private lateinit var repoScope: CoroutineScope
    private lateinit var tempDir: File
    private lateinit var vmStore: ViewModelStore
    private var vmSeq = 0

    @Before
    fun setup() {
        scheduler = TestCoroutineScheduler()
        testDispatcher = StandardTestDispatcher(scheduler)
        Dispatchers.setMain(testDispatcher)
        storeScope = CoroutineScope(testDispatcher + SupervisorJob())
        repoScope = CoroutineScope(testDispatcher + SupervisorJob())
        tempDir = Files.createTempDirectory("player-track-work").toFile()
        vmStore = ViewModelStore()
    }

    @After
    fun tearDown() {
        vmStore.clear()
        storeScope.cancel()
        repoScope.cancel()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun skipRequestWhenTitleHasNoColonAndCacheMissed() = runTest(scheduler) {
        val calls = AtomicInteger(0)
        val workRepo = AlbumWorkRepository(
            playlistApi = stubV3Api {
                calls.incrementAndGet()
                AlbumDetailV3Response(code = 200)
            },
            offline = OfflineFallback(testMetadataCache(), FakeOnlineState(true)),
            scope = repoScope
        )
        val tracks = mapOf(
            1L to Track(id = 1L, name = "Pop Song", al = Album(id = 100L, name = "Pop Album")),
            2L to Track(id = 2L, name = "No Album", al = Album(id = 0L, name = "")),
            3L to Track(id = 3L, name = "Sonata: Allegro", al = Album(id = 200L, name = "Sonata"))
        )
        val controller = FakeController()
        val vm = createViewModel(controller, fakePlayerRepo(tracks), workRepo)

        controller.play(QueueItem(1L, "Pop Song", "Artist", ""))
        advanceUntilIdle()
        assertNull(vm.currentTrackWork.value)
        assertEquals(0, calls.get())

        controller.play(QueueItem(2L, "No Album: Part", "Artist", ""))
        advanceUntilIdle()
        assertNull(vm.currentTrackWork.value)
        assertEquals(0, calls.get())

        controller.play(QueueItem(-5L, "QQ: Track", "Artist", "", external = ExternalTrack(id = "qq5", name = "QQ: Track", artists = "Artist", platform = MusicPlatform.QQ)))
        advanceUntilIdle()
        assertNull(vm.currentTrackWork.value)
        assertEquals(0, calls.get())

        controller.play(QueueItem(3L, "Sonata: Allegro", "Artist", ""))
        advanceUntilIdle()
        assertEquals(1, calls.get())
    }

    @Test
    fun rapidTrackSwitchClearsAndNeverLeaksPreviousWork() = runTest(scheduler) {
        val gates = mapOf(
            10L to CompletableDeferred<AlbumDetailV3Response>(),
            20L to CompletableDeferred<AlbumDetailV3Response>()
        )
        val workRepo = AlbumWorkRepository(
            playlistApi = stubV3Api { gates.getValue(it.id).await() },
            offline = OfflineFallback(testMetadataCache(), FakeOnlineState(true)),
            scope = repoScope
        )
        val tracks = mapOf(
            1L to Track(id = 1L, name = "First: I. Allegro", al = Album(id = 10L, name = "A1")),
            2L to Track(id = 2L, name = "Second: II. Largo", al = Album(id = 20L, name = "A2"))
        )
        val controller = FakeController()
        val vm = createViewModel(controller, fakePlayerRepo(tracks), workRepo)

        controller.play(QueueItem(1L, "First: I. Allegro", "Artist", ""))
        scheduler.runCurrent()
        controller.play(QueueItem(2L, "Second: II. Largo", "Artist", ""))
        scheduler.runCurrent()

        gates.getValue(10L).complete(workResponse("First Work", "1", "I. Allegro"))
        awaitReal { workRepo.peekCached(10L) }
        assertNull(vm.currentTrackWork.value)

        gates.getValue(20L).complete(workResponse("Second Work", "2", "II. Largo"))
        val work = awaitReal { vm.currentTrackWork.value }
        assertEquals(2L, work.songId)
        assertEquals("Second Work", work.workName)
        assertEquals("II. Largo", work.movementName)

        controller.play(QueueItem(1L, "First: I. Allegro", "Artist", ""))
        assertEquals("First Work", awaitReal { vm.currentTrackWork.value?.takeIf { it.songId == 1L } }.workName)
    }

    private fun workResponse(name: String, songId: String, movement: String) = AlbumDetailV3Response(
        code = 200,
        showreels = listOf(
            ShowreelDto(showreelName = "作品集: $name", songList = listOf(ShowreelSongDto(songId, movement)))
        )
    )

    // 缓存读写跑在真实 IO 线程，虚拟时间推进后仍需等待其回流
    private fun <T : Any> awaitReal(value: () -> T?): T {
        repeat(300) {
            scheduler.advanceUntilIdle()
            value()?.let { return it }
            Thread.sleep(10)
        }
        error("等待超时")
    }

    private fun fakePlayerRepo(tracks: Map<Long, Track>) = object : PlayerRepository {
        override fun getSongDetail(songId: Long): Flow<Result<Track>> =
            tracks[songId]?.let { flowOf(Result.success(it)) } ?: emptyFlow()
        override fun getSongDetails(songIds: List<Long>): Flow<Result<List<Track>>> = emptyFlow()
        override fun getSongWiki(songId: Long): Flow<Result<SongWikiData>> = emptyFlow()
        override fun getChorusStartTime(songId: Long): Flow<Result<Long?>> = flowOf(Result.success(null))
        override fun getDynamicCover(songId: Long): Flow<Result<String?>> = flowOf(Result.success(null))
        override fun getMvUrl(songId: Long, resolution: Int): Flow<Result<String?>> = flowOf(Result.success(null))
    }

    private fun stubV3Api(handler: suspend (AlbumDetailV3Request) -> AlbumDetailV3Response) = object : PlaylistApi {
        override suspend fun getAlbumDetailV3(body: AlbumDetailV3Request): AlbumDetailV3Response = handler(body)
        override suspend fun getPlaylistDetail(body: PlaylistDetailRequest): PlaylistDetailResponse = error("unused")
        override suspend fun getAlbumDetail(id: Long, body: EmptyBody): AlbumDetailResponse = error("unused")
        override suspend fun manipulatePlaylistTracks(body: PlaylistTracksManipulateRequest): PlaylistTracksManipulateResponse = error("unused")
        override suspend fun subscribePlaylist(op: String, body: PlaylistSubscribeRequest): PlaylistSubscribeResponse = error("unused")
        override suspend fun subscribeAlbum(op: String, body: AlbumSubscribeRequest): AlbumSubscribeResponse = error("unused")
        override suspend fun updatePlaylistName(body: PlaylistUpdateNameRequest): PlaylistUpdateNameResponse = error("unused")
        override suspend fun updatePlaylistDesc(body: PlaylistUpdateDescRequest): PlaylistUpdateDescResponse = error("unused")
        override suspend fun deletePlaylist(body: PlaylistDeleteRequest): PlaylistDeleteResponse = error("unused")
        override suspend fun updatePlaylistCover(body: PlaylistUpdateCoverRequest): PlaylistUpdateCoverResponse = error("unused")
    }

    private fun testStore(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = storeScope, produceFile = { File(tempDir, name) })

    private fun createViewModel(
        controller: PlaybackController,
        playerRepo: PlayerRepository,
        albumWorkRepo: AlbumWorkRepository
    ): PlayerViewModel {
        val settings = SettingsPreferences(testStore("settings_${vmSeq}.preferences_pb"))
        val userPrefs = UserPreferences(testStore("user_${vmSeq}.preferences_pb"))
        val likeRepo = FakeSongLikeRepository()
        val playbackRepo = unsupportedProxy<PlaybackRepository>()
        val playlistRepo = FakePlaylistRepository()
        val externalStore = PlaylistExternalTrackStore(testStore("ext_${vmSeq}.preferences_pb"))
        val collectDelegate = SongCollectDelegate(
            userPlaylistRepository = FakeUserPlaylistRepository(),
            playlistRepository = playlistRepo,
            songLikeRepository = likeRepo,
            createPlaylistAndAddSongUseCase = CreatePlaylistAndAddSongUseCase(
                FakeCreateRepository(),
                playlistRepo,
                PlaylistMutationBus()
            ),
            userPreferences = userPrefs,
            resourceProvider = testResourceProvider,
            externalStore = externalStore,
            externalSongLikes = ExternalSongLikes(externalStore, userPrefs) { emptyList() },
            settingsPreferences = settings
        )
        val lyricsResolver = LyricsResolver(
            playbackRepository = playbackRepo,
            readLocalLyrics = { null },
            localUriOf = { null },
            processingDispatcher = testDispatcher
        )
        val podcastPlayer = PodcastPlayerController(
            scope = CoroutineScope(testDispatcher),
            repository = unsupportedProxy<PodcastRepository>(),
            userPreferences = userPrefs,
            playbackController = controller,
            resourceProvider = testResourceProvider
        )
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T = PlayerViewModel(
                loadLikedSongIdsUseCase = LoadLikedSongIdsUseCase(userPrefs, likeRepo),
                networkStateProvider = NetworkStateProvider { true },
                playerRepository = playerRepo,
                playbackRepository = playbackRepo,
                artistRepository = unsupportedProxy<ArtistRepository>(),
                commentRepository = unsupportedProxy<CommentRepository>(),
                songLikeRepository = likeRepo,
                songCollectDelegate = collectDelegate,
                playerManager = controller,
                userPreferences = userPrefs,
                settingsPreferences = settings,
                resourceProvider = testResourceProvider,
                songDownloadManager = unsupportedProxy<SongDownloader>(),
                lyricsResolver = lyricsResolver,
                podcastPlayer = podcastPlayer,
                qqSongIdResolver = QQSongIdResolver(null),
                albumWorkRepository = albumWorkRepo
            ) as T
        }
        return ViewModelProvider.create(vmStore, factory)["vm_${vmSeq++}", PlayerViewModel::class]
    }

    private class FakeController : PlaybackController {
        private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
        private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
        private val _currentItem = MutableStateFlow<QueueItem?>(null)

        override val isPlaying: StateFlow<Boolean> = MutableStateFlow(false)
        override val playWhenReady: StateFlow<Boolean> = MutableStateFlow(false)
        override val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying
        override val currentPosition: StateFlow<Long> = MutableStateFlow(0L)
        override val duration: StateFlow<Long> = MutableStateFlow(0L)
        override val sleepTimerRemaining: StateFlow<Long> = MutableStateFlow(0L)
        override val playContext: StateFlow<String?> = MutableStateFlow(null)
        override val playSource: StateFlow<PlaySource?> = MutableStateFlow(null)
        override val currentIndex: StateFlow<Int> = MutableStateFlow(0)
        override val playMode: StateFlow<PlayMode> = MutableStateFlow(PlayMode.LIST_LOOP)
        override val queue: StateFlow<List<QueueItem>> = _queue
        override val currentQueueItem: StateFlow<QueueItem?> = _currentItem
        override val previousQueueItem: StateFlow<QueueItem?> = MutableStateFlow(null)
        override val nextQueueItem: StateFlow<QueueItem?> = MutableStateFlow(null)

        fun play(item: QueueItem) {
            _queue.value = listOf(item)
            _currentItem.value = item
            _nowPlaying.value = NowPlaying(item.songId.toString(), item.title, item.artist, item.coverUrl)
        }

        override suspend fun initController() = Unit
        override fun playQueue(items: List<QueueItem>, startIndex: Int, playContext: String?, source: PlaySource?, startPositionMs: Long) = Unit
        override fun playAudio(songId: Long, url: String, title: String, artist: String, coverUrl: String, startPosition: Long, playContext: String?) = Unit
        override fun addToPlayNext(items: List<QueueItem>) = Unit
        override fun appendToQueue(items: List<QueueItem>) = Unit
        override fun extendQueue(source: PlaySource, items: List<QueueItem>) = Unit
        override fun playNext() = Unit
        override fun playPrevious() = Unit
        override fun skipToPrevious() = Unit
        override fun playAtIndex(index: Int) = Unit
        override fun removeFromQueue(index: Int) = Unit
        override fun moveInQueue(from: Int, to: Int) = Unit
        override fun clearQueue() = Unit
        override fun stopAndClearQueue() = Unit
        override fun toggleShuffle() = Unit
        override fun toggleRepeat() = Unit
        override fun rotatePlayMode() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun togglePlayPause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun reloadCurrentTrack() = Unit
        override fun setSleepTimer(minutes: Int) = Unit
        override fun setPositionUpdateInterval(intervalMs: Long) = Unit
        override fun cancelPendingSkip(): Boolean = false
        override fun disableRoaming() = Unit
        override fun disableIntelligence() = Unit
        override fun startPersonalFm(items: List<QueueItem>) = Unit
        override fun disablePersonalFm() = Unit
        override fun trashCurrentFmSong() = Unit
        override fun switchPersonalFmMode(mode: PersonalFmMode) = Unit
    }

    private inline fun <reified T : Any> unsupportedProxy(): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java)
    ) { _, method, _ ->
        when {
            method.returnType == Flow::class.java -> emptyFlow<Any>()
            method.returnType == StateFlow::class.java -> MutableStateFlow<Any?>(null)
            method.returnType == Void.TYPE -> Unit
            else -> throw UnsupportedOperationException("unused ${method.name}")
        }
    } as T
}
