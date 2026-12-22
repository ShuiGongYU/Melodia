package com.lin0721.linmusic.desktop.player.decrypt

import com.lin0721.linmusic.core.component.ComponentCatalogResult
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_COMPONENT_ID
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_REQUIREMENT
import com.lin0721.linmusic.core.component.desktopComponentPlatformKey
import com.lin0721.linmusic.core.component.isValidHttpsUrl
import com.lin0721.linmusic.core.component.parseComponentCatalog
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.plugin.DEFAULT_PLUGIN_CATALOG_URL
import com.lin0721.linmusic.core.plugin.PluginHostInfo
import com.lin0721.linmusic.core.plugin.PluginPackage
import com.lin0721.linmusic.core.plugin.comparePluginVersions
import com.lin0721.linmusic.core.source.SourceHttpClient
import com.lin0721.linmusic.desktop.app.DesktopPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "EncryptedAudioComponent"
private const val VERSION_FILE_NAME = "version.txt"
private const val TEMP_VERSION_FILE_NAME = "version.txt.tmp"
private const val MAX_CATALOG_BYTES = 1024L * 1024L
private const val DOWNLOAD_BUFFER_SIZE = 64 * 1024

sealed interface EncryptedAudioComponentState {
    data object NotInstalled : EncryptedAudioComponentState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : EncryptedAudioComponentState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    }
    data class Installed(val version: String, val sizeBytes: Long) : EncryptedAudioComponentState
    data class Failed(val reason: String) : EncryptedAudioComponentState
}

data class EncryptedAudioCatalogInfo(
    val remoteVersion: String? = null,
    val remoteSizeBytes: Long? = null,
    val checking: Boolean = false,
    val error: String? = null
)

// 管理桌面端加密音频解码组件的目录拉取、校验下载、版本记录、JNA 加载与删除
class DesktopEncryptedAudioComponentManager(
    private val componentDir: File = defaultComponentDir(),
    private val catalogUrl: String = DEFAULT_PLUGIN_CATALOG_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val platformKey: String? = desktopComponentPlatformKey(
        System.getProperty("os.name").orEmpty(),
        System.getProperty("os.arch").orEmpty()
    ),
    private val appVersionProvider: () -> String? = { PluginHostInfo.appVersion },
    private val libraryLoader: (File) -> EncryptedAudioLibrary = JnaEncryptedAudioLibrary::load,
    val decryptor: DesktopEncryptedAudioDecryptor = DesktopEncryptedAudioDecryptor()
) {
    companion object {
        fun defaultComponentDir(): File =
            File(DesktopPaths.dataDir, "components/$ENCRYPTED_AUDIO_COMPONENT_ID")

        internal fun libraryFileNameFor(platformKey: String): String = when {
            platformKey.startsWith("windows-") -> "mdc-$platformKey.dll"
            platformKey.startsWith("macos-") -> "libmdc-$platformKey.dylib"
            else -> "libmdc-$platformKey.so"
        }

        private fun defaultHttpClient(): OkHttpClient =
            SourceHttpClient.client.newBuilder()
                .followRedirects(true)
                .followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
    }

    private val libFileName: String = platformKey?.let(::libraryFileNameFor) ?: "libmdc-unknown.so"
    private val libFile = File(componentDir, libFileName)
    private val tempFile = File(componentDir, "$libFileName.tmp")
    private val versionFile = File(componentDir, VERSION_FILE_NAME)
    private val tempVersionFile = File(componentDir, TEMP_VERSION_FILE_NAME)
    private val operationMutex = Mutex()

    private val _state = MutableStateFlow<EncryptedAudioComponentState>(EncryptedAudioComponentState.NotInstalled)
    val state: StateFlow<EncryptedAudioComponentState> = _state.asStateFlow()

    private val _catalogInfo = MutableStateFlow(EncryptedAudioCatalogInfo())
    val catalogInfo: StateFlow<EncryptedAudioCatalogInfo> = _catalogInfo.asStateFlow()

    val isAvailable: Boolean
        get() = decryptor.isAvailable

    val isPlatformSupported: Boolean
        get() = platformKey != null

    init {
        loadInstalledIfPresent()
    }

    fun hasUpdate(
        currentState: EncryptedAudioComponentState = _state.value,
        catalog: EncryptedAudioCatalogInfo = _catalogInfo.value
    ): Boolean {
        val installed = currentState as? EncryptedAudioComponentState.Installed ?: return false
        val remote = catalog.remoteVersion ?: return false
        return comparePluginVersions(remote, installed.version) > 0
    }

    suspend fun refreshCatalog(): EncryptedAudioCatalogInfo = withContext(Dispatchers.IO) {
        _catalogInfo.value = _catalogInfo.value.copy(checking = true, error = null)
        when (val result = fetchAndResolveManifest()) {
            is ComponentCatalogResult.Success -> {
                val info = EncryptedAudioCatalogInfo(
                    remoteVersion = result.manifest.version,
                    remoteSizeBytes = result.manifest.file.sizeBytes,
                    checking = false,
                    error = null
                )
                _catalogInfo.value = info
                info
            }
            is ComponentCatalogResult.Failure -> {
                val info = _catalogInfo.value.copy(checking = false, error = result.reason)
                _catalogInfo.value = info
                info
            }
        }
    }

    suspend fun installOrUpdate(): Boolean = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            if (platformKey == null) {
                _state.value = EncryptedAudioComponentState.Failed("当前系统架构暂不支持")
                return@withContext false
            }

            val knownSize = _catalogInfo.value.remoteSizeBytes ?: 0L
            _state.value = EncryptedAudioComponentState.Downloading(0L, knownSize)

            val manifest = when (val resolved = fetchAndResolveManifest()) {
                is ComponentCatalogResult.Success -> resolved.manifest
                is ComponentCatalogResult.Failure -> {
                    _state.value = EncryptedAudioComponentState.Failed(resolved.reason)
                    return@withContext false
                }
            }

            _catalogInfo.value = EncryptedAudioCatalogInfo(
                remoteVersion = manifest.version,
                remoteSizeBytes = manifest.file.sizeBytes,
                checking = false,
                error = null
            )

            if (!componentDir.exists() && !componentDir.mkdirs()) {
                _state.value = EncryptedAudioComponentState.Failed("创建组件目录失败")
                return@withContext false
            }

            tempFile.delete()
            tempVersionFile.delete()
            _state.value = EncryptedAudioComponentState.Downloading(0L, manifest.file.sizeBytes)

            try {
                downloadToTemp(manifest.file.url, manifest.file.sizeBytes) { downloaded ->
                    _state.value = EncryptedAudioComponentState.Downloading(downloaded, manifest.file.sizeBytes)
                }
                val actualSize = tempFile.length()
                if (actualSize != manifest.file.sizeBytes) {
                    tempFile.delete()
                    _state.value = EncryptedAudioComponentState.Failed("文件大小不匹配（期望 ${manifest.file.sizeBytes}，实际 $actualSize）")
                    return@withContext false
                }
                val actualSha256 = PluginPackage.sha256(tempFile)
                if (actualSha256 != manifest.file.sha256) {
                    tempFile.delete()
                    _state.value = EncryptedAudioComponentState.Failed("SHA-256 校验失败")
                    return@withContext false
                }

                // 替换前先校验新库能否正常加载及 ABI 是否匹配，避免破坏已可用版本
                val probeError = probeLibrary(tempFile)
                if (probeError != null) {
                    tempFile.delete()
                    _state.value = EncryptedAudioComponentState.Failed(probeError)
                    return@withContext false
                }

                tempVersionFile.writeText(manifest.version)
                moveAtomically(tempFile, libFile)
                moveAtomically(tempVersionFile, versionFile)

                val loadError = loadFromFile(libFile)
                if (loadError != null) {
                    _state.value = EncryptedAudioComponentState.Failed(loadError)
                    return@withContext false
                }

                val installed = EncryptedAudioComponentState.Installed(
                    version = manifest.version,
                    sizeBytes = libFile.length()
                )
                _state.value = installed
                AppLogger.i(TAG, "加密音频组件安装完成 version=${manifest.version} platform=$platformKey size=${installed.sizeBytes}")
                true
            } catch (e: CancellationException) {
                tempFile.delete()
                tempVersionFile.delete()
                _state.value = readLocalState()
                throw e
            } catch (e: IOException) {
                tempFile.delete()
                tempVersionFile.delete()
                val msg = e.message ?: "网络错误"
                AppLogger.w(TAG, "加密音频组件下载失败: $msg", e)
                _state.value = EncryptedAudioComponentState.Failed("下载失败：$msg")
                false
            } catch (e: Exception) {
                tempFile.delete()
                tempVersionFile.delete()
                val msg = e.message ?: "写入文件失败"
                AppLogger.e(TAG, "加密音频组件安装异常: $msg", e)
                _state.value = EncryptedAudioComponentState.Failed("安装失败：$msg")
                false
            }
        }
    }

    suspend fun deleteComponent() = operationMutex.withLock {
        withContext(Dispatchers.IO) {
            decryptor.unload()
            tempFile.delete()
            tempVersionFile.delete()
            libFile.delete()
            versionFile.delete()
            _state.value = EncryptedAudioComponentState.NotInstalled
            AppLogger.i(TAG, "加密音频组件已删除")
        }
    }

    private fun loadInstalledIfPresent() {
        if (!libFile.isFile || libFile.length() <= 0L) {
            decryptor.unload()
            _state.value = EncryptedAudioComponentState.NotInstalled
            return
        }
        val error = loadFromFile(libFile)
        _state.value = if (error != null) {
            AppLogger.w(TAG, "加密音频组件加载失败，按不可用处理: $error")
            EncryptedAudioComponentState.Failed(error)
        } else {
            readLocalState()
        }
    }

    private fun probeLibrary(file: File): String? {
        val candidate = try {
            libraryLoader(file)
        } catch (e: LinkageError) {
            return "组件加载失败：${e.message ?: e.javaClass.simpleName}"
        } catch (e: Exception) {
            return "组件加载异常：${e.message ?: e.javaClass.simpleName}"
        }
        val abi = try {
            candidate.abiVersion()
        } catch (e: LinkageError) {
            return "读取组件 ABI 版本失败：${e.message ?: e.javaClass.simpleName}"
        } catch (e: Exception) {
            return "读取组件 ABI 版本异常：${e.message ?: e.javaClass.simpleName}"
        }
        if (abi != ENCRYPTED_AUDIO_REQUIREMENT.abiVersion) {
            return "组件接口版本不兼容（期望 ${ENCRYPTED_AUDIO_REQUIREMENT.abiVersion}，实际 $abi）"
        }
        return null
    }

    private fun loadFromFile(file: File): String? {
        val library = try {
            libraryLoader(file)
        } catch (e: LinkageError) {
            val reason = "组件加载失败：${e.message ?: e.javaClass.simpleName}"
            decryptor.unload(reason)
            return reason
        } catch (e: Exception) {
            val reason = "组件加载异常：${e.message ?: e.javaClass.simpleName}"
            decryptor.unload(reason)
            return reason
        }
        return decryptor.attach(library)
    }

    private fun readLocalState(): EncryptedAudioComponentState {
        if (!libFile.isFile || libFile.length() <= 0L) return EncryptedAudioComponentState.NotInstalled
        if (!decryptor.isAvailable) {
            return EncryptedAudioComponentState.Failed(decryptor.lastLoadError ?: "组件不可用")
        }
        val version = runCatching { versionFile.takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: "已安装"
        return EncryptedAudioComponentState.Installed(version = version, sizeBytes = libFile.length())
    }

    private fun fetchAndResolveManifest(): ComponentCatalogResult {
        val key = platformKey ?: return ComponentCatalogResult.Failure("当前系统架构暂不支持")
        if (!isValidHttpsUrl(catalogUrl)) {
            return ComponentCatalogResult.Failure("组件目录地址必须使用 https")
        }
        val text = try {
            val request = Request.Builder().url(catalogUrl).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return ComponentCatalogResult.Failure("拉取组件目录失败：HTTP ${response.code}")
                }
                if (!response.request.url.isHttps) {
                    return ComponentCatalogResult.Failure("组件目录被重定向到非 https 地址")
                }
                val body = response.body ?: return ComponentCatalogResult.Failure("组件目录响应为空")
                val declared = body.contentLength()
                if (declared > MAX_CATALOG_BYTES) {
                    return ComponentCatalogResult.Failure("组件目录大小超出限制")
                }
                val peeked = response.peekBody(MAX_CATALOG_BYTES + 1)
                if (peeked.contentLength() > MAX_CATALOG_BYTES) {
                    return ComponentCatalogResult.Failure("组件目录大小超出限制")
                }
                peeked.string()
            }
        } catch (e: IOException) {
            AppLogger.w(TAG, "拉取组件目录失败: $catalogUrl", e)
            return ComponentCatalogResult.Failure("拉取组件目录失败：${e.message ?: "网络错误"}")
        }
        return parseComponentCatalog(
            jsonText = text,
            requirement = ENCRYPTED_AUDIO_REQUIREMENT,
            platformKeys = listOf(key),
            appVersion = appVersionProvider()
        )
    }

    private suspend fun downloadToTemp(
        url: String,
        expectedBytes: Long,
        onProgress: (Long) -> Unit
    ) {
        if (!isValidHttpsUrl(url)) throw IOException("下载地址必须使用 https")
        val request = try {
            Request.Builder().url(url).get().build()
        } catch (e: IllegalArgumentException) {
            throw IOException("组件下载地址无效", e)
        }
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("服务器返回 HTTP ${response.code}")
            if (!response.request.url.isHttps) throw IOException("下载地址被重定向到非 https")
            val body = response.body ?: throw IOException("响应体为空")
            val declaredLength = body.contentLength()
            if (declaredLength > ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES ||
                (declaredLength > 0 && declaredLength != expectedBytes)
            ) {
                throw IOException("响应大小与目录声明不一致")
            }
            val input = body.byteStream()
            tempFile.outputStream().use { output ->
                val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > expectedBytes || total > ENCRYPTED_AUDIO_MAX_COMPONENT_BYTES) {
                        throw IOException("下载内容超过目录声明的大小")
                    }
                    output.write(buffer, 0, read)
                    onProgress(total)
                }
            }
        }
    }

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

fun formatEncryptedComponentSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}
