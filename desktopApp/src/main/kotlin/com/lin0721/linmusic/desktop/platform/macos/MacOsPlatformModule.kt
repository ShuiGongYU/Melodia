package com.lin0721.linmusic.desktop.platform.macos

import com.lin0721.linmusic.desktop.platform.AutoStartService
import com.lin0721.linmusic.desktop.platform.BrowserLocator
import com.lin0721.linmusic.desktop.platform.GlobalHotkeyService
import com.lin0721.linmusic.desktop.platform.LoopbackCaptureService
import com.lin0721.linmusic.desktop.platform.MediaSessionService
import com.lin0721.linmusic.desktop.platform.TaskbarThumbnailService
import com.lin0721.linmusic.desktop.platform.WindowEffects
import com.lin0721.linmusic.desktop.platform.fallback.NoopGlobalHotkeys
import com.lin0721.linmusic.desktop.platform.fallback.NoopTaskbarThumbnail
import com.lin0721.linmusic.desktop.platform.fallback.UnsupportedAutoStart
import com.lin0721.linmusic.desktop.platform.fallback.UnsupportedLoopbackCapture
import org.koin.dsl.module
import java.awt.Desktop
import java.awt.desktop.AppReopenedListener
import java.io.File

internal val isMacOs = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

val macOsPlatformModule = module {
    single<MediaSessionService> { MacOsMediaSession() }
    single<WindowEffects> { MacOsWindowEffects() }
    single<AutoStartService> { UnsupportedAutoStart() }
    single<BrowserLocator> { BrowserLocator { findMacOsChromiumBrowser() } }
    single<GlobalHotkeyService> { NoopGlobalHotkeys() }
    single<TaskbarThumbnailService> { NoopTaskbarThumbnail() }
    single<LoopbackCaptureService> { UnsupportedLoopbackCapture() }
}

private fun findMacOsChromiumBrowser(): File? {
    val roots = listOf(File("/Applications"), File(System.getProperty("user.home"), "Applications"))
    for (name in listOf("Google Chrome", "Microsoft Edge", "Brave Browser", "Chromium")) {
        for (root in roots) {
            val file = File(root, "$name.app/Contents/MacOS/$name")
            if (file.isFile && file.canExecute()) return file
        }
    }
    return null
}

// 点 Dock 图标恢复主窗口，系统退出复用主进程已有的播放与单实例清理流程
internal fun installMacOsAppHandlers(onReopen: () -> Unit, onQuit: () -> Unit) {
    if (!Desktop.isDesktopSupported()) return
    val desktop = Desktop.getDesktop()
    if (desktop.isSupported(Desktop.Action.APP_EVENT_REOPENED)) {
        desktop.addAppEventListener(AppReopenedListener { onReopen() })
    }
    if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
        // 主进程清理完资源后会退出，不能用 cancelQuit 中断系统的注销或关机
        desktop.setQuitHandler { _, _ -> onQuit() }
    }
}
