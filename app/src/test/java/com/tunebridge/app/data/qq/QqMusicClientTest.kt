package com.tunebridge.app.data.qq

import com.google.common.truth.Truth.assertThat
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
}
