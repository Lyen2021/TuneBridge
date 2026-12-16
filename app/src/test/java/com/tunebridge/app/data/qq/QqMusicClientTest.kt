package com.tunebridge.app.data.qq

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class QqMusicClientTest {

    private val client = QqMusicClient()

    @Test
    fun `calculateGtk computes deterministic hash from qm_keyst`() {
        val cookie = "uin=123456; qm_keyst=Q_H_L_5abc123; p_skey=other"
        val gtk = client.calculateGtk(cookie)
        assertThat(gtk).isGreaterThan(0L)
        // 验证与标准 DJB2 变体一致
        var expected = 5381L
        for (ch in "Q_H_L_5abc123") {
            expected += (expected shl 5) + ch.code.toLong()
        }
        assertThat(gtk).isEqualTo(expected and 0x7fffffffL)
    }

    @Test
    fun `unwrapJsonp strips callback wrapper`() {
        val raw = "MusicJsonCallback({\"code\":0,\"msg\":\"ok\"})"
        assertThat(client.unwrapJsonp(raw)).isEqualTo("{\"code\":0,\"msg\":\"ok\"}")
    }

    @Test
    fun `extractDissId parses ryqq playlist url`() {
        val id = client.extractDissId("https://y.qq.com/n/ryqq/playlist/8812345678")
        assertThat(id).isEqualTo("8812345678")
    }

    @Test
    fun `preprocessShareInput extracts url from mixed chinese share text`() {
        val raw = "分享歌单《周杰伦精选集》 https://y.qq.com/n/ryqq/playlist/1234567890 @QQ音乐"
        val extracted = client.preprocessShareInput(raw)
        assertThat(extracted).isEqualTo("https://y.qq.com/n/ryqq/playlist/1234567890")
        assertThat(client.extractDissId(extracted)).isEqualTo("1234567890")
    }

    @Test
    fun `preprocessShareInput extracts short link with trailing punctuation`() {
        val raw = "快来听我的歌单（https://c6.y.qq.com/base/fcgi-bin/u?__=AbCd1234）来自@QQ音乐"
        val extracted = client.preprocessShareInput(raw)
        assertThat(extracted).isEqualTo("https://c6.y.qq.com/base/fcgi-bin/u?__=AbCd1234")
    }

    @Test
    fun `preprocessShareInput converts pure numeric playlist id to standard url`() {
        val extracted5 = client.preprocessShareInput("  12345  ")
        assertThat(extracted5).isEqualTo("https://y.qq.com/n/ryqq/playlist/12345")
        assertThat(client.extractDissId(extracted5)).isEqualTo("12345")

        val extracted10 = client.preprocessShareInput("8812345678")
        assertThat(extracted10).isEqualTo("https://y.qq.com/n/ryqq/playlist/8812345678")
    }

    @Test
    fun `preprocessShareInput accepts bare y_qq_com url without scheme`() {
        val extracted = client.preprocessShareInput("y.qq.com/n/ryqq/playlist/987654321")
        assertThat(extracted).isEqualTo("https://y.qq.com/n/ryqq/playlist/987654321")
    }

    @Test
    fun `preprocessShareInput rejects invalid text with chinese message`() {
        val err = assertThrows(IllegalStateException::class.java) {
            client.preprocessShareInput("随便输入的一段无效文字")
        }
        assertThat(err.message).contains("未识别")
    }
}
