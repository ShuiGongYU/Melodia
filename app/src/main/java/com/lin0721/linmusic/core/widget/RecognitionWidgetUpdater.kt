package com.lin0721.linmusic.core.widget

import android.content.Context
import androidx.glance.GlanceId
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.feature.recognition.data.RecognitionHistoryPreferences
import com.lin0721.linmusic.feature.recognition.domain.RecognitionHistoryEntry
import com.lin0721.linmusic.feature.recognition.service.PlaybackRecognitionState
import com.lin0721.linmusic.feature.recognition.ui.RecognitionUiState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

private const val TAG = "RecognitionWidgetUpdater"
private const val RECOGNITION_COVER_PX = 320
internal const val RECENT_FOUND_WINDOW_MS = 30 * 60 * 1000L

// 冷启或超时后校准快照，避免残留过期识别态或失效封面路径
internal fun normalizeRecognitionSnapshot(
    snapshot: RecognitionWidgetSnapshot,
    nowMs: Long,
    isRunning: Boolean,
    fileExists: (String) -> Boolean
): RecognitionWidgetSnapshot {
    val validCover = snapshot.coverPath?.takeIf(fileExists)
    return when (snapshot.phase) {
        RecognitionWidgetPhase.LISTENING -> if (isRunning) {
            snapshot.copy(coverPath = validCover)
        } else {
            snapshot.copy(phase = RecognitionWidgetPhase.IDLE, coverPath = null, tone = FallbackWidgetTone)
        }
        RecognitionWidgetPhase.FOUND -> {
            val fresh = snapshot.hasSong &&
                snapshot.recognizedAtMs > 0L &&
                nowMs - snapshot.recognizedAtMs in 0L..RECENT_FOUND_WINDOW_MS
            if (fresh) {
                snapshot.copy(coverPath = validCover)
            } else {
                snapshot.copy(phase = RecognitionWidgetPhase.IDLE, coverPath = null, tone = FallbackWidgetTone)
            }
        }
        RecognitionWidgetPhase.IDLE -> snapshot.copy(coverPath = null, tone = FallbackWidgetTone)
    }
}

// 监听听歌识曲状态与历史并同步到桌面小组件
class RecognitionWidgetUpdater(
    private val context: Context,
    private val playbackRecognitionState: PlaybackRecognitionState,
    private val historyPreferences: RecognitionHistoryPreferences,
    private val covers: WidgetCoverStore
) {
    private val file = File(context.filesDir, "widget_recognition.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val widgetChanges = MutableStateFlow(0)
    @Volatile private var runningJob: Job? = null
    @Volatile private var latestSnapshot: RecognitionWidgetSnapshot? = null

    fun start() {
        runningJob?.cancel()
        runningJob = scope.launch {
            combine(
                playbackRecognitionState.state,
                historyPreferences.history,
                widgetChanges
            ) { uiState, history, _ ->
                uiState to history.firstOrNull()
            }
                .catch { AppLogger.e(TAG, "监听识曲小组件状态失败", it) }
                .collectLatest { (uiState, latestHistory) ->
                    if (!isWidgetPlaced(context, RecognitionWidgetReceiver::class.java)) {
                        latestSnapshot = null
                        return@collectLatest
                    }
                    val base = buildSnapshot(uiState, latestHistory)
                    publish(base)
                    val resolved = if (base.phase == RecognitionWidgetPhase.FOUND && base.coverUrl.isNotBlank()) {
                        enrichArtwork(base).also { enriched ->
                            if (enriched != base) publish(enriched)
                        }
                    } else {
                        base
                    }
                    // 识别成功态仅在窗口期内展示，到期自动切回待机卡片
                    if (resolved.phase == RecognitionWidgetPhase.FOUND && resolved.recognizedAtMs > 0L) {
                        val remainingMs = (resolved.recognizedAtMs + RECENT_FOUND_WINDOW_MS - System.currentTimeMillis())
                            .coerceAtLeast(0L)
                        delay(remainingMs)
                        publish(
                            resolved.copy(
                                phase = RecognitionWidgetPhase.IDLE,
                                coverPath = null,
                                tone = FallbackWidgetTone
                            )
                        )
                    }
                }
        }
    }

    fun onWidgetsChanged() {
        widgetChanges.update { it + 1 }
    }

    suspend fun seed(id: GlanceId): RecognitionWidgetSnapshot = try {
        mutex.withLock {
            val raw = latestSnapshot ?: load() ?: RecognitionWidgetSnapshot()
            val snapshot = normalizeRecognitionSnapshot(
                snapshot = raw,
                nowMs = System.currentTimeMillis(),
                isRunning = playbackRecognitionState.isRunning,
                fileExists = ::coverFileExists
            )
            writeSnapshot(context, id, snapshot)
            snapshot
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "补齐识曲小组件状态失败", e)
        RecognitionWidgetSnapshot()
    }

    suspend fun preview(): RecognitionWidgetSnapshot = RecognitionWidgetSnapshot(phase = RecognitionWidgetPhase.IDLE)

    suspend fun latestRecognizedSong(songId: Long): RecognitionWidgetSnapshot? {
        val current = latestSnapshot ?: load()
        if (current != null && current.songId == songId && current.hasSong) return current
        val entry = historyPreferences.history.firstOrNull()?.firstOrNull { it.songId == songId } ?: return null
        return RecognitionWidgetSnapshot(
            phase = RecognitionWidgetPhase.FOUND,
            songId = entry.songId,
            title = entry.title,
            artist = entry.artists,
            coverUrl = entry.coverUrl,
            recognizedAtMs = entry.recognizedAt
        )
    }

    private fun buildSnapshot(
        uiState: RecognitionUiState,
        latestHistory: RecognitionHistoryEntry?
    ): RecognitionWidgetSnapshot {
        val now = System.currentTimeMillis()
        return when {
            uiState is RecognitionUiState.Listening -> {
                RecognitionWidgetSnapshot(
                    phase = RecognitionWidgetPhase.LISTENING,
                    songId = latestHistory?.songId ?: 0L,
                    title = latestHistory?.title.orEmpty(),
                    artist = latestHistory?.artists.orEmpty(),
                    recognizedAtMs = latestHistory?.recognizedAt ?: 0L
                )
            }
            uiState is RecognitionUiState.Found && uiState.candidates.isNotEmpty() -> {
                val top = uiState.candidates.first()
                val recognizedAt = latestHistory?.takeIf { it.songId == top.songId }?.recognizedAt ?: now
                if (now - recognizedAt in 0L..RECENT_FOUND_WINDOW_MS) {
                    RecognitionWidgetSnapshot(
                        phase = RecognitionWidgetPhase.FOUND,
                        songId = top.songId,
                        title = top.title,
                        artist = top.artists,
                        coverUrl = top.coverUrl,
                        coverPath = covers.cachedPath(top.coverUrl, RECOGNITION_COVER_PX),
                        recognizedAtMs = recognizedAt,
                        tone = cachedTone(top.songId.toString()) ?: FallbackWidgetTone
                    )
                } else {
                    idleSnapshot(top.songId, top.title, top.artists, recognizedAt)
                }
            }
            latestHistory != null && now - latestHistory.recognizedAt in 0L..RECENT_FOUND_WINDOW_MS -> {
                RecognitionWidgetSnapshot(
                    phase = RecognitionWidgetPhase.FOUND,
                    songId = latestHistory.songId,
                    title = latestHistory.title,
                    artist = latestHistory.artists,
                    coverUrl = latestHistory.coverUrl,
                    coverPath = covers.cachedPath(latestHistory.coverUrl, RECOGNITION_COVER_PX),
                    recognizedAtMs = latestHistory.recognizedAt,
                    tone = cachedTone(latestHistory.songId.toString()) ?: FallbackWidgetTone
                )
            }
            else -> idleSnapshot(
                songId = latestHistory?.songId ?: 0L,
                title = latestHistory?.title.orEmpty(),
                artist = latestHistory?.artists.orEmpty(),
                recognizedAtMs = latestHistory?.recognizedAt ?: 0L
            )
        }
    }

    private fun idleSnapshot(
        songId: Long,
        title: String,
        artist: String,
        recognizedAtMs: Long
    ) = RecognitionWidgetSnapshot(
        phase = RecognitionWidgetPhase.IDLE,
        songId = songId,
        title = title,
        artist = artist,
        recognizedAtMs = recognizedAtMs
    )

    private suspend fun enrichArtwork(snapshot: RecognitionWidgetSnapshot): RecognitionWidgetSnapshot {
        val coverPath = snapshot.coverPath ?: covers.load(snapshot.coverUrl, RECOGNITION_COVER_PX)
        val tone = loadTone(context, snapshot.songId.toString(), snapshot.coverUrl)
        return snapshot.copy(coverPath = coverPath, tone = tone)
    }

    private suspend fun publish(snapshot: RecognitionWidgetSnapshot) {
        mutex.withLock {
            latestSnapshot = snapshot
            save(snapshot)
            RecognitionWidget().publishSnapshot(context, RecognitionWidgetReceiver::class.java, snapshot)
        }
    }

    private fun coverFileExists(path: String): Boolean {
        val f = File(path)
        return f.isFile && f.length() > 0L
    }

    private suspend fun load(): RecognitionWidgetSnapshot? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        runCatching { widgetJson.decodeFromString<RecognitionWidgetSnapshot>(file.readText()) }
            .onFailure { AppLogger.w(TAG, "读取识曲小组件缓存失败", it) }
            .getOrNull()
    }

    private suspend fun save(snapshot: RecognitionWidgetSnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(widgetJson.encodeToString(snapshot))
            if (!temp.renameTo(file)) {
                file.writeText(widgetJson.encodeToString(snapshot))
                temp.delete()
            }
        }.onFailure { AppLogger.w(TAG, "写入识曲小组件缓存失败", it) }
    }
}
