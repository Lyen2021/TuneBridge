package com.tunebridge.app.data.apple

import com.tunebridge.app.domain.model.AppleCredentials
import com.tunebridge.app.domain.model.ApplePlaylistSummary
import com.tunebridge.app.domain.model.CatalogTrack
import com.tunebridge.app.domain.model.SourceOrigin
import com.tunebridge.app.domain.model.SourceTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class AppleAuthExpiredException(message: String) : IllegalStateException(message)

class AppleMusicApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val emptyBody = ByteArray(0).toRequestBody(null)

    /**
     * 自动探测当前 Apple 账号所属地区 Storefront（如 cn, us, hk）
     */
    suspend fun detectStorefront(credentials: AppleCredentials): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val respText = executeWithRetry(credentials) {
                    baseRequest(credentials, "$AMP_API_BASE/v1/me/storefront")
                        .get()
                        .build()
                }
                val root = json.parseToJsonElement(respText).jsonObject
                val id = root["data"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("id")?.jsonPrimitive?.contentOrNull
                id?.lowercase() ?: credentials.storefront
            }
        }

    /**
     * 获取用户 Apple Music 资料库中的所有歌单（首位附带「资料库全部歌曲」快捷项）
     */
    suspend fun fetchLibraryPlaylists(credentials: AppleCredentials): Result<List<ApplePlaylistSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val playlists = mutableListOf(
                    ApplePlaylistSummary(
                        id = LIBRARY_ALL_ID,
                        name = "Apple Music 资料库全部歌曲",
                        isLibraryAll = true
                    )
                )
                var nextPath: String? = "/v1/me/library/playlists?limit=100"
                var pages = 0

                while (nextPath != null && pages < 20) {
                    pages++
                    val url = if (nextPath.startsWith("http")) nextPath else "$AMP_API_BASE$nextPath"
                    val respText = executeWithRetry(credentials) {
                        baseRequest(credentials, url).get().build()
                    }
                    val root = json.parseToJsonElement(respText).jsonObject
                    val data = root["data"]?.jsonArray ?: JsonArray(emptyList())
                    for (el in data) {
                        val obj = el.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
                        val name = obj["attributes"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                            ?.takeIf { it.isNotBlank() } ?: continue
                        playlists += ApplePlaylistSummary(id = id, name = name, isLibraryAll = false)
                    }
                    nextPath = root["next"]?.jsonPrimitive?.contentOrNull
                }
                playlists
            }
        }

    /**
     * 拉取 Apple Music 资料库全部歌曲（作为导入 QQ 音乐的数据源）
     */
    suspend fun fetchLibrarySongs(credentials: AppleCredentials): Result<List<SourceTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                fetchPagedAppleSourceTracks(
                    credentials = credentials,
                    initialPath = "/v1/me/library/songs?limit=100",
                    origin = SourceOrigin.APPLE_LIBRARY
                )
            }
        }

    /**
     * 拉取指定 Apple Music 歌单内的全部歌曲（作为导入 QQ 音乐的数据源）
     */
    suspend fun fetchPlaylistSongs(
        credentials: AppleCredentials,
        playlistId: String
    ): Result<List<SourceTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            if (playlistId == LIBRARY_ALL_ID) {
                fetchPagedAppleSourceTracks(
                    credentials = credentials,
                    initialPath = "/v1/me/library/songs?limit=100",
                    origin = SourceOrigin.APPLE_LIBRARY
                )
            } else {
                fetchPagedAppleSourceTracks(
                    credentials = credentials,
                    initialPath = "/v1/me/library/playlists/$playlistId/tracks?limit=100",
                    origin = SourceOrigin.APPLE_PLAYLIST
                )
            }
        }
    }

    private suspend fun fetchPagedAppleSourceTracks(
        credentials: AppleCredentials,
        initialPath: String,
        origin: SourceOrigin
    ): List<SourceTrack> {
        val result = mutableListOf<SourceTrack>()
        var nextPath: String? = initialPath
        var pages = 0

        while (nextPath != null && pages < 50) {
            pages++
            val url = if (nextPath.startsWith("http")) nextPath else "$AMP_API_BASE$nextPath"
            val respText = executeWithRetry(credentials) {
                baseRequest(credentials, url).get().build()
            }
            val root = json.parseToJsonElement(respText).jsonObject
            val data = root["data"]?.jsonArray ?: JsonArray(emptyList())
            for (el in data) {
                val track = parseAppleLibraryTrack(el.jsonObject, origin)
                if (track != null) result += track
            }
            nextPath = root["next"]?.jsonPrimitive?.contentOrNull
        }
        return result.distinctBy { it.sourceId }
    }

    private fun parseAppleLibraryTrack(obj: JsonObject, origin: SourceOrigin): SourceTrack? {
        val attrs = obj["attributes"]?.jsonObject ?: return null
        val title = attrs["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
        val artistName = attrs["artistName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val albumName = attrs["albumName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val durationMs = attrs["durationInMillis"]?.jsonPrimitive?.longOrNull ?: 0L
        val catalogId = attrs["playParams"]?.jsonObject?.get("catalogId")?.jsonPrimitive?.contentOrNull
        val rawId = catalogId ?: obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val isrc = attrs["isrc"]?.jsonPrimitive?.contentOrNull

        val artists = if (artistName.isBlank()) {
            emptyList()
        } else {
            artistName.split(Regex("""\s*(?:&|,|、|/|;)\s*"""))
                .map { it.trim() }
                .filter { it.isNotBlank() }
        }

        return SourceTrack(
            sourceId = "apple:$rawId",
            title = title,
            artists = artists,
            album = albumName,
            durationMs = durationMs,
            isrc = isrc,
            sourceType = origin
        )
    }

    /**
     * 拉取当前资料库已有曲目的 Catalog ID 集合，用于增量去重
     */
    suspend fun fetchLibraryCatalogIds(credentials: AppleCredentials): Set<String> =
        withContext(Dispatchers.IO) {
            val ids = mutableSetOf<String>()
            var nextPath: String? = "/v1/me/library/songs?limit=100"
            var pages = 0

            while (nextPath != null && pages < 50) {
                pages++
                val url = if (nextPath.startsWith("http")) nextPath else "$AMP_API_BASE$nextPath"
                val respText = executeWithRetry(credentials) {
                    baseRequest(credentials, url).get().build()
                }
                val root = json.parseToJsonElement(respText).jsonObject
                val data = root["data"]?.jsonArray ?: JsonArray(emptyList())
                for (el in data) {
                    val attrs = el.jsonObject["attributes"]?.jsonObject ?: continue
                    val playParams = attrs["playParams"]?.jsonObject ?: continue
                    val catalogId = playParams["catalogId"]?.jsonPrimitive?.contentOrNull
                    if (!catalogId.isNullOrBlank()) {
                        ids += catalogId
                    }
                }
                nextPath = root["next"]?.jsonPrimitive?.contentOrNull
            }
            ids
        }

    /**
     * 查找或创建目标歌单（默认：「QQ音乐我喜欢」）
     */
    suspend fun ensurePlaylist(
        credentials: AppleCredentials,
        playlistName: String = DEFAULT_PLAYLIST_NAME
    ): String = withContext(Dispatchers.IO) {
        var nextPath: String? = "/v1/me/library/playlists?limit=100"
        while (nextPath != null) {
            val url = if (nextPath.startsWith("http")) nextPath else "$AMP_API_BASE$nextPath"
            val respText = executeWithRetry(credentials) {
                baseRequest(credentials, url).get().build()
            }
            val root = json.parseToJsonElement(respText).jsonObject
            val data = root["data"]?.jsonArray ?: JsonArray(emptyList())
            for (el in data) {
                val obj = el.jsonObject
                val name = obj["attributes"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                val id = obj["id"]?.jsonPrimitive?.contentOrNull
                if (name == playlistName && !id.isNullOrBlank()) {
                    return@withContext id
                }
            }
            nextPath = root["next"]?.jsonPrimitive?.contentOrNull
        }

        val payload = buildJsonObject {
            put("attributes", buildJsonObject {
                put("name", playlistName)
                put("description", "由 TuneBridge 从 QQ 音乐「我喜欢」自动迁移")
            })
        }.toString()

        val createResp = executeWithRetry(credentials) {
            baseRequest(credentials, "$AMP_API_BASE/v1/me/library/playlists")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
        }
        val createdRoot = json.parseToJsonElement(createResp).jsonObject
        createdRoot["data"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("id")?.jsonPrimitive?.contentOrNull
            ?: error("创建 Apple Music 歌单失败")
    }

    /**
     * 在当前账户 Storefront 目录搜索歌曲
     */
    suspend fun searchSongs(
        credentials: AppleCredentials,
        query: String,
        limit: Int = 10
    ): List<CatalogTrack> = withContext(Dispatchers.IO) {
        val url = "$AMP_API_BASE/v1/catalog/${credentials.storefront}/search".toHttpUrl()
            .newBuilder()
            .addQueryParameter("term", query)
            .addQueryParameter("types", "songs")
            .addQueryParameter("limit", limit.toString())
            .build()
            .toString()

        val respText = executeWithRetry(credentials) {
            baseRequest(credentials, url).get().build()
        }

        val root = json.parseToJsonElement(respText).jsonObject
        val songs = root["results"]?.jsonObject
            ?.get("songs")?.jsonObject
            ?.get("data")?.jsonArray
            ?: return@withContext emptyList()

        songs.mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val attrs = obj["attributes"]?.jsonObject ?: return@mapNotNull null
            val title = attrs["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val artist = attrs["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val album = attrs["albumName"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val durationMs = attrs["durationInMillis"]?.jsonPrimitive?.longOrNull ?: 0L
            val isrc = attrs["isrc"]?.jsonPrimitive?.contentOrNull
            val artwork = attrs["artwork"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                ?.replace("{w}", "160")?.replace("{h}", "160")
            val songUrl = attrs["url"]?.jsonPrimitive?.contentOrNull

            CatalogTrack(
                id = id,
                title = title,
                artistName = artist,
                albumName = album,
                durationMs = durationMs,
                isrc = isrc,
                artworkUrl = artwork,
                url = songUrl
            )
        }
    }

    /**
     * 将歌曲写入 Apple Music 资料库（Library）
     */
    suspend fun addSongToLibrary(
        credentials: AppleCredentials,
        catalogSongId: String
    ) = withContext(Dispatchers.IO) {
        val url = "$AMP_API_BASE/v1/me/library".toHttpUrl()
            .newBuilder()
            .addQueryParameter("ids[songs]", catalogSongId)
            .build()
            .toString()

        executeWithRetry(credentials) {
            baseRequest(credentials, url)
                .post(emptyBody)
                .build()
        }
    }

    /**
     * 批量将歌曲追加到指定 Apple Music 歌单
     */
    suspend fun addSongsToPlaylist(
        credentials: AppleCredentials,
        playlistId: String,
        catalogSongIds: List<String>
    ) = withContext(Dispatchers.IO) {
        if (catalogSongIds.isEmpty()) return@withContext
        for (chunk in catalogSongIds.chunked(25)) {
            val payload = buildJsonObject {
                put("data", buildJsonArray {
                    for (id in chunk) {
                        add(buildJsonObject {
                            put("id", id)
                            put("type", "songs")
                        })
                    }
                })
            }.toString()

            executeWithRetry(credentials) {
                baseRequest(credentials, "$AMP_API_BASE/v1/me/library/playlists/$playlistId/tracks")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            }
        }
    }

    private fun baseRequest(credentials: AppleCredentials, url: String): Request.Builder {
        val bearer = if (credentials.authorizationBearer.startsWith("Bearer ", ignoreCase = true)) {
            credentials.authorizationBearer
        } else {
            "Bearer ${credentials.authorizationBearer}"
        }
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", bearer)
            .header("Media-User-Token", credentials.mediaUserToken)
            .header("Origin", "https://music.apple.com")
            .header("Referer", "https://music.apple.com/")
            .header("User-Agent", USER_AGENT)
        if (credentials.cookieHeader.isNotBlank()) {
            builder.header("Cookie", credentials.cookieHeader)
        }
        return builder
    }

    private suspend fun executeWithRetry(
        credentials: AppleCredentials,
        maxRetries: Int = 3,
        requestFactory: () -> Request
    ): String {
        require(credentials.isValid) { "Apple Music 登录态无效，请重新登录" }
        var attempt = 0
        while (true) {
            attempt++
            val response = httpClient.newCall(requestFactory()).execute()
            response.use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                when {
                    resp.isSuccessful -> return bodyStr
                    resp.code == 401 || resp.code == 403 -> {
                        throw AppleAuthExpiredException("Apple Music 登录态已过期 (HTTP ${resp.code})，请重新登录")
                    }
                    resp.code == 429 || resp.code >= 500 -> {
                        if (attempt >= maxRetries) {
                            error("Apple Music 服务限流或异常 (HTTP ${resp.code})")
                        }
                        val retryAfterSec = resp.header("Retry-After")?.toLongOrNull() ?: (attempt * 2L)
                        delay(retryAfterSec.coerceAtMost(15L) * 1000L)
                    }
                    else -> {
                        error("Apple Music 请求失败 (HTTP ${resp.code}): ${bodyStr.take(200)}")
                    }
                }
            }
        }
    }

    companion object {
        const val AMP_API_BASE = "https://amp-api.music.apple.com"
        const val DEFAULT_PLAYLIST_NAME = "QQ音乐我喜欢"
        const val LIBRARY_ALL_ID = "__LIBRARY__"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
    }
}
