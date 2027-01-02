package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.desktop.platform.parseFileFilterExtensions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.io.File
import java.net.URI

private const val TAG = "PortalFileChooser"
private const val PORTAL_FILE_CHOOSER_IFACE = "org.freedesktop.portal.FileChooser"
private const val PORTAL_DIRECTORY_MIN_VERSION = 3
private const val PORTAL_OPEN_CURRENT_FOLDER_MIN_VERSION = 4
private const val PORTAL_FILTER_TYPE_GLOB = 0u
private const val PORTAL_RESPONSE_SUCCESS = 0
private const val PORTAL_RESPONSE_CANCELLED = 1
private const val CONNECT_TIMEOUT_MS = 1_000

internal class PortalFilterRule(
    @field:Position(0) val type: UInt32,
    @field:Position(1) val pattern: String
) : Struct()

internal class PortalFilter(
    @field:Position(0) val name: String,
    @field:Position(1) val rules: List<PortalFilterRule>
) : Struct()

@DBusInterfaceName("org.freedesktop.portal.FileChooser")
internal interface PortalFileChooserInterface : DBusInterface {
    fun OpenFile(
        parentWindow: String,
        title: String,
        options: Map<String, Variant<*>>
    ): DBusPath

    fun SaveFile(
        parentWindow: String,
        title: String,
        options: Map<String, Variant<*>>
    ): DBusPath
}

internal sealed interface PortalFileChooserResult {
    data class Selected(val files: List<File>) : PortalFileChooserResult
    data object Cancelled : PortalFileChooserResult
    data object Unavailable : PortalFileChooserResult
}

internal fun supportsPortalDirectoryChooser(version: Int): Boolean =
    version >= PORTAL_DIRECTORY_MIN_VERSION

internal fun supportsPortalOpenCurrentFolder(version: Int): Boolean =
    version >= PORTAL_OPEN_CURRENT_FOLDER_MIN_VERSION

// 门户 glob 匹配区分大小写，按字符类展开 ASCII 字母以兼容 .MP3 / .Mp3 等扩展名
internal fun buildCaseInsensitiveGlobPattern(extension: String): String = buildString {
    append("*.")
    for (ch in extension) {
        if (ch in 'a'..'z' || ch in 'A'..'Z') {
            append('[').append(ch.lowercaseChar()).append(ch.uppercaseChar()).append(']')
        } else {
            append(ch)
        }
    }
}

internal fun buildPortalFileFilters(filter: String): List<PortalFilter> {
    val extensions = parseFileFilterExtensions(filter)
    if (extensions.isEmpty()) return emptyList()
    val rules = extensions.map { ext ->
        PortalFilterRule(UInt32(PORTAL_FILTER_TYPE_GLOB.toLong()), buildCaseInsensitiveGlobPattern(ext))
    }
    val label = extensions.joinToString(", ") { "*.$it" }
    return listOf(PortalFilter(label, rules))
}

internal fun encodePortalPathBytes(path: String): ByteArray {
    val utf8 = path.toByteArray(Charsets.UTF_8)
    return utf8 + 0.toByte()
}

internal fun parsePortalFileUri(rawUri: String): File? {
    val uri = runCatching { URI(rawUri) }.getOrNull() ?: return null
    if (!uri.scheme.equals("file", ignoreCase = true)) return null
    val authority = uri.rawAuthority
    if (!authority.isNullOrEmpty() && !authority.equals("localhost", ignoreCase = true)) return null
    val path = uri.path ?: return null
    if (!path.startsWith("/") || '\u0000' in path) return null
    return File(path)
}

internal fun parsePortalFileUris(uris: Collection<String>): List<File> =
    uris.mapNotNull(::parsePortalFileUri)

private fun extractUriStrings(raw: Any?): List<String>? {
    val value = unwrapVariant(raw) ?: return null
    return when (value) {
        is Array<*> -> value.filterIsInstance<String>()
        is Collection<*> -> value.filterIsInstance<String>()
        else -> null
    }
}

internal fun mapPortalFileChooserResponse(
    code: Int,
    results: Map<String, Variant<*>>
): PortalFileChooserResult = when (code) {
    PORTAL_RESPONSE_SUCCESS -> {
        val rawUris = extractUriStrings(results["uris"]) ?: return PortalFileChooserResult.Unavailable
        if (rawUris.isEmpty()) return PortalFileChooserResult.Cancelled
        val files = parsePortalFileUris(rawUris)
        if (files.isEmpty()) PortalFileChooserResult.Unavailable else PortalFileChooserResult.Selected(files)
    }
    PORTAL_RESPONSE_CANCELLED -> PortalFileChooserResult.Cancelled
    else -> PortalFileChooserResult.Unavailable
}

internal object PortalFileChooser {

    // 系统窗口不会锁住应用，连点时只保留一个
    private val openMutex = Mutex()

    suspend fun chooseDirectory(initial: File, title: String): PortalFileChooserResult =
        request("open_dir", { supportsPortalDirectoryChooser(it) }, { version ->
            put("directory", Variant(true))
            if (supportsPortalOpenCurrentFolder(version) && initial.isDirectory) {
                put("current_folder", Variant(encodePortalPathBytes(initial.absolutePath), "ay"))
            }
        }) { portal, options -> portal.OpenFile("", title, options) }

    suspend fun chooseFiles(title: String, filter: String, multiple: Boolean): PortalFileChooserResult =
        request("open_file", buildOptions = {
            if (multiple) put("multiple", Variant(true))
            val filters = buildPortalFileFilters(filter)
            if (filters.isNotEmpty()) put("filters", Variant(filters, "a(sa(us))"))
        }) { portal, options -> portal.OpenFile("", title, options) }

    suspend fun chooseSaveFile(title: String, defaultName: String): PortalFileChooserResult =
        request("save_file", buildOptions = {
            if (defaultName.isNotEmpty()) put("current_name", Variant(defaultName))
        }) { portal, options -> portal.SaveFile("", title, options) }

    private suspend fun request(
        tokenPrefix: String,
        isSupported: (version: Int) -> Boolean = { true },
        buildOptions: MutableMap<String, Variant<*>>.(version: Int) -> Unit,
        invoke: (PortalFileChooserInterface, Map<String, Variant<*>>) -> DBusPath
    ): PortalFileChooserResult {
        if (!openMutex.tryLock()) return PortalFileChooserResult.Cancelled
        return try {
            withContext(Dispatchers.IO) { runRequest(tokenPrefix, isSupported, buildOptions, invoke) }
        } finally {
            openMutex.unlock()
        }
    }

    // 连不上总线时默认会重试约十秒，兜底弹窗等不了那么久
    private fun connect(): DBusConnection? = runCatching {
        DBusConnectionBuilder.forSessionBus()
            .withShared(false)
            .transportConfig().withTimeout(CONNECT_TIMEOUT_MS).back()
            .build()
    }.getOrNull()

    private suspend fun runRequest(
        tokenPrefix: String,
        isSupported: (version: Int) -> Boolean,
        buildOptions: MutableMap<String, Variant<*>>.(version: Int) -> Unit,
        invoke: (PortalFileChooserInterface, Map<String, Variant<*>>) -> DBusPath
    ): PortalFileChooserResult {
        val conn = connect() ?: return PortalFileChooserResult.Unavailable
        return try {
            val version = queryPortalInterfaceVersion(conn, PORTAL_FILE_CHOOSER_IFACE)
            if (version == null || !isSupported(version)) return PortalFileChooserResult.Unavailable
            val portal = conn.getRemoteObject(PORTAL_BUS_NAME, PORTAL_OBJECT_PATH, PortalFileChooserInterface::class.java)
            registerHostAppId(conn)
            val token = nextPortalToken(tokenPrefix)
            val options = buildMap<String, Variant<*>> {
                put("handle_token", Variant(token))
                buildOptions(version)
            }
            val response = awaitPortalRequestResponse(conn, token) { invoke(portal, options) }
                ?: return PortalFileChooserResult.Unavailable
            mapPortalFileChooserResponse(response.response.toInt(), response.results)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Portal FileChooser 调用失败", e)
            PortalFileChooserResult.Unavailable
        } finally {
            runCatching { conn.close() }
        }
    }
}
