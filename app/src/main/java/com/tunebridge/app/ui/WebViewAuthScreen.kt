package com.tunebridge.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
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
import com.tunebridge.app.ui.theme.AmbientGlassBackground
import com.tunebridge.app.ui.theme.IosSegmentedControl
import com.tunebridge.app.ui.theme.LocalIosColors

enum class AuthPlatform {
    QQ_MUSIC,
    APPLE_MUSIC
}

private const val QQ_OAUTH_LOGIN_URL =
    "https://graph.qq.com/oauth2.0/show?which=Login&display=pc&response_type=code&client_id=100497308&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D1%26surl%3Dhttps%3A%2F%2Fy.qq.com%2F"
private const val QQ_DESKTOP_PORTAL_URL = "https://y.qq.com/n/ryqq/profile"
private const val APPLE_MUSIC_URL = "https://music.apple.com/cn/browse"

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"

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
                AuthPlatform.QQ_MUSIC -> "支持 QQ 账号密码 / 本机快捷登录，登录成功将自动返回"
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
                destroy()
            }
            webViewRef = null
        }
    }

    AmbientGlassBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 顶部磨砂玻璃导航栏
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
                        .background(colors.glassSurface)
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

                if (platform == AuthPlatform.QQ_MUSIC) {
                    TextButton(
                        onClick = {
                            val creds = extractQqCredentialsFromCookies()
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
                        modifier = Modifier.padding(end = 10.dp)
                    )
                }
            }

            // QQ 音乐登录通道快速切换
            if (platform == AuthPlatform.QQ_MUSIC) {
                IosSegmentedControl(
                    options = listOf("QQ 账号直登", "桌面官网 (含微信)"),
                    selectedIndex = qqLoginTab,
                    onSelect = { idx ->
                        qqLoginTab = idx
                        val url = if (idx == 0) QQ_OAUTH_LOGIN_URL else QQ_DESKTOP_PORTAL_URL
                        statusTip = if (idx == 0) {
                            "可直接输入 QQ 账号密码，或点击快捷登录"
                        } else {
                            "已切换为 QQ 音乐桌面版，请点击页面右上角「登录」"
                        }
                        webViewRef?.loadUrl(url)
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .height(3.dp)
                        .clip(CircleShape),
                    color = colors.accentRed,
                    trackColor = colors.fillTertiary
                )
            }

            Text(
                text = statusTip,
                fontSize = 12.sp,
                color = colors.labelSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
            )

            // 圆润 WebView 容器
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White),
                factory = { ctx ->
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)

                    WebView(ctx).apply {
                        webViewRef = this
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(false)
                        // QQ 音乐强制使用 PC 桌面 UA，防止跳转到只有“下载APP”的阉割版 H5
                        settings.userAgentString = if (platform == AuthPlatform.QQ_MUSIC) {
                            DESKTOP_USER_AGENT
                        } else {
                            MOBILE_USER_AGENT
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase().orEmpty()
                                // 允许拉起本机 QQ / 微信快捷授权，避免显示 ERR_UNKNOWN_URL_SCHEME
                                if (scheme != "http" && scheme != "https") {
                                    runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                    }
                                    return true
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (platform == AuthPlatform.QQ_MUSIC && !capturedDone && url != null) {
                                    if (url.contains("y.qq.com")) {
                                        CookieManager.getInstance().flush()
                                        val creds = extractQqCredentialsFromCookies()
                                        if (creds != null) {
                                            capturedDone = true
                                            onQqCaptured(creds)
                                            onBack()
                                        }
                                    }
                                }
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
            Spacer(Modifier.height(6.dp))
        }
    }
}

private fun extractQqCredentialsFromCookies(): QqCredentials? {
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
    val key = mergedMap["qm_keyst"] ?: mergedMap["qqmusic_key"] ?: mergedMap["p_skey"]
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
