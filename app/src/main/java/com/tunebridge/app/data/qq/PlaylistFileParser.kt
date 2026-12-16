package com.tunebridge.app.data.qq

import com.tunebridge.app.domain.model.SourceOrigin
import com.tunebridge.app.domain.model.SourceTrack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.security.MessageDigest

/**
 * 本地歌单文件兜底解析器（支持 JSON / CSV / TXT）
 */
object PlaylistFileParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawContent: String, fileName: String = ""): List<SourceTrack> {
        val cleaned = rawContent.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return emptyList()

        val lowerName = fileName.lowercase()
        return when {
            lowerName.endsWith(".json") || cleaned.startsWith("[") || cleaned.startsWith("{") -> {
                parseJson(cleaned)
            }
            lowerName.endsWith(".csv") || looksLikeCsv(cleaned) -> {
                parseCsv(cleaned)
            }
            else -> {
                parsePlainText(cleaned)
            }
        }
    }

    private fun parseJson(content: String): List<SourceTrack> {
        val root = json.parseToJsonElement(content)
        val array: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> root["tracks"]?.jsonArray
                ?: root["songs"]?.jsonArray
                ?: root["songlist"]?.jsonArray
                ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }

        return array.mapIndexedNotNull { index, el ->
            val obj = el as? JsonObject ?: return@mapIndexedNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull
                ?: obj["name"]?.jsonPrimitive?.contentOrNull
                ?: obj["songname"]?.jsonPrimitive?.contentOrNull
                ?: return@mapIndexedNotNull null

            val artists = when {
                obj["artists"] is JsonArray -> obj["artists"]!!.jsonArray.mapNotNull {
                    it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank)
                }
                else -> {
                    val artistStr = obj["artist"]?.jsonPrimitive?.contentOrNull
                        ?: obj["singer"]?.jsonPrimitive?.contentOrNull
                        ?: ""
                    splitArtists(artistStr)
                }
            }

            val album = obj["album"]?.jsonPrimitive?.contentOrNull ?: ""
            val durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull
                ?: ((obj["interval"]?.jsonPrimitive?.longOrNull ?: 0L) * 1000L)
            val isrc = obj["isrc"]?.jsonPrimitive?.contentOrNull

            SourceTrack(
                sourceId = stableId(title, artists, index),
                title = title.trim(),
                artists = artists,
                album = album.trim(),
                durationMs = durationMs,
                isrc = isrc,
                sourceType = SourceOrigin.LOCAL_FILE
            )
        }
    }

    private fun parseCsv(content: String): List<SourceTrack> {
        val lines = content.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()

        val headerCols = splitCsvLine(lines.first()).map { it.lowercase().trim() }
        val hasHeader = headerCols.any {
            it.contains("title") || it.contains("song") || it.contains("歌名") || it.contains("name")
        }

        val titleIdx = if (hasHeader) {
            headerCols.indexOfFirst { it.contains("title") || it.contains("song") || it.contains("歌名") || it == "name" }
                .takeIf { it >= 0 } ?: 0
        } else 0
        val artistIdx = if (hasHeader) {
            headerCols.indexOfFirst { it.contains("artist") || it.contains("singer") || it.contains("歌手") }
                .takeIf { it >= 0 } ?: 1
        } else 1
        val albumIdx = if (hasHeader) {
            headerCols.indexOfFirst { it.contains("album") || it.contains("专辑") }
        } else 2

        val dataLines = if (hasHeader) lines.drop(1) else lines
        return dataLines.mapIndexedNotNull { index, line ->
            val cols = splitCsvLine(line)
            val title = cols.getOrNull(titleIdx)?.trim().orEmpty()
            if (title.isBlank()) return@mapIndexedNotNull null
            val artistRaw = cols.getOrNull(artistIdx)?.trim().orEmpty()
            val album = if (albumIdx >= 0) cols.getOrNull(albumIdx)?.trim().orEmpty() else ""
            val artists = splitArtists(artistRaw)

            SourceTrack(
                sourceId = stableId(title, artists, index),
                title = title,
                artists = artists,
                album = album,
                sourceType = SourceOrigin.LOCAL_FILE
            )
        }
    }

    private fun parsePlainText(content: String): List<SourceTrack> {
        return content.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapIndexedNotNull { index, line ->
                val cleanedLine = line.replace(Regex("""^\d+[\.\)、]\s*"""), "")
                val parts = cleanedLine.split(Regex("""\s+-\s+|\s+—\s+|\t"""), limit = 2)
                val (title, artistRaw) = if (parts.size == 2) {
                    parts[0].trim() to parts[1].trim()
                } else {
                    cleanedLine to ""
                }
                if (title.isBlank()) return@mapIndexedNotNull null
                val artists = splitArtists(artistRaw)
                SourceTrack(
                    sourceId = stableId(title, artists, index),
                    title = title,
                    artists = artists,
                    sourceType = SourceOrigin.LOCAL_FILE
                )
            }
    }

    private fun looksLikeCsv(content: String): Boolean {
        val firstLine = content.lineSequence().firstOrNull().orEmpty()
        return firstLine.contains(",") && content.lines().count { it.isNotBlank() } >= 1
    }

    private fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result += current.toString().trim()
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        result += current.toString().trim()
        return result
    }

    private fun splitArtists(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(Regex("""\s*(?:/|、|&|;|；)\s*"""))
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    private fun stableId(title: String, artists: List<String>, index: Int): String {
        val seed = "$title|${artists.joinToString(",")}|$index"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "file:$hex"
    }
}
