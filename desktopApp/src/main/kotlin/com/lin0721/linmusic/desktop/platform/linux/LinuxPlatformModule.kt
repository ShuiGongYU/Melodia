package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.desktop.platform.AutoStartService
import com.lin0721.linmusic.desktop.platform.BrowserLocator
import com.lin0721.linmusic.desktop.platform.MediaSessionService
import com.lin0721.linmusic.desktop.platform.WindowEffects
import com.lin0721.linmusic.desktop.platform.fallback.fallbackPlatformModule
import org.koin.dsl.module

// Linux 平台模块：先复用 fallback，再覆盖已实现的原生集成
val linuxPlatformModule = module {
    includes(fallbackPlatformModule)
    single<AutoStartService> { LinuxAutoStart() }
    single<BrowserLocator> { BrowserLocator { findLinuxChromiumBrowser() } }
    single<WindowEffects> { LinuxWindowEffects(get()) }
    single { MprisMediaSession() }
    single<MediaSessionService> { get<MprisMediaSession>() }
    single { LinuxPortalSettings() }
}
