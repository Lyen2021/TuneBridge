package com.tunebridge.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class MigrationDirection {
    QQ_TO_APPLE,
    APPLE_TO_QQ
}

/**
 * 源曲目模型（来自 QQ 音乐、Apple Music 或本地导入文件）
 */
@Serializable
data class SourceTrack(
    val sourceId: String,
    val title: String,
    val artists: List<String>,
    val album: String = "",
    val durationMs: Long = 0L,
    val isrc: String? = null,
    val sourceType: SourceOrigin = SourceOrigin.QQ_COOKIE
) {
    val displayArtist: String
        get() = artists.joinToString(" / ").ifBlank { "未知歌手" }
}

@Serializable
enum class SourceOrigin {
    QQ_COOKIE,
    QQ_SHARE_LINK,
    APPLE_LIBRARY,
    APPLE_PLAYLIST,
    LOCAL_FILE
}

/**
 * Apple Music 歌单摘要（供用户选择要导入到 QQ 音乐的歌单）
 */
@Serializable
data class ApplePlaylistSummary(
    val id: String,
    val name: String,
    val isLibraryAll: Boolean = false
)

/**
 * 目标平台曲库搜索返回的候选曲目（Apple Music 或 QQ 音乐通用）
 */
@Serializable
data class CatalogTrack(
    val id: String,
    val title: String,
    val artistName: String,
    val albumName: String = "",
    val durationMs: Long = 0L,
    val isrc: String? = null,
    val artworkUrl: String? = null,
    val url: String? = null,
    val numericId: String? = null
)

@Serializable
enum class MatchConfidence {
    HIGH,
    MEDIUM,
    LOW,
    NONE
}

@Serializable
data class MatchCandidate(
    val track: CatalogTrack,
    val score: Double,
    val reason: String
)

@Serializable
data class MatchEvaluation(
    val confidence: MatchConfidence,
    val bestCandidate: MatchCandidate?,
    val candidates: List<MatchCandidate>
)

@Serializable
enum class MigrationStatus {
    PENDING,
    MATCHING,
    NEEDS_REVIEW,
    IMPORTED,
    SKIPPED_DUPLICATE,
    FAILED,
    NO_MATCH
}

@Serializable
data class QqCredentials(
    val uin: String,
    val cookieHeader: String,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isValid: Boolean
        get() = uin.isNotBlank() && cookieHeader.isNotBlank()
}

@Serializable
data class AppleCredentials(
    val authorizationBearer: String,
    val mediaUserToken: String,
    val storefront: String = "cn",
    val cookieHeader: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isValid: Boolean
        get() = authorizationBearer.isNotBlank() && mediaUserToken.isNotBlank()
}
