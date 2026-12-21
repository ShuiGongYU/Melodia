package com.lin0721.linmusic.di

import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.player.data.QqLyricsClient
import com.lin0721.linmusic.core.qq.QqAuthProvider
import com.lin0721.linmusic.core.qq.QqAuthService
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqPlaybackProvider
import com.lin0721.linmusic.core.qq.QqPlaybackService
import com.lin0721.linmusic.core.source.MusicPlatform
import org.koin.dsl.module

// QQ 音乐独立 Web 协议网络、鉴权与播放模块
val qqModule = module {
    single { QqConfig() }
    single { QqCgiClient(get(), get()) }
    single { QqAuthService(get()) }
    single { QqAuthProvider(get(), get()) }
    single { QqPlaybackService(get(), get()) }
    single {
        QqPlaybackProvider(
            playbackService = get(),
            lyricsClient = getOrNull<QqLyricsClient>() ?: QqLyricsClient(),
            isEnabled = { getOrNull<PlatformEnablement>()?.isEnabled(MusicPlatform.QQ) ?: true }
        )
    }
}
