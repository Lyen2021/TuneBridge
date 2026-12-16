package com.tunebridge.app.data

import com.tunebridge.app.data.apple.AppleAuthExpiredException
import com.tunebridge.app.data.qq.QqAuthExpiredException
import kotlinx.serialization.SerializationException
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 将底层网络、HTTP 与解析异常统一映射为面向用户的清晰中文提示，避免英文技术栈信息直接暴露到界面
 */
object ErrorMessageMapper {

    private val CJK_REGEX = Regex("""[\u4e00-\u9fff]""")
    private val HTTP_CODE_REGEX = Regex("""HTTP\s*(\d{3})""", RegexOption.IGNORE_CASE)

    fun toUserMessage(
        throwable: Throwable?,
        fallback: String = "操作失败，请检查网络或稍后重试"
    ): String {
        if (throwable == null) return fallback

        // 优先保留已明确的登录态过期提示
        if (throwable is QqAuthExpiredException || throwable is AppleAuthExpiredException) {
            return throwable.message?.takeIf { it.isNotBlank() } ?: "登录态已失效，请重新登录"
        }

        // 沿异常链检查典型网络与解析异常
        val chain = generateSequence(throwable) { it.cause }.take(6).toList()

        for (ex in chain) {
            when (ex) {
                is UnknownHostException -> {
                    return "网络连接失败，无法连接服务器，请检查网络或关闭飞行模式后重试"
                }
                is SocketTimeoutException -> {
                    return "网络请求超时，请检查网络状况后重试"
                }
                is ConnectException -> {
                    return "无法建立网络连接，请检查网络设置或代理配置后重试"
                }
                is NoRouteToHostException -> {
                    return "当前网络无法访问目标服务器，请切换网络后重试"
                }
                is SSLException -> {
                    return "安全连接建立失败（证书校验异常），请检查系统时间或网络环境后重试"
                }
                is EOFException, is SocketException -> {
                    return "网络连接意外中断，请检查网络后重试"
                }
                is SerializationException -> {
                    return "服务器返回的数据格式异常，解析失败，请稍后重试"
                }
            }
        }

        val rawMsg = throwable.message?.trim().orEmpty()
        if (rawMsg.isNotEmpty()) {
            // URL 格式错误（例如 OkHttp 的 Expected URL scheme）
            if (rawMsg.contains("Expected URL scheme", ignoreCase = true) ||
                rawMsg.contains("Malformed", ignoreCase = true) ||
                rawMsg.contains("Invalid URL", ignoreCase = true)
            ) {
                return "链接格式不正确，请输入有效的 QQ 音乐歌单分享链接或纯数字歌单 ID"
            }

            // 识别明确包含 HTTP 状态码的异常
            val httpMatch = HTTP_CODE_REGEX.find(rawMsg)
            if (httpMatch != null) {
                val code = httpMatch.groupValues[1].toIntOrNull()
                if (code != null && !containsChinese(rawMsg)) {
                    return mapHttpStatusCode(code)
                }
            }

            // 若本身已是业务层组织的中文友好文案且不含明显底层英文堆栈前缀，直接透传
            if (containsChinese(rawMsg) && !looksLikeRawTechnicalMessage(rawMsg)) {
                return rawMsg
            }
        }

        if (chain.any { it is IOException }) {
            return "网络通信异常，请检查网络连接后重试"
        }

        if (chain.any { it is IllegalArgumentException }) {
            return "输入内容格式有误，请检查后重试"
        }

        return fallback
    }

    fun mapHttpStatusCode(statusCode: Int): String = when (statusCode) {
        401, 403 -> "访问被拒绝或登录态已过期 (HTTP $statusCode)，请重新登录后重试"
        404 -> "未找到对应的歌单或资源 (HTTP 404)，请确认链接是否有效"
        429 -> "请求过于频繁，触发平台限流 (HTTP 429)，请稍后再试"
        in 500..599 -> "音乐平台服务器暂时不可用 (HTTP $statusCode)，请稍后重试"
        else -> "网络请求失败 (HTTP $statusCode)，请稍后重试"
    }

    private fun containsChinese(text: String): Boolean = CJK_REGEX.containsMatchIn(text)

    private fun looksLikeRawTechnicalMessage(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("java.") ||
            lower.contains("javax.") ||
            lower.contains("okhttp") ||
            lower.contains("exception:") ||
            lower.contains("unable to resolve host") ||
            lower.contains("failed to connect")
    }
}
