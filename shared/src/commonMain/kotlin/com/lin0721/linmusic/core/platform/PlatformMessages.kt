package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.MelodiaStrings
import com.lin0721.linmusic.core.source.MusicPlatform

// 按平台取既有文案，避免业务层写死平台分支或改动现有文案内容
object PlatformMessages {
    @Suppress("UNUSED_PARAMETER")
    fun artistDisabledError(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = strings.artist.errorKugouDisabled

    @Suppress("UNUSED_PARAMETER")
    fun playlistDisabledToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = strings.playlist.toastKugouDisabled

    fun loginPlatformFirstPlaylistToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.KUGOU -> strings.playlist.toastLoginKugouFirst
        else -> strings.playlist.toastLoginRequired
    }

    fun loginPlatformFirstHomeToast(
        platform: MusicPlatform,
        strings: MelodiaStrings = AppI18n.current
    ): String = when (platform) {
        MusicPlatform.KUGOU -> strings.home.toastLoginKugouFirst
        else -> strings.home.toastLoginAccountFirst
    }
}
