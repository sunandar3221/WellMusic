package com.wellmusic.app.lyrics

object HtmlUtils {
    private val brRegex = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val blockEndRegex = Regex("</(p|div|li|h[1-6])>", RegexOption.IGNORE_CASE)
    private val tagRegex = Regex("<[^>]+>")
    private val numericEntityRegex = Regex("&#(\\d+);")
    private val hexEntityRegex = Regex("&#x([0-9a-fA-F]+);")
    private val multiNewlineRegex = Regex("\\n{3,}")

    fun htmlToPlainText(html: String): String {
        val withNewlines = html
            .replace(brRegex, "\n")
            .replace(blockEndRegex, "\n")
        val stripped = withNewlines.replace(tagRegex, "")
        return decodeEntities(stripped)
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .replace(multiNewlineRegex, "\n\n")
            .trim()
    }

    fun decodeEntities(text: String): String {
        var result = text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")

        result = numericEntityRegex.replace(result) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) code.toChar().toString() else match.value
        }
        result = hexEntityRegex.replace(result) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) code.toChar().toString() else match.value
        }
        return result
    }

    fun encodeUrlComponent(value: String): String {
        val bytes = value.encodeToByteArray()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 'a'.code..'z'.code ||
                c in 'A'.code..'Z'.code ||
                c in '0'.code..'9'.code ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            ) {
                sb.append(c.toChar())
            } else if (c == ' '.code) {
                sb.append("%20")
            } else {
                sb.append('%')
                sb.append(c.toString(16).uppercase().padStart(2, '0'))
            }
        }
        return sb.toString()
    }

    fun extractDivsByAttribute(html: String, attributeFragment: String): List<String> {
        val results = mutableListOf<String>()
        var searchFrom = 0
        while (true) {
            val attrIdx = html.indexOf(attributeFragment, startIndex = searchFrom, ignoreCase = true)
            if (attrIdx == -1) break

            val divStart = html.lastIndexOf("<div", startIndex = attrIdx, ignoreCase = true)
            if (divStart == -1) {
                searchFrom = attrIdx + attributeFragment.length
                continue
            }
            val tagClose = html.indexOf('>', startIndex = divStart)
            if (tagClose == -1) break

            var depth = 1
            var pos = tagClose + 1
            while (pos < html.length && depth > 0) {
                val nextOpen = html.indexOf("<div", startIndex = pos, ignoreCase = true)
                val nextClose = html.indexOf("</div>", startIndex = pos, ignoreCase = true)
                if (nextClose == -1) break

                if (nextOpen != -1 && nextOpen < nextClose) {
                    depth++
                    pos = nextOpen + 4
                } else {
                    depth--
                    if (depth == 0) {
                        val inner = html.substring(tagClose + 1, nextClose)
                        results.add(stripExcludeDivs(inner))
                        pos = nextClose + 6
                    } else {
                        pos = nextClose + 6
                    }
                }
            }
            searchFrom = pos.coerceAtLeast(attrIdx + attributeFragment.length)
        }
        return results
    }

    private fun stripExcludeDivs(html: String): String {
        var current = html
        while (true) {
            val idx = current.indexOf("data-exclude-from-selection=\"true\"", ignoreCase = true)
            if (idx == -1) break
            val divStart = current.lastIndexOf("<div", startIndex = idx, ignoreCase = true)
            if (divStart == -1) break
            val tagClose = current.indexOf('>', startIndex = divStart)
            if (tagClose == -1) break

            var depth = 1
            var pos = tagClose + 1
            var endIdx = -1
            while (pos < current.length && depth > 0) {
                val nextOpen = current.indexOf("<div", startIndex = pos, ignoreCase = true)
                val nextClose = current.indexOf("</div>", startIndex = pos, ignoreCase = true)
                if (nextClose == -1) break
                if (nextOpen != -1 && nextOpen < nextClose) {
                    depth++
                    pos = nextOpen + 4
                } else {
                    depth--
                    if (depth == 0) endIdx = nextClose + 6
                    pos = nextClose + 6
                }
            }
            if (endIdx == -1) break
            current = current.removeRange(divStart, endIdx)
        }
        return current
    }
}
