package com.autotroph.sqlcguard.core

object SqlcConfigParser {

    private val SECTION_START_RE = Regex("""^(?:sql|packages)\s*:""")
    private val KV_RE = Regex("""^([A-Za-z_][\w-]*)\s*:(.*)$""")

    fun parse(configPath: String, text: String): List<SqlcPackageConfig> {
        return if (configPath.lowercase().endsWith(".json")) {
            parseJsonConfig(configPath, text)
        } else {
            parseYamlConfig(configPath, text)
        }
    }

    private fun stripYamlScalar(raw: String): String {
        val v = raw.trim()
        if (v.isEmpty()) return ""
        if (v[0] == '"' || v[0] == '\'') {
            val q = v[0]
            val end = v.indexOf(q, 1)
            return if (end != -1) v.substring(1, end) else v.substring(1)
        }
        val hashIdx = v.indexOf(" #")
        return if (hashIdx != -1) v.substring(0, hashIdx).trim() else v
    }

    private fun parseYamlPathList(raw: String, lineStart: Int, lineEnd: Int): List<PathRef> {
        val v = raw.trim()
        if (v.startsWith("[") && v.endsWith("]")) {
            val inner = v.substring(1, v.length - 1)
            return inner.split(',')
                .map { stripYamlScalar(it) }
                .filter { it.isNotEmpty() }
                .map { PathRef(it, lineStart, lineEnd) }
        }
        val scalar = stripYamlScalar(v)
        return if (scalar.isNotEmpty()) listOf(PathRef(scalar, lineStart, lineEnd)) else emptyList()
    }

    private fun parseYamlConfig(configPath: String, text: String): List<SqlcPackageConfig> {
        val packages = mutableListOf<SqlcPackageConfig>()
        var inSqlSection = false
        var sqlIndent = -1
        var itemIndent = -1
        var current: SqlcPackageConfig? = null
        var activeListKey: String? = null
        var activeListIndent = -1

        var offset = 0
        val n = text.length
        while (offset < n) {
            val nl = text.indexOf('\n', offset)
            val lineEnd = if (nl == -1) n else nl
            val rawLine = text.substring(offset, lineEnd).trimEnd('\r')
            val lineStart = offset
            val safeEnd = maxOf(lineStart + 1, lineEnd)
            offset = if (nl == -1) n else nl + 1

            val stripped = rawLine.trim()
            if (stripped.isEmpty() || stripped.startsWith("#")) continue
            val indent = rawLine.indexOfFirst { it != ' ' }.let { if (it == -1) rawLine.length else it }
            val trimmedStart = lineStart + indent

            if (!inSqlSection) {
                if (SECTION_START_RE.containsMatchIn(stripped)) {
                    inSqlSection = true
                    sqlIndent = indent
                }
                continue
            }

            if (indent <= sqlIndent && !stripped.startsWith("-")) {
                inSqlSection = false
                current = null
                activeListKey = null
                continue
            }

            if (stripped.startsWith("- ") && (itemIndent == -1 || indent <= itemIndent)) {
                if (itemIndent == -1) itemIndent = indent
                val pkg = SqlcPackageConfig(
                    index = packages.size,
                    configFilePath = configPath,
                    entryStartOffset = trimmedStart,
                    entryEndOffset = safeEnd,
                )
                packages.add(pkg)
                current = pkg
                activeListKey = null
                val rest = stripped.substring(2).trim()
                if (rest.isNotEmpty()) {
                    val km = KV_RE.find(rest)
                    if (km != null) {
                        val k = km.groupValues[1]
                        val v = km.groupValues[2].trim()
                        when (k) {
                            "engine" -> {
                                val eng = stripYamlScalar(v).lowercase().ifEmpty { null }
                                packages[packages.lastIndex] = pkg.copy(
                                    engine = eng,
                                    engineStartOffset = trimmedStart,
                                    engineEndOffset = safeEnd,
                                )
                                current = packages.last()
                            }
                            "schema" -> {
                                if (v.isNotEmpty()) {
                                    pkg.schemaPaths.addAll(parseYamlPathList(v, trimmedStart, safeEnd))
                                } else {
                                    activeListKey = "schema"
                                    activeListIndent = indent
                                }
                            }
                            "queries" -> {
                                if (v.isNotEmpty()) {
                                    pkg.queryPaths.addAll(parseYamlPathList(v, trimmedStart, safeEnd))
                                } else {
                                    activeListKey = "queries"
                                    activeListIndent = indent
                                }
                            }
                        }
                    }
                }
                continue
            }

            val cur = current ?: continue

            if (activeListKey != null && stripped.startsWith("- ") && indent >= activeListIndent) {
                val scalar = stripYamlScalar(stripped.substring(2))
                if (scalar.isNotEmpty()) {
                    val ref = PathRef(scalar, trimmedStart, safeEnd)
                    if (activeListKey == "schema") cur.schemaPaths.add(ref)
                    else if (activeListKey == "queries") cur.queryPaths.add(ref)
                }
                continue
            }

            val km = KV_RE.find(stripped)
            if (km != null) {
                val k = km.groupValues[1]
                val v = km.groupValues[2].trim()
                activeListKey = null
                when {
                    k == "engine" && indent <= itemIndent + 4 -> {
                        val eng = stripYamlScalar(v).lowercase().ifEmpty { null }
                        val updated = cur.copy(
                            engine = eng,
                            engineStartOffset = trimmedStart,
                            engineEndOffset = safeEnd,
                        )
                        packages[packages.lastIndex] = updated
                        current = updated
                    }
                    k == "schema" && indent <= itemIndent + 4 -> {
                        if (v.isNotEmpty()) {
                            cur.schemaPaths.addAll(parseYamlPathList(v, trimmedStart, safeEnd))
                        } else {
                            activeListKey = "schema"
                            activeListIndent = indent
                        }
                    }
                    k == "queries" && indent <= itemIndent + 4 -> {
                        if (v.isNotEmpty()) {
                            cur.queryPaths.addAll(parseYamlPathList(v, trimmedStart, safeEnd))
                        } else {
                            activeListKey = "queries"
                            activeListIndent = indent
                        }
                    }
                    k == "package" && v.isNotEmpty() -> {
                        cur.packageName = stripYamlScalar(v).ifEmpty { cur.packageName }
                    }
                }
            }
        }
        return packages
    }

    // Minimal stdlib-only recursive-descent JSON parser for sqlc.json
    private fun parseJsonConfig(configPath: String, text: String): List<SqlcPackageConfig> {
        val root = runCatching { MiniJsonParser(text).parseValue() }.getOrNull() as? Map<*, *> ?: return emptyList()
        val entries = (root["sql"] as? List<*>) ?: (root["packages"] as? List<*>) ?: return emptyList()
        val result = mutableListOf<SqlcPackageConfig>()
        for ((idx, item) in entries.withIndex()) {
            val obj = item as? Map<*, *> ?: continue
            val eng = (obj["engine"] as? String)?.lowercase()?.ifEmpty { null }
            val schemaPaths = extractJsonPaths(obj["schema"], text)
            val queryPaths = extractJsonPaths(obj["queries"], text)
            var pkgName = obj["name"] as? String
            if (pkgName == null) {
                val gen = obj["gen"] as? Map<*, *>
                if (gen != null) {
                    for (gVal in gen.values) {
                        val gMap = gVal as? Map<*, *>
                        val p = gMap?.get("package") as? String
                        if (!p.isNullOrBlank()) {
                            pkgName = p
                            break
                        }
                    }
                }
            }
            val entryPos = text.indexOf("\"engine\"").takeIf { it >= 0 } ?: 0
            result.add(
                SqlcPackageConfig(
                    index = idx,
                    configFilePath = configPath,
                    entryStartOffset = entryPos,
                    entryEndOffset = minOf(text.length, entryPos + 8).coerceAtLeast(minOf(1, text.length)),
                    engine = eng,
                    engineStartOffset = entryPos,
                    engineEndOffset = minOf(text.length, entryPos + 8).coerceAtLeast(minOf(1, text.length)),
                    schemaPaths = schemaPaths.toMutableList(),
                    queryPaths = queryPaths.toMutableList(),
                    packageName = pkgName,
                )
            )
        }
        return result
    }

    private fun extractJsonPaths(value: Any?, rawText: String): List<PathRef> {
        fun locate(p: String): PathRef {
            val idx = rawText.indexOf("\"$p\"")
            return if (idx >= 0) PathRef(p, idx, idx + p.length + 2)
            else PathRef(p, 0, minOf(1, rawText.length))
        }
        return when (value) {
            is String -> if (value.isNotEmpty()) listOf(locate(value)) else emptyList()
            is List<*> -> value.filterIsInstance<String>().filter { it.isNotEmpty() }.map { locate(it) }
            else -> emptyList()
        }
    }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            val map = linkedMapOf<String, Any?>()
            pos++ // '{'
            skipWs()
            if (pos < src.length && src[pos] == '}') { pos++; return map }
            while (pos < src.length) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos < src.length && src[pos] == ':') pos++
                map[key] = parseValue()
                skipWs()
                if (pos < src.length && src[pos] == ',') { pos++; continue }
                if (pos < src.length && src[pos] == '}') { pos++; break }
                break
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            val list = mutableListOf<Any?>()
            pos++ // '['
            skipWs()
            if (pos < src.length && src[pos] == ']') { pos++; return list }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') { pos++; continue }
                if (pos < src.length && src[pos] == ']') { pos++; break }
                break
            }
            return list
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') break
                if (c == '\\' && pos < src.length) {
                    val esc = src[pos++]
                    when (esc) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseNumber(): String {
            val start = pos
            while (pos < src.length && src[pos] in "-+0123456789.eE") pos++
            return src.substring(start, pos)
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
