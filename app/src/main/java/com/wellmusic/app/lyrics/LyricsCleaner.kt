package com.wellmusic.app.lyrics

object LyricsCleaner {
    private val bracketHeaderRegex = Regex("""^\s*\[[^\]]+]\s*$""")
    private val standaloneSectionRegex = Regex(
        """^\s*\(?\s*(?:repeat\s+)?(?:intro|verse|pre-?chorus|post-?chorus|chorus|chrous|refrain|bridge|outro|hook|interlude|instrumental|solo|break|coda)(?:\s+[a-z0-9]+(?:\s*[,&/]\s*[a-z0-9]+)*)?(?:\s*:\s*[^)]*)?\s*\)?\s*:?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val multiBlankLinesRegex = Regex("""\n{3,}""")

    fun clean(rawLyrics: String): String {
        val filtered = rawLyrics
            .replace("\r\n", "\n")
            .lines()
            .filterNot { line ->
                val trimmed = line.trim()
                trimmed.isNotEmpty() && (
                    bracketHeaderRegex.matches(trimmed) ||
                        standaloneSectionRegex.matches(trimmed)
                )
            }
            .joinToString("\n")
        return filtered
            .replace(multiBlankLinesRegex, "\n\n")
            .trim()
    }
}
