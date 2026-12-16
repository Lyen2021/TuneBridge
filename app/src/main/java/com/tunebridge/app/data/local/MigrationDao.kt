package com.tunebridge.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MigrationDao {

    @Query("SELECT * FROM migration_tracks WHERE direction = :direction ORDER BY updatedAt ASC")
    fun observeByDirection(direction: String): Flow<List<MigrationTrackEntity>>

    @Query("SELECT * FROM migration_tracks WHERE direction = :direction ORDER BY updatedAt ASC")
    suspend fun getAllByDirection(direction: String): List<MigrationTrackEntity>

    @Query("SELECT * FROM migration_tracks WHERE direction = :direction AND status IN ('PENDING', 'FAILED', 'MATCHING')")
    suspend fun getRunnableTracks(direction: String): List<MigrationTrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(tracks: List<MigrationTrackEntity>)

    @Query(
        """
        UPDATE migration_tracks
        SET status = :status,
            confidence = :confidence,
            matchedTargetId = :matchedTargetId,
            matchedTitle = :matchedTitle,
            matchedArtist = :matchedArtist,
            candidatesJson = :candidatesJson,
            errorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE sourceId = :sourceId
        """
    )
    suspend fun updateMatchResult(
        sourceId: String,
        status: String,
        confidence: String,
        matchedTargetId: String?,
        matchedTitle: String?,
        matchedArtist: String?,
        candidatesJson: String,
        errorMessage: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE migration_tracks SET status = 'PENDING', errorMessage = NULL WHERE direction = :direction AND status IN ('FAILED', 'NO_MATCH')")
    suspend fun resetFailedToPending(direction: String)

    @Query("DELETE FROM migration_tracks WHERE direction = :direction")
    suspend fun clearByDirection(direction: String)
}
