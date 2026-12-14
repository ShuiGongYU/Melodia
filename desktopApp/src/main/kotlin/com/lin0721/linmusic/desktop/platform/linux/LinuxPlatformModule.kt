package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.desktop.platform.fallback.fallbackPlatformModule
import org.koin.dsl.module

// 期 1 先复用 fallback 的空实现，后续逐步替换为 Linux 原生集成
val linuxPlatformModule = module {
    includes(fallbackPlatformModule)
}
