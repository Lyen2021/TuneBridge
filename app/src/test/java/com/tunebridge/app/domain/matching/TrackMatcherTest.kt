package com.tunebridge.app.domain.matching

import com.google.common.truth.Truth.assertThat
import com.tunebridge.app.domain.model.CatalogTrack
import com.tunebridge.app.domain.model.MatchConfidence
import com.tunebridge.app.domain.model.SourceTrack
import org.junit.Test

class TrackMatcherTest {

    private val matcher = TrackMatcher()

    @Test
    fun `isrc exact match returns HIGH confidence with score 1_0`() {
        val src = SourceTrack(
            sourceId = "qq:1",
            title = "七里香",
            artists = listOf("周杰伦"),
            isrc = "TWK970400101"
        )
        val cand = CatalogTrack(
            id = "1001",
            title = "Qi Li Xiang",
            artistName = "Jay Chou",
            isrc = "TWK970400101"
        )

        val eval = matcher.evaluate(src, listOf(cand))
        assertThat(eval.confidence).isEqualTo(MatchConfidence.HIGH)
        assertThat(eval.bestCandidate?.score).isEqualTo(1.0)
    }

    @Test
    fun `studio source penalizes live candidate so studio wins`() {
        val src = SourceTrack(
            sourceId = "qq:2",
            title = "富士山下",
            artists = listOf("陈奕迅"),
            durationMs = 259_000L
        )
        val liveCand = CatalogTrack(
            id = "2001",
            title = "富士山下 (Live)",
            artistName = "陈奕迅",
            durationMs = 260_000L
        )
        val studioCand = CatalogTrack(
            id = "2002",
            title = "富士山下",
            artistName = "Eason Chan",
            durationMs = 259_500L
        )

        val eval = matcher.evaluate(src, listOf(liveCand, studioCand))
        assertThat(eval.confidence).isEqualTo(MatchConfidence.HIGH)
        assertThat(eval.bestCandidate?.track?.id).isEqualTo("2002")
    }

    @Test
    fun `completely unrelated candidates return NONE`() {
        val src = SourceTrack(
            sourceId = "qq:3",
            title = "夜曲",
            artists = listOf("周杰伦")
        )
        val wrong = CatalogTrack(
            id = "3001",
            title = "Bohemian Rhapsody",
            artistName = "Queen"
        )

        val eval = matcher.evaluate(src, listOf(wrong))
        assertThat(eval.confidence).isEqualTo(MatchConfidence.NONE)
        assertThat(eval.bestCandidate).isNull()
    }
}
