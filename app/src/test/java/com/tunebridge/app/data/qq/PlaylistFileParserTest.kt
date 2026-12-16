package com.tunebridge.app.data.qq

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlaylistFileParserTest {

    @Test
    fun `parse json array extracts tracks`() {
        val json = """
            [
              {"title": "晴天", "artist": "周杰伦", "album": "叶惠美", "interval": 269},
              {"title": "十年", "artists": ["陈奕迅"]}
            ]
        """.trimIndent()

        val tracks = PlaylistFileParser.parse(json, "liked.json")
        assertThat(tracks).hasSize(2)
        assertThat(tracks[0].title).isEqualTo("晴天")
        assertThat(tracks[0].durationMs).isEqualTo(269_000L)
        assertThat(tracks[1].artists).containsExactly("陈奕迅")
    }

    @Test
    fun `parse csv with chinese headers`() {
        val csv = """
            歌名,歌手,专辑
            稻香,周杰伦,魔杰座
            "孤勇者",陈奕迅,孤勇者
        """.trimIndent()

        val tracks = PlaylistFileParser.parse(csv, "songs.csv")
        assertThat(tracks).hasSize(2)
        assertThat(tracks[0].title).isEqualTo("稻香")
        assertThat(tracks[1].displayArtist).isEqualTo("陈奕迅")
    }

    @Test
    fun `parse plain text lines`() {
        val txt = """
            1. 告白气球 - 周杰伦
            2. 浮夸 - 陈奕迅
        """.trimIndent()

        val tracks = PlaylistFileParser.parse(txt, "list.txt")
        assertThat(tracks).hasSize(2)
        assertThat(tracks[0].title).isEqualTo("告白气球")
        assertThat(tracks[0].artists).containsExactly("周杰伦")
    }
}
