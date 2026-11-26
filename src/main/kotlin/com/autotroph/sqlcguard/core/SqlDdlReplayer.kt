package com.autotroph.sqlcguard.core

data class DdlReplayResult(
    val tables: Map<String, SqlTableState>,
    val views: Set<String>,
)

object SqlDdlReplayer {

    private val CREATE_VIEW_RE = Regex(
        """^CREATE\s+(?:OR\s+REPLACE\s+)?(?:MATERIALIZED\s+)?VIEW\s+(?:IF\s+NOT\s+EXISTS\s+)?(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?""",
        RegexOption.IGNORE_CASE,
    )

    private val CREATE_TABLE_RE = Regex(
        """^CREATE\s+(?:TEMP\s+|TEMPORARY\s+|UNLOGGED\s+)?TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?\s*\(""",
        RegexOption.IGNORE_CASE,
    )

    private val TABLE_PK_OR_UNIQUE_RE = Regex(
        """^(?:CONSTRAINT\s+["`]?\w+["`]?\s+)?(?:PRIMARY\s+KEY|UNIQUE)\s*\(([^)]+)\)""",
        RegexOption.IGNORE_CASE,
    )

    private val TABLE_NON_COL_RE = Regex(
        """^(?:CONSTRAINT|FOREIGN|CHECK|INDEX|KEY)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val COL_DEF_RE = Regex("""^["`]?(\w+)["`]?\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)
    private val UNIQUE_WORD_RE = Regex("""\bUNIQUE\b""", RegexOption.IGNORE_CASE)

    private val CREATE_UNIQUE_INDEX_RE = Regex(
        """^CREATE\s+UNIQUE\s+INDEX\s+(?:CONCURRENTLY\s+)?(?:IF\s+NOT\s+EXISTS\s+)?["`]?\w+["`]?\s+ON\s+(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?\s*(?:USING\s+\w+\s*)?\(([^)]+)\)""",
        RegexOption.IGNORE_CASE,
    )

    private val WHERE_WORD_RE = Regex("""\bWHERE\b""", RegexOption.IGNORE_CASE)

    private val ALTER_RENAME_TABLE_RE = Regex(
        """^ALTER\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?\s+RENAME\s+TO\s+["`]?(\w+)["`]?""",
        RegexOption.IGNORE_CASE,
    )

    private val ALTER_RENAME_COL_RE = Regex(
        """^ALTER\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?\s+RENAME\s+COLUMN\s+["`]?(\w+)["`]?\s+TO\s+["`]?(\w+)["`]?""",
        RegexOption.IGNORE_CASE,
    )

    private val ALTER_ADD_RE = Regex(
        """^ALTER\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?\s+ADD\s+(?:COLUMN\s+)?(?:IF\s+NOT\s+EXISTS\s+)?(.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val ALTER_DROP_COL_RE = Regex(
        """^ALTER\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?\s+DROP\s+(?:COLUMN\s+)?(?:IF\s+EXISTS\s+)?["`]?(\w+)["`]?""",
        RegexOption.IGNORE_CASE,
    )

    private val DROP_TABLE_RE = Regex(
        """^DROP\s+TABLE\s+(?:IF\s+EXISTS\s+)?(?:["`]?\w+["`]?\.)?["`]?(\w+)["`]?""",
        RegexOption.IGNORE_CASE,
    )

    private fun parseColumnList(raw: String): Set<String> =
        raw.split(',')
            .mapNotNull { part ->
                val tok = part.trim().trim('"', '`').split(Regex("\\s+")).firstOrNull()?.trim('"', '`')
                tok?.takeIf { it.isNotEmpty() }?.lowercase()
            }
            .toSet()

    fun replay(schemaFiles: Map<String, String>): DdlReplayResult {
        val tables = linkedMapOf<String, SqlTableState>()
        val views = linkedSetOf<String>()

        for (path in schemaFiles.keys.sorted()) {
            val raw = schemaFiles[path] ?: continue
            val clean = SqlcLexer.maskSqlCommentsOnly(raw)
            val stmts = clean.split(';').map { it.trim() }.filter { it.isNotEmpty() }

            for (stmt in stmts) {
                val mv = CREATE_VIEW_RE.find(stmt)
                if (mv != null) {
                    views.add(mv.groupValues[1].lowercase())
                    continue
                }

                val mc = CREATE_TABLE_RE.find(stmt)
                if (mc != null) {
                    val tname = mc.groupValues[1].lowercase()
                    val openParen = stmt.indexOf('(', mc.range.first)
                    if (openParen != -1) {
                        val (block, _) = SqlcLexer.extractBalancedParens(stmt, openParen)
                        val body = if (block.startsWith("(") && block.endsWith(")")) {
                            block.substring(1, block.length - 1)
                        } else {
                            block
                        }
                        val st = tables.getOrPut(tname) { SqlTableState(name = tname) }
                        for (item in SqlcLexer.splitTopLevel(body, ',')) {
                            val cl = item.trim()
                            if (cl.isEmpty()) continue
                            val mpk = TABLE_PK_OR_UNIQUE_RE.find(cl)
                            if (mpk != null) {
                                val cols = parseColumnList(mpk.groupValues[1])
                                if (cols.isNotEmpty()) st.uniqueSets.add(cols)
                                continue
                            }
                            if (TABLE_NON_COL_RE.containsMatchIn(cl)) continue
                            val mcol = COL_DEF_RE.find(cl)
                            if (mcol != null) {
                                val cname = mcol.groupValues[1].lowercase()
                                val rest = mcol.groupValues[2].uppercase()
                                st.columns.add(cname)
                                if (rest.contains("PRIMARY KEY") || UNIQUE_WORD_RE.containsMatchIn(rest)) {
                                    st.uniqueSets.add(setOf(cname))
                                }
                            }
                        }
                    }
                    continue
                }

                val mui = CREATE_UNIQUE_INDEX_RE.find(stmt)
                if (mui != null) {
                    val trailing = stmt.substring(mui.range.last + 1)
                    if (!WHERE_WORD_RE.containsMatchIn(trailing)) {
                        val tname = mui.groupValues[1].lowercase()
                        val st = tables[tname]
                        if (st != null) {
                            val cols = parseColumnList(mui.groupValues[2])
                            if (cols.isNotEmpty()) st.uniqueSets.add(cols)
                        }
                    }
                    continue
                }

                val mrt = ALTER_RENAME_TABLE_RE.find(stmt)
                if (mrt != null) {
                    val oldT = mrt.groupValues[1].lowercase()
                    val newT = mrt.groupValues[2].lowercase()
                    val prev = tables.remove(oldT)
                    if (prev != null) {
                        tables[newT] = prev.copy(name = newT)
                    }
                    continue
                }

                val mrc = ALTER_RENAME_COL_RE.find(stmt)
                if (mrc != null) {
                    val tname = mrc.groupValues[1].lowercase()
                    val oldC = mrc.groupValues[2].lowercase()
                    val newC = mrc.groupValues[3].lowercase()
                    val st = tables[tname]
                    if (st != null && st.columns.remove(oldC)) {
                        st.columns.add(newC)
                        val updated = st.uniqueSets.map { us ->
                            us.map { c -> if (c == oldC) newC else c }.toSet()
                        }
                        st.uniqueSets.clear()
                        st.uniqueSets.addAll(updated)
                    }
                    continue
                }

                val ma = ALTER_ADD_RE.find(stmt)
                if (ma != null) {
                    val tname = ma.groupValues[1].lowercase()
                    val restAdd = ma.groupValues[2].trim()
                    val st = tables.getOrPut(tname) { SqlTableState(name = tname) }
                    val muq = TABLE_PK_OR_UNIQUE_RE.find(restAdd)
                    if (muq != null) {
                        val cols = parseColumnList(muq.groupValues[1])
                        if (cols.isNotEmpty()) st.uniqueSets.add(cols)
                        continue
                    }
                    if (TABLE_NON_COL_RE.containsMatchIn(restAdd)) continue
                    val mcol = COL_DEF_RE.find(restAdd)
                    if (mcol != null) {
                        val cname = mcol.groupValues[1].lowercase()
                        val rest = mcol.groupValues[2].uppercase()
                        st.columns.add(cname)
                        if (rest.contains("PRIMARY KEY") || UNIQUE_WORD_RE.containsMatchIn(rest)) {
                            st.uniqueSets.add(setOf(cname))
                        }
                    }
                    continue
                }

                val md = ALTER_DROP_COL_RE.find(stmt)
                if (md != null) {
                    val tname = md.groupValues[1].lowercase()
                    val cname = md.groupValues[2].lowercase()
                    if (cname != "constraint") {
                        val st = tables[tname]
                        if (st != null) {
                            st.columns.remove(cname)
                            st.uniqueSets.removeAll { cname in it }
                        }
                    }
                    continue
                }

                val mdt = DROP_TABLE_RE.find(stmt)
                if (mdt != null) {
                    tables.remove(mdt.groupValues[1].lowercase())
                }
            }
        }

        return DdlReplayResult(tables = tables, views = views)
    }
}
