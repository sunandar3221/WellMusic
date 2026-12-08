package com.wellmusic.app.lyrics

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class LyricSource(val displayName: String) {
    ALL("Semua"),
    LRCLIB("LRCLIB"),
    SHAZAM("Shazam"),
    GENIUS("Genius"),
    LYRICS_OVH("Lyrics.ovh"),
    LOCAL_LRC("LRC Lokal"),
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
    private val timestampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")

    fun parse(lrc: String?): List<SyncedLyricLine> {
        if (lrc.isNullOrBlank()) return emptyList()
        val result = mutableListOf<SyncedLyricLine>()
        for (rawLine in lrc.lines()) {
            val trimmed = rawLine.trim()
            val matches = timestampRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) continue
            val text = trimmed.replace(timestampRegex, "").trim().ifBlank { "♪" }
            for (match in matches) {
                val min = match.groupValues[1].toLongOrNull() ?: continue
                val sec = match.groupValues[2].toLongOrNull() ?: continue
                val fracStr = match.groupValues[3]
                val msPart = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                val timeMs = (min * 60_000L) + (sec * 1_000L) + msPart
                result.add(SyncedLyricLine(timeMs = timeMs, text = text))
            }
        }
        return result.sortedBy { it.timeMs }
    }

    fun stripTimestamps(lrc: String): String =
        lrc.lines()
            .joinToString("\n") { it.replace(timestampRegex, "").trim() }
            .trim()
}

object LocalLrcStorage {
    suspend fun save(context: Context, trackId: Long, content: String) = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "lrc")
        if (!dir.exists()) dir.mkdirs()
        File(dir, "$trackId.lrc").writeText(content, Charsets.UTF_8)
    }

    suspend fun load(context: Context, trackId: Long, title: String, artist: String): LyricResult? =
        withContext(Dispatchers.IO) {
            val file = File(context.filesDir, "lrc/$trackId.lrc")
            if (!file.exists()) return@withContext null
            val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: return@withContext null
            val hasSynced = LrcParser.parse(content).isNotEmpty()
            LyricResult(
                id = "local-$trackId",
                title = title,
                artist = artist,
                source = LyricSource.LOCAL_LRC,
                plainLyrics = LrcParser.stripTimestamps(content).ifBlank { content },
                syncedLyrics = if (hasSynced) content else null,
            )
        }
}
