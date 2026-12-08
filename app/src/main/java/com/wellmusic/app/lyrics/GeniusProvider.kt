package com.wellmusic.app.lyrics

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

class GeniusProvider {
    suspend fun search(query: String): List<LyricResult> = runCatching {
        val encoded = HtmlUtils.encodeUrlComponent(query)
        val raw = SimpleHttpClient.get("https://genius.com/api/search/multi?q=$encoded") ?: return emptyList()
        val root = JSONObject(raw)
        val sections = root.optJSONObject("response")?.optJSONArray("sections") ?: return emptyList()

        val songUrls = mutableListOf<Triple<String, String, String>>()
        val seenUrls = mutableSetOf<String>()

        for (i in 0 until sections.length()) {
            val secObj = sections.optJSONObject(i) ?: continue
            val secType = secObj.optString("type", "")
            if (secType != "song" && secType != "top_hit") continue
            val hits = secObj.optJSONArray("hits") ?: continue
            for (j in 0 until hits.length()) {
                val hitObj = hits.optJSONObject(j) ?: continue
                if (secType == "top_hit" && hitObj.optString("type") != "song") continue
                val result = hitObj.optJSONObject("result") ?: continue
                val url = result.optString("url", "").takeIf { it.isNotBlank() } ?: continue
                if (!seenUrls.add(url)) continue
                val title = result.optString("title", "Unknown")
                val artist = result.optJSONObject("primary_artist")?.optString("name", "Unknown") ?: "Unknown"
                songUrls.add(Triple(url, title, artist))
                if (songUrls.size >= 4) break
            }
            if (songUrls.size >= 4) break
        }

        coroutineScope {
            songUrls.map { (url, title, artist) ->
                async { fetchByUrl(url, title, artist) }
            }.awaitAll().filterNotNull()
        }
    }.getOrDefault(emptyList())

    private suspend fun fetchByUrl(
        url: String,
        fallbackTitle: String,
        fallbackArtist: String,
    ): LyricResult? = runCatching {
        val html = SimpleHttpClient.get(url) ?: return null
        val containers = HtmlUtils.extractDivsByAttribute(html, """data-lyrics-container="true"""")
            .map { HtmlUtils.htmlToPlainText(it) }
            .filter { it.isNotBlank() }

        val lyrics = LyricsCleaner.clean(containers.joinToString("\n\n"))
        if (lyrics.isBlank()) return null

        LyricResult(
            id = "genius-${url.hashCode()}",
            title = fallbackTitle,
            artist = fallbackArtist,
            source = LyricSource.GENIUS,
            sourceUrl = url,
            plainLyrics = lyrics,
        )
    }.getOrNull()
}
