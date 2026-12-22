package com.lin0721.linmusic.core.player.decrypt

import android.content.Context
import android.os.Build
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_COMPONENT_ID
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_REQUIREMENT
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.player.component.NativeComponentCatalogInfo
import com.lin0721.linmusic.core.player.component.NativeComponentInstaller
import com.lin0721.linmusic.core.player.component.NativeComponentState
import com.lin0721.linmusic.core.plugin.DEFAULT_PLUGIN_CATALOG_URL
import com.lin0721.linmusic.core.plugin.PluginHostInfo
import com.lin0721.linmusic.core.source.SourceHttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "DecryptComponentManager"
private const val LIB_FILE_NAME = "libmdc.so"

typealias DecryptComponentState = NativeComponentState
typealias DecryptCatalogInfo = NativeComponentCatalogInfo

// 管理加密音频解密组件（libmdc.so）的目录拉取、校验下载、动态加载与删除
class DecryptComponentManager(
    context: Context,
    componentDir: File = defaultComponentDir(context),
    catalogUrl: String = DEFAULT_PLUGIN_CATALOG_URL,
    httpClient: OkHttpClient = defaultHttpClient(),
    supportedAbisProvider: () -> List<String> = { Build.SUPPORTED_ABIS.toList() },
    appVersionProvider: () -> String? = { PluginHostInfo.appVersion },
    private val libraryLoader: (String) -> Boolean = NativeDecryptBridge::loadLibrary,
    private val loadErrorProvider: () -> String? = { NativeDecryptBridge.loadError }
) {
    companion object {
        fun defaultComponentDir(context: Context): File =
            File(context.filesDir, "components/$ENCRYPTED_AUDIO_COMPONENT_ID")

        fun defaultLibraryFile(context: Context): File =
            File(defaultComponentDir(context), LIB_FILE_NAME)

        private fun defaultHttpClient(): OkHttpClient =
            SourceHttpClient.client.newBuilder()
                .followRedirects(true)
                .followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
    }

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val _loadFailureReason = MutableStateFlow<String?>(null)
    val loadFailureReason: StateFlow<String?> = _loadFailureReason.asStateFlow()

    private val installer = NativeComponentInstaller(
        logTag = TAG,
        componentDir = componentDir,
        libFileName = LIB_FILE_NAME,
        requirement = ENCRYPTED_AUDIO_REQUIREMENT,
        catalogUrl = catalogUrl,
        httpClient = httpClient,
        supportedAbisProvider = supportedAbisProvider,
        appVersionProvider = appVersionProvider,
        onInstalled = { file, _ -> tryLoadLibrary(file) },
        onDeleted = {
            _isLoaded.value = false
            _loadFailureReason.value = null
        }
    )

    val state: StateFlow<DecryptComponentState> = installer.state
    val catalogInfo: StateFlow<DecryptCatalogInfo> = installer.catalogInfo

    val isInstalled: Boolean
        get() = installer.isInstalled

    val isUsable: Boolean
        get() = isInstalled && _isLoaded.value

    init {
        installer.markReadOnly()
        if (isInstalled) {
            tryLoadLibrary(installer.soFile)
        }
    }

    private fun tryLoadLibrary(file: File): Boolean {
        val loaded = libraryLoader(file.absolutePath)
        _isLoaded.value = loaded
        if (loaded) {
            _loadFailureReason.value = null
        } else {
            val reason = loadErrorProvider() ?: "组件加载失败"
            _loadFailureReason.value = reason
            AppLogger.w(TAG, "加密音频解密组件不可用: $reason")
        }
        return loaded
    }

    fun hasUpdate(
        currentState: DecryptComponentState = state.value,
        catalog: DecryptCatalogInfo = catalogInfo.value
    ): Boolean = installer.hasUpdate(currentState, catalog)

    fun restoreLocalStateIfIdle() = installer.restoreLocalStateIfIdle()

    suspend fun refreshCatalog(): DecryptCatalogInfo = installer.refreshCatalog()

    suspend fun installOrUpdate(): Boolean = installer.installOrUpdate()

    suspend fun deleteComponent() = installer.deleteComponent()
}
