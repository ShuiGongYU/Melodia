package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.desktop.app.DesktopPaths
import com.lin0721.linmusic.desktop.platform.GlobalHotkeyService
import com.lin0721.linmusic.desktop.platform.HotkeyAction
import com.lin0721.linmusic.desktop.platform.HotkeyCombo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.DBusSigHandler
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt64
import org.freedesktop.dbus.types.Variant
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

private const val TAG = "PortalGlobalHotkeys"
private const val PORTAL_GLOBAL_SHORTCUTS_IFACE = "org.freedesktop.portal.GlobalShortcuts"
private const val PORTAL_CREATE_TIMEOUT_SECONDS = 5L
private const val PORTAL_BIND_TIMEOUT_SECONDS = 60L

internal class PortalShortcutEntry(
    @field:Position(0) val id: String,
    @field:Position(1) val options: Map<String, Variant<*>>
) : Struct()

@DBusInterfaceName("org.freedesktop.portal.GlobalShortcuts")
internal interface PortalGlobalShortcutsInterface : DBusInterface {
    fun CreateSession(options: Map<String, Variant<*>>): DBusPath
    fun BindShortcuts(
        sessionHandle: DBusPath,
        shortcuts: List<PortalShortcutEntry>,
        parentWindow: String,
        options: Map<String, Variant<*>>
    ): DBusPath

    class Activated(
        path: String,
        val sessionHandle: DBusPath,
        val shortcutId: String,
        val timestamp: UInt64,
        val options: Map<String, Variant<*>>
    ) : DBusSignal(path, sessionHandle, shortcutId, timestamp, options)
}

// Wayland 会话通过 org.freedesktop.portal.GlobalShortcuts 注册与监听全局快捷键
// Portal 会话随连接结束，绑定过一次后每次启动需自动重新注册
internal class PortalGlobalHotkeys(
    private val boundMarker: File = File(DesktopPaths.configDir, "portal_shortcuts_bound")
) : GlobalHotkeyService {

    override val isSupported: Boolean
        get() = sessionHandle != null

    override val usesSystemConfiguration: Boolean = true

    @Volatile override var onAction: ((HotkeyAction) -> Unit)? = null

    private val _failed = MutableStateFlow<Set<HotkeyAction>>(emptySet())
    override val failed: StateFlow<Set<HotkeyAction>> = _failed.asStateFlow()

    @Volatile private var customConfig: Map<HotkeyAction, HotkeyCombo?> = HotkeyCombo.defaults
    private val paused = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "linux-portal-hotkeys").apply { isDaemon = true }
    }

    @Volatile private var connection: DBusConnection? = null
    @Volatile private var sessionHandle: DBusPath? = null
    private var activatedHandler: DBusSigHandler<PortalGlobalShortcutsInterface.Activated>? = null

    // 尝试建立 Portal 会话；Portal 不可用或桌面环境未实现 GlobalShortcuts 时返回 false
    fun startSession(): Boolean {
        if (sessionHandle != null) return true
        val conn = runCatching { DBusConnectionBuilder.forSessionBus().build() }.getOrNull() ?: return false
        if (!hasSessionBusName(conn, PORTAL_BUS_NAME) || !hasGlobalShortcutsInterface(conn)) {
            runCatching { conn.close() }
            return false
        }
        val portal = runCatching {
            conn.getRemoteObject(PORTAL_BUS_NAME, PORTAL_OBJECT_PATH, PortalGlobalShortcutsInterface::class.java)
        }.getOrNull() ?: run {
            runCatching { conn.close() }
            return false
        }

        registerHostAppId(conn)
        val handleToken = nextPortalToken("create")
        val sessionToken = nextPortalToken("session")
        val response = awaitPortalRequest(conn, handleToken, PORTAL_CREATE_TIMEOUT_SECONDS) {
            portal.CreateSession(
                mapOf(
                    "handle_token" to Variant(handleToken),
                    "session_handle_token" to Variant(sessionToken)
                )
            )
        }
        if (response == null || response.response.toInt() != 0) {
            AppLogger.w(TAG, "Portal CreateSession 失败: code=${response?.response}")
            runCatching { conn.close() }
            return false
        }
        val handle = extractSessionHandle(response.results) ?: run {
            AppLogger.w(TAG, "Portal CreateSession 未返回 session_handle")
            runCatching { conn.close() }
            return false
        }

        val handler = DBusSigHandler<PortalGlobalShortcutsInterface.Activated> { signal ->
            if (paused.get() || signal.sessionHandle.path != handle.path) return@DBusSigHandler
            val action = portalActionFromId(signal.shortcutId) ?: return@DBusSigHandler
            SwingUtilities.invokeLater { onAction?.invoke(action) }
        }
        val subscribed = runCatching {
            conn.addSigHandler(PortalGlobalShortcutsInterface.Activated::class.java, handler)
        }.isSuccess
        if (!subscribed) {
            runCatching { conn.close() }
            return false
        }

        connection = conn
        sessionHandle = handle
        activatedHandler = handler
        return true
    }

    override fun start() {
        if (startSession()) rebindIfPreviouslyBound()
    }

    fun rebindIfPreviouslyBound() {
        if (boundMarker.exists()) bindShortcuts()
    }

    override fun stop() {
        val conn = connection
        val handler = activatedHandler
        connection = null
        sessionHandle = null
        activatedHandler = null
        if (conn != null && handler != null) {
            runCatching { conn.removeSigHandler(PortalGlobalShortcutsInterface.Activated::class.java, handler) }
        }
        if (conn != null) {
            runCatching { conn.close() }
        }
        executor.shutdownNow()
    }

    override fun apply(custom: Map<HotkeyAction, HotkeyCombo?>, mediaKeys: Boolean) {
        customConfig = custom
    }

    override fun pause() {
        paused.set(true)
    }

    override fun resume() {
        paused.set(false)
    }

    override fun openSystemConfiguration() = bindShortcuts()

    private fun bindShortcuts() {
        val conn = connection ?: return
        val handle = sessionHandle ?: return
        if (executor.isShutdown) return
        executor.execute {
            val portal = runCatching {
                conn.getRemoteObject(PORTAL_BUS_NAME, PORTAL_OBJECT_PATH, PortalGlobalShortcutsInterface::class.java)
            }.getOrNull() ?: return@execute
            val entries = HotkeyAction.entries.map { action ->
                val options = buildMap<String, Variant<*>> {
                    put("description", Variant(action.localizedLabel()))
                    val trigger = customConfig[action]?.let(::buildPortalPreferredTrigger)
                    if (trigger != null) put("preferred_trigger", Variant(trigger))
                }
                PortalShortcutEntry(toPortalShortcutId(action), options)
            }
            val token = nextPortalToken("bind")
            val response = awaitPortalRequest(conn, token, PORTAL_BIND_TIMEOUT_SECONDS) {
                portal.BindShortcuts(handle, entries, "", mapOf("handle_token" to Variant(token)))
            }
            if (response != null && response.response.toInt() == 0) {
                runCatching { boundMarker.createNewFile() }
            } else {
                AppLogger.w(TAG, "Portal BindShortcuts 未完成: code=${response?.response}")
            }
        }
    }

    private fun hasGlobalShortcutsInterface(conn: DBusConnection): Boolean =
        queryPortalInterfaceVersion(conn, PORTAL_GLOBAL_SHORTCUTS_IFACE) != null

    private fun extractSessionHandle(results: Map<String, Variant<*>>): DBusPath? {
        val raw = unwrapVariant(results["session_handle"]) ?: return null
        return when (raw) {
            is DBusPath -> raw
            is String -> raw.takeIf { it.startsWith("/") }?.let(::DBusPath)
            else -> null
        }
    }
}
