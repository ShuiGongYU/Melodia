package com.lin0721.linmusic.desktop.data.local

import com.lin0721.linmusic.core.download.DownloadRecord
import com.lin0721.linmusic.core.localmusic.data.DesktopJsonImporter
import com.lin0721.linmusic.core.localmusic.data.LocalLibraryRepository as SharedLocalLibraryRepository
import com.lin0721.linmusic.core.localmusic.domain.LocalTrackLookup
import com.lin0721.linmusic.core.localmusic.domain.toPlaylistUnifiedTrack
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.localmusic.data.LocalMatchService
import com.lin0721.linmusic.core.localmusic.data.LocalPlaylistRepository
import com.lin0721.linmusic.core.localmusic.db.LocalMusicDatabase
import com.lin0721.linmusic.core.localmusic.db.LocalMusicDatabaseFactory
import com.lin0721.linmusic.core.localmusic.db.LocalTrackDao
import com.lin0721.linmusic.core.localmusic.db.LocalTrackEntity
import com.lin0721.linmusic.core.localmusic.domain.LocalPlaylist as SharedLocalPlaylist
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.OnlineStateProvider
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.desktop.data.download.DesktopDownloadPreferences
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.HotSearch
import com.lin0721.linmusic.feature.search.domain.PlaylistTag
import com.lin0721.linmusic.feature.search.domain.SearchPageResult
import com.lin0721.linmusic.feature.search.domain.SearchResultItem
import com.lin0721.linmusic.feature.search.domain.SearchSuggestion
import com.lin0721.linmusic.feature.search.domain.SearchType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

class LocalLibraryRepositoryTest {

    private class FakeSearch(private val results: List<Track>) : SearchRepository {
        var calls = 0
        override fun getDefaultSearchKeyword(): Flow<Result<String>> = emptyFlow()
        override fun search(keyword: String, type: SearchType, offset: Int, limit: Int): Flow<Result<SearchPageResult>> {
            calls++
            return flowOf(Result.success(SearchPageResult(results.map { SearchResultItem.SongItem(it) }, results.size, false, results.size)))
        }
        override fun getHotSearches(): Flow<Result<List<HotSearch>>> = emptyFlow()
        override fun getPlaylistTags(): Flow<Result<List<PlaylistTag>>> = emptyFlow()
        override fun getSuggestions(keyword: String): Flow<Result<List<SearchSuggestion>>> = emptyFlow()
    }

    private object Online : OnlineStateProvider {
        override val online: StateFlow<Boolean> = MutableStateFlow(true)
    }

    private lateinit var dir: File
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-local-repo").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun silentWav(file: File) {
        file.parentFile.mkdirs()
        val format = AudioFormat(8000f, 16, 1, true, false)
        val frames = 8000L * 70
        AudioInputStream(ByteArrayInputStream(ByteArray((frames * 2).toInt())), format, frames).use {
            AudioSystem.write(it, AudioFileFormat.Type.WAVE, file)
        }
    }

    private fun downloadPreferences() =
        DesktopDownloadPreferences(PreferencesStores.get(File(dir, "download.preferences_pb")))

    private fun libraryPreferences() =
        LocalLibraryPreferences(PreferencesStores.get(File(dir, "local_library_prefs.preferences_pb")))

    private fun repository(
        search: SearchRepository,
        legacyJson: File? = null,
        downloads: DesktopDownloadPreferences = downloadPreferences(),
        libraryPrefs: LocalLibraryPreferences? = null,
        loadFilter: (suspend () -> LocalScanFilter)? = null,
        saveFilter: (suspend (LocalScanFilter) -> Unit)? = null,
        loadSources: (suspend () -> LocalLibrarySources)? = null,
        updateSources: (suspend ((LocalLibrarySources) -> LocalLibrarySources) -> LocalLibrarySources)? = null,
        downloadDirProvider: suspend () -> File? = { null },
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        syncDao: (LocalTrackDao) -> LocalTrackDao = { it }
    ): LocalLibraryRepository {
        val db = LocalMusicDatabase.build(LocalMusicDatabaseFactory(dir).createBuilder())
        val sharedLib = SharedLocalLibraryRepository(syncDao(db.localTrackDao()))
        val sharedPlaylists = LocalPlaylistRepository(db.localPlaylistDao(), sharedLib)
        return LocalLibraryRepository(
            sharedLibrary = sharedLib,
            sharedPlaylists = sharedPlaylists,
            trackDao = db.localTrackDao(),
            playlistDao = db.localPlaylistDao(),
            jsonImporter = DesktopJsonImporter(db.localTrackDao(), db.localPlaylistDao()),
            matchService = LocalMatchService(search),
            scanner = LocalScanner { File(dir, "covers") },
            downloadPreferences = downloads,
            onlineState = Online,
            scope = scope,
            legacyJsonFile = legacyJson,
            loadFilter = loadFilter ?: (libraryPrefs?.let { it::loadFilter } ?: { LocalScanFilter() }),
            saveFilter = saveFilter ?: (libraryPrefs?.let { it::saveFilter } ?: {}),
            loadSources = loadSources ?: (libraryPrefs?.let { it::loadSources } ?: { LocalLibrarySources() }),
            updateSources = updateSources ?: (libraryPrefs?.let { it::updateSources } ?: { transform -> transform(LocalLibrarySources()) }),
            downloadDirProvider = downloadDirProvider,
            ioDispatcher = ioDispatcher
        )
    }

    private suspend fun awaitTrack(repo: LocalLibraryRepository, predicate: (LocalTrack) -> Boolean): LocalTrack =
        withTimeout(10_000) {
            var found = repo.data.value.tracks.firstOrNull(predicate)
            while (found == null) {
                delay(50)
                found = repo.data.value.tracks.firstOrNull(predicate)
            }
            found
        }

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(10_000) {
            while (!condition()) delay(50)
        }
    }

    @Test
    fun folderPlaylistScansAndAutoMatches() = runBlocking {
        val music = File(dir, "music")
        silentWav(File(music, "周杰伦 - 晴天.wav"))
        val search = FakeSearch(listOf(Track(id = 186016, name = "晴天", ar = listOf(Artist(name = "周杰伦")), dt = 70_000)))
        val repo = repository(search)

        val id = repo.createPlaylist("", music)
        val matched = awaitTrack(repo) { it.matchState == LocalMatchState.AUTO }
        // 歌单摘要与 songId 索引由 data 异步派生，CI 上可能晚于 data 更新
        awaitCondition { repo.pathForSongId(186016L) != null && repo.summaries.value.any { it.id == id } && repo.summaries.value.single { it.id == id }.trackCount == 1 }
        assertEquals(186016L, matched.songId)
        assertEquals("music", repo.summaries.value.single { it.id == id }.name)
        assertEquals(1, repo.tracksOf(id).first().size)
        assertEquals(matched.path, repo.pathForSongId(186016L))
    }

    @Test
    fun manualMatchAndDetachSurviveRescan() = runBlocking {
        val music = File(dir, "music")
        silentWav(File(music, "某人 - 冷门歌.wav"))
        val repo = repository(FakeSearch(emptyList()))
        repo.createPlaylist("测试", music)
        val track = awaitTrack(repo) { it.matchState == LocalMatchState.NOT_FOUND }

        repo.setManualMatch(track.path, 42L)
        awaitTrack(repo) { it.matchState == LocalMatchState.MANUAL && it.songId == 42L }
        repo.rescan()
        delay(500)
        assertEquals(42L, repo.data.value.tracks.single().songId)

        repo.detachMatch(track.path)
        val detached = awaitTrack(repo) { it.matchState == LocalMatchState.DETACHED }
        assertEquals(null, detached.songId)
    }

    @Test
    fun removingPlaylistPrunesItsTracksAndPersists() = runBlocking {
        val music = File(dir, "music")
        silentWav(File(music, "a.wav"))
        val repo = repository(FakeSearch(emptyList()))
        val id = repo.createPlaylist("待删", music)
        awaitTrack(repo) { true }

        repo.removePlaylist(id)
        withTimeout(5_000) {
            while (repo.data.value.playlists.isNotEmpty()) delay(50)
        }
        assertTrue(music.listFiles()!!.any { it.name == "a.wav" })
    }

    @Test
    fun importsLegacyJsonOnStartupAndRenamesToBak() = runBlocking {
        val legacyJson = File(dir, "local_library.json")
        legacyJson.writeText("""{"playlists":[{"id":1,"name":"旧歌单","createdAt":100}],"tracks":[]}""")
        val repo = repository(FakeSearch(emptyList()), legacyJson = legacyJson)
        withTimeout(10_000) {
            while (repo.data.value.playlists.isEmpty()) delay(50)
        }
        assertEquals("旧歌单", repo.data.value.playlists.first().name)
        assertTrue(File(dir, "local_library.json.bak").isFile)
    }

    @Test
    fun keepsLegacyJsonWhenImportFails() = runBlocking {
        val legacyJson = File(dir, "local_library.json")
        legacyJson.writeText("{ invalid json")
        val repo = repository(FakeSearch(emptyList()), legacyJson = legacyJson)
        delay(300)
        assertTrue(legacyJson.isFile)
        assertTrue(!File(dir, "local_library.json.bak").exists())
        assertTrue(repo.data.value.playlists.isEmpty())
    }

    private suspend fun awaitPlaylist(
        repo: LocalLibraryRepository,
        id: Long,
        predicate: (SharedLocalPlaylist) -> Boolean
    ): SharedLocalPlaylist = withTimeout(10_000) {
        var found = repo.playlists.value.firstOrNull { it.id == id && predicate(it) }
        while (found == null) {
            delay(50)
            found = repo.playlists.value.firstOrNull { it.id == id && predicate(it) }
        }
        found
    }

    private fun record(songId: Long, file: File, trackId: TrackId = TrackId.netease(songId)) = DownloadRecord(
        songId = songId,
        mediaStoreUri = file.path,
        quality = "lossless",
        downloadedAt = 1L,
        fileSize = file.length(),
        songName = file.nameWithoutExtension,
        artistName = "Artist",
        trackId = trackId
    )

    @Test
    fun toggleAddsRemovesAndAddsAgain() = runBlocking {
        val music = File(dir, "music")
        val song = File(music, "a.wav").also(::silentWav)
        val repo = repository(FakeSearch(emptyList()))
        repo.createPlaylist("来源", music)
        val target = repo.createPlaylist("目标")
        awaitTrack(repo) { true }

        val empty = awaitPlaylist(repo, target) { it.tracks.isEmpty() }
        assertEquals(false, repo.togglePlaylistMembership(empty, song.path).getOrThrow())
        val added = awaitPlaylist(repo, target) { it.tracks.size == 1 }
        assertEquals(true, repo.togglePlaylistMembership(added, song.path).getOrThrow())
        val removed = awaitPlaylist(repo, target) { it.tracks.isEmpty() }
        assertEquals(false, repo.togglePlaylistMembership(removed, song.path).getOrThrow())
        awaitPlaylist(repo, target) { it.tracks.size == 1 }
        assertTrue(song.isFile)
    }

    @Test
    fun folderSourcedTrackCanBeRemovedAndAddedBack() = runBlocking {
        val music = File(dir, "music")
        val song = File(music, "a.wav").also(::silentWav)
        val repo = repository(FakeSearch(emptyList()))
        val id = repo.createPlaylist("文件夹歌单", music)
        val withTrack = awaitPlaylist(repo, id) { it.tracks.size == 1 }

        assertEquals(true, repo.togglePlaylistMembership(withTrack, song.path).getOrThrow())
        val removed = awaitPlaylist(repo, id) { it.tracks.isEmpty() }
        repo.rescan()
        delay(500)
        assertTrue(repo.playlists.value.single { it.id == id }.tracks.isEmpty())

        assertEquals(false, repo.togglePlaylistMembership(removed, song.path).getOrThrow())
        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        Unit
    }

    @Test
    fun createPlaylistWithUnindexedTrackAddsIt() = runBlocking {
        val song = File(dir, "music/a.wav").also(::silentWav)
        val repo = repository(FakeSearch(emptyList()))

        repo.createPlaylistWithTrack("新歌单", song.path).getOrThrow()

        withTimeout(10_000) {
            while (repo.playlists.value.none { it.name == "新歌单" && it.tracks.size == 1 }) delay(50)
        }
    }

    // 首次派发来自启动扫描，此时曲库快照已读完
    private class FirstDispatchGate : CoroutineDispatcher() {
        val reached = CompletableDeferred<Unit>()
        private val held = AtomicReference<Runnable?>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (reached.isCompleted) {
                Dispatchers.IO.dispatch(context, block)
            } else {
                held.set(block)
                reached.complete(Unit)
            }
        }

        fun release() {
            held.getAndSet(null)?.let { Dispatchers.IO.dispatch(EmptyCoroutineContext, it) }
        }
    }

    private class SyncSignalDao(
        private val dao: LocalTrackDao,
        private val synced: CompletableDeferred<Unit>
    ) : LocalTrackDao by dao {
        override suspend fun applySync(upserts: List<LocalTrackEntity>, deleteLocations: Collection<String>) {
            dao.applySync(upserts, deleteLocations)
            synced.complete(Unit)
        }
    }

    @Test
    fun trackAddedDuringScanSurvivesPrune() = runBlocking {
        val song = File(dir, "music/a.wav").also(::silentWav)
        val gate = FirstDispatchGate()
        val synced = CompletableDeferred<Unit>()
        val repo = repository(FakeSearch(emptyList()), ioDispatcher = gate, syncDao = { SyncSignalDao(it, synced) })
        withTimeout(10_000) { gate.reached.await() }

        repo.createPlaylistWithTrack("新歌单", song.path).getOrThrow()
        gate.release()
        withTimeout(10_000) { synced.await() }

        val playlist = repo.sharedPlaylists.observePlaylists().first().single { it.name == "新歌单" }
        assertEquals(1, playlist.tracks.size)
    }

    @Test
    fun addFilesIndexesBeforeJoiningPlaylist() = runBlocking {
        val song = File(dir, "music/a.wav").also(::silentWav)
        val repo = repository(FakeSearch(emptyList()))
        val id = repo.createPlaylist("歌单")

        repo.addFiles(id, listOf(song))

        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        Unit
    }

    @Test
    fun createPlaylistWithMissingFileLeavesNoEmptyPlaylist() = runBlocking {
        val repo = repository(FakeSearch(emptyList()))

        assertTrue(repo.createPlaylistWithTrack("新歌单", File(dir, "music/gone.wav").path).isFailure)

        assertTrue(repo.sharedPlaylists.observePlaylists().first().none { it.name == "新歌单" })
    }

    @Test
    fun deletingTrackFileCleansRecordsForThatPathOnly() = runBlocking {
        val music = File(dir, "music")
        val target = File(music, "a.wav").also(::silentWav)
        val other = File(music, "b.wav").also(::silentWav)
        val prefs = downloadPreferences()
        prefs.addRecords(listOf(record(7L, target), record(7L, other, TrackId.kugou("hash"))))
        val repo = repository(FakeSearch(emptyList()), downloads = prefs)
        val id = repo.createPlaylist("歌单", music)
        awaitPlaylist(repo, id) { it.tracks.size == 2 }

        assertTrue(repo.deleteTrackFile(target.path))

        assertTrue(!target.exists())
        assertTrue(other.isFile)
        assertEquals(listOf(other.path), prefs.records.first().map { it.mediaStoreUri })
        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        awaitCondition { repo.data.value.tracks.none { it.path == target.path } }
    }

    @Test
    fun deletingMissingFileStillCleansRecords() = runBlocking {
        val gone = File(dir, "music/gone.wav")
        val prefs = downloadPreferences()
        prefs.addRecord(record(9L, gone))
        val repo = repository(FakeSearch(emptyList()), downloads = prefs)

        assertTrue(repo.deleteTrackFile(gone.path))

        assertTrue(prefs.records.first().isEmpty())
    }

    @Test
    fun failedDeletionKeepsRecords() = runBlocking {
        val music = File(dir, "music")
        val song = File(music, "a.wav").also(::silentWav)
        val prefs = downloadPreferences()
        prefs.addRecord(record(7L, song))
        val repo = repository(FakeSearch(emptyList()), downloads = prefs)
        val id = repo.createPlaylist("歌单", music)
        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        awaitCondition { repo.data.value.tracks.size == 1 }

        assumeTrue(music.setWritable(false) && !music.canWrite())
        try {
            assertTrue(!repo.deleteTrackFile(song.path))
        } finally {
            music.setWritable(true)
        }

        assertTrue(song.isFile)
        assertEquals(1, prefs.records.first().size)
        assertEquals(1, repo.data.value.tracks.size)
        assertEquals(1, repo.playlists.value.single { it.id == id }.tracks.size)
    }

    @Test
    fun desktopLocalTrackConvertsWithMatchingHashAndQueueLocalUriLookup() = runBlocking {
        val song = File(dir, "music/demo.wav").also(::silentWav)
        val repo = repository(FakeSearch(emptyList()))
        repo.createPlaylist("歌单", song.parentFile)
        val indexed = awaitTrack(repo) { true }

        val entry = indexed.toSharedTrack().toPlaylistUnifiedTrack()
        val sharedTracks = repo.sharedLibrary.observeAllTracks().first()
        val lookup = LocalTrackLookup(sharedTracks) { "file:///cache/demo.jpg" }
        val resolved = lookup.resolveUnified(entry)

        assertEquals(normalizePath(song.path), resolved.localUri)
        assertEquals("file:///cache/demo.jpg", resolved.coverUrl)

        val queueItem = QueueItem.fromUnified(resolved)
        val localUriOf: (Long) -> String? = { songId ->
            listOf(queueItem).firstOrNull { it.songId == songId }?.localUri?.takeIf { it.isNotBlank() }
                ?: repo.pathForSongId(songId)
        }
        assertTrue(queueItem.songId < 0L)
        assertEquals(normalizePath(song.path), localUriOf(queueItem.songId))
    }

    @Test
    fun librarySourcesAddDeduplicateRemoveAndPersistAcrossRestart() = runBlocking {
        val folderA = File(dir, "folderA")
        val songA = File(folderA, "a.wav").also(::silentWav)
        val songB = File(dir, "single/b.wav").also(::silentWav)
        val prefs = libraryPreferences()
        val repo1 = repository(FakeSearch(emptyList()), libraryPrefs = prefs)

        repo1.addLibraryFolder(folderA)
        repo1.addLibraryFolder(File(folderA.path.replace('/', File.separatorChar) + "/."))
        repo1.addLibraryFiles(listOf(songA, songB, songB))
        awaitCondition {
            repo1.librarySources.value.folders.size == 1 &&
                repo1.librarySources.value.files.size == 2 &&
                repo1.data.value.tracks.size == 2
        }

        val excluded = File(folderA, "excluded")
        repo1.updateFilter(LocalScanFilter(minDurationSec = 30, excludedFolders = listOf(excluded.path, excluded.path)))
        withTimeout(10_000) {
            while (prefs.loadFilter().minDurationSec != 30 ||
                prefs.loadFilter().excludedFolders != listOf(normalizePath(excluded.path))
            ) delay(50)
        }

        val repo2 = repository(FakeSearch(emptyList()), libraryPrefs = prefs)
        awaitCondition {
            repo2.librarySources.value.folders == listOf(normalizePath(folderA.path)) &&
                repo2.librarySources.value.files.size == 2 &&
                repo2.data.value.filter.minDurationSec == 30 &&
                repo2.data.value.filter.excludedFolders == listOf(normalizePath(excluded.path))
        }

        repo2.removeLibraryFolder(folderA.path)
        awaitCondition { repo2.librarySources.value.folders.isEmpty() }
        assertTrue(songA.isFile)
    }

    @Test
    fun scanIncludesDownloadDirectoryAndUpdatesDynamically() = runBlocking {
        val dl1 = File(dir, "dl1")
        val dl2 = File(dir, "dl2")
        val song1 = File(dl1, "one.wav").also(::silentWav)
        val song2 = File(dl2, "two.wav").also(::silentWav)
        val currentDl = AtomicReference(dl1)
        val repo = repository(FakeSearch(emptyList()), downloadDirProvider = { currentDl.get() })

        awaitTrack(repo) { it.path == normalizePath(song1.path) }

        currentDl.set(dl2)
        repo.rescan()
        awaitTrack(repo) { it.path == normalizePath(song2.path) }
        awaitCondition { repo.data.value.tracks.none { it.path == normalizePath(song1.path) } }
    }

    @Test
    fun unavailableBoundFolderAndDownloadDirPreserveTracks() = runBlocking {
        val bound = File(dir, "bound")
        val volume = File(dir, "usb")
        val dl = File(volume, "dl")
        val boundSong = File(bound, "a.wav").also(::silentWav)
        val dlSong = File(dl, "b.wav").also(::silentWav)
        val prefs = libraryPreferences()
        val repo = repository(FakeSearch(emptyList()), libraryPrefs = prefs, downloadDirProvider = { dl })

        repo.addLibraryFolder(bound)
        awaitCondition {
            repo.data.value.tracks.any { it.path == normalizePath(boundSong.path) } &&
                repo.data.value.tracks.any { it.path == normalizePath(dlSong.path) }
        }

        val boundMoved = File(dir, "bound_unmounted")
        val volumeMoved = File(dir, "usb_unmounted")
        assertTrue(bound.renameTo(boundMoved))
        assertTrue(volume.renameTo(volumeMoved))
        try {
            repo.rescan()
            delay(500)
            assertTrue(repo.data.value.tracks.any { it.path == normalizePath(boundSong.path) })
            assertTrue(repo.data.value.tracks.any { it.path == normalizePath(dlSong.path) })
        } finally {
            boundMoved.renameTo(bound)
            volumeMoved.renameTo(volume)
        }
    }

    @Test
    fun unmountedDriveKeepsPlaylistFolderTracksAndLikes() = runBlocking {
        val volume = File(dir, "usb")
        val folderSong = File(volume, "album/a.wav").also(::silentWav)
        val singleSong = File(volume, "single/b.wav").also(::silentWav)
        val deletedSong = File(dir, "music/c.wav").also(::silentWav)
        silentWav(File(dir, "music/keep.wav"))
        val repo = repository(FakeSearch(emptyList()))
        val folderPlaylist = repo.createPlaylist("文件夹歌单", folderSong.parentFile)
        repo.createPlaylist("本机歌单", deletedSong.parentFile)
        val manualPlaylist = repo.createPlaylist("单曲歌单")
        repo.addFiles(manualPlaylist, listOf(singleSong))
        awaitPlaylist(repo, manualPlaylist) { it.tracks.size == 1 }
        awaitPlaylist(repo, folderPlaylist) { it.tracks.size == 1 }
        awaitTrack(repo) { it.path == deletedSong.path }
        repo.setManualMatch(folderSong.path, 42L)
        awaitTrack(repo) { it.path == folderSong.path && it.songId == 42L }
        repo.toggleLiked(singleSong.path)
        awaitCondition { repo.isLiked(singleSong.path) }

        assertTrue(volume.renameTo(File(dir, "usb_unmounted")))
        assertTrue(deletedSong.delete())
        repo.rescan()
        awaitCondition { repo.data.value.tracks.none { it.path == deletedSong.path } }

        assertEquals(42L, repo.data.value.tracks.single { it.path == folderSong.path }.songId)
        awaitPlaylist(repo, folderPlaylist) { it.tracks.size == 1 }
        awaitPlaylist(repo, manualPlaylist) { it.tracks.size == 1 }
        assertTrue(repo.isLiked(singleSong.path))

        repo.removePlaylist(folderPlaylist)
        awaitCondition { repo.data.value.tracks.none { it.path == folderSong.path } }
    }

    @Test
    fun emptyMountPointKeepsBoundTracksUntilUnbound() = runBlocking {
        val mount = File(dir, "mnt")
        val song = File(mount, "a.wav").also(::silentWav)
        val syncs = AtomicInteger()
        val repo = repository(FakeSearch(emptyList()), syncDao = { SyncCountingDao(it, syncs) })
        val id = repo.createPlaylist("歌单", mount)
        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        repo.toggleLiked(song.path)
        awaitCondition { repo.isLiked(song.path) && syncs.get() == 2 }

        assertTrue(mount.renameTo(File(dir, "mnt_unmounted")) && mount.mkdir())
        repo.rescan()
        awaitCondition { syncs.get() == 3 }

        assertEquals(song.path, repo.sharedLibrary.observeAllTracks().first().single().location)
        assertTrue(song.path in repo.sharedPlaylists.likedLocations.first())

        repo.removeFolder(id, mount.path)
        awaitCondition { repo.data.value.tracks.isEmpty() }
    }

    @Test
    fun deletedAlbumUnderOnlineFolderPrunesLikedTrack() = runBlocking {
        val music = File(dir, "music")
        val song = File(music, "album/a.wav").also(::silentWav)
        silentWav(File(music, "keep.wav"))
        val repo = repository(FakeSearch(emptyList()), libraryPrefs = libraryPreferences())
        repo.addLibraryFolder(music)
        awaitTrack(repo) { it.path == song.path }
        repo.toggleLiked(song.path)
        awaitCondition { repo.isLiked(song.path) }

        assertTrue(song.parentFile.deleteRecursively())
        repo.rescan()

        awaitCondition { repo.data.value.tracks.none { it.path == song.path } }
    }

    // 首次派发检查来源是否在线，第二次派发遍历文件
    private class UnplugBeforeCollectDispatcher(private val unplug: () -> Unit) : CoroutineDispatcher() {
        private val dispatches = AtomicInteger()

        @Volatile
        var armed = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (armed && dispatches.incrementAndGet() == 2) unplug()
            Dispatchers.IO.dispatch(context, block)
        }
    }

    private class SyncCountingDao(private val dao: LocalTrackDao, private val count: AtomicInteger) : LocalTrackDao by dao {
        override suspend fun applySync(upserts: List<LocalTrackEntity>, deleteLocations: Collection<String>) {
            dao.applySync(upserts, deleteLocations)
            count.incrementAndGet()
        }
    }

    @Test
    fun driveUnpluggedDuringScanKeepsPlaylistTracks() = runBlocking {
        val volume = File(dir, "usb")
        val song = File(volume, "album/a.wav").also(::silentWav)
        val dispatcher = UnplugBeforeCollectDispatcher { check(volume.renameTo(File(dir, "usb_unmounted"))) }
        val syncs = AtomicInteger()
        val repo = repository(FakeSearch(emptyList()), ioDispatcher = dispatcher, syncDao = { SyncCountingDao(it, syncs) })
        val id = repo.createPlaylist("歌单", song.parentFile)
        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        repo.toggleLiked(song.path)
        awaitCondition { repo.isLiked(song.path) && syncs.get() == 2 }

        dispatcher.armed = true
        repo.rescan()
        awaitCondition { syncs.get() == 3 }

        assertTrue(!volume.exists())
        assertEquals(song.path, repo.sharedLibrary.observeAllTracks().first().single().location)
        assertTrue(song.path in repo.sharedPlaylists.likedLocations.first())
    }

    @Test
    fun filteredPlaylistTrackSurvivesRescan() = runBlocking {
        val hidden = File(dir, "hidden/a.wav").also(::silentWav)
        val deletedSong = File(dir, "music/b.wav").also(::silentWav)
        silentWav(File(dir, "music/keep.wav"))
        val repo = repository(FakeSearch(emptyList()))
        repo.createPlaylist("本机歌单", deletedSong.parentFile)
        val id = repo.createPlaylist("单曲歌单")
        repo.addFiles(id, listOf(hidden))
        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        awaitTrack(repo) { it.path == deletedSong.path }

        repo.updateFilter(LocalScanFilter(excludedFolders = listOf(hidden.parent)))
        awaitPlaylist(repo, id) { it.tracks.isEmpty() }
        assertTrue(deletedSong.delete())
        repo.rescan()
        awaitCondition { repo.data.value.tracks.none { it.path == deletedSong.path } }

        repo.updateFilter(LocalScanFilter())
        awaitPlaylist(repo, id) { it.tracks.size == 1 }
        Unit
    }

    @Test
    fun deletedDownloadDirPrunesItsTracks() = runBlocking {
        val dl = File(dir, "dl")
        val song = File(dl, "a.wav").also(::silentWav)
        val repo = repository(FakeSearch(emptyList()), libraryPrefs = libraryPreferences(), downloadDirProvider = { dl })
        awaitTrack(repo) { it.path == normalizePath(song.path) }

        assertTrue(dl.deleteRecursively())
        repo.rescan()

        awaitCondition { repo.data.value.tracks.none { it.path == normalizePath(song.path) } }
    }

    @Test
    fun foldersDifferingOnlyInCaseAreBothScanned() = runBlocking {
        val upper = File(File(dir, "Music"), "a.wav").also(::silentWav)
        val lower = File(File(dir, "music"), "b.wav").also(::silentWav)
        assumeTrue(!File(dir, "music/a.wav").exists())
        val repo = repository(FakeSearch(emptyList()), libraryPrefs = libraryPreferences())

        repo.addLibraryFolder(upper.parentFile)
        repo.addLibraryFolder(lower.parentFile)

        awaitCondition { repo.data.value.tracks.map { it.path }.containsAll(listOf(upper.path, lower.path).map(::normalizePath)) }
        assertEquals(2, repo.librarySources.value.folders.size)
    }

    @Test
    fun boundSingleFilePreservedWhenParentMissingAndPrunedWhenFileDeleted() = runBlocking {
        val parent = File(dir, "external")
        val song = File(parent, "solo.wav").also(::silentWav)
        val prefs = libraryPreferences()
        val repo = repository(FakeSearch(emptyList()), libraryPrefs = prefs)

        repo.addLibraryFiles(listOf(song))
        awaitTrack(repo) { it.path == normalizePath(song.path) }

        val moved = File(dir, "external_unmounted")
        assertTrue(parent.renameTo(moved))
        try {
            repo.rescan()
            delay(500)
            assertTrue(repo.data.value.tracks.any { it.path == normalizePath(song.path) })
        } finally {
            moved.renameTo(parent)
        }

        assertTrue(song.delete())
        repo.rescan()
        awaitCondition { repo.data.value.tracks.none { it.path == normalizePath(song.path) } }
    }

    @Test
    fun removingLibraryFolderPrunesUnreferencedButKeepsPlaylistAndDownloadedTracks() = runBlocking {
        val music = File(dir, "music")
        val unref = File(music, "unref.wav").also(::silentWav)
        val inPlaylist = File(music, "playlist.wav").also(::silentWav)
        val downloaded = File(music, "dl.wav").also(::silentWav)
        val dlPrefs = downloadPreferences()
        dlPrefs.addRecord(record(55L, downloaded))
        val libPrefs = libraryPreferences()
        val repo = repository(FakeSearch(emptyList()), downloads = dlPrefs, libraryPrefs = libPrefs)

        repo.addLibraryFolder(music)
        awaitCondition { repo.data.value.tracks.size == 3 }

        val pid = repo.createPlaylist("保留歌单")
        repo.addFiles(pid, listOf(inPlaylist))
        awaitPlaylist(repo, pid) { it.tracks.size == 1 }

        repo.removeLibraryFolder(music.path)
        awaitCondition { repo.data.value.tracks.none { it.path == normalizePath(unref.path) } }
        assertTrue(repo.data.value.tracks.any { it.path == normalizePath(inPlaylist.path) })
        assertTrue(repo.data.value.tracks.any { it.path == normalizePath(downloaded.path) })
        assertTrue(unref.isFile)
    }

    @Test
    fun libraryFileAddedDuringScanSurvivesPrune() = runBlocking {
        val song = File(dir, "single/race.wav").also(::silentWav)
        val gate = FirstDispatchGate()
        val synced = CompletableDeferred<Unit>()
        val prefs = libraryPreferences()
        val repo = repository(
            FakeSearch(emptyList()),
            libraryPrefs = prefs,
            ioDispatcher = gate,
            syncDao = { SyncSignalDao(it, synced) }
        )
        withTimeout(10_000) { gate.reached.await() }

        repo.addLibraryFiles(listOf(song))
        awaitCondition { repo.librarySources.value.files.contains(normalizePath(song.path)) }
        gate.release()
        withTimeout(10_000) { synced.await() }

        assertTrue(repo.data.value.tracks.any { it.path == normalizePath(song.path) })
    }

    @Test
    fun deletingTrackFileRemovesItFromLibrarySources() = runBlocking {
        val song = File(dir, "single/del.wav").also(::silentWav)
        val prefs = libraryPreferences()
        val repo = repository(FakeSearch(emptyList()), libraryPrefs = prefs)

        repo.addLibraryFiles(listOf(song))
        awaitCondition {
            repo.librarySources.value.files.contains(normalizePath(song.path)) &&
                repo.data.value.tracks.any { it.path == normalizePath(song.path) }
        }

        assertTrue(repo.deleteTrackFile(song.path))
        assertTrue(!song.exists())
        assertTrue(repo.librarySources.value.files.isEmpty())
        assertTrue(prefs.loadSources().files.isEmpty())
    }

    @Test
    fun failingFilterAndSourceLoadDoesNotBlockReady() = runBlocking {
        val music = File(dir, "music")
        val song = File(music, "ok.wav").also(::silentWav)
        val repo = repository(
            FakeSearch(emptyList()),
            loadFilter = { throw IllegalStateException("filter read failed") },
            loadSources = { throw IllegalStateException("sources read failed") }
        )

        repo.createPlaylist("可继续", music)
        awaitTrack(repo) { it.path == normalizePath(song.path) }
        Unit
    }
}
