package com.tunebridge.app.data.qq

import com.tunebridge.app.domain.model.CatalogTrack
import com.tunebridge.app.domain.model.QqCredentials
import com.tunebridge.app.domain.model.SourceOrigin
import com.tunebridge.app.domain.model.SourceTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class QqAuthExpiredException(message: String) : IllegalStateException(message)

data class QqTargetPlaylist(
    val dirId: Int,
    val dissId: String?,
    val name: String
)

class QqMusicClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * 通过登录后提取的 QQ 音乐 Cookie 获取「我喜欢」歌单全部曲目
     */
    suspend fun fetchLikedPlaylist(credentials: QqCredentials): Result<List<SourceTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(credentials.isValid) { "QQ音乐登录态无效，请重新扫码登录" }
                val likedDissId = findLikedPlaylistId(credentials)
                fetchPlaylistByDissId(
                    dissId = likedDissId,
                    cookieHeader = credentials.cookieHeader,
                    origin = SourceOrigin.QQ_COOKIE
                )
            }
        }

    /**
     * 通过分享链接、混合分享文案或纯数字歌单 ID 解析公开歌单
     */
    suspend fun fetchFromShareUrl(
        shareUrl: String,
        cookieHeader: String = ""
    ): Result<List<SourceTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = preprocessShareInput(shareUrl)
            // 已直接包含歌单 ID 时跳过多余页面跳转；短链再跟随重定向获取最终 URL
            val directDissId = extractDissId(normalizedUrl)
            val dissId = directDissId ?: run {
                val resolvedUrl = resolveRedirectUrl(normalizedUrl)
                extractDissId(resolvedUrl)
            } ?: error("未能从链接中识别歌单 ID，请确认输入了有效的 QQ 音乐歌单链接或纯数字歌单 ID")
            fetchPlaylistByDissId(
                dissId = dissId,
                cookieHeader = cookieHeader,
                origin = SourceOrigin.QQ_SHARE_LINK
            )
        }
    }

    /**
     * 在 QQ 音乐曲库中搜索歌曲（用于 Apple Music -> QQ 音乐）
     */
    suspend fun searchSongs(
        credentials: QqCredentials,
        query: String,
        limit: Int = 10
    ): List<CatalogTrack> = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 24)
                put("cv", 0)
            })
            put("req_0", buildJsonObject {
                put("method", "DoSearchForQQMusicDesktop")
                put("module", "music.search.SearchCgiService")
                put("param", buildJsonObject {
                    put("num_per_page", limit)
                    put("page_num", 1)
                    put("query", query)
                    put("search_type", 0)
                })
            })
        }.toString()

        val request = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("User-Agent", USER_AGENT)
            .header("Cookie", credentials.cookieHeader)
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        val body = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("QQ音乐搜索失败: HTTP ${resp.code}")
            resp.body?.string() ?: error("QQ音乐搜索返回空响应")
        }

        val root = json.parseToJsonElement(unwrapJsonp(body)).jsonObject
        val songList = root["req_0"]?.jsonObject
            ?.get("data")?.jsonObject
            ?.get("body")?.jsonObject
            ?.get("song")?.jsonObject
            ?.get("list")?.jsonArray
            ?: return@withContext emptyList()

        songList.mapNotNull { el ->
            val song = el.jsonObject
            val mid = song["mid"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val numId = song["id"]?.jsonPrimitive?.contentOrNull
            val title = song["title"]?.jsonPrimitive?.contentOrNull
                ?: song["name"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val artists = parseArtists(song).joinToString(" / ")
            val album = song["album"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val intervalSec = song["interval"]?.jsonPrimitive?.longOrNull ?: 0L

            CatalogTrack(
                id = mid,
                title = title,
                artistName = artists,
                albumName = album,
                durationMs = intervalSec * 1000L,
                numericId = numId
            )
        }
    }

    /**
     * 查找或创建 QQ 音乐目标歌单；若 createPlaylist 为 false 则写入「我喜欢」(dirid=201)
     */
    suspend fun ensureTargetPlaylist(
        credentials: QqCredentials,
        createPlaylist: Boolean,
        playlistName: String = DEFAULT_IMPORT_PLAYLIST_NAME
    ): QqTargetPlaylist = withContext(Dispatchers.IO) {
        require(credentials.isValid) { "QQ音乐登录态无效，请重新登录" }

        val profile = fetchProfileData(credentials)
        if (!createPlaylist) {
            val likedDissId = extractLikedDissId(profile)
            return@withContext QqTargetPlaylist(
                dirId = LIKED_DIR_ID,
                dissId = likedDissId,
                name = "我喜欢"
            )
        }

        // 先检查自建歌单中是否已存在同名歌单
        val myDissList = profile["mydiss"]?.jsonObject?.get("list")?.jsonArray ?: JsonArray(emptyList())
        for (item in myDissList) {
            val obj = item.jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title == playlistName) {
                val dirId = obj["dirid"]?.jsonPrimitive?.intOrNull
                val dissId = obj["dissid"]?.jsonPrimitive?.contentOrNull
                if (dirId != null) {
                    return@withContext QqTargetPlaylist(dirId = dirId, dissId = dissId, name = title)
                }
            }
        }

        // 不存在则新建歌单
        val gtk = calculateGtk(credentials.cookieHeader)
        val formBody = FormBody.Builder()
            .add("dir_name", playlistName)
            .add("formsender", "4")
            .add("utf8", "1")
            .add("g_tk", gtk.toString())
            .add("g_tk_new_20200303", gtk.toString())
            .add("loginUin", credentials.uin)
            .add("format", "json")
            .add("inCharset", "utf8")
            .add("outCharset", "utf-8")
            .build()

        val createReq = Request.Builder()
            .url("https://c.y.qq.com/splcloud/fcgi-bin/create_playlist.fcg?g_tk=$gtk")
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("User-Agent", USER_AGENT)
            .header("Cookie", credentials.cookieHeader)
            .post(formBody)
            .build()

        val respBody = httpClient.newCall(createReq).execute().use { resp ->
            if (!resp.isSuccessful) error("创建 QQ 音乐歌单失败: HTTP ${resp.code}")
            resp.body?.string() ?: error("创建歌单返回空响应")
        }

        val createdRoot = json.parseToJsonElement(unwrapJsonp(respBody)).jsonObject
        val code = createdRoot["code"]?.jsonPrimitive?.intOrNull ?: -1
        if (code == 1000) {
            throw QqAuthExpiredException("QQ音乐登录态已过期，请重新登录")
        }
        if (code != 0) {
            val msg = createdRoot["msg"]?.jsonPrimitive?.contentOrNull ?: "code=$code"
            error("创建 QQ 音乐歌单失败 ($msg)")
        }

        val newDirId = createdRoot["dirid"]?.jsonPrimitive?.intOrNull
            ?: createdRoot["data"]?.jsonObject?.get("dirid")?.jsonPrimitive?.intOrNull
            ?: error("创建歌单成功但未返回目录 ID")

        QqTargetPlaylist(dirId = newDirId, dissId = null, name = playlistName)
    }

    /**
     * 拉取目标 QQ 音乐歌单中已有的 songmid 集合，用于增量去重
     */
    suspend fun fetchExistingSongMids(
        credentials: QqCredentials,
        dissId: String?
    ): Set<String> = withContext(Dispatchers.IO) {
        if (dissId.isNullOrBlank()) return@withContext emptySet()
        runCatching {
            fetchPlaylistByDissId(
                dissId = dissId,
                cookieHeader = credentials.cookieHeader,
                origin = SourceOrigin.QQ_COOKIE
            ).map { it.sourceId.removePrefix("qq:") }.toSet()
        }.getOrDefault(emptySet())
    }

    /**
     * 批量将歌曲写入 QQ 音乐指定歌单或「我喜欢」(dirId=201)
     */
    suspend fun addSongsToPlaylist(
        credentials: QqCredentials,
        dirId: Int,
        songMids: List<String>
    ) = withContext(Dispatchers.IO) {
        if (songMids.isEmpty()) return@withContext
        require(credentials.isValid) { "QQ音乐登录态无效，请重新登录" }

        val gtk = calculateGtk(credentials.cookieHeader)
        for (chunk in songMids.chunked(20)) {
            val midList = chunk.joinToString(",")
            val typeList = chunk.joinToString(",") { "13" }
            val formBody = FormBody.Builder()
                .add("loginUin", credentials.uin)
                .add("hostUin", "0")
                .add("format", "json")
                .add("inCharset", "utf8")
                .add("outCharset", "utf-8")
                .add("notice", "0")
                .add("platform", "yqq.post")
                .add("needNewCode", "0")
                .add("uin", credentials.uin)
                .add("midlist", midList)
                .add("typelist", typeList)
                .add("dirid", dirId.toString())
                .add("addtype", "")
                .add("formsender", "4")
                .add("source", "153")
                .add("r2", "0")
                .add("r3", "1")
                .add("utf8", "1")
                .add("g_tk", gtk.toString())
                .add("g_tk_new_20200303", gtk.toString())
                .build()

            val request = Request.Builder()
                .url("https://c.y.qq.com/splcloud/fcgi-bin/fcg_music_add2songdir.fcg?g_tk=$gtk")
                .header("Referer", "https://y.qq.com/")
                .header("Origin", "https://y.qq.com")
                .header("User-Agent", USER_AGENT)
                .header("Cookie", credentials.cookieHeader)
                .post(formBody)
                .build()

            val respBody = httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) error("写入 QQ 音乐歌单失败: HTTP ${resp.code}")
                resp.body?.string() ?: error("写入 QQ 音乐返回空响应")
            }

            val root = json.parseToJsonElement(unwrapJsonp(respBody)).jsonObject
            val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
            if (code == 1000) {
                throw QqAuthExpiredException("QQ音乐登录态已过期，请重新登录")
            }
            if (code != 0) {
                val msg = root["msg"]?.jsonPrimitive?.contentOrNull ?: "code=$code"
                error("写入 QQ 音乐歌单失败 ($msg)")
            }
        }
    }

    private fun fetchProfileData(credentials: QqCredentials): JsonObject {
        val url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg" +
            "?format=json&inCharset=utf8&outCharset=utf-8&cid=205360838" +
            "&userid=${credentials.uin}&reqfrom=1"

        val request = Request.Builder()
            .url(url)
            .header("Referer", "https://y.qq.com/")
            .header("User-Agent", USER_AGENT)
            .header("Cookie", credentials.cookieHeader)
            .get()
            .build()

        val body = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("获取个人主页失败: HTTP ${resp.code}")
            resp.body?.string() ?: error("个人主页返回空响应")
        }

        val root = json.parseToJsonElement(unwrapJsonp(body)).jsonObject
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
        if (code != 0) {
            throw QqAuthExpiredException("QQ音乐登录态已过期或无权限 (code=$code)，请重新登录")
        }
        return root["data"]?.jsonObject ?: error("个人主页数据结构异常")
    }

    private fun findLikedPlaylistId(credentials: QqCredentials): String {
        val data = fetchProfileData(credentials)
        return extractLikedDissId(data)
            ?: error("未在账号下找到「我喜欢」歌单，请确认登录账号正确")
    }

    private fun extractLikedDissId(data: JsonObject): String? {
        val myMusic = data["mymusic"]?.jsonArray ?: JsonArray(emptyList())
        for (item in myMusic) {
            val obj = item.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull
            val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!id.isNullOrBlank() && (title.contains("喜欢") || obj["lay"]?.jsonPrimitive?.intOrNull == LIKED_DIR_ID)) {
                return id
            }
        }
        val myDiss = data["mydiss"]?.jsonObject?.get("list")?.jsonArray ?: JsonArray(emptyList())
        for (item in myDiss) {
            val obj = item.jsonObject
            val id = obj["dissid"]?.jsonPrimitive?.contentOrNull
            val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!id.isNullOrBlank() && title.contains("喜欢")) {
                return id
            }
        }
        return null
    }

    private fun fetchPlaylistByDissId(
        dissId: String,
        cookieHeader: String,
        origin: SourceOrigin
    ): List<SourceTrack> {
        val result = mutableListOf<SourceTrack>()
        var begin = 0
        val pageSize = 200
        var totalNum = Int.MAX_VALUE

        while (begin < totalNum) {
            val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg" +
                "?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$dissId" +
                "&format=json&inCharset=utf8&outCharset=utf-8&song_begin=$begin&song_num=$pageSize"

            val builder = Request.Builder()
                .url(url)
                .header("Referer", "https://y.qq.com/")
                .header("User-Agent", USER_AGENT)
            if (cookieHeader.isNotBlank()) {
                builder.header("Cookie", cookieHeader)
            }

            val body = httpClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) error("拉取歌单详情失败: HTTP ${resp.code}")
                resp.body?.string() ?: error("歌单详情返回空响应")
            }

            val root = json.parseToJsonElement(unwrapJsonp(body)).jsonObject
            val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
            if (code != 0) {
                error("读取歌单失败 (code=$code)，如果是私密歌单请先登录 QQ 音乐")
            }

            val cdlist = root["cdlist"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: error("歌单数据为空")
            totalNum = cdlist["total_song_num"]?.jsonPrimitive?.intOrNull
                ?: cdlist["songnum"]?.jsonPrimitive?.intOrNull
                ?: 0

            val songList = cdlist["songlist"]?.jsonArray ?: JsonArray(emptyList())
            if (songList.isEmpty()) break

            for (songEl in songList) {
                val song = songEl.jsonObject
                val mid = song["mid"]?.jsonPrimitive?.contentOrNull
                    ?: song["songmid"]?.jsonPrimitive?.contentOrNull
                    ?: song["id"]?.jsonPrimitive?.contentOrNull
                    ?: continue
                val title = song["title"]?.jsonPrimitive?.contentOrNull
                    ?: song["name"]?.jsonPrimitive?.contentOrNull
                    ?: song["songname"]?.jsonPrimitive?.contentOrNull
                    ?: continue

                val artists = parseArtists(song)
                val album = song["album"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                    ?: song["albumname"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                val intervalSec = song["interval"]?.jsonPrimitive?.longOrNull ?: 0L

                result += SourceTrack(
                    sourceId = "qq:$mid",
                    title = title,
                    artists = artists,
                    album = album,
                    durationMs = intervalSec * 1000L,
                    sourceType = origin
                )
            }

            begin += songList.size
            if (songList.size < pageSize) break
        }

        return result.distinctBy { it.sourceId }
    }

    private fun parseArtists(song: JsonObject): List<String> {
        val singerArray = song["singer"]?.jsonArray ?: return emptyList()
        return singerArray.mapNotNull { el ->
            el.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        }
    }

    private fun resolveRedirectUrl(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return httpClient.newCall(request).execute().use { resp ->
            resp.request.url.toString()
        }
    }

    /**
     * 预处理用户粘贴的分享输入：
     * 1. 若去除首尾空白后为纯数字歌单 ID（至少 5 位），自动构造标准 QQ 音乐歌单链接
     * 2. 若包含中文分享文案等混合内容，提取其中的首个 http/https URL
     * 3. 兼容用户手动输入省略协议头的 y.qq.com / c6.y.qq.com 链接
     */
    internal fun preprocessShareInput(rawInput: String): String {
        val trimmed = rawInput.trim()
        require(trimmed.isNotBlank()) { "请输入 QQ 音乐歌单分享链接或纯数字歌单 ID" }

        if (PURE_NUMERIC_ID_REGEX.matches(trimmed)) {
            return "https://y.qq.com/n/ryqq/playlist/$trimmed"
        }

        val httpMatch = FIRST_HTTP_URL_REGEX.find(trimmed)
        if (httpMatch != null) {
            return stripTrailingUrlPunctuation(httpMatch.value)
        }

        val bareQqMatch = BARE_QQ_URL_REGEX.find(trimmed)
        if (bareQqMatch != null) {
            return "https://${stripTrailingUrlPunctuation(bareQqMatch.value)}"
        }

        error("未识别到有效的歌单链接或纯数字歌单 ID，请粘贴完整分享链接后重试")
    }

    private fun stripTrailingUrlPunctuation(url: String): String {
        return url.trimEnd('.', ',', ';', ')', ']', '}', '\'', '"', '>', '!', '。', '，', '；', '）', '】', '》')
    }

    internal fun extractDissId(url: String): String? {
        val patterns = listOf(
            Regex("""playlist/(\d+)"""),
            Regex("""[?&]id=(\d+)"""),
            Regex("""[?&]disstid=(\d+)"""),
            Regex("""^(\d{5,})$""")
        )
        for (p in patterns) {
            val match = p.find(url)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    internal fun unwrapJsonp(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed
        val start = trimmed.indexOf('(')
        val end = trimmed.lastIndexOf(')')
        return if (start in 0 until end) {
            trimmed.substring(start + 1, end).trim()
        } else {
            trimmed
        }
    }

    internal fun calculateGtk(cookieHeader: String): Long {
        val cookieMap = cookieHeader.split(";")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else pair.substring(0, idx).trim() to pair.substring(idx + 1).trim()
            }
            .toMap()

        val key = cookieMap["qm_keyst"]
            ?: cookieMap["p_skey"]
            ?: cookieMap["skey"]
            ?: cookieMap["qqmusic_key"]
            ?: ""

        var hash = 5381L
        for (ch in key) {
            hash += (hash shl 5) + ch.code.toLong()
        }
        return hash and 0x7fffffffL
    }

    companion object {
        const val LIKED_DIR_ID = 201
        const val DEFAULT_IMPORT_PLAYLIST_NAME = "Apple Music 导入"
        private val PURE_NUMERIC_ID_REGEX = Regex("""^\d{5,}$""")
        private val FIRST_HTTP_URL_REGEX = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""")
        private val BARE_QQ_URL_REGEX = Regex("""(?:[A-Za-z0-9-]+\.)?y\.qq\.com/[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""")
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
    }
}
