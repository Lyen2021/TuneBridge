package com.tunebridge.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSavedStateRegistryOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import com.tunebridge.app.domain.model.AppleCredentials
import com.tunebridge.app.domain.model.QqCredentials
import com.tunebridge.app.ui.theme.IosDivider
import com.tunebridge.app.ui.theme.IosGlassCard
import com.tunebridge.app.ui.theme.IosSegmentedControl
import com.tunebridge.app.ui.theme.LocalIosColors
import kotlinx.coroutines.delay

enum class AuthPlatform {
    QQ_MUSIC,
    APPLE_MUSIC
}

private data class WebViewErrorState(
    val title: String,
    val detail: String,
    val failedUrl: String?
)

private const val QQ_OAUTH_LOGIN_URL =
    "https://graph.qq.com/oauth2.0/show?which=Login&display=pc&response_type=code&client_id=100497308&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D1%26surl%3Dhttps%3A%2F%2Fy.qq.com%2F"
private const val QQ_DESKTOP_PORTAL_URL = "https://y.qq.com/n/ryqq_v2/profile"
private const val APPLE_MUSIC_URL = "https://music.apple.com/cn/browse"

private const val LOADING_TIMEOUT_MS = 9_000L

private val INTERNAL_WEB_SCHEMES = setOf("http", "https", "about", "javascript", "data", "blob")
private val EXTERNAL_APP_SCHEMES = setOf("wtloginmqq", "mqqapi", "mqq", "mqqwpa", "tim", "weixin", "weixinulapi")

// 仅向 QQ OAuth 登录页注入纯 CSS 排版样式，不读取任何输入或表单内容，解决窄屏下底部协议文字右侧裁切问题
private const val QQ_OAUTH_LAYOUT_CSS_JS = """
(function() {
  try {
    if (document.getElementById('tb-narrow-fit-style')) return;
    var style = document.createElement('style');
    style.id = 'tb-narrow-fit-style';
    style.type = 'text/css';
    style.textContent =
      'html, body { max-width: 100vw !important; overflow-x: hidden !important; box-sizing: border-box !important; } ' +
      '#combine_page, #combine_page.vertical { width: 100% !important; max-width: 100vw !important; margin: 0 auto !important; padding: 0 12px !important; box-sizing: border-box !important; display: flex !important; flex-direction: column !important; align-items: center !important; } ' +
      '#combine_page .page_login, #combine_page.vertical .page_login { float: none !important; width: 100% !important; max-width: 407px !important; box-sizing: border-box !important; } ' +
      '#combine_page .lay_login_form { margin: 8px auto 0 auto !important; width: 100% !important; max-width: 100% !important; display: flex !important; justify-content: center !important; } ' +
      '#ptlogin_iframe { max-width: 100% !important; } ' +
      '#combine_page .page_accredit, #combine_page.vertical .page_accredit { float: none !important; width: 100% !important; max-width: 407px !important; height: auto !important; margin-top: 8px !important; border-left: none !important; padding: 0 8px 16px 8px !important; box-sizing: border-box !important; } ' +
      '#combine_page .page_accredit .lay_main { width: 100% !important; margin-left: 0 !important; padding: 0 4px !important; box-sizing: border-box !important; } ' +
      '#combine_page .lay_accredit_con { margin-top: 8px !important; width: 100% !important; box-sizing: border-box !important; } ' +
      '.oauth_tips_div, .oauth_tips { width: 100% !important; max-width: 100% !important; white-space: normal !important; word-break: break-word !important; overflow-wrap: anywhere !important; line-height: 1.5 !important; padding-right: 4px !important; box-sizing: border-box !important; }';
    (document.head || document.documentElement).appendChild(style);
  } catch (e) {}
})();
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewAuthScreen(
    platform: AuthPlatform,
    onBack: () -> Unit,
    onFallbackToShareLink: () -> Unit,
    onSaveWebViewState: (Bundle) -> Unit,
    onConsumeWebViewState: () -> Bundle?,
    onQqCaptured: (QqCredentials) -> Unit,
    onAppleCaptured: (AppleCredentials) -> Unit
) {
    val colors = LocalIosColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val savedStateRegistryOwner = LocalSavedStateRegistryOwner.current

    val webViewVersionInfo = remember(context) { WebViewCompatHelper.detectWebViewVersion(context) }
    val resolvedUserAgent = remember(context, platform, webViewVersionInfo) {
        WebViewCompatHelper.resolveUserAgent(context, platform, webViewVersionInfo)
    }

    var progress by remember(platform) { mutableIntStateOf(0) }
    var qqLoginTab by rememberSaveable(platform) { mutableIntStateOf(0) } // 0: QQ账号直登, 1: QQ音乐桌面版(含微信)
    var bypassOutdatedWarning by rememberSaveable(platform) { mutableStateOf(false) }
    var lastLoadedUrl by rememberSaveable(platform) { mutableStateOf<String?>(null) }

    var capturedDone by remember(platform) { mutableStateOf(false) }
    var webViewRef by remember(platform) { mutableStateOf<WebView?>(null) }
    var isWebViewMounted by remember(platform) { mutableStateOf(false) }
    var isPageVisible by remember(platform) { mutableStateOf(false) }
    var isLoadingTimeout by remember(platform) { mutableStateOf(false) }
    var loadAttemptKey by remember(platform) { mutableIntStateOf(0) }
    var mainFrameError by remember(platform) { mutableStateOf<WebViewErrorState?>(null) }

    val showOutdatedWarning = !webViewVersionInfo.isSupported && !bypassOutdatedWarning

    val defaultUrlForCurrentTab = when {
        platform == AuthPlatform.APPLE_MUSIC -> APPLE_MUSIC_URL
        qqLoginTab == 1 -> QQ_DESKTOP_PORTAL_URL
        else -> QQ_OAUTH_LOGIN_URL
    }

    var statusTip by remember(platform) {
        mutableStateOf(
            when {
                showOutdatedWarning ->
                    "当前系统 WebView (${webViewVersionInfo.displayVersion}) 版本过低，建议升级或改用分享链接导入"
                platform == AuthPlatform.QQ_MUSIC && qqLoginTab == 1 ->
                    "正在加载 QQ 音乐桌面官网，请点击页面右上角「登录」"
                platform == AuthPlatform.QQ_MUSIC ->
                    "正在加载 QQ 账号安全登录页，登录成功后将自动返回"
                else ->
                    "请登录普通 Apple Music 账号，加载曲库后将自动捕获授权"
            }
        )
    }

    // 延迟首帧绘制完成后再挂载 AndroidView(WebView)，避免初始化争抢首帧合成线程
    LaunchedEffect(platform, showOutdatedWarning) {
        if (!showOutdatedWarning && !isWebViewMounted) {
            withFrameNanos { }
            withFrameNanos { }
            isWebViewMounted = true
        }
    }

    // 加载超时兜底（9 秒未可见且无显式报错时展示刷新与分享链接切换引导）
    LaunchedEffect(platform, showOutdatedWarning, loadAttemptKey, isPageVisible, mainFrameError) {
        if (!showOutdatedWarning && !isPageVisible && mainFrameError == null) {
            isLoadingTimeout = false
            delay(LOADING_TIMEOUT_MS)
            if (!isPageVisible && mainFrameError == null) {
                isLoadingTimeout = true
            }
        }
    }

    // 在系统 onSaveInstanceState 阶段保存 WebView 状态与 Cookie，确保旋屏/深浅色切换不丢浏览进度
    val savedStateKey = "tunebridge_webview_state_${platform.name}"
    DisposableEffect(savedStateRegistryOwner, platform) {
        val provider = SavedStateRegistry.SavedStateProvider {
            CookieManager.getInstance().flush()
            val bundle = Bundle()
            runCatching {
                webViewRef?.saveState(bundle)
            }
            if (!bundle.isEmpty) {
                onSaveWebViewState(Bundle(bundle))
            }
            bundle
        }
        savedStateRegistryOwner.savedStateRegistry.unregisterSavedStateProvider(savedStateKey)
        savedStateRegistryOwner.savedStateRegistry.registerSavedStateProvider(savedStateKey, provider)
        onDispose {
            savedStateRegistryOwner.savedStateRegistry.unregisterSavedStateProvider(savedStateKey)
        }
    }

    // 前后台切换时及时刷盘 Cookie，避免会话丢失
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                CookieManager.getInstance().flush()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(platform) {
        onDispose {
            CookieManager.getInstance().flush()
            webViewRef?.apply {
                stopLoading()
                webChromeClient = null
                webViewClient = WebViewClient()
                destroy()
            }
            webViewRef = null
        }
    }

    val reloadOrRetry: () -> Unit = {
        val failedUrl = mainFrameError?.failedUrl
        mainFrameError = null
        isPageVisible = false
        isLoadingTimeout = false
        progress = 0
        loadAttemptKey++
        statusTip = "正在重新加载登录页面..."
        val target = failedUrl ?: lastLoadedUrl ?: defaultUrlForCurrentTab
        val wv = webViewRef
        if (wv != null) {
            // 若此前处于断网/错误态，必须直接 loadUrl 原目标地址，避免 reload 刷新 chrome-error 页
            if (failedUrl != null || isErrorOrBlankUrl(wv.url)) {
                wv.loadUrl(target)
            } else {
                wv.reload()
            }
        }
    }

    // 使用 safeDrawingPadding 同时适配状态栏、导航栏、横屏挖孔区及软键盘抬升，避免内容遮挡
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .safeDrawingPadding()
    ) {
        // 顶部导航栏（首帧立即绘制）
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
                    .padding(start = 8.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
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
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!showOutdatedWarning) {
                    IconButton(
                        onClick = reloadOrRetry,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "刷新",
                            tint = colors.systemBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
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
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Text(
                        text = "自动识别",
                        color = colors.labelSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(end = 6.dp)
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
                    if (qqLoginTab != idx || mainFrameError != null) {
                        qqLoginTab = idx
                        val isDesktopPortal = idx == 1
                        val url = if (isDesktopPortal) QQ_DESKTOP_PORTAL_URL else QQ_OAUTH_LOGIN_URL
                        lastLoadedUrl = url
                        mainFrameError = null
                        isPageVisible = false
                        isLoadingTimeout = false
                        progress = 0
                        loadAttemptKey++
                        statusTip = if (isDesktopPortal) {
                            "已切换为 QQ 音乐桌面版，请点击页面右上角「登录」"
                        } else {
                            "可直接输入 QQ 账号密码，或点击快捷登录"
                        }
                        webViewRef?.apply {
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            loadUrl(url)
                        }
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (!showOutdatedWarning && progress in 1..99 && mainFrameError == null) {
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
            lineHeight = 17.sp,
            softWrap = true,
            color = colors.labelSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        // 主内容区：旧内核提示卡 / 延迟挂载 WebView + 原生加载占位 + 原生断网错误页
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(if (showOutdatedWarning) colors.groupedBackground else Color.White)
        ) {
            if (showOutdatedWarning) {
                OutdatedWebViewCard(
                    platform = platform,
                    versionInfo = webViewVersionInfo,
                    onUpgradeClick = {
                        statusTip = WebViewCompatHelper.openWebViewUpgrade(context, webViewVersionInfo)
                    },
                    onOpenSettingsClick = {
                        val opened = WebViewCompatHelper.openWebViewSystemSettings(context, webViewVersionInfo)
                        if (!opened) {
                            statusTip = "无法打开系统设置，请手动更新 Android System WebView 或 Chrome"
                        }
                    },
                    onFallbackToShareLink = onFallbackToShareLink,
                    onContinueAnyway = {
                        bypassOutdatedWarning = true
                        mainFrameError = null
                        isPageVisible = false
                        isLoadingTimeout = false
                        loadAttemptKey++
                        statusTip = if (platform == AuthPlatform.QQ_MUSIC) {
                            "已尝试以兼容模式加载 QQ 音乐登录页，如显示异常请改用分享链接导入"
                        } else {
                            "已尝试以兼容模式加载 Apple Music，如缺少登录按钮请升级 WebView"
                        }
                    }
                )
            } else {
                if (isWebViewMounted) {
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

                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.cacheMode = WebSettings.LOAD_DEFAULT
                                settings.loadsImagesAutomatically = true
                                settings.allowContentAccess = true
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.javaScriptCanOpenWindowsAutomatically = true
                                settings.setSupportMultipleWindows(true)
                                settings.userAgentString = resolvedUserAgent

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                        if (newProgress == 100 && mainFrameError == null) {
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

                                        if (scheme in INTERNAL_WEB_SCHEMES) {
                                            return false
                                        }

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

                                        return true
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        if (!url.isNullOrBlank() && !isErrorOrBlankUrl(url)) {
                                            lastLoadedUrl = url
                                        }
                                    }

                                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                                        super.onPageCommitVisible(view, url)
                                        if (mainFrameError == null && !isErrorOrBlankUrl(url)) {
                                            isPageVisible = true
                                            isLoadingTimeout = false
                                            if (url?.contains("graph.qq.com/oauth2.0/show") == true) {
                                                view?.evaluateJavascript(QQ_OAUTH_LAYOUT_CSS_JS, null)
                                            }
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        // 严禁在 onPageFinished 中清除或覆盖已发生的主帧错误态
                                        if (mainFrameError != null || isErrorOrBlankUrl(url)) {
                                            return
                                        }
                                        isPageVisible = true
                                        isLoadingTimeout = false
                                        if (!url.isNullOrBlank()) {
                                            lastLoadedUrl = url
                                        }
                                        view?.invalidate()
                                        CookieManager.getInstance().flush()

                                        if (platform == AuthPlatform.QQ_MUSIC && !capturedDone && url != null) {
                                            if (url.contains("graph.qq.com/oauth2.0/show")) {
                                                view?.evaluateJavascript(QQ_OAUTH_LAYOUT_CSS_JS, null)
                                                statusTip = "请使用 QQ 账号密码、扫码或本机快捷登录"
                                            } else if (url.contains("y.qq.com/portal/wx_redirect.html")) {
                                                statusTip = "授权成功，正在同步 QQ 音乐登录凭证..."
                                            } else if (url.contains("y.qq.com")) {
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
                                            val errorCode = error?.errorCode ?: ERROR_UNKNOWN
                                            val (title, detail) = mapWebViewError(errorCode)
                                            mainFrameError = WebViewErrorState(
                                                title = title,
                                                detail = detail,
                                                failedUrl = request.url?.toString() ?: lastLoadedUrl ?: defaultUrlForCurrentTab
                                            )
                                            isLoadingTimeout = false
                                            statusTip = detail
                                        }
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?
                                    ) {
                                        handler?.cancel()
                                        val detail = "安全证书校验异常，请检查系统时间或网络环境后刷新重试"
                                        mainFrameError = WebViewErrorState(
                                            title = "安全连接建立失败",
                                            detail = detail,
                                            failedUrl = error?.url ?: lastLoadedUrl ?: defaultUrlForCurrentTab
                                        )
                                        isLoadingTimeout = false
                                        statusTip = detail
                                    }

                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: RenderProcessGoneDetail?
                                    ): Boolean {
                                        val msg = "网页渲染组件异常，请点击重试或返回后重新打开登录页"
                                        mainFrameError = WebViewErrorState(
                                            title = "页面渲染异常",
                                            detail = msg,
                                            failedUrl = lastLoadedUrl ?: defaultUrlForCurrentTab
                                        )
                                        isLoadingTimeout = false
                                        statusTip = msg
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

                                // 优先恢复配置变更前保存的 WebView 会话与页面栈，否则加载上次地址或默认地址
                                val restoredBundle = onConsumeWebViewState()
                                    ?: savedStateRegistryOwner.savedStateRegistry.consumeRestoredStateForKey(savedStateKey)
                                val restoredHistory = if (restoredBundle != null && !restoredBundle.isEmpty) {
                                    runCatching { restoreState(restoredBundle) }.getOrNull()
                                } else {
                                    null
                                }
                                if (restoredHistory == null || restoredHistory.size == 0) {
                                    val target = lastLoadedUrl ?: defaultUrlForCurrentTab
                                    lastLoadedUrl = target
                                    loadUrl(target)
                                } else {
                                    lastLoadedUrl = restoredHistory.currentItem?.url ?: lastLoadedUrl
                                }
                            }
                        }
                    )
                }

                // 原生中文加载占位与超时兜底（首帧即刻显示，直到页面可见后平滑淡出）
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isPageVisible && mainFrameError == null,
                    enter = EnterTransition.None,
                    exit = fadeOut(tween(180))
                ) {
                    WebViewLoadingOverlay(
                        platform = platform,
                        progress = progress,
                        isTimeout = isLoadingTimeout,
                        onRetry = reloadOrRetry,
                        onFallbackToShareLink = onFallbackToShareLink
                    )
                }

                // 主帧错误态完整覆盖底层 Chromium 英文错误页
                val errorState = mainFrameError
                if (errorState != null) {
                    WebViewErrorOverlay(
                        error = errorState,
                        onRetry = reloadOrRetry,
                        onFallbackToShareLink = onFallbackToShareLink
                    )
                }
            }
        }
    }
}

@Composable
private fun OutdatedWebViewCard(
    platform: AuthPlatform,
    versionInfo: WebViewVersionInfo,
    onUpgradeClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onFallbackToShareLink: () -> Unit,
    onContinueAnyway: () -> Unit
) {
    val colors = LocalIosColors.current
    val platformName = if (platform == AuthPlatform.QQ_MUSIC) "QQ 音乐" else "Apple Music"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        IosGlassCard(cornerRadius = 24.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(colors.systemOrange.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = colors.systemOrange,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = "系统 WebView 版本过低",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "当前设备 WebView 内核为 Chromium ${versionInfo.displayVersion}，低于 $platformName 网页登录所需的最低版本（Chromium ${WebViewCompatHelper.MIN_SUPPORTED_CHROMIUM_MAJOR}+）。\n\n继续打开旧版内核容易出现白屏、页面无法渲染或缺少登录按钮，建议先升级系统组件，或直接使用「分享链接导入」完成歌单迁移。",
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    softWrap = true,
                    color = colors.labelSecondary,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = onUpgradeClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.systemBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("升级 WebView / Chrome", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }

                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onFallbackToShareLink,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        Icons.Default.Link,
                        contentDescription = null,
                        tint = colors.accentRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "改用「分享链接导入」兜底",
                        color = colors.accentRed,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TextButton(onClick = onOpenSettingsClick) {
                        Text("打开系统设置", color = colors.labelSecondary, fontSize = 13.sp)
                    }
                    TextButton(onClick = onContinueAnyway) {
                        Text("仍要尝试网页登录", color = colors.labelSecondary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun WebViewLoadingOverlay(
    platform: AuthPlatform,
    progress: Int,
    isTimeout: Boolean,
    onRetry: () -> Unit,
    onFallbackToShareLink: () -> Unit
) {
    val colors = LocalIosColors.current
    val platformName = if (platform == AuthPlatform.QQ_MUSIC) "QQ 音乐" else "Apple Music"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            CircularProgressIndicator(
                color = if (platform == AuthPlatform.QQ_MUSIC) Color(0xFF31C27C) else colors.accentRed,
                strokeWidth = 3.dp,
                modifier = Modifier.size(36.dp)
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = if (progress in 1..99) {
                    "正在加载 $platformName 登录页 ($progress%)..."
                } else {
                    "正在加载 $platformName 登录页..."
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = colors.labelPrimary,
                textAlign = TextAlign.Center
            )

            if (isTimeout) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "加载较慢，点击刷新或切换分享链接导入",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    softWrap = true,
                    color = colors.labelSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onRetry,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.systemBlue,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("刷新重试", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onFallbackToShareLink,
                        shape = CircleShape
                    ) {
                        Text("分享链接导入", color = colors.labelPrimary, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun WebViewErrorOverlay(
    error: WebViewErrorState,
    onRetry: () -> Unit,
    onFallbackToShareLink: () -> Unit
) {
    val colors = LocalIosColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        IosGlassCard(cornerRadius = 24.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(colors.accentRed.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudOff,
                        contentDescription = null,
                        tint = colors.accentRed,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = error.title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    text = error.detail,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    softWrap = true,
                    color = colors.labelSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = onRetry,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.systemBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("重试", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }

                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onFallbackToShareLink,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(
                        Icons.Default.Link,
                        contentDescription = null,
                        tint = colors.accentRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("改用分享链接导入", color = colors.accentRed, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun isErrorOrBlankUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return true
    return url.equals("about:blank", ignoreCase = true) ||
        url.startsWith("chrome-error://", ignoreCase = true)
}

private fun mapWebViewError(errorCode: Int): Pair<String, String> = when (errorCode) {
    WebViewClient.ERROR_HOST_LOOKUP ->
        "网络连接异常" to "当前设备未连接网络或无法解析服务器地址，请检查网络或关闭飞行模式后重试"
    WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_IO ->
        "无法连接服务器" to "网络连接失败或已断开，请检查网络设置或代理配置后重试"
    WebViewClient.ERROR_TIMEOUT ->
        "页面加载超时" to "连接服务器超时，请检查网络状况后点击重试"
    WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ->
        "安全连接建立失败" to "安全证书握手失败，请检查系统日期时间或网络代理环境后重试"
    WebViewClient.ERROR_REDIRECT_LOOP ->
        "页面跳转异常" to "登录页重定向次数过多，请点击重试或切换登录方式"
    else ->
        "登录页加载失败" to "页面加载遇到网络异常，请检查网络连接后点击重试"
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
