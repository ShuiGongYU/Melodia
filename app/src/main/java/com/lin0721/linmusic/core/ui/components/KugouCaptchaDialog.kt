package com.lin0721.linmusic.core.ui.components

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.kugou.KUGOU_CAPTCHA_BASE_URL
import com.lin0721.linmusic.core.kugou.KUGOU_CAPTCHA_BRIDGE_NAME
import com.lin0721.linmusic.core.kugou.KugouCaptchaBroker
import com.lin0721.linmusic.core.kugou.KugouCaptchaRequest
import com.lin0721.linmusic.core.kugou.buildKugouCaptchaHtml
import com.lin0721.linmusic.core.ui.icons.Close
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

private const val CAPTCHA_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/112.0.0.0 Mobile Safari/537.36"

@Composable
fun KugouCaptchaHost(broker: KugouCaptchaBroker) {
    var activeRequest by remember { mutableStateOf<KugouCaptchaRequest?>(null) }

    LaunchedEffect(broker) {
        broker.requests.collect { request ->
            activeRequest = request
        }
    }

    val request = activeRequest ?: return
    // broker 超时后已放弃等待，仅关闭弹窗，不计入取消冷却
    LaunchedEffect(request.id) {
        delay(broker.timeoutMs)
        if (activeRequest?.id == request.id) {
            activeRequest = null
        }
    }
    // 按请求重建弹窗，避免连续请求复用已销毁的 WebView
    key(request.id) {
        KugouCaptchaDialog(
            request = request,
            onVerified = { ticket, randstr ->
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                }
                broker.submitVerified(request.id, ticket, randstr)
            },
            onCancel = {
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                }
                broker.cancel(request.id)
            },
            onError = { message ->
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                }
                broker.fail(request.id, message)
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun KugouCaptchaDialog(
    request: KugouCaptchaRequest,
    onVerified: (ticket: String, randstr: String) -> Unit,
    onCancel: () -> Unit,
    onError: (String) -> Unit
) {
    var isLoading by remember(request.id) { mutableStateOf(true) }
    val settled = remember(request.id) { AtomicBoolean(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember(request.id) { mutableStateOf<WebView?>(null) }

    fun finishOnce(action: () -> Unit) {
        if (settled.compareAndSet(false, true)) {
            mainHandler.post(action)
        }
    }

    DisposableEffect(request.id) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                removeJavascriptInterface(KUGOU_CAPTCHA_BRIDGE_NAME)
                destroy()
            }
            webViewRef = null
        }
    }

    val captchaTitle = S.auth.kugouCaptchaTitle
    Dialog(
        onDismissRequest = { finishOnce(onCancel) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(16.dp),
            color = MelodiaColors.CardSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = S.auth.kugouCaptchaTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MelodiaColors.TextPrimary
                    )
                    MelodiaIconButton(onClick = { finishOnce(onCancel) }) {
                        Icon(
                            imageVector = MelodiaIcons.Close,
                            contentDescription = S.common.close,
                            tint = MelodiaColors.TextPrimary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .padding(start = 8.dp, end = 8.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                webViewRef = this
                                setBackgroundColor(android.graphics.Color.WHITE)
                                webChromeClient = WebChromeClient()
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                    userAgentString = CAPTCHA_USER_AGENT
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        isLoading = false
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean = false
                                }
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onSuccess(ticket: String?, randstr: String?) {
                                            val cleanTicket = ticket.orEmpty()
                                            val cleanRandstr = randstr.orEmpty()
                                            if (cleanTicket.isNotBlank() && cleanRandstr.isNotBlank()) {
                                                finishOnce { onVerified(cleanTicket, cleanRandstr) }
                                            } else {
                                                finishOnce { onError("验证码票据为空") }
                                            }
                                        }

                                        @JavascriptInterface
                                        fun onCancel() {
                                            finishOnce(onCancel)
                                        }

                                        @JavascriptInterface
                                        fun onError(message: String?) {
                                            finishOnce { onError(message.orEmpty().ifBlank { "验证码加载失败" }) }
                                        }
                                    },
                                    KUGOU_CAPTCHA_BRIDGE_NAME
                                )
                                loadDataWithBaseURL(
                                    KUGOU_CAPTCHA_BASE_URL,
                                    buildKugouCaptchaHtml(request.txAppId, captchaTitle),
                                    "text/html",
                                    "UTF-8",
                                    null
                                )
                            }
                        }
                    )

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = MelodiaColors.Accent)
                        }
                    }
                }
            }
        }
    }
}
