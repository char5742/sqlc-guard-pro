package com.autotroph.sqlcguard.core

object SqlcLexer {

    private val DOLLAR_TAG_RE = Regex("""\$(?:[A-Za-z_][A-Za-z0-9_]*)?\$""")

    fun isSqlFile(path: String): Boolean = path.lowercase().endsWith(".sql")

    fun isSqlcConfigFile(path: String): Boolean {
        val base = normalizePath(path).substringAfterLast('/').lowercase()
        return base == "sqlc.yaml" || base == "sqlc.yml" || base == "sqlc.json"
    }

    fun normalizePath(path: String): String {
        var norm = path.replace('\\', '/')
        while (norm.startsWith("./")) {
            norm = norm.removePrefix("./")
        }
        return norm.trim('/')
    }

    /**
     * Replaces SQL comments (-- and /* */) and string literal interiors ('...' and $tag$...$tag$)
     * with spaces while preserving exact length and newline offsets (1:1 mapping to original source).
     */
    fun maskSqlNonCode(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        val n = src.length
        while (i < n) {
            val ch = src[i]
            // Line comment --
            if (ch == '-' && i + 1 < n && src[i + 1] == '-') {
                out.append("  ")
                i += 2
                while (i < n && src[i] != '\n') {
                    out.append(if (src[i] == '\r') '\r' else ' ')
                    i++
                }
                continue
            }
            // Block comment /* ... */
            if (ch == '/' && i + 1 < n && src[i + 1] == '*') {
                out.append("  ")
                i += 2
                while (i < n) {
                    if (i + 1 < n && src[i] == '*' && src[i + 1] == '/') {
                        out.append("  ")
                        i += 2
                        break
                    }
                    val c = src[i]
                    out.append(if (c == '\n' || c == '\r') c else ' ')
                    i++
                }
                continue
            }
            // Single-quoted string literal '...' (SQL '' escape)
            if (ch == '\'') {
                out.append('\'')
                i++
                while (i < n) {
                    val c = src[i]
                    if (c == '\'' && i + 1 < n && src[i + 1] == '\'') {
                        out.append("  ")
                        i += 2
                        continue
                    }
                    if (c == '\'') {
                        out.append('\'')
                        i++
                        break
                    }
                    out.append(if (c == '\n' || c == '\r') c else ' ')
                    i++
                }
                continue
            }
            // PostgreSQL dollar-quoted string $$...$$ or $tag$...$tag$ (never $1 digits)
            if (ch == '$') {
                val dm = DOLLAR_TAG_RE.matchAt(src, i)
                if (dm != null) {
                    val tag = dm.value
                    repeat(tag.length) { out.append(' ') }
                    i += tag.length
                    val endIdx = src.indexOf(tag, i)
                    if (endIdx == -1) {
                        while (i < n) {
                            val c = src[i]
                            out.append(if (c == '\n' || c == '\r') c else ' ')
                            i++
                        }
                    } else {
                        while (i < endIdx) {
                            val c = src[i]
                            out.append(if (c == '\n' || c == '\r') c else ' ')
                            i++
                        }
                        repeat(tag.length) { out.append(' ') }
                        i += tag.length
                    }
                    continue
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }

    /**
     * Replaces -- and /* */ comments with spaces while keeping string literals intact (1:1 offsets).
     */
    fun maskSqlCommentsOnly(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        val n = src.length
        while (i < n) {
            val ch = src[i]
            if (ch == '\'') {
                out.append('\'')
                i++
                while (i < n) {
                    val c = src[i]
                    out.append(c)
                    if (c == '\'' && i + 1 < n && src[i + 1] == '\'') {
                        out.append('\'')
                        i += 2
                        continue
                    }
                    i++
                    if (c == '\'') break
                }
                continue
            }
            if (ch == '-' && i + 1 < n && src[i + 1] == '-') {
                out.append("  ")
                i += 2
                while (i < n && src[i] != '\n') {
                    out.append(if (src[i] == '\r') '\r' else ' ')
                    i++
                }
                continue
            }
            if (ch == '/' && i + 1 < n && src[i + 1] == '*') {
                out.append("  ")
                i += 2
                while (i < n) {
                    if (i + 1 < n && src[i] == '*' && src[i + 1] == '/') {
                        out.append("  ")
                        i += 2
                        break
                    }
                    val c = src[i]
                    out.append(if (c == '\n' || c == '\r') c else ' ')
                    i++
                }
                continue
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }

    /**
     * Extracts balanced parentheses block starting at [openIdx] (inclusive of delimiters).
     * Returns (blockText, exclusiveEndOffset).
     */
    fun extractBalancedParens(src: String, openIdx: Int): Pair<String, Int> {
        var depth = 0
        var i = openIdx
        val n = src.length
        var inQuote: Char? = null
        while (i < n) {
            val ch = src[i]
            if (inQuote != null) {
                if (ch == inQuote) {
                    if (i + 1 < n && src[i + 1] == inQuote) {
                        i += 2
                        continue
                    }
                    inQuote = null
                }
                i++
                continue
            }
            if (ch == '\'' || ch == '"' || ch == '`') {
                inQuote = ch
                i++
                continue
            }
            if (ch == '(') {
                depth++
            } else if (ch == ')') {
                depth--
                if (depth == 0) {
                    return src.substring(openIdx, i + 1) to (i + 1)
                }
            }
            i++
        }
        return src.substring(openIdx) to n
    }

    /**
     * Splits [expr] by [sep] at parenthesis nesting depth 0, preserving trimmed offsets relative to [baseOffset].
     */
    fun splitTopLevelWithOffsets(expr: String, baseOffset: Int = 0, sep: Char = ','): List<IndexedSegment> {
        val parts = mutableListOf<IndexedSegment>()
        var depth = 0
        var inQuote: Char? = null
        var segStart = 0
        var i = 0
        val n = expr.length

        fun emitSegment(rawStart: Int, rawEnd: Int) {
            var s = rawStart
            var e = rawEnd
            while (s < e && expr[s].isWhitespace()) s++
            while (e > s && expr[e - 1].isWhitespace()) e--
            if (s < e) {
                parts.add(IndexedSegment(expr.substring(s, e), baseOffset + s, baseOffset + e))
            }
        }

        while (i < n) {
            val ch = expr[i]
            if (inQuote != null) {
                if (ch == inQuote) {
                    if (i + 1 < n && expr[i + 1] == inQuote) {
                        i += 2
                        continue
                    }
                    inQuote = null
                }
                i++
                continue
            }
            if (ch == '\'' || ch == '"' || ch == '`') {
                inQuote = ch
                i++
                continue
            }
            when (ch) {
                '(' -> depth++
                ')' -> depth = maxOf(0, depth - 1)
            }
            if (ch == sep && depth == 0) {
                emitSegment(segStart, i)
                segStart = i + 1
            }
            i++
        }
        emitSegment(segStart, n)
        return parts
    }

    fun splitTopLevel(expr: String, sep: Char = ','): List<String> =
        splitTopLevelWithOffsets(expr, 0, sep).map { it.text }

    /**
     * Glob/directory path matcher for sqlc.yaml schema/queries entries.
     */
    fun pathMatchesSqlcEntry(filePath: String, entryPath: String): Boolean {
        val fp = normalizePath(filePath)
        val ep = normalizePath(entryPath)
        if (ep.isEmpty()) return false
        if ('*' in ep || '?' in ep) {
            return globMatches(fp, ep)
        }
        return fp == ep || fp.startsWith("$ep/")
    }

    fun globMatches(path: String, rawPattern: String): Boolean {
        val normPath = normalizePath(path)
        val pattern = normalizePath(rawPattern)
        val regex = buildString {
            append('^')
            var i = 0
            while (i < pattern.length) {
                val c = pattern[i]
                when {
                    c == '*' && i + 1 < pattern.length && pattern[i + 1] == '*' -> {
                        if (i + 2 < pattern.length && pattern[i + 2] == '/') {
                            append("(?:.*/)?")
                            i += 3
                        } else {
                            append(".*")
                            i += 2
                        }
                    }
                    c == '*' -> {
                        append("[^/]*")
                        i++
                    }
                    c == '?' -> {
                        append("[^/]")
                        i++
                    }
                    c in ".+()|^$[]{}\\" -> {
                        append('\\').append(c)
                        i++
                    }
                    else -> {
                        append(c)
                        i++
                    }
                }
            }
            append('$')
        }
        return Regex(regex).matches(normPath)
    }

    class LineIndex(private val src: String) {
        private val lineStarts: IntArray = buildLineStarts(src)

        private fun buildLineStarts(text: String): IntArray {
            val starts = mutableListOf(0)
            for (i in text.indices) {
                if (text[i] == '\n') {
                    starts.add(i + 1)
                }
            }
            return starts.toIntArray()
        }

        fun span(startOffset: Int, endOffset: Int): TextSpan {
            val safeStart = startOffset.coerceIn(0, maxOf(0, src.length - 1))
            val safeEnd = endOffset.coerceIn(minOf(safeStart + 1, src.length), src.length)
            val lineIdx = binarySearchLine(safeStart)
            val line = lineIdx + 1
            val column = (safeStart - lineStarts[lineIdx]) + 1
            return TextSpan(
                startOffset = safeStart,
                endOffset = safeEnd,
                line = line,
                column = column,
            )
        }

        private fun binarySearchLine(offset: Int): Int {
            var lo = 0
            var hi = lineStarts.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (lineStarts[mid] <= offset) {
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            return (lo - 1).coerceAtLeast(0)
        }
    }
}
