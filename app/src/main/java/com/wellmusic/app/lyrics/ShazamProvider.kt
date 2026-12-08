package com.wellmusic.app.lyrics

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

class ShazamProvider {
    suspend fun search(query: String): List<LyricResult> = runCatching {
        val encoded = HtmlUtils.encodeUrlComponent(query)
        val searchUrl =
            "https://www.shazam.com/services/search/v4/en-US/US/web/search?term=$encoded&numResults=5&offset=0&types=songs"
        val raw = SimpleHttpClient.get(searchUrl) ?: return emptyList()
        val root = JSONObject(raw)
        val hits = root.optJSONObject("results")
            ?.optJSONObject("songs")
            ?.optJSONArray("hits")
            ?: return emptyList()

        val keys = mutableListOf<String>()
        for (i in 0 until hits.length()) {
            val key = hits.optJSONObject(i)
                ?.optJSONObject("track")
                ?.optString("key", "")
                ?.takeIf { it.isNotBlank() }
                ?: continue
            if (key !in keys) keys.add(key)
            if (keys.size >= 5) break
        }

        coroutineScope {
            keys.map { key -> async { fetchByTrackKey(key) } }
                .awaitAll()
                .filterNotNull()
        }
    }.getOrDefault(emptyList())

    private suspend fun fetchByTrackKey(trackKey: String): LyricResult? = runCatching {
        val raw = SimpleHttpClient.get("https://www.shazam.com/discovery/v5/en-US/US/web/-/track/$trackKey")
            ?: return null
        val root = JSONObject(raw)
        val title = root.optString("title", "").takeIf { it.isNotBlank() } ?: return null
        val artist = root.optString("subtitle", "").ifBlank { "Unknown" }
        val sections = root.optJSONArray("sections") ?: return null

        var linesArray: org.json.JSONArray? = null
        for (i in 0 until sections.length()) {
            val sec = sections.optJSONObject(i) ?: continue
            if (sec.optString("type") == "LYRICS") {
                linesArray = sec.optJSONArray("text")
                break
            }
        }
        val textArr = linesArray ?: return null
        val lines = buildList {
            for (i in 0 until textArr.length()) {
                add(textArr.optString(i, ""))
            }
        }
        val lyrics = lines.joinToString("\n").trim()
        if (lyrics.isBlank()) return null

        LyricResult(
            id = "shazam-$trackKey",
            title = title,
            artist = artist,
            source = LyricSource.SHAZAM,
            sourceUrl = "https://www.shazam.com/song/$trackKey",
            plainLyrics = lyrics,
        )
    }.getOrNull()
}
