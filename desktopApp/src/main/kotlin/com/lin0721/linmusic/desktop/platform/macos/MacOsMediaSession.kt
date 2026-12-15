package com.lin0721.linmusic.desktop.platform.macos

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.desktop.platform.MediaSessionService
import com.lin0721.linmusic.feature.player.ui.PlayerViewModel
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

// 签名对照 native-src/macos/NowPlaying.m；只在存在曲目且设置开启时接管系统媒体键
@Suppress("FunctionName")
private interface MacOsMediaLibrary : Library {
    fun interface CommandHandler : Callback {
        fun invoke(command: Int, value: Long)
    }

    fun media_update(handler: CommandHandler, title: String, artist: String, position: Long, duration: Long, playing: Int)
    fun media_clear()
}

internal class MacOsMediaSession : MediaSessionService {
    private val ready = MutableStateFlow(false)
    override val available = ready.asStateFlow()
    private val enabled = MutableStateFlow(true)
    private var library: MacOsMediaLibrary? = null
    private val commands = MutableSharedFlow<Pair<Int, Long>>(extraBufferCapacity = 16)
    private val callback = MacOsMediaLibrary.CommandHandler { command, value ->
        commands.tryEmit(command to value)
    }

    @Synchronized
    override fun start(): Boolean {
        if (library != null) return true
        val dir = System.getProperty("compose.application.resources.dir") ?: return false
        library = try {
            Native.load(
                File(dir, "libmelodia_media.dylib").absolutePath,
                MacOsMediaLibrary::class.java,
                mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")
            )
        } catch (e: LinkageError) {
            AppLogger.w("MacOsMediaSession", "系统播放卡片加载失败", e)
            return false
        }
        ready.value = true
        return true
    }

    override fun setEnabled(value: Boolean) {
        enabled.value = value
    }

    override suspend fun bind(controller: PlaybackController, playerViewModel: PlayerViewModel): Unit = coroutineScope {
        val media = library ?: return@coroutineScope
        launch {
            commands.collect { (command, value) ->
                if (!enabled.value || !ready.value) return@collect
                when (command) {
                    1 -> controller.resume()
                    2 -> controller.pause()
                    3 -> controller.togglePlayPause()
                    4 -> controller.playNext()
                    5 -> controller.skipToPrevious()
                    6 -> controller.seekTo(value)
                }
            }
        }
        // 系统按播放速率推进时间，每 5 秒或曲目、播放状态变化时校准
        combine(enabled, controller.nowPlaying, controller.playWhenReady, controller.duration,
            controller.currentPosition) { active, track, playing, duration, position ->
            if (!active || track == null) null
            else PlaybackInfo(track.title, track.artist, playing, duration, position / 5_000L)
        }.distinctUntilChanged().collect { info ->
            if (!ready.value) return@collect
            if (info == null) media.media_clear()
            else media.media_update(callback, info.title, info.artist, controller.currentPosition.value,
                info.duration, if (info.playing) 1 else 0)
        }
    }

    @Synchronized
    override fun shutdown() {
        ready.value = false
        library?.media_clear()
        library = null
    }

    private data class PlaybackInfo(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val duration: Long,
        val interval: Long
    )
}
