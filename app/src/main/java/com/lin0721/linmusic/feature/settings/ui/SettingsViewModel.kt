package com.lin0721.linmusic.feature.settings.ui

import android.content.Context
import android.os.Process
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.BuildConfig
import com.lin0721.linmusic.core.comment.BlockedCommenter
import com.lin0721.linmusic.core.comment.CommentBlockList
import com.lin0721.linmusic.core.player.CrossfadePolicy
import com.lin0721.linmusic.core.player.domain.LyricFilterConfig
import com.lin0721.linmusic.core.player.domain.LyricFilterRules
import com.lin0721.linmusic.core.player.floatinglyric.FloatingLyricStyle
import com.lin0721.linmusic.core.preferences.BottomBarItemSetting
import com.lin0721.linmusic.core.preferences.BottomBarLayout
import com.lin0721.linmusic.core.preferences.NotificationButtonLayout
import com.lin0721.linmusic.core.preferences.NotificationButtonSetting
import com.lin0721.linmusic.core.preferences.PlayerButtonLayout
import com.lin0721.linmusic.core.preferences.PlayerButtonLayoutConfig
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.preferences.TabletLandscapeStyle
import com.lin0721.linmusic.core.preferences.TabletPortraitStyle
import com.lin0721.linmusic.core.preferences.ThemeMode
import com.lin0721.linmusic.core.preferences.ThemeSettings
import com.lin0721.linmusic.core.preferences.UiScale
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.AppLanguage
import com.lin0721.linmusic.core.kugou.KugouClientMode
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.ui.font.FontRepository
import com.lin0721.linmusic.core.ui.font.FontRole
import com.lin0721.linmusic.core.ui.font.FontSettings
import com.lin0721.linmusic.core.ui.font.FontStore
import com.lin0721.linmusic.core.ui.skin.SkinRepository
import com.lin0721.linmusic.feature.settings.data.UserBindingItem
import com.lin0721.linmusic.feature.settings.data.UserLevelData
import com.lin0721.linmusic.feature.settings.data.VipInfoData
import com.lin0721.linmusic.core.auth.AccountSwitcher
import com.lin0721.linmusic.core.auth.LoginSyncResult
import com.lin0721.linmusic.core.auth.SyncProfileAfterLoginUseCase
import com.lin0721.linmusic.feature.settings.data.SettingsRepository
import com.lin0721.linmusic.core.download.SongDownloadWorker
import com.lin0721.linmusic.core.player.AudioCacheManager
import com.lin0721.linmusic.core.player.VideoCacheManager
import com.lin0721.linmusic.feature.settings.data.clearableTempFiles
import com.lin0721.linmusic.feature.settings.data.deleteAll
import com.lin0721.linmusic.feature.settings.data.deleteImageCacheLeftovers
import com.lin0721.linmusic.feature.settings.data.sizeOf
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lin0721.linmusic.core.source.ArchiveScript
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.source.LxPluginInfo
import com.lin0721.linmusic.core.source.LxPluginItem
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.SourcePreferences
import com.lin0721.linmusic.core.source.LxPluginManager
import com.lin0721.linmusic.core.lanlink.ConnectedPeerInfo
import com.lin0721.linmusic.core.lanlink.DiscoveredLanDevice
import com.lin0721.linmusic.core.lanlink.LanLinkAndroidClient
import com.lin0721.linmusic.core.lanlink.LanLinkConnectionState
import com.lin0721.linmusic.core.lanlink.LanLinkPlaybackMode
import com.lin0721.linmusic.core.lanlink.LanLinkSyncState
import com.lin0721.linmusic.core.lanlink.PairedLanDevice
import com.lin0721.linmusic.core.player.decrypt.DecryptCatalogInfo
import com.lin0721.linmusic.core.model.PlatformQualityOptions
import com.lin0721.linmusic.core.player.decrypt.DecryptComponentManager
import com.lin0721.linmusic.core.player.decrypt.DecryptComponentState
import com.lin0721.linmusic.core.player.ffmpeg.FfmpegCatalogInfo
import com.lin0721.linmusic.core.player.ffmpeg.FfmpegComponentManager
import com.lin0721.linmusic.core.player.ffmpeg.FfmpegComponentState
import kotlinx.coroutines.Job
import java.io.File
import com.lin0721.linmusic.core.aiguide.AiGuideRepository

private const val TAG = "SettingsViewModel"

@OptIn(FlowPreview::class)
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val settingsPreferences: SettingsPreferences,
    private val sourcePreferences: SourcePreferences,
    private val lxPluginManager: LxPluginManager,
    private val userPreferences: UserPreferences,
    private val accountSwitcher: AccountSwitcher,
    private val resourceProvider: ResourceProvider,
    val skins: SkinRepository,
    val fonts: FontRepository,
    val fontStore: FontStore,
    private val ffmpegComponentManager: FfmpegComponentManager,
    private val decryptComponentManager: DecryptComponentManager,
    private val lanLinkClient: LanLinkAndroidClient,
    private val syncProfileAfterLoginUseCase: SyncProfileAfterLoginUseCase,
    private val aiGuideRepository: AiGuideRepository,
    private val kugouConfig: KugouConfig? = null
) : ViewModel() {

    // DataStore 的偏好流统一以相同策略转为 StateFlow，避免每项重复五行样板
    private fun <T> Flow<T>.asState(initial: T): StateFlow<T> = stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = initial
    )

    // 偏好写入均为即发即忘，无需回传结果
    private fun launchSave(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // ─── 本地偏好设置对外状态流 ───
    val searchAggregationEnabled = sourcePreferences.searchAggregationEnabled.asState(false)
    val fontSettings = settingsPreferences.fontSettings.asState(FontSettings())
    fun setRoleFont(role: FontRole, fontId: String) = launchSave { settingsPreferences.setRoleFont(role, fontId) }
    val searchDefaultKeywordEnabled = settingsPreferences.searchDefaultKeywordEnabled.asState(true)
    val hotSearchEnabled = settingsPreferences.hotSearchEnabled.asState(true)
    val playlistTagsEnabled = settingsPreferences.playlistTagsEnabled.asState(true)
    val searchSuggestionEnabled = settingsPreferences.searchSuggestionEnabled.asState(true)
    val commentBlockList = settingsPreferences.commentBlockStore.blockList.asState(CommentBlockList())
    val homeRecentPlayEnabled = settingsPreferences.homeRecentPlayEnabled.asState(true)
    val homeForYouEnabled = settingsPreferences.homeForYouEnabled.asState(true)
    val homeSearchButtonEnabled = settingsPreferences.homeSearchButtonEnabled.asState(true)
    val sidebarMessageEnabled = settingsPreferences.sidebarMessageEnabled.asState(true)
    val lyricFilterConfig = settingsPreferences.lyricFilterConfig.asState(LyricFilterConfig())
    val fallbackEnabled = sourcePreferences.fallbackEnabled.asState(false)
    val communityPriority = sourcePreferences.communityPriority.asState(false)
    val pluginBeforeOfficial = sourcePreferences.pluginBeforeOfficial.asState(false)
    val unmServerUrl = sourcePreferences.unmServerUrl.asState("")
    val unmRemoteFallbackEnabled = sourcePreferences.unmRemoteFallbackEnabled.asState(false)
    val unmAutoMatch = sourcePreferences.unmAutoMatch.asState(true)

    val lxPluginEnabled = sourcePreferences.lxPluginEnabled.asState(false)
    val lxPlugins = sourcePreferences.lxPlugins.asState(emptyList())
    val lxPluginName = sourcePreferences.lxPluginName.asState("")
    val lxPluginVersion = sourcePreferences.lxPluginVersion.asState("")
    val lxPluginAuthor = sourcePreferences.lxPluginAuthor.asState("")
    val lxPluginDesc = sourcePreferences.lxPluginDesc.asState("")
    val lxPluginSources = sourcePreferences.lxPluginSources.asState(emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val qualityPlatform: StateFlow<MusicPlatform> = userPreferences.currentPlatform
        .map(PlatformQualityOptions::normalizePlatform)
        .asState(MusicPlatform.NETEASE)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val wifiQuality: StateFlow<String> = qualityPlatform
        .flatMapLatest { settingsPreferences.wifiQuality(it) }
        .asState(PlatformQualityOptions.DEFAULT_WIFI_QUALITY)
    val showPlaybackQuality = settingsPreferences.showPlaybackQuality.asState(false)
    val showPlaybackSource = settingsPreferences.showPlaybackSource.asState(false)
    val showSongMaxQuality = settingsPreferences.showSongMaxQuality.asState(false)
    val showSongVipBadge = settingsPreferences.showSongVipBadge.asState(true)
    val showSongTranslation = settingsPreferences.showSongTranslation.asState(true)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val mobileQuality: StateFlow<String> = qualityPlatform
        .flatMapLatest { settingsPreferences.mobileQuality(it) }
        .asState(PlatformQualityOptions.DEFAULT_MOBILE_QUALITY)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val downloadQuality: StateFlow<String> = qualityPlatform
        .flatMapLatest { settingsPreferences.downloadQuality(it) }
        .asState(PlatformQualityOptions.DEFAULT_DOWNLOAD_QUALITY)
    val askDownloadQuality = settingsPreferences.askDownloadQuality.asState(true)
    val downloadFallbackHighestQuality = settingsPreferences.downloadFallbackHighestQuality.asState(false)

    val useRealIp = settingsPreferences.useRealIp.asState(false)

    val realIpValue = settingsPreferences.realIpValue.asState("")

    val defaultPlaylistPrivate = settingsPreferences.defaultPlaylistPrivate.asState(false)

    val streamCacheEnabled = settingsPreferences.streamCacheEnabled.asState(false)

    val audioCacheMaxSize = settingsPreferences.audioCacheMaxSize.asState(500 * 1024 * 1024L)

    val videoCacheMaxSize = settingsPreferences.videoCacheMaxSize.asState(SettingsPreferences.VIDEO_CACHE_SIZE_512_MB)

    val downloadFolderUri = settingsPreferences.downloadFolderUri.asState(null)

    val downloadLyricsEnabled = settingsPreferences.downloadLyricsEnabled.asState(true)

    val downloadFuzzyLegacyId = settingsPreferences.downloadFuzzyLegacyId.asState(false)

    val autoPlayNext = settingsPreferences.autoPlayNext.asState(true)

    val playWithOtherApps = settingsPreferences.playWithOtherApps.asState(false)

    val audioOffload = settingsPreferences.audioOffload.asState(false)

    val exclusiveOutput = settingsPreferences.exclusiveOutput.asState(false)

    val resumeAfterExternalInterruption = settingsPreferences.resumeAfterExternalInterruption.asState(true)

    val autoPlayOnStartup = settingsPreferences.autoPlayOnStartup.asState(false)

    val previousRestartsTrack = settingsPreferences.previousRestartsTrack.asState(true)

    val crossfadeEnabled = settingsPreferences.crossfadeEnabled.asState(false)

    val crossfadeDurationMs = settingsPreferences.crossfadeDurationMs.asState(CrossfadePolicy.DEFAULT_DURATION_MS)

    val smartCrossfadeEnabled = settingsPreferences.smartCrossfadeEnabled.asState(false)

    val dynamicCoverEnabled = settingsPreferences.dynamicCoverEnabled.asState(false)

    val mvBackgroundEnabled = settingsPreferences.mvBackgroundEnabled.asState(false)

    val mvBackgroundResolution = settingsPreferences.mvBackgroundResolution.asState(SettingsPreferences.MV_RESOLUTION_720)

    val mvBackgroundDisplayMode = settingsPreferences.mvBackgroundDisplayMode.asState(SettingsPreferences.MV_DISPLAY_MODE_FILL)

    val loudnessNormalizationEnabled = settingsPreferences.loudnessNormalizationEnabled.asState(false)

    val wifiOnlyPlay = settingsPreferences.wifiOnlyPlay.asState(false)

    val mobileAlert = settingsPreferences.mobileAlert.asState(true)


    val showDesktopLrc = settingsPreferences.showDesktopLrc.asState(false)

    val isLoggedIn = userPreferences.userProfile.map { it != null }.asState(false)

    val showLockscreen = settingsPreferences.showLockscreen.asState(true)

    val carMode = settingsPreferences.carMode.asState(false)

    val clipboardLinkEnabled = settingsPreferences.clipboardLinkEnabled.asState(true)

    val bottomBarLayout = settingsPreferences.bottomBarLayout.asState(BottomBarLayout.DEFAULT)

    val bottomBarIconOnly = settingsPreferences.bottomBarIconOnly.asState(false)
    val bottomBarGradient = settingsPreferences.bottomBarGradient.asState(false)

    val notificationButtons = settingsPreferences.notificationButtons.asState(NotificationButtonLayout.DEFAULT)

    val playerButtonLayout = settingsPreferences.playerButtonLayout.asState(PlayerButtonLayout.DEFAULT)

    // 启动默认打开音乐库
    val startInLibrary = settingsPreferences.startInLibrary.asState(false)

    val playerPageMode = settingsPreferences.playerPageMode.asState(SettingsPreferences.PLAYER_PAGE_MODE_AUTO)

    val tabletLandscapeStyle = settingsPreferences.tabletLandscapeStyle.asState(TabletLandscapeStyle.COVER)

    val tabletPortraitStyle = settingsPreferences.tabletPortraitStyle.asState(TabletPortraitStyle.COVER)

    val sidePlayerPinned = settingsPreferences.sidePlayerPinned.asState(true)

    val sidePlayerPosition = settingsPreferences.sidePlayerPosition.asState(SettingsPreferences.SIDE_PLAYER_POSITION_RIGHT)

    val tabletImmersiveMode = settingsPreferences.tabletImmersiveMode.asState(false)

    val tabletEdgeToEdgeCards = settingsPreferences.tabletEdgeToEdgeCards.asState(false)

    val uiScalePercent = settingsPreferences.uiScalePercent.asState(UiScale.DEFAULT_PERCENT)
    val themeSettings = settingsPreferences.themeSettings.asState(ThemeSettings())
    val appLanguage: StateFlow<AppLanguage> = settingsPreferences.appLanguage.asState(AppLanguage.SYSTEM)

    val uiAnimationsEnabled = settingsPreferences.uiAnimationsEnabled.asState(true)

    val predictiveBackEnabled = settingsPreferences.predictiveBackEnabled.asState(false)

    val playlistTrackIndexEnabled = settingsPreferences.playlistTrackIndexEnabled.asState(false)
    val alwaysShowLikedBadge = settingsPreferences.alwaysShowLikedBadge.asState(true)

    val floatingLyricStyle = settingsPreferences.floatingLyricStyle.asState(FloatingLyricStyle(fontSizeSp = 14, backgroundAlpha = 70))

    val floatingLyricLocked = settingsPreferences.floatingLyricLocked.asState(false)

    val fullScreenLyricTextSize = settingsPreferences.fullScreenLyricTextSize.asState(22)

    val fullScreenLyricAlignment = settingsPreferences.fullScreenLyricAlignment.asState("left")

    val fullScreenLyricShowTranslation = settingsPreferences.fullScreenLyricShowTranslation.asState(true)

    val fullScreenLyricSecondaryMode = settingsPreferences.fullScreenLyricSecondaryMode.asState("translation")

    val fullScreenKaraokeAdvancedEffect = settingsPreferences.fullScreenKaraokeAdvancedEffect.asState(true)

    val fullScreenLyricSpringScroll = settingsPreferences.fullScreenLyricSpringScroll.asState(false)

    val fullScreenLyricKeepScreenOn = settingsPreferences.fullScreenLyricKeepScreenOn.asState(false)

    val superLyricEnabled = settingsPreferences.superLyricEnabled.asState(false)

    val lyricInfoEnabled = settingsPreferences.lyricInfoEnabled.asState(true)

    val bluetoothLyricEnabled = settingsPreferences.bluetoothLyricEnabled.asState(false)

    val lyriconEnabled = settingsPreferences.lyriconEnabled.asState(false)

    val fluidCloudLyricEnabled = settingsPreferences.fluidCloudLyricEnabled.asState(false)
    val flymeStatusBarLyricEnabled = settingsPreferences.flymeStatusBarLyricEnabled.asState(false)

    val logLevel = settingsPreferences.logLevel.asState(if (BuildConfig.DEBUG) "DEBUG" else "WARN")

    val autoCheckUpdateEnabled = settingsPreferences.autoCheckUpdateEnabled.asState(true)

    val allowPrereleaseChannel = settingsPreferences.allowPrereleaseChannel.asState(false)

    // ─── 服务端拉取数据状态 ───
    private val _userLevel = MutableStateFlow<UserLevelData?>(null)
    val userLevel = _userLevel.asStateFlow()

    private val _vipInfo = MutableStateFlow<VipInfoData?>(null)
    val vipInfo = _vipInfo.asStateFlow()

    private val _userBindings = MutableStateFlow<List<UserBindingItem>>(emptyList())
    val userBindings = _userBindings.asStateFlow()

    // 加载中状态与消息事件
    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent = _toastEvent.asSharedFlow()

    // ─── 储存空间分类占用统计 ───
    private val _audioCacheSize = MutableStateFlow(0L)
    val audioCacheSize = _audioCacheSize.asStateFlow()

    private val _videoCacheSize = MutableStateFlow(0L)
    val videoCacheSize = _videoCacheSize.asStateFlow()

    private val _imageCacheSize = MutableStateFlow(0L)
    val imageCacheSize = _imageCacheSize.asStateFlow()

    private val _logCacheSize = MutableStateFlow(0L)
    val logCacheSize = _logCacheSize.asStateFlow()

    private val _updatePackageSize = MutableStateFlow(0L)
    val updatePackageSize = _updatePackageSize.asStateFlow()

    private val _otherCacheSize = MutableStateFlow(0L)
    val otherCacheSize = _otherCacheSize.asStateFlow()

    private val _aiGuideCacheSize = MutableStateFlow(0L)
    val aiGuideCacheSize = _aiGuideCacheSize.asStateFlow()

    val totalCacheSize = combine(
        _audioCacheSize, _videoCacheSize, _imageCacheSize, _logCacheSize, _updatePackageSize, _otherCacheSize,
        _aiGuideCacheSize
    ) { values -> values.sum() }
        .asState(0L)

    // 昵称重名实时检查防抖状态
    private val _nicknameInput = MutableStateFlow("")
    val nicknameInput = _nicknameInput.asStateFlow()

    private val _isNicknameDuplicated = MutableStateFlow<Boolean?>(null)
    val isNicknameDuplicated = _isNicknameDuplicated.asStateFlow()

    init {
        // 昵称输入实时防抖查重 (500ms 延迟)
        _nicknameInput
            .debounce(500)
            .filter { it.isNotBlank() }
            .distinctUntilChanged()
            .onEach { name ->
                val currentName = userPreferences.userProfile.first()?.nickname
                if (name == currentName) {
                    _isNicknameDuplicated.value = false
                    return@onEach
                }
                settingsRepository.checkNickname(name).collect { result ->
                    result.onSuccess { duplicated ->
                        _isNicknameDuplicated.value = duplicated
                    }.onFailure {
                        _isNicknameDuplicated.value = null
                    }
                }
            }
            .launchIn(viewModelScope)

        // 预热激活已启用的社区源插件沙盒
        viewModelScope.launch { lxPluginManager.warmUp() }

        // 初始化拉取远端账号数据
        fetchRemoteSettingsData()
    }

    // ─── 核心设置修改方法 ───
    fun updateSearchAggregationEnabled(enabled: Boolean) = launchSave { sourcePreferences.saveSearchAggregationEnabled(enabled) }

    fun updateSearchDefaultKeywordEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveSearchDefaultKeywordEnabled(enabled) }

    fun updateHotSearchEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveHotSearchEnabled(enabled) }

    fun updatePlaylistTagsEnabled(enabled: Boolean) = launchSave { settingsPreferences.savePlaylistTagsEnabled(enabled) }

    fun updateSearchSuggestionEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveSearchSuggestionEnabled(enabled) }
    fun unblockCommenter(user: BlockedCommenter) = launchSave { settingsPreferences.commentBlockStore.unblock(user) }

    fun updateHomeRecentPlayEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveHomeRecentPlayEnabled(enabled) }

    fun updateHomeForYouEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveHomeForYouEnabled(enabled) }

    fun updateHomeSearchButtonEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveHomeSearchButtonEnabled(enabled) }

    fun updateSidebarMessageEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveSidebarMessageEnabled(enabled) }

    fun updateLyricFilterEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveLyricFilterEnabled(enabled) }

    fun updateLyricFilterAmll(enabled: Boolean) = launchSave { settingsPreferences.saveLyricFilterAmll(enabled) }

    fun updateLyricFilterLocal(enabled: Boolean) = launchSave { settingsPreferences.saveLyricFilterLocal(enabled) }

    fun updateLyricFilterRules(rules: LyricFilterRules) = launchSave { settingsPreferences.saveLyricFilterRules(rules) }


    fun updateFallbackEnabled(enabled: Boolean) = launchSave { sourcePreferences.saveFallbackEnabled(enabled) }

    fun updateUnmServerUrl(url: String) = launchSave { sourcePreferences.saveUnmServerUrl(url) }

    fun resetUnmServerUrl() = launchSave { sourcePreferences.resetUnmServerUrl() }

    fun updateUnmRemoteFallbackEnabled(enabled: Boolean) = launchSave { sourcePreferences.saveUnmRemoteFallbackEnabled(enabled) }

    fun updateUnmAutoMatch(enabled: Boolean) = launchSave { sourcePreferences.saveUnmAutoMatch(enabled) }

    fun updateCommunityPriority(enabled: Boolean) = launchSave { sourcePreferences.saveCommunityPriority(enabled) }
    fun updatePluginBeforeOfficial(enabled: Boolean) = launchSave { sourcePreferences.savePluginBeforeOfficial(enabled) }

    fun updateLxPluginEnabled(enabled: Boolean) {
        viewModelScope.launch { lxPluginManager.setEnabled(enabled) }
    }

    fun toggleLxPlugin(id: String) {
        viewModelScope.launch { lxPluginManager.toggle(id) }
    }

    fun moveLxPluginUp(id: String) = launchSave { sourcePreferences.moveLxPluginUp(id) }

    fun moveLxPluginDown(id: String) = launchSave { sourcePreferences.moveLxPluginDown(id) }

    fun removeLxPlugin(id: String) {
        viewModelScope.launch { lxPluginManager.remove(id) }
    }

    // 下载远程脚本或直接返回脚本文本
    suspend fun resolveScriptContent(input: String): Result<String> = lxPluginManager.resolveScriptContent(input)

    // 前置校验脚本并检查是否存在重名插件
    suspend fun precheckAndImportScript(scriptText: String): LxPluginManager.ImportCheckResult =
        lxPluginManager.precheckAndImport(scriptText)

    // 确认导入插件（支持覆盖更新或保留两者）
    suspend fun confirmImportPlugin(info: LxPluginInfo, script: String, overwriteExistingId: String? = null): LxPluginItem =
        lxPluginManager.confirmImport(info, script, overwriteExistingId)

    // 导入压缩包里勾选的脚本，跑在 ViewModel 作用域，页面销毁后仍会完成
    fun importScriptsInBackground(scripts: List<ArchiveScript>, onDone: (LxPluginManager.BatchImportResult) -> Unit) {
        viewModelScope.launch {
            try {
                onDone(lxPluginManager.importScripts(scripts))
            } catch (e: Exception) {
                ToastManager.showToast(
                    AppI18n.current.settingsDetail.qualitySources.importExceptionToast(e.message.orEmpty())
                )
            }
        }
    }

    // 兼容旧接口
    suspend fun importLxScript(scriptText: String): Result<LxPluginInfo> {
        return when (val check = precheckAndImportScript(scriptText)) {
            is LxPluginManager.ImportCheckResult.Success -> Result.success(LxPluginInfo(name = check.item.name, version = check.item.version))
            is LxPluginManager.ImportCheckResult.Duplicate -> {
                confirmImportPlugin(check.newInfo, scriptText, overwriteExistingId = check.existing.id)
                Result.success(check.newInfo)
            }
            is LxPluginManager.ImportCheckResult.Failure -> Result.failure(Exception(check.message))
        }
    }

    fun removeLxPlugin() {
        viewModelScope.launch { lxPluginManager.clearAll() }
    }

    fun updateWifiQuality(quality: String) = launchSave {
        settingsPreferences.saveWifiQuality(qualityPlatform.value, quality)
    }
    fun updateShowPlaybackQuality(show: Boolean) = launchSave { settingsPreferences.saveShowPlaybackQuality(show) }

    fun updateShowPlaybackSource(show: Boolean) = launchSave { settingsPreferences.saveShowPlaybackSource(show) }
    fun updateShowSongMaxQuality(show: Boolean) = launchSave { settingsPreferences.saveShowSongMaxQuality(show) }
    fun updateShowSongVipBadge(show: Boolean) = launchSave { settingsPreferences.saveShowSongVipBadge(show) }
    fun updateShowSongTranslation(show: Boolean) = launchSave { settingsPreferences.saveShowSongTranslation(show) }

    fun updateMobileQuality(quality: String) = launchSave {
        settingsPreferences.saveMobileQuality(qualityPlatform.value, quality)
    }
    fun updateDownloadQuality(quality: String) = launchSave {
        settingsPreferences.saveDownloadQuality(qualityPlatform.value, quality)
    }
    fun updateAskDownloadQuality(ask: Boolean) = launchSave { settingsPreferences.saveAskDownloadQuality(ask) }
    fun updateDownloadFallbackHighestQuality(enabled: Boolean) =
        launchSave { settingsPreferences.saveDownloadFallbackHighestQuality(enabled) }

    fun updateUseRealIp(enabled: Boolean) = launchSave { settingsPreferences.saveUseRealIp(enabled) }

    fun updateRealIpValue(ip: String) = launchSave { settingsPreferences.saveRealIpValue(ip) }

    fun updateDefaultPlaylistPrivate(private: Boolean) = launchSave { settingsPreferences.saveDefaultPlaylistPrivate(private) }

    fun updateStreamCacheEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveStreamCacheEnabled(enabled) }

    // null 表示重置为默认下载目录
    fun updateDownloadFolderUri(uri: String?) = launchSave { settingsPreferences.saveDownloadFolderUri(uri) }

    fun updateDownloadLyricsEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveDownloadLyricsEnabled(enabled) }

    fun updateDownloadFuzzyLegacyId(enabled: Boolean) = launchSave { settingsPreferences.saveDownloadFuzzyLegacyId(enabled) }

    fun updateAudioCacheMaxSize(context: Context, size: Long) {
        viewModelScope.launch {
            settingsPreferences.saveAudioCacheMaxSize(size)
            withContext(Dispatchers.IO) { AudioCacheManager.updateMaxSize(context, size) }
            refreshStorageStats(context)
        }
    }

    fun updateVideoCacheMaxSize(context: Context, size: Long) {
        viewModelScope.launch {
            val normalized = SettingsPreferences.normalizeVideoCacheMaxSize(size)
            settingsPreferences.saveVideoCacheMaxSize(normalized)
            withContext(Dispatchers.IO) { VideoCacheManager.updateMaxSize(context, normalized) }
            refreshStorageStats(context)
        }
    }

    // 持久化并立即让 AppLogger 生效，无需重启 App
    fun updateLogLevel(level: AppLogger.LogLevel) {
        viewModelScope.launch {
            settingsPreferences.saveLogLevel(level.name)
            AppLogger.setLevel(level)
        }
    }

    fun updateAutoPlayNext(enabled: Boolean) = launchSave { settingsPreferences.saveAutoPlayNext(enabled) }

    fun updatePlayWithOtherApps(enabled: Boolean) = launchSave { settingsPreferences.savePlayWithOtherApps(enabled) }

    fun updateAudioOffload(enabled: Boolean) = launchSave { settingsPreferences.saveAudioOffload(enabled) }

    fun updateExclusiveOutput(enabled: Boolean) = launchSave { settingsPreferences.saveExclusiveOutput(enabled) }

    fun updateResumeAfterExternalInterruption(enabled: Boolean) = launchSave { settingsPreferences.saveResumeAfterExternalInterruption(enabled) }

    fun updateAutoPlayOnStartup(enabled: Boolean) = launchSave { settingsPreferences.saveAutoPlayOnStartup(enabled) }

    fun updatePreviousRestartsTrack(enabled: Boolean) = launchSave { settingsPreferences.savePreviousRestartsTrack(enabled) }

    fun updateCrossfadeEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveCrossfadeEnabled(enabled) }

    fun updateCrossfadeDurationMs(durationMs: Int) = launchSave { settingsPreferences.saveCrossfadeDurationMs(durationMs) }

    fun updateSmartCrossfadeEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveSmartCrossfadeEnabled(enabled) }

    fun updateDynamicCoverEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveDynamicCoverEnabled(enabled) }

    fun updateMvBackgroundEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveMvBackgroundEnabled(enabled) }

    fun updateMvBackgroundResolution(resolution: Int) = launchSave { settingsPreferences.saveMvBackgroundResolution(resolution) }

    fun updateMvBackgroundDisplayMode(mode: String) = launchSave { settingsPreferences.saveMvBackgroundDisplayMode(mode) }

    fun updateLoudnessNormalizationEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveLoudnessNormalizationEnabled(enabled) }

    fun updateWifiOnlyPlay(enabled: Boolean) = launchSave { settingsPreferences.saveWifiOnlyPlay(enabled) }

    fun updateMobileAlert(enabled: Boolean) = launchSave { settingsPreferences.saveMobileAlert(enabled) }


    fun updateShowDesktopLrc(enabled: Boolean) = launchSave { settingsPreferences.saveShowDesktopLrc(enabled) }

    fun updateShowLockscreen(enabled: Boolean) = launchSave { settingsPreferences.saveShowLockscreen(enabled) }

    fun updateCarMode(enabled: Boolean) = launchSave { settingsPreferences.saveCarMode(enabled) }

    fun updateClipboardLinkEnabled(enabled: Boolean) = launchSave {
        settingsPreferences.setClipboardLinkEnabled(enabled)
    }

    fun updateBottomBarLayout(layout: List<BottomBarItemSetting>) = launchSave {
        settingsPreferences.saveBottomBarLayout(layout)
    }

    fun updateBottomBarIconOnly(iconOnly: Boolean) = launchSave {
        settingsPreferences.saveBottomBarIconOnly(iconOnly)
    }

    fun updateBottomBarGradient(enabled: Boolean) = launchSave {
        settingsPreferences.saveBottomBarGradient(enabled)
    }

    fun updateNotificationButtons(layout: List<NotificationButtonSetting>) = launchSave {
        settingsPreferences.saveNotificationButtons(layout)
    }

    fun updatePlayerButtonLayout(config: PlayerButtonLayoutConfig) = launchSave {
        settingsPreferences.savePlayerButtonLayout(config)
    }

    fun updateStartInLibrary(enabled: Boolean) = launchSave { settingsPreferences.saveStartInLibrary(enabled) }

    fun updatePlayerPageMode(mode: String) = launchSave { settingsPreferences.savePlayerPageMode(mode) }

    fun updateTabletLandscapeStyle(style: TabletLandscapeStyle) = launchSave {
        settingsPreferences.saveTabletLandscapeStyle(style)
    }

    fun updateTabletPortraitStyle(style: TabletPortraitStyle) = launchSave {
        settingsPreferences.saveTabletPortraitStyle(style)
    }

    fun updateSidePlayerPinned(pinned: Boolean) = launchSave { settingsPreferences.saveSidePlayerPinned(pinned) }

    fun updateSidePlayerPosition(position: String) = launchSave { settingsPreferences.saveSidePlayerPosition(position) }
 
    fun updateTabletImmersiveMode(enabled: Boolean) = launchSave { settingsPreferences.saveTabletImmersiveMode(enabled) }

    fun updateTabletEdgeToEdgeCards(enabled: Boolean) = launchSave { settingsPreferences.saveTabletEdgeToEdgeCards(enabled) }

    fun updateUiScalePercent(percent: Int) = launchSave { settingsPreferences.saveUiScalePercent(percent) }

    fun updateThemeMode(mode: ThemeMode) = launchSave { settingsPreferences.saveThemeMode(mode) }

    fun updateThemeAccent(isDark: Boolean, accentId: String) = launchSave { settingsPreferences.saveThemeAccent(isDark, accentId) }

    fun updateThemeCustomColor(isDark: Boolean, hex: String) = launchSave { settingsPreferences.saveThemeCustomColor(isDark, hex) }

    fun setAppLanguage(language: AppLanguage) = launchSave { settingsPreferences.setAppLanguage(language) }

    fun updateUiAnimationsEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveUiAnimationsEnabled(enabled) }

    fun updatePredictiveBackEnabled(enabled: Boolean) = launchSave { settingsPreferences.savePredictiveBackEnabled(enabled) }

    fun updatePlaylistTrackIndexEnabled(enabled: Boolean) = launchSave { settingsPreferences.savePlaylistTrackIndexEnabled(enabled) }
    fun updateAlwaysShowLikedBadge(enabled: Boolean) = launchSave { settingsPreferences.saveAlwaysShowLikedBadge(enabled) }

    fun updateFloatingLyricStyle(transform: (FloatingLyricStyle) -> FloatingLyricStyle) =
        launchSave { settingsPreferences.saveFloatingLyricStyle(transform(settingsPreferences.floatingLyricStyle.first())) }

    fun updateFloatingLyricLocked(locked: Boolean) = launchSave { settingsPreferences.saveFloatingLyricLocked(locked) }

    fun updateFullScreenLyricTextSize(size: Int) = launchSave { settingsPreferences.saveFullScreenLyricTextSize(size) }

    fun updateFullScreenLyricAlignment(alignment: String) = launchSave { settingsPreferences.saveFullScreenLyricAlignment(alignment) }
    
    fun updateFullScreenLyricShowTranslation(show: Boolean) = launchSave { settingsPreferences.saveFullScreenLyricShowTranslation(show) }
    
    fun updateFullScreenLyricSecondaryMode(mode: String) = launchSave { settingsPreferences.saveFullScreenLyricSecondaryMode(mode) }
    
    fun updateFullScreenKaraokeAdvancedEffect(enabled: Boolean) = launchSave { settingsPreferences.saveFullScreenKaraokeAdvancedEffect(enabled) }

    fun updateFullScreenLyricSpringScroll(enabled: Boolean) = launchSave { settingsPreferences.saveFullScreenLyricSpringScroll(enabled) }

    fun updateFullScreenLyricKeepScreenOn(enabled: Boolean) = launchSave { settingsPreferences.saveFullScreenLyricKeepScreenOn(enabled) }

    fun updateSuperLyricEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveSuperLyricEnabled(enabled) }

    fun updateLyricInfoEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveLyricInfoEnabled(enabled) }

    fun updateBluetoothLyricEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveBluetoothLyricEnabled(enabled) }

    fun updateLyriconEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveLyriconEnabled(enabled) }

    fun updateFluidCloudLyricEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveFluidCloudLyricEnabled(enabled) }

    fun updateFlymeStatusBarLyricEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveFlymeStatusBarLyricEnabled(enabled) }

    fun updateAutoCheckUpdateEnabled(enabled: Boolean) = launchSave { settingsPreferences.saveAutoCheckUpdateEnabled(enabled) }

    fun updateAllowPrereleaseChannel(enabled: Boolean) = launchSave { settingsPreferences.saveAllowPrereleaseChannel(enabled) }

    fun onNicknameInputChanged(name: String) {
        _nicknameInput.value = name
        if (name.isBlank()) {
            _isNicknameDuplicated.value = null
        }
    }

    // ─── 服务端接口数据加载 ───

    fun fetchRemoteSettingsData() {
        viewModelScope.launch {
            _isLoading.value = true
            val profile = userPreferences.userProfile.first() ?: return@launch

            // 并发获取用户等级、VIP 信息和绑定第三方账号信息
            launch {
                settingsRepository.getUserLevel().collect { res ->
                    res.onSuccess { _userLevel.value = it }
                }
            }
            launch {
                settingsRepository.getVipInfo().collect { res ->
                    res.onSuccess { _vipInfo.value = it }
                }
            }
            launch {
                settingsRepository.getUserBindings(profile.uid).collect { res ->
                    res.onSuccess { _userBindings.value = it }
                }
            }
            _isLoading.value = false
        }
    }

    // 每日签到
    fun executeDailySignin(type: Int = 0) {
        viewModelScope.launch {
            settingsRepository.dailySignin(type).collect { res ->
                res.onSuccess { point ->
                    val accountAbout = AppI18n.current.settingsDetail.accountAbout
                    if (point > 0) {
                        _toastEvent.emit(accountAbout.toastDailySignInSuccess(point))
                    } else {
                        _toastEvent.emit(accountAbout.toastDailySignInAlready)
                    }
                }.onFailure {
                    _toastEvent.emit(it.toUserMessage(resourceProvider))
                }
            }
        }
    }

    // 更换头像
    fun uploadUserAvatar(file: java.io.File) {
        viewModelScope.launch {
            _isLoading.value = true
            settingsRepository.uploadAvatar(file).collect { res ->
                res.onSuccess { newUrl ->
                    // 更新本地用户元数据
                    val currentProfile = userPreferences.userProfile.first()
                    if (currentProfile != null) {
                        userPreferences.saveUserProfile(currentProfile.copy(avatarUrl = newUrl))
                    }
                    _toastEvent.emit(AppI18n.current.settingsDetail.accountAbout.toastAvatarUpdated)
                }.onFailure {
                    _toastEvent.emit(it.toUserMessage(resourceProvider))
                }
                _isLoading.value = false
            }
        }
    }

    // 保存资料修改 (修改昵称及个性签名)
    fun saveProfileChanges(nickname: String, signature: String, onFinished: (Boolean) -> Unit) {
        viewModelScope.launch {
            _isLoading.value = true
            settingsRepository.updateUserProfile(
                nickname = nickname,
                gender = 1,
                birthday = 0L,
                province = 110000,
                city = 110101,
                signature = signature
            ).collect { res ->
                res.onSuccess {
                    // 更新本地 user profile nickname
                    val currentProfile = userPreferences.userProfile.first()
                    if (currentProfile != null) {
                        userPreferences.saveUserProfile(
                            currentProfile.copy(nickname = nickname)
                        )
                    }
                    _toastEvent.emit(AppI18n.current.settingsDetail.accountAbout.toastProfileSaved)
                    onFinished(true)
                }.onFailure {
                    _toastEvent.emit(it.toUserMessage(resourceProvider))
                    onFinished(false)
                }
                _isLoading.value = false
            }
        }
    }

    // 退出当前账户：停播清队列、注销远端会话、移除本地账户并切换到最近剩余账户
    fun executeLogout(onFinished: () -> Unit) {
        viewModelScope.launch {
            accountSwitcher.logoutCurrentAccount()
            _toastEvent.emit(AppI18n.current.settingsDetail.accountAbout.toastLoggedOutCurrent)
            onFinished()
        }
    }

    // ─── 深度缓存清理 ───

    fun clearApplicationCache(context: Context) {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                clearAndRefresh(
                    context,
                    AppI18n.current.settingsDetail.networkStorage.toastAllTempAndImageCleared,
                    { AudioCacheManager.clearCache(context) },
                    { VideoCacheManager.clearCache(context) },
                    { clearImageCache(context) },
                    { AppLogger.clearLogs() },
                    { deleteAll(updatePackages(context)) },
                    { deleteAll(otherTempFiles(context)) },
                    { aiGuideRepository.clearCache(); true }
                )
            } finally {
                _isLoading.value = false
            }
        }
    }

    // 储存空间页首次进入时调用
    fun loadStorageStats(context: Context) {
        viewModelScope.launch { refreshStorageStats(context) }
    }

    private suspend fun refreshStorageStats(context: Context) = withContext(Dispatchers.IO) {
        _audioCacheSize.value = AudioCacheManager.getCacheDirSize(context)
        _videoCacheSize.value = VideoCacheManager.getCacheDirSize(context)
        _imageCacheSize.value = sizeOf(imageCacheDir(context))
        _logCacheSize.value = AppLogger.getLogsSize()
        _updatePackageSize.value = updatePackages(context).sumOf(::sizeOf)
        _otherCacheSize.value = otherTempFiles(context).sumOf(::sizeOf)
        _aiGuideCacheSize.value = aiGuideRepository.cacheSizeBytes()
    }

    // 各步互不影响，结束后按磁盘实际占用刷新
    private suspend fun clearAndRefresh(context: Context, successToast: String, vararg steps: suspend () -> Boolean) {
        val cleared = withContext(Dispatchers.IO) {
            steps.fold(true) { allCleared, step ->
                val stepCleared = try {
                    step()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.e(TAG, "清理缓存失败", e)
                    false
                }
                stepCleared && allCleared
            }
        }
        refreshStorageStats(context)
        _toastEvent.emit(
            if (cleared) successToast else AppI18n.current.settingsDetail.networkStorage.toastCacheClearFailed
        )
    }

    private fun imageCacheDir(context: Context) = File(context.cacheDir, "image_cache")

    private fun updatePackages(context: Context): List<File> =
        context.getExternalFilesDir(null)?.let { File(it, "updates").listFiles() }.orEmpty().toList()

    private fun otherTempFiles(context: Context): List<File> =
        clearableTempFiles(context.cacheDir, context.externalCacheDir, SongDownloadWorker::isDownloadFile)

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    private fun clearImageCache(context: Context): Boolean {
        val imageLoader = coil3.SingletonImageLoader.get(context)
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
        val processUptimeMs = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        return deleteImageCacheLeftovers(imageCacheDir(context), System.currentTimeMillis() - processUptimeMs)
    }

    fun clearAudioCacheOnly(context: Context) {
        viewModelScope.launch {
            clearAndRefresh(
                context,
                AppI18n.current.settingsDetail.networkStorage.toastAudioCacheCleared,
                { AudioCacheManager.clearCache(context) }
            )
        }
    }

    fun clearVideoCacheOnly(context: Context) {
        viewModelScope.launch {
            clearAndRefresh(
                context,
                AppI18n.current.settingsDetail.networkStorage.toastVideoCacheCleared,
                { VideoCacheManager.clearCache(context) }
            )
        }
    }

    fun clearImageCacheOnly(context: Context) {
        viewModelScope.launch {
            clearAndRefresh(
                context,
                AppI18n.current.settingsDetail.networkStorage.toastImageCacheCleared,
                { clearImageCache(context) }
            )
        }
    }

    fun clearAiGuideCacheOnly() {
        viewModelScope.launch {
            aiGuideRepository.clearCache()
            _aiGuideCacheSize.value = aiGuideRepository.cacheSizeBytes()
            _toastEvent.emit(AppI18n.current.settingsDetail.networkStorage.toastAiGuideCacheCleared)
        }
    }

    fun clearLogCacheOnly(context: Context) {
        viewModelScope.launch {
            clearAndRefresh(
                context,
                AppI18n.current.settingsDetail.networkStorage.toastLogFilesCleared,
                { AppLogger.clearLogs() }
            )
        }
    }

    fun clearUpdatePackages(context: Context) {
        viewModelScope.launch {
            clearAndRefresh(
                context,
                AppI18n.current.settingsDetail.networkStorage.toastUpdateApkCleared,
                { deleteAll(updatePackages(context)) }
            )
        }
    }

    fun clearOtherTempFiles(context: Context) {
        viewModelScope.launch {
            clearAndRefresh(
                context,
                AppI18n.current.settingsDetail.networkStorage.toastOtherTempCleared,
                { deleteAll(otherTempFiles(context)) }
            )
        }
    }

    // ─── ffmpeg 解码组件管理 ───

    val ffmpegComponentState: StateFlow<FfmpegComponentState> = ffmpegComponentManager.state
    val ffmpegCatalogInfo: StateFlow<FfmpegCatalogInfo> = ffmpegComponentManager.catalogInfo
    private var ffmpegInstallJob: Job? = null

    fun hasFfmpegUpdate(state: FfmpegComponentState, catalog: FfmpegCatalogInfo): Boolean =
        ffmpegComponentManager.hasUpdate(state, catalog)

    fun refreshFfmpegCatalog() {
        viewModelScope.launch {
            ffmpegComponentManager.refreshCatalog()
        }
    }

    fun installOrUpdateFfmpegComponent() {
        if (ffmpegInstallJob?.isActive == true) return
        val hadInstalled = ffmpegComponentManager.isInstalled
        ffmpegInstallJob = viewModelScope.launch {
            try {
                if (ffmpegComponentManager.installOrUpdate()) {
                    val pd = AppI18n.current.settingsDetail.playbackDownload
                    _toastEvent.emit(if (hadInstalled) pd.ffmpegUpdatedToast else pd.ffmpegInstalledToast)
                }
            } finally {
                ffmpegInstallJob = null
            }
        }
    }

    fun cancelFfmpegInstallOrRestore() {
        ffmpegInstallJob?.cancel()
        ffmpegInstallJob = null
        ffmpegComponentManager.restoreLocalStateIfIdle()
    }

    fun deleteFfmpegComponent() {
        ffmpegInstallJob?.cancel()
        ffmpegInstallJob = null
        viewModelScope.launch {
            ffmpegComponentManager.deleteComponent()
            _toastEvent.emit(AppI18n.current.settingsDetail.playbackDownload.ffmpegDeletedToast)
        }
    }

    // ─── 加密音频解码组件管理 ───

    val decryptComponentState: StateFlow<DecryptComponentState> = decryptComponentManager.state
    val decryptCatalogInfo: StateFlow<DecryptCatalogInfo> = decryptComponentManager.catalogInfo
    val decryptLoadFailureReason: StateFlow<String?> = decryptComponentManager.loadFailureReason
    private var decryptInstallJob: Job? = null

    fun hasDecryptUpdate(state: DecryptComponentState, catalog: DecryptCatalogInfo): Boolean =
        decryptComponentManager.hasUpdate(state, catalog)

    fun refreshDecryptCatalog() {
        viewModelScope.launch {
            decryptComponentManager.refreshCatalog()
        }
    }

    fun installOrUpdateDecryptComponent() {
        if (decryptInstallJob?.isActive == true) return
        val hadInstalled = decryptComponentManager.isInstalled
        decryptInstallJob = viewModelScope.launch {
            try {
                if (decryptComponentManager.installOrUpdate()) {
                    val pd = AppI18n.current.settingsDetail.playbackDownload
                    val message = when {
                        decryptComponentManager.restartRequired.value -> pd.decryptRestartRequiredToast
                        hadInstalled -> pd.decryptUpdatedToast
                        else -> pd.decryptInstalledToast
                    }
                    _toastEvent.emit(message)
                }
            } finally {
                decryptInstallJob = null
            }
        }
    }

    fun cancelDecryptInstallOrRestore() {
        decryptInstallJob?.cancel()
        decryptInstallJob = null
        decryptComponentManager.restoreLocalStateIfIdle()
    }

    fun deleteDecryptComponent() {
        decryptInstallJob?.cancel()
        decryptInstallJob = null
        viewModelScope.launch {
            decryptComponentManager.deleteComponent()
            settingsPreferences.setDecryptComponentPromptSuppressed(true)
            _toastEvent.emit(AppI18n.current.settingsDetail.playbackDownload.decryptDeletedToast)
        }
    }

    // ─── 局域网联动 ───

    val lanLinkEnabled = settingsPreferences.lanLinkEnabled.asState(false)
    val lanLinkBackgroundKeepalive = settingsPreferences.lanLinkBackgroundKeepalive.asState(true)
    val lanLinkPlaybackMode = settingsPreferences.lanLinkPlaybackMode.asState(LanLinkPlaybackMode.SINGLE_DEVICE)
    val lanLinkIsDiscovering: StateFlow<Boolean> = lanLinkClient.isDiscovering
    val lanLinkDiscoveredDevices: StateFlow<List<DiscoveredLanDevice>> = lanLinkClient.discoveredDevices
    val lanLinkPairedDevices: StateFlow<List<PairedLanDevice>> = lanLinkClient.pairedDevices
    val lanLinkConnectionState: StateFlow<LanLinkConnectionState> = lanLinkClient.connectionState
    val lanLinkConnectedDevice: StateFlow<ConnectedPeerInfo?> = lanLinkClient.connectedDevice
    val lanLinkSyncState: StateFlow<LanLinkSyncState> = lanLinkClient.syncState
    val lanLinkSyncStatusMessage: StateFlow<String> = lanLinkClient.syncStatusMessage

    fun updateLanLinkEnabled(enabled: Boolean) = launchSave {
        settingsPreferences.saveLanLinkEnabled(enabled)
    }

    fun updateLanLinkBackgroundKeepalive(enabled: Boolean) = launchSave {
        settingsPreferences.saveLanLinkBackgroundKeepalive(enabled)
    }

    fun updateLanLinkPlaybackMode(mode: LanLinkPlaybackMode) = launchSave {
        settingsPreferences.saveLanLinkPlaybackMode(mode)
    }

    fun discoverLanDesktops() {
        viewModelScope.launch {
            val found = lanLinkClient.discoverDevices()
            if (found.isEmpty()) {
                _toastEvent.emit(AppI18n.current.settingsDetail.networkStorage.lanDiscoveryEmptyToast)
            }
        }
    }

    fun pairLanDevice(
        device: DiscoveredLanDevice,
        code: String,
        onFinished: (success: Boolean, error: String?) -> Unit
    ) {
        viewModelScope.launch {
            val result = lanLinkClient.pairWithDevice(device, code)
            result.onSuccess {
                onFinished(true, null)
            }.onFailure { err ->
                onFinished(false, err.message ?: AppI18n.current.settingsDetail.networkStorage.lanPairFailedToast)
            }
        }
    }

    fun unpairLanDevice(deviceId: String) {
        lanLinkClient.unpairDevice(deviceId)
    }

    fun triggerLanReconnect() {
        lanLinkClient.triggerReconnectNow()
    }

    // ─── 多平台账号与酷狗平台设置 ───

    val allAccounts = userPreferences.allAccounts.asState(emptyList())
    val currentAccountId = userPreferences.currentAccountId.asState(null)
    val currentPlatform = userPreferences.currentPlatform.asState(MusicPlatform.NETEASE)
    val isLocalMode = userPreferences.currentPlatform.map { it == MusicPlatform.LOCAL }.asState(false)
    val activeNeteaseAccount = userPreferences.activeAccountOf(MusicPlatform.NETEASE).asState(null)
    val kugouPlatformEnabled = settingsPreferences.kugouPlatformEnabled.asState(true)
    val kugouClientMode = settingsPreferences.kugouClientMode.asState(KugouClientMode.LITE)
    val qqPlatformEnabled = settingsPreferences.qqPlatformEnabled.asState(true)

    fun updateKugouPlatformEnabled(enabled: Boolean) = launchSave {
        settingsPreferences.saveKugouPlatformEnabled(enabled)
    }

    fun updateQqPlatformEnabled(enabled: Boolean) = launchSave {
        settingsPreferences.saveQqPlatformEnabled(enabled)
    }

    fun updateKugouClientMode(mode: KugouClientMode) {
        kugouConfig?.updateMode(mode)
        launchSave { settingsPreferences.saveKugouClientMode(mode) }
    }

    fun switchPlatformAccount(accountId: AccountId, displayName: String) {
        viewModelScope.launch {
            if (accountSwitcher.switchToAccount(accountId)) {
                _toastEvent.emit(AppI18n.current.settingsDetail.accountAbout.toastSwitchedToAccount(displayName))
            }
        }
    }

    fun logoutPlatformAccount(accountId: AccountId, displayName: String) {
        viewModelScope.launch {
            accountSwitcher.logout(accountId)
            _toastEvent.emit(AppI18n.current.settingsDetail.accountAbout.toastLoggedOutAccount(displayName))
        }
    }

    // 设置页「添加账号」里的网易登录收尾
    fun handleLoginSuccess(cookies: String) {
        viewModelScope.launch {
            when (syncProfileAfterLoginUseCase.syncAccount(cookies)) {
                is LoginSyncResult.Success -> _toastEvent.emit(AppI18n.current.settingsDetail.accountAbout.toastLoginSuccess)
                LoginSyncResult.LimitReached -> _toastEvent.emit(
                    AppI18n.current.common.onboardingAccountLimitReached(UserPreferences.MAX_ACCOUNTS)
                )
                LoginSyncResult.Failed -> _toastEvent.emit(AppI18n.current.common.onboardingLoginFailed)
            }
        }
    }
}
