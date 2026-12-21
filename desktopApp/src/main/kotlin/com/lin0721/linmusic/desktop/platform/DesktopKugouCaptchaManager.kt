package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.core.kugou.KUGOU_CAPTCHA_BRIDGE_NAME
import com.lin0721.linmusic.core.kugou.KugouCaptchaBroker
import com.lin0721.linmusic.core.kugou.KugouCaptchaRequest
import com.lin0721.linmusic.core.kugou.buildKugouCaptchaHtml
import com.lin0721.linmusic.core.log.AppLogger
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "DesktopKugouCaptchaManager"
private const val CAPTCHA_BINDING_NAME = "melodiaCaptchaCallback"
private const val CAPTCHA_PATH = "/captcha"

internal sealed interface KugouCaptchaBridgeEvent {
    data class Verified(val ticket: String, val randstr: String) : KugouCaptchaBridgeEvent
    data object Cancelled : KugouCaptchaBridgeEvent
    data class Error(val message: String) : KugouCaptchaBridgeEvent
}

internal interface DesktopCaptchaSession {
    fun start(): Boolean
    fun cancel()
}

// 桌面端酷狗滑块管理器：本地回环 HTTP 提供共享 HTML，CDP Runtime.addBinding 回传校验结果
class DesktopKugouCaptchaManager(
    private val browserLocator: BrowserLocator,
    private val txAppId: String,
    private val title: String = "",
    private val onVerified: (ticket: String, randstr: String) -> Unit,
    private val onCancel: () -> Unit = {},
    private val onError: (String) -> Unit = {}
) : DesktopCaptchaSession {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val isFinished = AtomicBoolean(false)
    private var localServer: HttpServer? = null
    private val cdpSession = ChromiumCdpSession(
        logTag = TAG,
        browserLocator = browserLocator,
        scope = scope,
        isFinished = { isFinished.get() }
    )

    override fun start(): Boolean {
        val htmlBytes = buildKugouCaptchaHtml(txAppId, title).toByteArray(Charsets.UTF_8)
        val server = try {
            startLocalHtmlServer(htmlBytes)
        } catch (e: Exception) {
            AppLogger.e(TAG, "启动本地验证页面服务失败", e)
            onError("本地验证页面服务启动失败")
            return false
        }
        localServer = server
        val captchaUrl = "http://127.0.0.1:${server.address.port}$CAPTCHA_PATH"

        // 先打开空白页，等 CDP 绑定与预注入脚本就绪后再导航，避免 onload 早于桥接注入
        val failure = cdpSession.start(
            config = ChromiumCdpConfig(
                appUrl = "about:blank",
                windowSize = "480,520",
                tempDirPrefix = "melodia_kugou_captcha_",
                target = ChromiumCdpTarget.FIRST_PAGE
            ),
            callbacks = ChromiumCdpCallbacks(
                onOpen = { session ->
                    session.sendCommand("Page.enable")
                    session.sendCommand("Runtime.enable")
                    session.sendCommand(
                        "Runtime.addBinding",
                        buildJsonObject { put("name", CAPTCHA_BINDING_NAME) }
                    )
                    session.sendCommand(
                        "Page.addScriptToEvaluateOnNewDocument",
                        buildJsonObject { put("source", buildCdpBridgeScript()) }
                    )
                    session.sendCommand(
                        "Page.navigate",
                        buildJsonObject { put("url", captchaUrl) }
                    )
                },
                onMessage = { session, text -> handleCdpMessage(session, text) },
                onTimeout = {
                    AppLogger.e(TAG, "未能连接至验证窗口通信通道")
                    finishWithError("验证窗口通信超时")
                },
                onClosed = { finishWithCancel() },
                onFailure = { t ->
                    AppLogger.w(TAG, "CDP 通信中断: ${t::class.simpleName} ${t.message}")
                    finishWithCancel()
                }
            )
        )
        if (failure == null) {
            AppLogger.i(TAG, "已启动酷狗安全验证窗口，端口: ${cdpSession.debugPort}")
            return true
        }
        stopLocalServer()
        // 失败原因仅记录日志，用户侧统一由上层提示需在官方 App 完成验证
        val message = when (failure) {
            ChromiumLaunchFailure.BrowserNotFound -> "未找到 Chromium 内核浏览器"
            is ChromiumLaunchFailure.PortAllocFailed -> "分配调试端口失败: ${failure.cause.message}"
            is ChromiumLaunchFailure.TempDirFailed -> "创建临时目录失败: ${failure.cause.message}"
            is ChromiumLaunchFailure.ProcessStartFailed -> "启动浏览器失败: ${failure.cause.message}"
        }
        AppLogger.e(TAG, message)
        onError(message)
        return false
    }

    override fun cancel() {
        finishWithCancel()
    }

    private fun handleCdpMessage(session: ChromiumCdpSession, text: String) {
        if (isFinished.get()) return
        val event = parseKugouCaptchaCdpMessage(text) ?: return
        when (event) {
            is KugouCaptchaBridgeEvent.Verified -> {
                if (isFinished.compareAndSet(false, true)) {
                    session.sendBrowserClose()
                    cleanUp()
                    onVerified(event.ticket, event.randstr)
                }
            }
            KugouCaptchaBridgeEvent.Cancelled -> {
                if (isFinished.compareAndSet(false, true)) {
                    session.sendBrowserClose()
                    cleanUp()
                    onCancel()
                }
            }
            is KugouCaptchaBridgeEvent.Error -> {
                if (isFinished.compareAndSet(false, true)) {
                    session.sendBrowserClose()
                    cleanUp()
                    onError(event.message)
                }
            }
        }
    }

    private fun finishWithCancel() {
        if (isFinished.compareAndSet(false, true)) {
            cleanUp()
            onCancel()
        }
    }

    private fun finishWithError(message: String) {
        if (isFinished.compareAndSet(false, true)) {
            cleanUp()
            onError(message)
        }
    }

    private fun cleanUp() {
        stopLocalServer()
        // 不取消 scope：临时目录的延时删除运行在其上
        cdpSession.cleanUp()
    }

    private fun stopLocalServer() {
        try {
            localServer?.stop(0)
        } catch (e: Exception) {
            AppLogger.w(TAG, "关闭本地验证页面服务异常", e)
        }
        localServer = null
    }

    private fun startLocalHtmlServer(htmlBytes: ByteArray): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext(CAPTCHA_PATH) { exchange ->
            exchange.responseHeaders.set("Content-Type", "text/html; charset=utf-8")
            exchange.responseHeaders.set("Cache-Control", "no-store")
            exchange.sendResponseHeaders(200, htmlBytes.size.toLong())
            exchange.responseBody.use { it.write(htmlBytes) }
        }
        server.start()
        return server
    }
}

// 桌面端验证请求宿主：保证同一时刻只开一个窗口，并在 broker 超时后自动关窗清理
internal class DesktopKugouCaptchaHost(
    private val broker: KugouCaptchaBroker,
    private val timeoutMs: Long = KugouCaptchaBroker.DEFAULT_TIMEOUT_MS,
    private val sessionFactory: (
        request: KugouCaptchaRequest,
        onVerified: (ticket: String, randstr: String) -> Unit,
        onCancel: () -> Unit,
        onError: (String) -> Unit
    ) -> DesktopCaptchaSession
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Any()
    private var collectJob: Job? = null
    private var activeRequestId: Long? = null
    private var activeSession: DesktopCaptchaSession? = null
    private var timeoutJob: Job? = null

    fun start() {
        synchronized(lock) {
            if (collectJob != null) return
            collectJob = scope.launch {
                broker.requests.collect { request ->
                    handleRequest(request)
                }
            }
        }
    }

    fun dispose() {
        val sessionToClose: DesktopCaptchaSession?
        synchronized(lock) {
            collectJob?.cancel()
            collectJob = null
            timeoutJob?.cancel()
            timeoutJob = null
            sessionToClose = activeSession
            activeSession = null
            activeRequestId = null
        }
        sessionToClose?.cancel()
        scope.cancel()
    }

    private fun handleRequest(request: KugouCaptchaRequest) {
        val previous = synchronized(lock) {
            val old = activeSession
            timeoutJob?.cancel()
            timeoutJob = null
            activeSession = null
            activeRequestId = null
            old
        }
        previous?.cancel()

        val session = sessionFactory(
            request,
            { ticket, randstr ->
                if (clearIfActive(request.id)) {
                    broker.submitVerified(request.id, ticket, randstr)
                }
            },
            {
                if (clearIfActive(request.id)) {
                    broker.cancel(request.id)
                }
            },
            { message ->
                if (clearIfActive(request.id)) {
                    broker.fail(request.id, message)
                }
            }
        )

        synchronized(lock) {
            activeRequestId = request.id
            activeSession = session
            timeoutJob = scope.launch {
                delay(timeoutMs)
                val expired = synchronized(lock) {
                    if (activeRequestId == request.id) {
                        val target = activeSession
                        activeSession = null
                        activeRequestId = null
                        timeoutJob = null
                        target
                    } else {
                        null
                    }
                }
                expired?.cancel()
            }
        }

        val started = runCatching { session.start() }.getOrElse { error ->
            AppLogger.e(TAG, "启动滑块会话异常", error)
            if (clearIfActive(request.id)) {
                broker.fail(request.id, error.message.orEmpty())
            }
            true
        }
        if (!started) {
            clearIfActive(request.id)
        }
    }

    private fun clearIfActive(requestId: Long): Boolean = synchronized(lock) {
        if (activeRequestId != requestId) return false
        timeoutJob?.cancel()
        timeoutJob = null
        activeSession = null
        activeRequestId = null
        true
    }
}

private val captchaCdpJson = Json { ignoreUnknownKeys = true }

internal fun buildCdpBridgeScript(): String = """
    window.$KUGOU_CAPTCHA_BRIDGE_NAME = {
      onSuccess: function(ticket, randstr) {
        window.$CAPTCHA_BINDING_NAME(JSON.stringify({
          type: 'success',
          ticket: String(ticket || ''),
          randstr: String(randstr || '')
        }));
      },
      onCancel: function() {
        window.$CAPTCHA_BINDING_NAME(JSON.stringify({ type: 'cancel' }));
      },
      onError: function(message) {
        window.$CAPTCHA_BINDING_NAME(JSON.stringify({
          type: 'error',
          message: String(message || '')
        }));
      }
    };
""".trimIndent()

internal fun parseKugouCaptchaCdpMessage(rawMessage: String): KugouCaptchaBridgeEvent? {
    val root = runCatching { captchaCdpJson.parseToJsonElement(rawMessage).jsonObject }.getOrNull()
        ?: return null
    if (root["method"]?.jsonPrimitive?.contentOrNull != "Runtime.bindingCalled") {
        return null
    }
    val params = root["params"] as? JsonObject ?: return null
    if (params["name"]?.jsonPrimitive?.contentOrNull != CAPTCHA_BINDING_NAME) {
        return null
    }
    val payload = params["payload"]?.jsonPrimitive?.contentOrNull ?: return null
    return parseKugouCaptchaBindingPayload(payload)
}

internal fun parseKugouCaptchaBindingPayload(payload: String): KugouCaptchaBridgeEvent? {
    val obj = runCatching { captchaCdpJson.parseToJsonElement(payload).jsonObject }.getOrNull()
        ?: return null
    return when (obj["type"]?.jsonPrimitive?.contentOrNull) {
        "success" -> {
            val ticket = obj["ticket"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val randstr = obj["randstr"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (ticket.isNotBlank() && randstr.isNotBlank()) {
                KugouCaptchaBridgeEvent.Verified(ticket, randstr)
            } else {
                KugouCaptchaBridgeEvent.Error("验证码票据为空")
            }
        }
        "cancel" -> KugouCaptchaBridgeEvent.Cancelled
        "error" -> KugouCaptchaBridgeEvent.Error(
            obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "验证码加载失败" }
        )
        else -> null
    }
}
