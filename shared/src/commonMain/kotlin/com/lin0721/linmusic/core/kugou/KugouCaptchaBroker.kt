package com.lin0721.linmusic.core.kugou

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicLong

data class KugouCaptchaRequest(
    val id: Long,
    val eventId: String,
    val txAppId: String
)

sealed interface KugouCaptchaOutcome {
    data class Verified(val ticket: String, val randstr: String) : KugouCaptchaOutcome
    data object Cancelled : KugouCaptchaOutcome
    data object Unsupported : KugouCaptchaOutcome
    data object Timeout : KugouCaptchaOutcome
    data class Failed(val message: String) : KugouCaptchaOutcome
}

// 酷狗安全验证协程桥：网关挂起等待 UI 结果，并发请求合并为同一次验证
class KugouCaptchaBroker(
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val cancelCooldownMs: Long = DEFAULT_CANCEL_COOLDOWN_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _requests = MutableSharedFlow<KugouCaptchaRequest>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val requests: SharedFlow<KugouCaptchaRequest> = _requests.asSharedFlow()

    val hasSubscribers: Boolean
        get() = _requests.subscriptionCount.value > 0

    private val nextId = AtomicLong(0L)
    private val lastCancelAtMs = AtomicLong(Long.MIN_VALUE)
    private val flightMutex = Mutex()
    private var inFlight: CompletableDeferred<Boolean>? = null

    private val pendingLock = Any()
    private var pendingId: Long? = null
    private var pendingResult: CompletableDeferred<KugouCaptchaOutcome>? = null

    // 同一时刻仅执行一次验证流程，并发进入的调用方共享同一结果
    suspend fun runExclusive(action: suspend () -> Boolean): Boolean {
        val (deferred, isLeader) = flightMutex.withLock {
            val current = inFlight
            if (current != null && !current.isCompleted) {
                current to false
            } else {
                val created = CompletableDeferred<Boolean>()
                inFlight = created
                created to true
            }
        }
        if (!isLeader) {
            return deferred.await()
        }
        return try {
            val result = action()
            deferred.complete(result)
            result
        } catch (e: CancellationException) {
            deferred.complete(false)
            throw e
        } catch (_: Throwable) {
            deferred.complete(false)
            false
        } finally {
            flightMutex.withLock {
                if (inFlight === deferred) {
                    inFlight = null
                }
            }
        }
    }

    // 用户刚关闭弹窗时，后续请求不再立即弹出
    val isInCancelCooldown: Boolean
        get() {
            val last = lastCancelAtMs.get()
            return last != Long.MIN_VALUE && nowMs() - last < cancelCooldownMs
        }

    suspend fun requestVerification(eventId: String, txAppId: String): KugouCaptchaOutcome {
        if (!hasSubscribers) return KugouCaptchaOutcome.Unsupported
        if (isInCancelCooldown) return KugouCaptchaOutcome.Cancelled
        val id = nextId.incrementAndGet()
        val deferred = CompletableDeferred<KugouCaptchaOutcome>()
        synchronized(pendingLock) {
            pendingResult?.complete(KugouCaptchaOutcome.Cancelled)
            pendingId = id
            pendingResult = deferred
        }
        val emitted = _requests.tryEmit(
            KugouCaptchaRequest(
                id = id,
                eventId = eventId,
                txAppId = txAppId
            )
        )
        if (!emitted) {
            clearPending(id)
            return KugouCaptchaOutcome.Failed("无法打开安全验证窗口")
        }
        return try {
            withTimeoutOrNull(timeoutMs) { deferred.await() } ?: KugouCaptchaOutcome.Timeout
        } finally {
            clearPending(id)
        }
    }

    fun submitVerified(requestId: Long, ticket: String, randstr: String) {
        complete(requestId, KugouCaptchaOutcome.Verified(ticket, randstr))
    }

    // 仅命中当前挂起请求时计入冷却，过期弹窗的迟到取消不影响后续验证
    fun cancel(requestId: Long) {
        if (complete(requestId, KugouCaptchaOutcome.Cancelled)) {
            lastCancelAtMs.set(nowMs())
        }
    }

    fun fail(requestId: Long, message: String) {
        complete(requestId, KugouCaptchaOutcome.Failed(message))
    }

    private fun complete(requestId: Long, outcome: KugouCaptchaOutcome): Boolean {
        val target = synchronized(pendingLock) {
            if (pendingId == requestId) {
                val result = pendingResult
                pendingId = null
                pendingResult = null
                result
            } else {
                null
            }
        }
        return target?.complete(outcome) == true
    }

    private fun clearPending(requestId: Long) {
        synchronized(pendingLock) {
            if (pendingId == requestId) {
                pendingId = null
                pendingResult = null
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 3 * 60 * 1000L
        const val DEFAULT_CANCEL_COOLDOWN_MS = 60 * 1000L
    }
}

// 执行酷狗 ssa-code 三步验证：仅支持腾讯验证码(v_type == 23)
internal suspend fun verifyKugouChallenge(
    challenge: KugouSsaChallenge,
    authService: KugouAuthService,
    broker: KugouCaptchaBroker
): Boolean {
    if (!broker.hasSubscribers || broker.isInCancelCooldown) return false
    return broker.runExclusive {
        if (!broker.hasSubscribers || broker.isInCancelCooldown) return@runExclusive false
        val info = authService.getVerifyInfo(eventId = challenge.ssaCode).getOrNull()
            ?: return@runExclusive false
        if (info.vType != KUGOU_VERIFY_TYPE_TENCENT || info.txAppId.isBlank()) {
            return@runExclusive false
        }
        val outcome = broker.requestVerification(
            eventId = challenge.ssaCode,
            txAppId = info.txAppId
        )
        if (outcome !is KugouCaptchaOutcome.Verified) {
            return@runExclusive false
        }
        val verifyCode = "KGCodeTX|" + buildJsonObject {
            put("ticket", outcome.ticket)
            put("randstr", outcome.randstr)
            put("txappid", info.txAppId)
        }.toString()
        authService.verifyUserInfo(
            eventId = challenge.ssaCode,
            vType = info.vType,
            verifyCode = verifyCode,
            sid = challenge.sid,
            edt = challenge.edt
        ).isSuccess
    }
}

internal const val KUGOU_VERIFY_TYPE_TENCENT = 23
