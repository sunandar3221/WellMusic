package com.wellmusic.app.lyrics

object RelevanceScorer {
    private val stopwords = setOf(
        "the", "a", "an", "and", "of", "to", "in", "on", "at", "by", "for", "with",
        "feat", "ft", "lyrics", "lirik", "song", "official", "video", "audio",
        "genius", "shazam", "translation", "translations", "indonesia", "english",
        "romanized", "romaji",
    )

    fun rankAndFilter(query: String, results: List<LyricResult>): List<LyricResult> {
        return results
            .filter { it.plainLyrics.isNotBlank() }
            .map { result -> result to scoreMatch(query, result) }
            .filter { (_, score) -> score > 0 }
            .sortedByDescending { (_, score) -> score }
            .map { (result, _) -> result }
            .distinctBy {
                "${it.source.name}-${normalize(it.title)}-${normalize(it.artist)}-${it.album?.lowercase().orEmpty()}"
            }
    }

    fun scoreMatch(query: String, result: LyricResult): Int {
        val normQuery = normalize(query)
        if (normQuery.isBlank()) return 0

        val normTitle = normalize(result.title)
        val normArtist = normalize(result.artist)
        val combined = "$normTitle $normArtist".trim()
        val combinedRev = "$normArtist $normTitle".trim()

        val rawTokens = normQuery.split(" ").filter { it.isNotBlank() }.distinct()
        val meaningfulTokens = rawTokens.filter { it.length >= 2 && it !in stopwords }
            .ifEmpty { rawTokens }

        val titleTokens = normTitle.split(" ").filter { it.isNotBlank() }.toSet()
        val allTokens = combined.split(" ").filter { it.isNotBlank() }.toSet()

        val matchedAll = meaningfulTokens.count { it in allTokens }
        val matchedTitle = meaningfulTokens.count { it in titleTokens }
        val exactSub = normTitle.contains(normQuery) || combined.contains(normQuery) || combinedRev.contains(normQuery)

        val hasMinimumMatch = when {
            exactSub -> true
            meaningfulTokens.size >= 2 -> matchedAll >= (meaningfulTokens.size + 1) / 2
            meaningfulTokens.size == 1 -> matchedAll == 1
            else -> false
        }
        if (!hasMinimumMatch) return 0

        var score = 0
        if (normTitle == normQuery) score += 100
        if (combined == normQuery || combinedRev == normQuery) score += 130
        if (normTitle.startsWith(normQuery) || normTitle.contains(normQuery)) score += 60
        if (meaningfulTokens.isNotEmpty()) {
            if (allTokens.containsAll(meaningfulTokens)) score += 50
            score += (matchedAll * 40) / meaningfulTokens.size
            score += (matchedTitle * 20) / meaningfulTokens.size
        }
        if (result.syncedLyrics != null) score += 15
        return score
    }

    fun normalize(text: String): String =
        text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
