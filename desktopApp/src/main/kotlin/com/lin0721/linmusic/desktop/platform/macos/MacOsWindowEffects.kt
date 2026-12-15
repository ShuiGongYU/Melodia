package com.lin0721.linmusic.desktop.platform.macos

import com.lin0721.linmusic.desktop.platform.WindowEffects
import com.lin0721.linmusic.desktop.platform.fallback.NoopWindowEffects
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JFrame

internal class MacOsWindowEffects : WindowEffects by NoopWindowEffects() {

    private var themeChanged: (() -> Unit)? = null
    private val focusListener = object : WindowAdapter() {
        override fun windowGainedFocus(e: WindowEvent) {
            themeChanged?.invoke()
        }
    }

    override fun install(window: Window) {
        val frame = window as? JFrame ?: return
        frame.addWindowFocusListener(focusListener)
        frame.rootPane.apply {
            putClientProperty("apple.awt.fullWindowContent", true)
            putClientProperty("apple.awt.transparentTitleBar", true)
            putClientProperty("apple.awt.windowTitleVisible", false)
        }
    }

    override fun uninstall(window: Window) {
        window.removeWindowFocusListener(focusListener)
    }

    override fun observeSystemTheme(onChanged: () -> Unit): () -> Unit {
        themeChanged = onChanged
        return { themeChanged = null }
    }

    // 浅色模式下 AppleInterfaceStyle 不存在
    override fun systemAppsUseLightTheme(): Boolean = runCatching {
        val process = ProcessBuilder("/usr/bin/defaults", "read", "-g", "AppleInterfaceStyle")
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val style = process.inputStream.bufferedReader().use { it.readText().trim() }
        process.waitFor()
        !style.equals("Dark", ignoreCase = true)
    }.getOrDefault(false)
}
