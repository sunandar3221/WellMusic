package com.wellmusic.app.lyrics

import org.json.JSONObject

class LyricsOvhProvider {
    suspend fun search(query: String): List<LyricResult> = runCatching {
        val parts = when {
            query.contains(" - ") -> query.split(" - ", limit = 2)
            query.contains(" – ") -> query.split(" – ", limit = 2)
            else -> return emptyList()
        }
        val artist = parts[0].trim()
        val title = parts[1].trim()
        if (artist.isBlank() || title.isBlank()) return emptyList()

        val url = "https://api.lyrics.ovh/v1/${HtmlUtils.encodeUrlComponent(artist)}/${HtmlUtils.encodeUrlComponent(title)}"
        val raw = SimpleHttpClient.get(url) ?: return emptyList()
        val json = JSONObject(raw)
        val lyrics = json.optString("lyrics", "").trim()
        if (lyrics.isBlank()) return emptyList()

        listOf(
            LyricResult(
                id = "ovh-${artist.hashCode()}-${title.hashCode()}",
                title = title,
                artist = artist,
                source = LyricSource.LYRICS_OVH,
                sourceUrl = "https://lyrics.ovh",
                plainLyrics = lyrics,
            ),
        )
    }.getOrDefault(emptyList())
}
