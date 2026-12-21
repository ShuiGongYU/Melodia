package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first

// 统一判断各音乐平台是否启用，新增平台开关时只改此处
class PlatformEnablement(
    private val checker: suspend (MusicPlatform) -> Boolean
) {
    constructor(settingsPreferences: SettingsPreferences?) : this(
        checker = { platform ->
            when (platform) {
                MusicPlatform.KUGOU -> settingsPreferences?.kugouPlatformEnabled?.first() ?: true
                else -> true
            }
        }
    )

    suspend fun isEnabled(platform: MusicPlatform): Boolean =
        platform == MusicPlatform.NETEASE || checker(platform)

    companion object {
        val AlwaysEnabled = PlatformEnablement { true }
    }
}
