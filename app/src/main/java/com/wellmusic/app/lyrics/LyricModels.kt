package com.wellmusic.app.lyrics

enum class LyricSource(val displayName: String) {
    ALL("Semua"),
    LRCLIB("LRCLIB"),
    SHAZAM("Shazam"),
    GENIUS("Genius"),
    LYRICS_OVH("Lyrics.ovh"),
}

data class LyricResult(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val source: LyricSource,
    val sourceUrl: String? = null,
    val plainLyrics: String,
    val syncedLyrics: String? = null,
)

data class SyncedLyricLine(
    val timeMs: Long,
    val text: String,
)

object LrcParser {
    private val lineRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")

    fun parse(lrc: String?): List<SyncedLyricLine> {
        if (lrc.isNullOrBlank()) return emptyList()
        val result = mutableListOf<SyncedLyricLine>()
        for (rawLine in lrc.lines()) {
            val match = lineRegex.find(rawLine.trim()) ?: continue
            val min = match.groupValues[1].toLongOrNull() ?: continue
            val sec = match.groupValues[2].toLongOrNull() ?: continue
            val fracStr = match.groupValues[3]
            val msPart = when (fracStr.length) {
                1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                3 -> fracStr.toLongOrNull() ?: 0L
                else -> 0L
            }
            val text = match.groupValues[4].trim()
            val timeMs = (min * 60_000L) + (sec * 1_000L) + msPart
            result.add(SyncedLyricLine(timeMs = timeMs, text = text.ifBlank { "♪" }))
        }
        return result.sortedBy { it.timeMs }
    }
}
