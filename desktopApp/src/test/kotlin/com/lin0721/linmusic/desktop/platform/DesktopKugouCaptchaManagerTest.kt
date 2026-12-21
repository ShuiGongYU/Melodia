package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.core.kugou.KugouCaptchaBroker
import com.lin0721.linmusic.core.kugou.KugouCaptchaOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DesktopKugouCaptchaManagerTest {

    @Test
    fun `解析 CDP bindingCalled 消息覆盖成功取消与错误`() {
        val successMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"success\",\"ticket\":\"tkt_1\",\"randstr\":\"rnd_1\"}"}}
        """.trimIndent()
        assertEquals(
            KugouCaptchaBridgeEvent.Verified("tkt_1", "rnd_1"),
            parseKugouCaptchaCdpMessage(successMsg)
        )

        val cancelMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"cancel\"}"}}
        """.trimIndent()
        assertEquals(KugouCaptchaBridgeEvent.Cancelled, parseKugouCaptchaCdpMessage(cancelMsg))

        val errorMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"error\",\"message\":\"脚本加载失败\"}"}}
        """.trimIndent()
        assertEquals(
            KugouCaptchaBridgeEvent.Error("脚本加载失败"),
            parseKugouCaptchaCdpMessage(errorMsg)
        )

        val emptyTicketMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"success\",\"ticket\":\"\",\"randstr\":\"rnd\"}"}}
        """.trimIndent()
        assertTrue(parseKugouCaptchaCdpMessage(emptyTicketMsg) is KugouCaptchaBridgeEvent.Error)

        val unrelatedMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"otherBinding","payload":"{\"type\":\"cancel\"}"}}
        """.trimIndent()
        assertNull(parseKugouCaptchaCdpMessage(unrelatedMsg))
        assertNull(parseKugouCaptchaCdpMessage("not json"))
    }

    @Test
    fun `host 正确回传成功取消失败结果`() = runBlocking {
        val broker = KugouCaptchaBroker(timeoutMs = 2_000L, cancelCooldownMs = 0L)
        val mode = AtomicInteger(0)
        val host = DesktopKugouCaptchaHost(
            broker = broker,
            timeoutMs = 2_000L,
            sessionFactory = { _, onVerified, onCancel, onError ->
                object : DesktopCaptchaSession {
                    override fun start(): Boolean {
                        when (mode.get()) {
                            0 -> onVerified("tkt_ok", "rnd_ok")
                            1 -> onCancel()
                            else -> onError("未找到浏览器")
                        }
                        return true
                    }

                    override fun cancel() = Unit
                }
            }
        )
        host.start()
        delay(50)

        try {
            mode.set(0)
            assertEquals(
                KugouCaptchaOutcome.Verified("tkt_ok", "rnd_ok"),
                broker.requestVerification("evt_1", "app_1")
            )

            mode.set(1)
            assertEquals(
                KugouCaptchaOutcome.Cancelled,
                broker.requestVerification("evt_2", "app_1")
            )

            mode.set(2)
            assertEquals(
                KugouCaptchaOutcome.Failed("未找到浏览器"),
                broker.requestVerification("evt_3", "app_1")
            )
        } finally {
            host.dispose()
        }
    }

    @Test
    fun `host 超时时取消活动窗口`() = runBlocking {
        val broker = KugouCaptchaBroker(timeoutMs = 150L, cancelCooldownMs = 0L)
        val cancelledCount = AtomicInteger(0)
        val host = DesktopKugouCaptchaHost(
            broker = broker,
            timeoutMs = 100L,
            sessionFactory = { _, _, _, _ ->
                object : DesktopCaptchaSession {
                    override fun start(): Boolean = true
                    override fun cancel() {
                        cancelledCount.incrementAndGet()
                    }
                }
            }
        )
        host.start()
        delay(50)

        try {
            val outcome = broker.requestVerification("evt_timeout", "app_1")
            assertEquals(KugouCaptchaOutcome.Timeout, outcome)
            delay(50)
            assertEquals(1, cancelledCount.get())
        } finally {
            host.dispose()
        }
    }
}
