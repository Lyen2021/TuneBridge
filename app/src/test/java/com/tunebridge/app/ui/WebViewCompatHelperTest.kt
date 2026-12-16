package com.tunebridge.app.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WebViewCompatHelperTest {

    @Test
    fun `parses chromium major version from package version and ua`() {
        assertThat(WebViewCompatHelper.parseChromiumMajorVersion("69.0.3497.100")).isEqualTo(69)
        assertThat(WebViewCompatHelper.parseChromiumMajorVersion("91.0.4472.114")).isEqualTo(91)
        assertThat(WebViewCompatHelper.parseChromiumMajorVersion("124.0.6367.82")).isEqualTo(124)
        assertThat(WebViewCompatHelper.parseChromiumMajorVersion(null)).isNull()

        val ua = "Mozilla/5.0 (Linux; Android 12; Pixel 6; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/91.0.4472.114 Mobile Safari/537.36"
        assertThat(WebViewCompatHelper.parseChromiumMajorFromUa(ua)).isEqualTo(91)
    }

    @Test
    fun `evaluates minimum supported chromium major threshold`() {
        assertThat(WebViewCompatHelper.isWebViewSupported(69)).isFalse()
        assertThat(WebViewCompatHelper.isWebViewSupported(91)).isFalse()
        assertThat(WebViewCompatHelper.isWebViewSupported(99)).isFalse()
        assertThat(WebViewCompatHelper.isWebViewSupported(100)).isTrue()
        assertThat(WebViewCompatHelper.isWebViewSupported(124)).isTrue()
        assertThat(WebViewCompatHelper.isWebViewSupported(null)).isTrue()
    }

    @Test
    fun `builds user agent matching real chromium version without spoofing 131`() {
        val desktop91 = WebViewCompatHelper.buildDesktopUserAgent(91)
        assertThat(desktop91).contains("Chrome/91.0.0.0")
        assertThat(desktop91).doesNotContain("Chrome/131")

        val defaultUa = "Mozilla/5.0 (Linux; Android 13; sdk_gphone64; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/103.0.5060.71 Mobile Safari/537.36"
        val mobile = WebViewCompatHelper.buildMobileUserAgent(defaultUa, 103)
        assertThat(mobile).contains("Chrome/103.0.5060.71")
        assertThat(mobile).doesNotContain("; wv")
        assertThat(mobile).doesNotContain("Chrome/131")
    }
}
