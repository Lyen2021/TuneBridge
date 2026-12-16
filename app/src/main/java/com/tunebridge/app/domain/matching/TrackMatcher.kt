package com.tunebridge.app.domain.matching

import com.tunebridge.app.domain.model.CatalogTrack
import com.tunebridge.app.domain.model.MatchCandidate
import com.tunebridge.app.domain.model.MatchConfidence
import com.tunebridge.app.domain.model.MatchEvaluation
import com.tunebridge.app.domain.model.SourceTrack
import kotlin.math.abs

/**
 * 跨平台曲目智能评分与分级匹配器
 */
class TrackMatcher {

    fun evaluate(source: SourceTrack, candidates: List<CatalogTrack>): MatchEvaluation {
        if (candidates.isEmpty()) {
            return MatchEvaluation(
                confidence = MatchConfidence.NONE,
                bestCandidate = null,
                candidates = emptyList()
            )
        }

        val scored = candidates
            .map { candidate -> scoreCandidate(source, candidate) }
            .sortedByDescending { it.score }

        val best = scored.first()
        val sourceNormTitle = TextNormalizer.normalizeTitle(source.title)
        val bestNormTitle = TextNormalizer.normalizeTitle(best.track.title)
        val hasVersionMismatch = sourceNormTitle.versionTags != bestNormTitle.versionTags

        val confidence = when {
            best.score >= 0.96 -> MatchConfidence.HIGH
            best.score >= 0.84 && !hasVersionMismatch -> MatchConfidence.HIGH
            best.score >= 0.65 -> MatchConfidence.MEDIUM
            best.score >= 0.45 -> MatchConfidence.LOW
            else -> MatchConfidence.NONE
        }

        return MatchEvaluation(
            confidence = confidence,
            bestCandidate = if (confidence == MatchConfidence.NONE) null else best,
            candidates = scored.take(5)
        )
    }

    private fun scoreCandidate(source: SourceTrack, candidate: CatalogTrack): MatchCandidate {
        // 1. ISRC 精确命中
        if (!source.isrc.isNullOrBlank() &&
            !candidate.isrc.isNullOrBlank() &&
            source.isrc.equals(candidate.isrc, ignoreCase = true)
        ) {
            return MatchCandidate(
                track = candidate,
                score = 1.0,
                reason = "ISRC 精确匹配"
            )
        }

        val srcTitle = TextNormalizer.normalizeTitle(source.title)
        val dstTitle = TextNormalizer.normalizeTitle(candidate.title)
        val titleScore = maxOf(
            TextNormalizer.similarity(srcTitle.core, dstTitle.core),
            TextNormalizer.similarity(srcTitle.fullNormalized, dstTitle.fullNormalized)
        )

        val srcArtists = TextNormalizer.normalizeArtists(source.artists)
        val dstArtists = TextNormalizer.normalizeArtists(listOf(candidate.artistName))
        val artistScore = computeArtistScore(srcArtists, dstArtists)

        val durationScore = computeDurationScore(source.durationMs, candidate.durationMs)
        val albumScore = if (source.album.isNotBlank() && candidate.albumName.isNotBlank()) {
            TextNormalizer.similarity(
                TextNormalizer.normalizeBasic(source.album),
                TextNormalizer.normalizeBasic(candidate.albumName)
            )
        } else {
            0.5
        }

        // 版本冲突惩罚：例如原歌不是 Live/DJ/伴奏，但候选是 Live/DJ/伴奏
        val versionPenalty = when {
            srcTitle.versionTags == dstTitle.versionTags -> 0.0
            srcTitle.versionTags.isEmpty() && dstTitle.versionTags.isNotEmpty() -> 0.25
            else -> 0.15
        }

        val rawScore = (titleScore * 0.48) +
            (artistScore * 0.34) +
            (durationScore * 0.13) +
            (albumScore * 0.05) -
            versionPenalty

        val finalScore = rawScore.coerceIn(0.0, 0.99)
        val reasons = buildList {
            add("歌名 ${(titleScore * 100).toInt()}%")
            add("歌手 ${(artistScore * 100).toInt()}%")
            if (source.durationMs > 0 && candidate.durationMs > 0) {
                val diffSec = abs(source.durationMs - candidate.durationMs) / 1000
                add("时长差 ${diffSec}s")
            }
            if (versionPenalty > 0.0) {
                add("版本标签差异")
            }
        }

        return MatchCandidate(
            track = candidate,
            score = finalScore,
            reason = reasons.joinToString(" · ")
        )
    }

    private fun computeArtistScore(srcArtists: List<String>, dstArtists: List<String>): Double {
        if (srcArtists.isEmpty() || dstArtists.isEmpty()) return 0.0
        var bestSum = 0.0
        for (src in srcArtists) {
            val bestForOne = dstArtists.maxOf { dst ->
                when {
                    src == dst -> 1.0
                    src.contains(dst) || dst.contains(src) -> 0.90
                    else -> TextNormalizer.similarity(src, dst)
                }
            }
            bestSum += bestForOne
        }
        return (bestSum / srcArtists.size).coerceIn(0.0, 1.0)
    }

    private fun computeDurationScore(srcMs: Long, dstMs: Long): Double {
        if (srcMs <= 0L || dstMs <= 0L) return 0.6
        val diffMs = abs(srcMs - dstMs)
        return when {
            diffMs <= 2_500L -> 1.0
            diffMs <= 5_000L -> 0.85
            diffMs <= 10_000L -> 0.60
            diffMs <= 20_000L -> 0.25
            else -> 0.0
        }
    }
}
