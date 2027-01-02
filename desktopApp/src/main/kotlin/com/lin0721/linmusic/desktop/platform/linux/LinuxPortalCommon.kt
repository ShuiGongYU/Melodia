package com.lin0721.linmusic.desktop.platform.linux

import com.lin0721.linmusic.core.log.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.DBusSigHandler
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "LinuxPortalCommon"
private const val PORTAL_CONNECTION_CHECK_INTERVAL_MS = 2_000L

// AppImage/AUR 用 melodia.desktop，jpackage deb 安装为 melodia-Melodia.desktop
private val PORTAL_APP_IDS = listOf("melodia", "melodia-Melodia")

private val portalTokenCounter = AtomicInteger(1)

@DBusInterfaceName("org.freedesktop.host.portal.Registry")
internal interface HostPortalRegistryInterface : DBusInterface {
    fun Register(appId: String, options: Map<String, Variant<*>>)
}

@DBusInterfaceName("org.freedesktop.portal.Request")
internal interface PortalRequestInterface : DBusInterface {
    fun Close()

    class Response(
        path: String,
        val response: UInt32,
        val results: Map<String, Variant<*>>
    ) : DBusSignal(path, response, results)
}

internal fun nextPortalToken(prefix: String): String =
    "melodia_${prefix}_${portalTokenCounter.getAndIncrement()}"

// 非沙盒应用须先在同一连接上登记 app id，否则 Portal 拒绝请求；旧版 Portal 无此接口时忽略
internal fun registerHostAppId(conn: DBusConnection) {
    val registry = runCatching {
        conn.getRemoteObject(PORTAL_BUS_NAME, PORTAL_OBJECT_PATH, HostPortalRegistryInterface::class.java)
    }.getOrNull() ?: return
    for (appId in PORTAL_APP_IDS) {
        if (runCatching { registry.Register(appId, emptyMap()) }.isSuccess) return
    }
    AppLogger.d(TAG, "未找到已安装的 desktop 文件，无法登记 Portal app id")
}

internal fun parsePortalVersion(raw: Any?): Int? = (unwrapVariant(raw) as? Number)?.toInt()

internal fun queryPortalInterfaceVersion(conn: DBusConnection, interfaceName: String): Int? = runCatching {
    val props = conn.getRemoteObject(PORTAL_BUS_NAME, PORTAL_OBJECT_PATH, Properties::class.java)
    parsePortalVersion(props.Get<Any>(interfaceName, "version"))
}.getOrNull()

// 先按预生成 handle_token 订阅 Request::Response 再发起调用，防止信号先到丢失
internal fun awaitPortalRequest(
    conn: DBusConnection,
    handleToken: String,
    timeoutSeconds: Long,
    invoke: () -> DBusPath
): PortalRequestInterface.Response? {
    val expectedPath = buildPortalRequestPath(conn.uniqueName, handleToken)
    val actualPath = AtomicReference<String?>(null)
    val latch = CountDownLatch(1)
    val result = AtomicReference<PortalRequestInterface.Response?>(null)
    val handler = DBusSigHandler<PortalRequestInterface.Response> { signal ->
        if (signal.path == expectedPath || signal.path == actualPath.get()) {
            result.set(signal)
            latch.countDown()
        }
    }
    val subscribed = runCatching {
        conn.addSigHandler(PortalRequestInterface.Response::class.java, handler)
    }.isSuccess
    if (!subscribed) return null
    return try {
        actualPath.set(invoke().path)
        if (latch.await(timeoutSeconds, TimeUnit.SECONDS)) result.get() else null
    } catch (e: Exception) {
        AppLogger.w(TAG, "Portal 请求失败", e)
        null
    } finally {
        runCatching { conn.removeSigHandler(PortalRequestInterface.Response::class.java, handler) }
    }
}

// 供用户长时间交互的 Portal 请求使用：不设短超时，监听门户退出与连接断开，并在协程取消时关闭请求
internal suspend fun awaitPortalRequestResponse(
    conn: DBusConnection,
    handleToken: String,
    serviceName: String = PORTAL_BUS_NAME,
    invoke: () -> DBusPath
): PortalRequestInterface.Response? {
    val expectedPath = buildPortalRequestPath(conn.uniqueName, handleToken)
    val actualPath = AtomicReference<String?>(null)
    val deferred = CompletableDeferred<PortalRequestInterface.Response?>()

    val responseHandler = DBusSigHandler<PortalRequestInterface.Response> { signal ->
        if (signal.path == expectedPath || signal.path == actualPath.get()) {
            deferred.complete(signal)
        }
    }
    val ownerHandler = DBusSigHandler<DBus.NameOwnerChanged> { signal ->
        if (signal.name == serviceName && signal.newOwner.isNullOrEmpty()) {
            deferred.complete(null)
        }
    }

    val responseSubscribed = runCatching {
        conn.addSigHandler(PortalRequestInterface.Response::class.java, responseHandler)
    }.isSuccess
    if (!responseSubscribed) return null
    val ownerSubscribed = runCatching {
        conn.addSigHandler(DBus.NameOwnerChanged::class.java, ownerHandler)
    }.isSuccess
    var response: PortalRequestInterface.Response? = null

    return try {
        val requestPath = runCatching { invoke().path }.onFailure { error ->
            if (error is CancellationException) throw error
            AppLogger.w(TAG, "Portal 请求调用失败", error)
        }.getOrNull() ?: return null
        actualPath.set(requestPath)

        coroutineScope {
            val monitor = launch {
                while (conn.isConnected) delay(PORTAL_CONNECTION_CHECK_INTERVAL_MS)
                deferred.complete(null)
            }
            try {
                deferred.await().also { response = it }
            } finally {
                monitor.cancel()
            }
        }
    } finally {
        if (response == null && conn.isConnected) {
            withContext(NonCancellable) {
                val closePath = actualPath.get() ?: expectedPath
                runCatching {
                    conn.getRemoteObject(serviceName, closePath, PortalRequestInterface::class.java).Close()
                }
            }
        }
        runCatching { conn.removeSigHandler(PortalRequestInterface.Response::class.java, responseHandler) }
        if (ownerSubscribed) {
            runCatching { conn.removeSigHandler(DBus.NameOwnerChanged::class.java, ownerHandler) }
        }
    }
}
