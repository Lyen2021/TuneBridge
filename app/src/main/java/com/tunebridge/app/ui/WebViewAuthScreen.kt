package com.tunebridge.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.http.SslError
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.tunebridge.app.domain.model.AppleCredentials
import com.tunebridge.app.domain.model.QqCredentials
import com.tunebridge.app.ui.theme.IosDivider
import com.tunebridge.app.ui.theme.IosSegmentedControl
import com.tunebridge.app.ui.theme.LocalIosColors

enum class AuthPlatform {
    QQ_MUSIC,
    APPLE_MUSIC
}

private const val QQ_OAUTH_LOGIN_URL =
    "https://graph.qq.com/oauth2.0/show?which=Login&display=pc&response_type=code&client_id=100497308&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D1%26surl%3Dhttps%3A%2F%2Fy.qq.com%2F"
private const val QQ_DESKTOP_PORTAL_URL = "https://y.qq.com/n/ryqq_v2/profile"
private const val APPLE_MUSIC_URL = "https://music.apple.com/cn/browse"

// 显式去除 Android WebView 默认的 "; wv)" 标识，避免 QQ / Apple 登录页拦截或兼容异常
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private val INTERNAL_WEB_SCHEMES = setOf("http", "https", "about", "javascript", "data", "blob")
private val EXTERNAL_APP_SCHEMES = setOf("wtloginmqq", "mqqapi", "mqq", "mqqwpa", "tim", "weixin", "weixinulapi")

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewAuthScreen(
    platform: AuthPlatform,
    onBack: () -> Unit,
    onQqCaptured: (QqCredentials) -> Unit,
    onAppleCaptured: (AppleCredentials) -> Unit
) {
    val colors = LocalIosColors.current
    var progress by remember { mutableIntStateOf(0) }
    var qqLoginTab by remember { mutableIntStateOf(0) } // 0: QQ账号直登, 1: QQ音乐桌面版(含微信)
    var capturedDone by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var statusTip by remember {
        mutableStateOf(
            when (platform) {
                AuthPlatform.QQ_MUSIC -> "正在加载 QQ 账号安全登录页，登录成功后将自动返回"
                AuthPlatform.APPLE_MUSIC -> "请登录普通 Apple Music 账号，加载曲库后将自动捕获授权"
            }
        )
    }

    val initialUrl = when (platform) {
        AuthPlatform.QQ_MUSIC -> QQ_OAUTH_LOGIN_URL
        AuthPlatform.APPLE_MUSIC -> APPLE_MUSIC_URL
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                webChromeClient = null
                webViewClient = WebViewClient()
                destroy()
            }
            webViewRef = null
        }
    }

    // 登录页不使用 RenderEffect.blur 与 WebView 圆角 clip，避免 Android 12+ 硬件合成白屏
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 顶部导航栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.cardBackground)
                    .clickable(onClick = onBack)
                    .padding(start = 8.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "返回",
                    tint = colors.systemBlue
                )
                Text(
                    text = "返回",
                    color = colors.systemBlue,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Text(
                text = if (platform == AuthPlatform.QQ_MUSIC) "登录 QQ 音乐" else "登录 Apple Music",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        statusTip = "正在重新加载登录页面..."
                        webViewRef?.reload()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "刷新",
                        tint = colors.systemBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }

                if (platform == AuthPlatform.QQ_MUSIC) {
                    TextButton(
                        onClick = {
                            CookieManager.getInstance().flush()
                            val creds = extractQqCredentialsFromCookies(requireMusicKey = false)
                            if (creds != null) {
                                capturedDone = true
                                onQqCaptured(creds)
                                onBack()
                            } else {
                                statusTip = "尚未检测到登录态，请先完成 QQ 或微信登录后再点「完成」"
                            }
                        }
                    ) {
                        Text(
                            text = "完成",
                            color = colors.systemBlue,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Text(
                        text = "自动识别",
                        color = colors.labelSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
        }

        // QQ 音乐登录通道快速切换
        if (platform == AuthPlatform.QQ_MUSIC) {
            IosSegmentedControl(
                options = listOf("QQ 账号直登", "桌面官网 (含微信)"),
                selectedIndex = qqLoginTab,
                onSelect = { idx ->
                    qqLoginTab = idx
                    val isDesktopPortal = idx == 1
                    val url = if (isDesktopPortal) QQ_DESKTOP_PORTAL_URL else QQ_OAUTH_LOGIN_URL
                    statusTip = if (isDesktopPortal) {
                        "已切换为 QQ 音乐桌面版，请点击页面右上角「登录」"
                    } else {
                        "可直接输入 QQ 账号密码，或点击快捷登录"
                    }
                    webViewRef?.apply {
                        // OAuth 登录页自带 device-width viewport，保留 useWideViewPort 并关闭强缩；桌面官网开启 overview 缩放
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = isDesktopPortal
                        loadUrl(url)
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = colors.accentRed,
                trackColor = colors.fillTertiary
            )
        } else {
            IosDivider(startIndent = 0.dp)
        }

        Text(
            text = statusTip,
            fontSize = 12.sp,
            color = colors.labelSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        // 使用 weight(1f) + MATCH_PARENT 承载 WebView，避免测量塌缩与圆角 clip 引发白屏
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.White)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)

                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.WHITE)
                        webViewRef = this
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        val isQqDirectLogin = platform == AuthPlatform.QQ_MUSIC && qqLoginTab == 0
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.loadsImagesAutomatically = true
                        settings.allowContentAccess = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = !isQqDirectLogin
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(true)
                        settings.userAgentString = if (platform == AuthPlatform.QQ_MUSIC) {
                            DESKTOP_USER_AGENT
                        } else {
                            MOBILE_USER_AGENT
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                                if (newProgress == 100) {
                                    view?.invalidate()
                                }
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                val mainWebView = view ?: return false
                                // 捕获 window.open / target="_blank" 目标 URL 并在当前 WebView 中打开，保持同会话 Cookie
                                val tempWebView = WebView(ctx).apply {
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            v: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val targetUri = request?.url
                                            val targetScheme = targetUri?.scheme?.lowercase().orEmpty()
                                            if (targetScheme == "http" || targetScheme == "https") {
                                                mainWebView.loadUrl(targetUri.toString())
                                            } else if (targetScheme in EXTERNAL_APP_SCHEMES && targetUri != null) {
                                                runCatching {
                                                    val intent = Intent(Intent.ACTION_VIEW, targetUri).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                    ctx.startActivity(intent)
                                                }
                                            }
                                            v?.destroy()
                                            return true
                                        }
                                    }
                                }
                                transport.webView = tempWebView
                                resultMsg.sendToTarget()
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase().orEmpty()

                                // 放行 http/https 以及 about/javascript/data/blob 等页面内部协议，避免误拦截 iframe
                                if (scheme in INTERNAL_WEB_SCHEMES) {
                                    return false
                                }

                                // 仅对明确的外部 App Scheme 尝试拉起本机 QQ / 微信快捷授权
                                if (scheme in EXTERNAL_APP_SCHEMES) {
                                    val launched = runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        ctx.startActivity(intent)
                                    }.isSuccess
                                    if (!launched) {
                                        statusTip = "未检测到本机 QQ/微信客户端，请直接输入账号密码或扫码登录"
                                    }
                                    return true
                                }

                                // 其他未知自定义 Scheme 直接拦截，防止跳到 ERR_UNKNOWN_URL_SCHEME 错误页
                                return true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.invalidate()
                                if (platform == AuthPlatform.QQ_MUSIC && !capturedDone && url != null) {
                                    if (url.contains("graph.qq.com/oauth2.0/show")) {
                                        statusTip = "请使用 QQ 账号密码、扫码或本机快捷登录"
                                    } else if (url.contains("y.qq.com/portal/wx_redirect.html")) {
                                        statusTip = "授权成功，正在同步 QQ 音乐登录凭证..."
                                    } else if (url.contains("y.qq.com")) {
                                        CookieManager.getInstance().flush()
                                        // 自动捕获要求包含真正的 QQ 音乐票据，避免在 wx_redirect 换票前误抓
                                        val creds = extractQqCredentialsFromCookies(requireMusicKey = true)
                                        if (creds != null) {
                                            capturedDone = true
                                            onQqCaptured(creds)
                                            onBack()
                                        }
                                    }
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    val desc = error?.description?.toString().orEmpty()
                                    statusTip = if (desc.isNotBlank()) {
                                        "页面加载异常 ($desc)，可点击右上角刷新重试"
                                    } else {
                                        "页面加载失败，请检查网络或点击右上角刷新重试"
                                    }
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?
                            ) {
                                handler?.cancel()
                                statusTip = "安全证书校验异常，请检查系统时间或网络环境后刷新重试"
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                statusTip = "网页渲染组件异常，请返回后重新打开登录页"
                                return true
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                if (platform == AuthPlatform.APPLE_MUSIC && !capturedDone && request != null) {
                                    val urlStr = request.url.toString()
                                    if (urlStr.contains("amp-api.music.apple.com")) {
                                        val headers = request.requestHeaders
                                        val auth = headers["Authorization"] ?: headers["authorization"]
                                        val userToken = headers["Media-User-Token"] ?: headers["media-user-token"]
                                        if (!auth.isNullOrBlank() && !userToken.isNullOrBlank()) {
                                            capturedDone = true
                                            val storefront = extractStorefrontFromUrl(urlStr) ?: "cn"
                                            val cookies = cookieManager.getCookie("https://music.apple.com").orEmpty()
                                            val creds = AppleCredentials(
                                                authorizationBearer = auth,
                                                mediaUserToken = userToken,
                                                storefront = storefront,
                                                cookieHeader = cookies
                                            )
                                            view?.post {
                                                onAppleCaptured(creds)
                                                onBack()
                                            }
                                        }
                                    }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        loadUrl(initialUrl)
                    }
                }
            )
        }
    }
}

private fun extractQqCredentialsFromCookies(requireMusicKey: Boolean): QqCredentials? {
    val cm = CookieManager.getInstance()
    val domains = listOf("https://y.qq.com", "https://c.y.qq.com", "https://qq.com")
    val mergedMap = linkedMapOf<String, String>()

    for (domain in domains) {
        val raw = cm.getCookie(domain).orEmpty()
        raw.split(";").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = pair.substring(0, idx).trim()
                val v = pair.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    mergedMap[k] = v
                }
            }
        }
    }
    if (mergedMap.isEmpty()) return null

    val rawUin = mergedMap["uin"] ?: mergedMap["p_uin"] ?: mergedMap["wxuin"] ?: return null
    val uinDigits = rawUin.replace(Regex("""^[o0]+"""), "")
    val key = if (requireMusicKey) {
        mergedMap["qm_keyst"] ?: mergedMap["qqmusic_key"]
    } else {
        mergedMap["qm_keyst"] ?: mergedMap["qqmusic_key"] ?: mergedMap["p_skey"]
    }
    if (uinDigits.isBlank() || key.isNullOrBlank()) return null

    val cookieHeader = mergedMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
    return QqCredentials(
        uin = uinDigits,
        cookieHeader = cookieHeader
    )
}

private fun extractStorefrontFromUrl(url: String): String? {
    val match = Regex("""/v1/catalog/([a-z]{2})/""").find(url)
    return match?.groupValues?.getOrNull(1)
}
