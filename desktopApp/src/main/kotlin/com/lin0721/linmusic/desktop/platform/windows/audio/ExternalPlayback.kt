package com.lin0721.linmusic.desktop.platform.windows.audio

import com.lin0721.linmusic.desktop.platform.windows.ComObject
import com.lin0721.linmusic.desktop.platform.windows.Ole32
import com.lin0721.linmusic.desktop.platform.windows.comGuid
import com.lin0721.linmusic.desktop.player.OutputActivity
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.util.concurrent.Executors

// 所有接口均在同一 MTA 线程取得、使用及释放。只读会话状态，不读取媒体内容或采集音频。
internal fun outputActivity(device: String): Flow<OutputActivity> = flow {
    val thread = Executors.newSingleThreadExecutor { Thread(it, "melodia-output-watch").apply { isDaemon = true } }
    thread.asCoroutineDispatcher().use { dispatcher ->
        flow<OutputActivity> watch@{
            val runtime = Native.load("combase", WinRuntime::class.java)
            if (runtime.RoInitialize(1) < 0) return@watch
            var manager: ComObject? = null
            var enumerator: ComObject? = null
            try {
                val ref = PointerByReference()
                val ole = Ole32.INSTANCE
                if (ole.CoCreateInstance(ClsidMMDeviceEnumerator, null, Ole32.CLSCTX_ALL, IidIMMDeviceEnumerator, ref) < 0) return@watch
                enumerator = ComObject(ref.value)
                manager = runtime.sessionManager()
                while (currentCoroutineContext().isActive) {
                    val media = manager?.let { runtime.mediaPlaying(it) }
                    val audio = enumerator.renderActivity(device)
                    emit(when {
                        audio == null -> OutputActivity.UNKNOWN
                        audio.active || (audio.isDefault && media == true) -> OutputActivity.BUSY
                        audio.isDefault && media == null -> OutputActivity.UNKNOWN
                        else -> OutputActivity.QUIET
                    })
                    delay(40)
                }
            } finally {
                manager?.release()
                enumerator?.release()
                runtime.RoUninitialize()
            }
        }.flowOn(dispatcher).buffer(0).collect { emit(it) }
    }
}

private interface WinRuntime : StdCallLibrary {
    fun RoInitialize(type: Int): Int
    fun RoUninitialize()
    fun WindowsCreateString(value: WString, length: Int, result: PointerByReference): Int
    fun WindowsDeleteString(value: Pointer): Int
    fun WindowsGetStringRawBuffer(value: Pointer, length: IntByReference): Pointer?
    fun RoGetActivationFactory(name: Pointer, iid: Pointer, result: PointerByReference): Int
}

private inline fun <T> ComObject.using(block: (ComObject) -> T): T = try { block(this) } finally { release() }

private fun ComObject.child(slot: Int, vararg args: Any?): ComObject? {
    val ref = PointerByReference()
    if (call(slot, *args, ref) < 0) return null
    return ref.value?.let(::ComObject)
}

private fun ComObject.number(slot: Int): Int? {
    val ref = IntByReference()
    return if (call(slot, ref) >= 0) ref.value else null
}

// Windows.Media.Control 的 IInspectable 虚表从 6 开始，IAsyncOperation.GetResults 在 8。
private suspend fun WinRuntime.sessionManager(): ComObject? {
    val className = "Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager"
    val name = PointerByReference()
    if (WindowsCreateString(WString(className), className.length, name) < 0) return null
    val factory = PointerByReference()
    try {
        val statics = comGuid(0x2050C4EE, 0x11A0, 0x57DE, 0xAE, 0xD7, 0xC9, 0x7C, 0x70, 0x33, 0x82, 0x45)
        if (RoGetActivationFactory(name.value, statics, factory) < 0) return null
    } finally {
        WindowsDeleteString(name.value)
    }
    val operation = ComObject(factory.value).using { it.child(6) } ?: return null
    return operation.using { op ->
        val asyncInfo = op.child(0, comGuid(0x00000036, 0x0000, 0x0000, 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46)) ?: return null
        asyncInfo.using { info ->
            repeat(100) {
                when (info.number(7)) {
                    0 -> delay(10)
                    1 -> return op.child(8)
                    else -> return null
                }
            }
            null
        }
    }
}

internal fun externalMediaPlaying(source: String, status: Int): Boolean {
    val app = source.lowercase().substringAfterLast('\\').substringAfterLast('/')
    if (app.isBlank() || app == "javaw.exe" || app == "java.exe" || "melodia" in app) return false
    // Playing，或浏览器正准备媒体但独占锁阻止它进入 Playing。
    return status == 4 || (status == 2 && listOf("chrome", "msedge", "firefox", "brave", "opera").any { it in app })
}

private fun WinRuntime.mediaPlaying(manager: ComObject): Boolean? {
    val sessions = manager.child(7) ?: return null
    return sessions.using { list ->
        val count = list.number(7) ?: return null
        repeat(count) { i ->
            val item = list.child(6, i) ?: return null
            item.using { session ->
                val ref = PointerByReference()
                if (session.call(6, ref) < 0 || ref.value == null) return null
                val source = try {
                    WindowsGetStringRawBuffer(ref.value, IntByReference())?.getWideString(0).orEmpty()
                } finally {
                    WindowsDeleteString(ref.value)
                }
                val status = session.child(9)?.using { it.number(7) } ?: return null
                if (externalMediaPlaying(source, status)) return true
            }
        }
        false
    }
}

private val sessionManagerId = comGuid(0x77AA99A0, 0x1BD6, 0x484F, 0x8B, 0xC7, 0x2C, 0x65, 0x4C, 0x9A, 0x9B, 0x6F)
private val sessionControlId = comGuid(0xBFB7FF88.toInt(), 0x7239, 0x4FC9, 0x8F, 0xA2, 0x07, 0xC9, 0x50, 0xBE, 0x9C, 0x6D)
private val volumeId = comGuid(0x87CE5498.toInt(), 0x68D6, 0x44E5, 0x92, 0x15, 0x6D, 0xA4, 0x7E, 0xF8, 0x83, 0xD8)
private val ownPid = ProcessHandle.current().pid().toInt()
private data class RenderActivity(val isDefault: Boolean, val active: Boolean)

private fun ComObject.renderActivity(device: String): RenderActivity? {
    // 每轮重新解析端点，避免热插拔后持有已失效的设备。SMTC 没有路由信息，只适用于默认输出。
    val default = child(4, 0, 0) ?: return null
    return default.using {
        if (device == "auto") return RenderActivity(true, it.activeSessions() ?: return null)
        if (!device.startsWith("wasapi/")) return null
        val requested = device.removePrefix("wasapi/")
        val id = PointerByReference()
        if (it.call(5, id) < 0) return null
        val matches = try {
            requested.substringAfterLast('{').equals(id.value.getWideString(0).substringAfterLast('{'), true)
        } finally {
            Ole32.INSTANCE.CoTaskMemFree(id.value)
        }
        if (matches) return RenderActivity(true, it.activeSessions() ?: return null)
        val endpoint = child(5, WString(requested)) ?: return null
        endpoint.using { selected -> RenderActivity(false, selected.activeSessions() ?: return null) }
    }
}

private fun ComObject.activeSessions(): Boolean? {
    val manager = child(3, sessionManagerId, Ole32.CLSCTX_ALL, null) ?: return null
    val sessions = manager.using { it.child(5) } ?: return null
    return sessions.using { list ->
        val count = list.number(3) ?: return null
        repeat(count) { i ->
            val item = list.child(4, i) ?: return null
            item.using check@{ session ->
                if ((session.number(3) ?: return null) != 1) return@check
                val control = session.child(0, sessionControlId) ?: return null
                val pid = control.using { it.number(14) } ?: return null
                if (pid == ownPid || pid == 0) return@check
                val muted = session.child(0, volumeId)?.using { it.number(6) } ?: return null
                if (muted != 1) return true
            }
        }
        false
    }
}
