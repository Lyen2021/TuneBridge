package com.tunebridge.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.tunebridge.app.domain.model.MatchCandidate
import com.tunebridge.app.domain.model.MatchConfidence
import com.tunebridge.app.domain.model.MigrationDirection
import com.tunebridge.app.domain.model.MigrationStatus
import com.tunebridge.app.domain.model.SourceOrigin
import com.tunebridge.app.domain.model.SourceTrack
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Entity(tableName = "migration_tracks")
data class MigrationTrackEntity(
    @PrimaryKey val sourceId: String,
    val direction: String,
    val title: String,
    val artistsJson: String,
    val album: String,
    val durationMs: Long,
    val isrc: String?,
    val sourceOrigin: String,
    val status: String,
    val confidence: String,
    val matchedTargetId: String?,
    val matchedTitle: String?,
    val matchedArtist: String?,
    val candidatesJson: String,
    val errorMessage: String?,
    val updatedAt: Long
) {
    fun toSourceTrack(): SourceTrack {
        val artists = runCatching { json.decodeFromString<List<String>>(artistsJson) }
            .getOrDefault(listOf(artistsJson))
        val origin = runCatching { SourceOrigin.valueOf(sourceOrigin) }
            .getOrDefault(SourceOrigin.QQ_COOKIE)
        return SourceTrack(
            sourceId = sourceId,
            title = title,
            artists = artists,
            album = album,
            durationMs = durationMs,
            isrc = isrc,
            sourceType = origin
        )
    }

    fun decodeCandidates(): List<MatchCandidate> {
        if (candidatesJson.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<MatchCandidate>>(candidatesJson) }
            .getOrDefault(emptyList())
    }

    fun migrationStatus(): MigrationStatus {
        return runCatching { MigrationStatus.valueOf(status) }.getOrDefault(MigrationStatus.PENDING)
    }

    fun migrationDirection(): MigrationDirection {
        return runCatching { MigrationDirection.valueOf(direction) }
            .getOrDefault(MigrationDirection.QQ_TO_APPLE)
    }

    fun matchConfidence(): MatchConfidence {
        return runCatching { MatchConfidence.valueOf(confidence) }.getOrDefault(MatchConfidence.NONE)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromSourceTrack(
            track: SourceTrack,
            direction: MigrationDirection
        ): MigrationTrackEntity {
            val scopedKey = "${direction.name}:${track.sourceId}"
            return MigrationTrackEntity(
                sourceId = scopedKey,
                direction = direction.name,
                title = track.title,
                artistsJson = json.encodeToString(track.artists),
                album = track.album,
                durationMs = track.durationMs,
                isrc = track.isrc,
                sourceOrigin = track.sourceType.name,
                status = MigrationStatus.PENDING.name,
                confidence = MatchConfidence.NONE.name,
                matchedTargetId = null,
                matchedTitle = null,
                matchedArtist = null,
                candidatesJson = "[]",
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
        }

        fun encodeCandidates(candidates: List<MatchCandidate>): String {
            return json.encodeToString(candidates)
        }
    }
}
