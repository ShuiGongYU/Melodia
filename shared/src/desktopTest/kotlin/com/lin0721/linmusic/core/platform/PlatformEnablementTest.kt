package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformEnablementTest {

    @Test
    fun `SettingsPreferences 为空时各平台默认启用`() = runTest {
        val enablement = PlatformEnablement(settingsPreferences = null)
        MusicPlatform.entries.forEach { platform ->
            assertTrue(platform.name, enablement.isEnabled(platform))
        }
    }

    @Test
    fun `kugouPlatformEnabled 关闭后仅酷狗返回 false 且网易云恒为 true`() = runTest {
        val settings = SettingsPreferences(InMemoryPreferencesStore())
        val enablement = PlatformEnablement(settings)

        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertTrue(enablement.isEnabled(MusicPlatform.KUGOU))
        assertTrue(enablement.isEnabled(MusicPlatform.QQ))

        settings.saveKugouPlatformEnabled(false)

        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertFalse(enablement.isEnabled(MusicPlatform.KUGOU))
        assertTrue(enablement.isEnabled(MusicPlatform.QQ))
    }

    @Test
    fun `自定义 checker 返回 false 时网易云仍恒为 true`() = runTest {
        val enablement = PlatformEnablement { false }

        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertFalse(enablement.isEnabled(MusicPlatform.KUGOU))
        assertFalse(enablement.isEnabled(MusicPlatform.QQ))
    }

    @Test
    fun `自定义 checker 可单独关闭 QQ 而不影响其他平台`() = runTest {
        val enablement = PlatformEnablement { it != MusicPlatform.QQ }

        assertFalse(enablement.isEnabled(MusicPlatform.QQ))
        assertTrue(enablement.isEnabled(MusicPlatform.KUGOU))
        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
    }
}
