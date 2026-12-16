package com.tunebridge.app.domain.matching

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextNormalizerTest {

    @Test
    fun `toSimplified converts common traditional characters`() {
        val result = TextNormalizer.toSimplified("晴天 - 周杰倫 (現場版)")
        assertThat(result).isEqualTo("晴天 - 周杰伦 (现场版)")
    }

    @Test
    fun `normalizeTitle extracts version tags and strips brackets`() {
        val norm = TextNormalizer.normalizeTitle("稻香 (Live) feat. 某人")
        assertThat(norm.core).isEqualTo("稻香")
        assertThat(norm.versionTags).contains(TextNormalizer.VersionTag.LIVE)
    }

    @Test
    fun `normalizeArtists maps English alias to Chinese canonical name`() {
        val artists = TextNormalizer.normalizeArtists(listOf("Jay Chou / 周杰倫"))
        assertThat(artists).containsExactly("周杰伦")
    }
}
