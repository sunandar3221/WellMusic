package com.wellmusic.app.lyrics

import org.json.JSONArray

class LrcLibProvider {
    suspend fun search(query: String): List<LyricResult> = runCatching {
        val encoded = HtmlUtils.encodeUrlComponent(query)
        val raw = SimpleHttpClient.get("https://lrclib.net/api/search?q=$encoded") ?: return emptyList()
        val array = JSONArray(raw)
        val results = mutableListOf<LyricResult>()
        for (i in 0 until minOf(array.length(), 10)) {
            val item = array.optJSONObject(i) ?: continue
            val plain = item.optString("plainLyrics", "").trim()
            val synced = item.optString("syncedLyrics", "").trim().takeIf { it.isNotBlank() && it != "null" }
            if (plain.isBlank() && synced == null) continue
            val id = item.optLong("id", i.toLong())
            val title = item.optString("trackName", "").ifBlank { query }
            val artist = item.optString("artistName", "").ifBlank { "Unknown" }
            val album = item.optString("albumName", "").takeIf { it.isNotBlank() && it != "null" }
            results.add(
                LyricResult(
                    id = "lrclib-$id",
                    title = title,
                    artist = artist,
                    album = album,
                    source = LyricSource.LRCLIB,
                    sourceUrl = "https://lrclib.net",
                    plainLyrics = plain.ifBlank { stripLrcTimestamps(synced.orEmpty()) },
                    syncedLyrics = synced,
                ),
            )
        }
        results
    }.getOrDefault(emptyList())

    private fun stripLrcTimestamps(lrc: String): String =
        lrc.lines()
            .joinToString("\n") { it.replace(Regex("\\[\\d{1,2}:\\d{2}\\.\\d{1,3}]"), "").trim() }
            .trim()
}
