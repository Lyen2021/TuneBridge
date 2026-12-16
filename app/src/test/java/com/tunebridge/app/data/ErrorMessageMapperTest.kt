package com.tunebridge.app.data

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.SerializationException
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ErrorMessageMapperTest {

    @Test
    fun `maps network exceptions to friendly chinese messages`() {
        assertThat(ErrorMessageMapper.toUserMessage(UnknownHostException("Unable to resolve host \"y.qq.com\"")))
            .contains("网络连接失败")
        assertThat(ErrorMessageMapper.toUserMessage(SocketTimeoutException("timeout")))
            .contains("超时")
        assertThat(ErrorMessageMapper.toUserMessage(ConnectException("Failed to connect")))
            .contains("无法建立网络连接")
        assertThat(ErrorMessageMapper.toUserMessage(SSLHandshakeException("Chain validation failed")))
            .contains("证书")
        assertThat(ErrorMessageMapper.toUserMessage(SerializationException("Unexpected JSON token")))
            .contains("解析失败")
    }

    @Test
    fun `maps nested cause and malformed url errors to chinese`() {
        val wrapped = RuntimeException("wrapper", UnknownHostException("no internet"))
        assertThat(ErrorMessageMapper.toUserMessage(wrapped)).contains("网络连接失败")

        val badUrl = IllegalArgumentException("Expected URL scheme 'http' or 'https' but no scheme was found")
        assertThat(ErrorMessageMapper.toUserMessage(badUrl)).contains("链接格式不正确")

        val genericIo = IOException("stream was reset")
        assertThat(ErrorMessageMapper.toUserMessage(genericIo)).contains("网络通信异常")
    }

    @Test
    fun `preserves friendly chinese business error messages`() {
        val business = IllegalStateException("读取歌单失败 (code=400)，如果是私密歌单请先登录 QQ 音乐")
        assertThat(ErrorMessageMapper.toUserMessage(business)).isEqualTo(business.message)
    }
}
