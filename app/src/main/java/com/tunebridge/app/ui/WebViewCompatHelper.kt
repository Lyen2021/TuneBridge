package com.tunebridge.app.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.WebSettings
import androidx.webkit.WebViewCompat

data class WebViewVersionInfo(
    val packageName: String,
    val versionName: String,
    val majorVersion: Int?
) {
    val isSupported: Boolean
        get() = WebViewCompatHelper.isWebViewSupported(majorVersion)

    val displayVersion: String
        get() = versionName.ifBlank {
            majorVersion?.let { "$it.x" } ?: "未知版本"
        }
}

/**
 * WebView 内核版本探测、动态 UA 构造与低版本内核升级引导工具
 */
object WebViewCompatHelper {

    /**
     * 最低可用 Chromium 主版本阈值：
     * - Chrome 69（API 26 默认）不支持 globalThis / 可选链 (?.)
     * - WebView 91（API 31 默认）不支持 Array.prototype.at()
     * - 100+ 支持现代 Apple Music / QQ 音乐前端语法，同时兼容 API 33/35 默认内核
     */
    const val MIN_SUPPORTED_CHROMIUM_MAJOR = 100

    private val FALLBACK_WEBVIEW_PACKAGES = listOf(
        "com.google.android.webview",
        "com.android.chrome",
        "com.android.webview"
    )

    private val MAJOR_VERSION_REGEX = Regex("""^(\d+)""")
    private val CHROME_UA_REGEX = Regex("""Chrome/(\d+)""")

    fun detectWebViewVersion(context: Context): WebViewVersionInfo {
        val appContext = context.applicationContext

        // 1. 优先通过 WebViewCompat.getCurrentWebViewPackage 获取当前活跃 WebView 提供方
        val currentPkg = runCatching {
            WebViewCompat.getCurrentWebViewPackage(appContext)
        }.getOrNull()

        if (currentPkg != null) {
            val versionName = currentPkg.versionName.orEmpty()
            val major = parseChromiumMajorVersion(versionName)
                ?: parseMajorFromDefaultUserAgent(appContext)
            return WebViewVersionInfo(
                packageName = currentPkg.packageName,
                versionName = versionName,
                majorVersion = major
            )
        }

        // 2. PackageManager 查询常见 WebView / Chrome 包名兜底
        val pm = appContext.packageManager
        for (pkgName in FALLBACK_WEBVIEW_PACKAGES) {
            val info = getPackageInfoCompat(pm, pkgName)
            if (info != null) {
                val versionName = info.versionName.orEmpty()
                val major = parseChromiumMajorVersion(versionName)
                    ?: parseMajorFromDefaultUserAgent(appContext)
                return WebViewVersionInfo(
                    packageName = info.packageName,
                    versionName = versionName,
                    majorVersion = major
                )
            }
        }

        // 3. 最后尝试从系统默认 WebView UA 解析版本号
        val uaMajor = parseMajorFromDefaultUserAgent(appContext)
        return WebViewVersionInfo(
            packageName = "com.google.android.webview",
            versionName = uaMajor?.let { "$it.0.0.0" }.orEmpty(),
            majorVersion = uaMajor
        )
    }

    internal fun parseChromiumMajorVersion(versionName: String?): Int? {
        if (versionName.isNullOrBlank()) return null
        return MAJOR_VERSION_REGEX.find(versionName.trim())
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
    }

    internal fun parseChromiumMajorFromUa(userAgent: String?): Int? {
        if (userAgent.isNullOrBlank()) return null
        return CHROME_UA_REGEX.find(userAgent)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
    }

    internal fun isWebViewSupported(majorVersion: Int?): Boolean {
        // 无法识别版本号时不强制拦死，避免误伤定制 ROM
        if (majorVersion == null) return true
        return majorVersion >= MIN_SUPPORTED_CHROMIUM_MAJOR
    }

    /**
     * 按真实 Chromium 主版本构造桌面端 UA（供 QQ 音乐使用），
     * 不再在低版本内核上伪装高版本 Chrome 131 触发不兼容的新语法下发。
     */
    internal fun buildDesktopUserAgent(majorVersion: Int?): String {
        val chromeToken = majorVersion?.let { "Chrome/$it.0.0.0" } ?: "Chrome/100.0.0.0"
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $chromeToken Safari/537.36"
    }

    /**
     * 基于系统默认 UA 构造移动端 UA（供 Apple Music 使用）：
     * 仅剔除 "; wv" 标记，保留设备真实 Chromium 版本，避免触发低内核不支持的前端语法。
     */
    internal fun buildMobileUserAgent(defaultUserAgent: String?, majorVersion: Int?): String {
        val cleaned = defaultUserAgent
            ?.replace("; wv)", ")")
            ?.replace("; wv;", ";")
            ?.replace("Version/4.0 ", "")
            ?.trim()
            .orEmpty()
        if (cleaned.isNotBlank() && cleaned.contains("Chrome/", ignoreCase = true)) {
            return cleaned
        }
        val chromeToken = majorVersion?.let { "Chrome/$it.0.0.0" } ?: "Chrome/100.0.0.0"
        val androidRelease = Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "13"
        return "Mozilla/5.0 (Linux; Android $androidRelease; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) $chromeToken Mobile Safari/537.36"
    }

    fun resolveUserAgent(context: Context, platform: AuthPlatform, versionInfo: WebViewVersionInfo): String {
        return when (platform) {
            AuthPlatform.QQ_MUSIC -> buildDesktopUserAgent(versionInfo.majorVersion)
            AuthPlatform.APPLE_MUSIC -> {
                val defaultUa = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
                buildMobileUserAgent(defaultUa, versionInfo.majorVersion)
            }
        }
    }

    /**
     * 优先打开应用商店升级当前 WebView/Chrome；若设备无应用商店（如部分纯净/模拟器环境），
     * 自动降级打开系统应用详情页或系统设置。
     * 返回跳转结果提示文案供界面反馈。
     */
    fun openWebViewUpgrade(context: Context, versionInfo: WebViewVersionInfo): String {
        val targetPackage = versionInfo.packageName.ifBlank { "com.google.android.webview" }
        val marketCandidates = listOf(
            targetPackage,
            "com.google.android.webview",
            "com.android.chrome"
        ).distinct()

        for (pkg in marketCandidates) {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, marketIntent)) {
                return "已跳转到应用商店，请更新组件后重新打开登录页"
            }
        }

        // 无应用商店时，打开系统应用详情页（便于查看/启用/更新 WebView 或 Chrome）
        for (pkg in marketCandidates) {
            val appSettingsIntent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", pkg, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, appSettingsIntent)) {
                return "未检测到应用商店，已为你打开系统组件详情页，请更新 Android System WebView 或 Chrome"
            }
        }

        // 兜底打开系统设置首页
        val fallbackSettings = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (tryStartActivity(context, fallbackSettings)) {
            "已打开系统设置，请前往系统更新或应用管理升级 WebView / Chrome"
        } else {
            "无法自动跳转升级页，请手动在应用商店更新 Android System WebView 或 Chrome"
        }
    }

    fun openWebViewSystemSettings(context: Context, versionInfo: WebViewVersionInfo): Boolean {
        val pkg = versionInfo.packageName.ifBlank { "com.google.android.webview" }
        val appDetails = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", pkg, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartActivity(context, appDetails)) return true

        val settings = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return tryStartActivity(context, settings)
    }

    private fun parseMajorFromDefaultUserAgent(context: Context): Int? {
        val ua = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
        return parseChromiumMajorFromUa(ua)
    }

    @Suppress("DEPRECATION")
    private fun getPackageInfoCompat(pm: PackageManager, pkgName: String): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0))
            } else {
                pm.getPackageInfo(pkgName, 0)
            }
        }.getOrNull()
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        return runCatching {
            val pm = context.packageManager
            if (intent.resolveActivity(pm) != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }
}
