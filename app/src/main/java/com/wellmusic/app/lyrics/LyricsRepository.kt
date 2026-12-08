package com.wellmusic.app.lyrics

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

class LyricsRepository {
    private val lrcLibProvider = LrcLibProvider()
    private val shazamProvider = ShazamProvider()
    private val geniusProvider = GeniusProvider()
    private val lyricsOvhProvider = LyricsOvhProvider()
    private val cache = mutableMapOf<String, List<LyricResult>>()

    suspend fun search(query: String, source: LyricSource = LyricSource.ALL): List<LyricResult> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()

        val cacheKey = "${source.name}::$trimmed"
        cache[cacheKey]?.let { return it }

        val results = coroutineScope {
            when (source) {
                LyricSource.ALL -> listOf(
                    async { lrcLibProvider.search(trimmed) },
                    async { shazamProvider.search(trimmed) },
                    async { geniusProvider.search(trimmed) },
                    async { lyricsOvhProvider.search(trimmed) },
                ).awaitAll().flatten()

                LyricSource.LRCLIB -> lrcLibProvider.search(trimmed)
                LyricSource.SHAZAM -> shazamProvider.search(trimmed)
                LyricSource.GENIUS -> geniusProvider.search(trimmed)
                LyricSource.LYRICS_OVH -> lyricsOvhProvider.search(trimmed)
                LyricSource.LOCAL_LRC -> emptyList()
            }
        }

        val ranked = RelevanceScorer.rankAndFilter(trimmed, results)
        if (ranked.isNotEmpty()) {
            cache[cacheKey] = ranked
        }
        return ranked
    }
}
