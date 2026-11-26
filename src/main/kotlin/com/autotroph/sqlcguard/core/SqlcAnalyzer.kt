package com.autotroph.sqlcguard.core

object SqlcAnalyzer {

    val VALID_SQLC_COMMANDS: Set<String> = setOf(
        ":one",
        ":many",
        ":exec",
        ":execrows",
        ":execresult",
        ":copyfrom",
        ":batchexec",
        ":batchone",
        ":batchmany",
    )

    private val EXEC_COMMANDS = setOf(":exec", ":execrows", ":execresult", ":batchexec")
    private val ROW_COMMANDS = setOf(":one", ":many", ":batchone", ":batchmany")
    private val ONE_COMMANDS = setOf(":one", ":batchone")
    private val VALID_ENGINES = setOf("postgresql", "postgres", "mysql", "sqlite")

    private val NAME_ANNOTATION_PREFIX_RE = Regex("""^--\s*name\s*:""", RegexOption.IGNORE_CASE)
    private val NAME_ANNOTATION_PARSE_RE = Regex("""^--\s*name\s*:\s*(\S+)(?:\s+(\S+))?""", RegexOption.IGNORE_CASE)
    private val VALID_QUERY_NAME_RE = Regex("""^[A-Za-z_][A-Za-z0-9_]*$""")
    private val PG_PARAM_RE = Regex("""(?:^|[^A-Za-z0-9_])\$(\d+)\b""")
    private val QMARK_PARAM_RE = Regex(
        """(?:=|!=|<>|<=?|>=?|\(|,|\bVALUES\b|\bLIMIT\b|\bOFFSET\b|\bLIKE\b|\bILIKE\b|\bAND\b|\bOR\b)\s*(\?)(?![|&])""",
        RegexOption.IGNORE_CASE,
    )
    private val SQLC_ARG_RE = Regex("""\bsqlc\.(?:arg|narg)\s*\(""", RegexOption.IGNORE_CASE)
    private val WITH_PREFIX_RE = Regex("""^WITH\s+(?:RECURSIVE\s+)?""", RegexOption.IGNORE_CASE)
    private val IDENT_START_RE = Regex("""["`]?([A-Za-z_]\w*)["`]?""")
    private val AS_CTE_RE = Regex("""AS\s+(?:(?:NOT\s+)?MATERIALIZED\s+)?""", RegexOption.IGNORE_CASE)
    private val VERB_RE = Regex("""^([A-Za-z]+)\b""")
    private val SELECT_PREFIX_RE = Regex(
        """^SELECT\s+(?:DISTINCT(?:\s+ON\s*\([^)]*\))?\s+|ALL\s+)?""",
        RegexOption.IGNORE_CASE,
    )
    private val STAR_PROJECTION_RE = Regex("""^(?:["`]?\w+["`]?\.)?\*$""")
    private val TABLE_REF_RE = Regex(
        """\b(?:FROM|JOIN|INTO|UPDATE)\s+(?:ONLY\s+)?(?:["`]?(\w+)["`]?\.)?["`]?([A-Za-z_]\w*)["`]?(?:\s+(?:AS\s+)?([A-Za-z_]\w*))?""",
        RegexOption.IGNORE_CASE,
    )
    private val INSERT_TARGET_RE = Regex(
        """\bINSERT\s+INTO\s+(?:["`]?\w+["`]?\.)?["`]?([A-Za-z_]\w*)["`]?""",
        RegexOption.IGNORE_CASE,
    )
    private val INSERT_COLS_RE = Regex(
        """\bINSERT\s+INTO\s+(?:["`]?\w+["`]?\.)?["`]?[A-Za-z_]\w*["`]?\s*\(([^)]+)\)""",
        RegexOption.IGNORE_CASE,
    )
    private val UPDATE_TARGET_RE = Regex(
        """^UPDATE\s+(?:ONLY\s+)?(?:["`]?\w+["`]?\.)?["`]?([A-Za-z_]\w*)["`]?""",
        RegexOption.IGNORE_CASE,
    )
    private val DELETE_TARGET_RE = Regex(
        """\bDELETE\s+FROM\s+(?:ONLY\s+)?(?:["`]?\w+["`]?\.)?["`]?([A-Za-z_]\w*)["`]?""",
        RegexOption.IGNORE_CASE,
    )
    private val QUALIFIED_COL_RE = Regex("""\b([A-Za-z_]\w*)\.([A-Za-z_]\w*)\b""")
    private val ASSIGN_LHS_RE = Regex("""^["`]?([A-Za-z_]\w*)["`]?\s*=""")
    private val TRAILING_AS_RE = Regex("""\s+AS\s+["`]?\w+["`]?\s*$""", RegexOption.IGNORE_CASE)
    private val BARE_IDENT_RE = Regex("""^["`]?([A-Za-z_]\w*)["`]?$""")
    private val WHERE_COL_RE = Regex(
        """(?<![.\w])([A-Za-z_]\w*)\s*(?:=|!=|<>|<=?|>=?|\bIN\b|\bIS\b|\bLIKE\b|\bILIKE\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val FIRST_FROM_TABLE_RE = Regex(
        """^\s*(?:ONLY\s+)?(?:["`]?\w+["`]?\.)?["`]?([A-Za-z_]\w*)["`]?""",
        RegexOption.IGNORE_CASE,
    )
    private val JOIN_TABLE_RE = Regex(
        """\bJOIN\s+(?:ONLY\s+)?(?:["`]?\w+["`]?\.)?["`]?([A-Za-z_]\w*)["`]?""",
        RegexOption.IGNORE_CASE,
    )
    private val LIMIT_1_RE = Regex("""\bLIMIT\s+1\b""", RegexOption.IGNORE_CASE)
    private val FETCH_1_RE = Regex("""\bFETCH\s+(?:FIRST|NEXT)\s+1\s+ROW""", RegexOption.IGNORE_CASE)
    private val EQ_PRED_RE = Regex(
        """^(?:["`]?([A-Za-z_]\w*)["`]?\.)?["`]?([A-Za-z_]\w*)["`]?\s*=\s*(?!NULL\b)(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val SQLC_MACRO_RE = Regex("""\bsqlc\.(?:arg|narg|slice|embed)\s*\([^)]*\)""", RegexOption.IGNORE_CASE)
    private val TYPE_CAST_RE = Regex("""::\s*[A-Za-z_][\w\[\]\s]*""")
    private val NAMED_PARAM_RE = Regex("""@[A-Za-z_]\w*""")

    private val SQL_KEYWORDS: Set<String> = setOf(
        "select", "from", "where", "and", "or", "not", "in", "is", "null", "true", "false",
        "as", "on", "using", "join", "inner", "left", "right", "full", "outer", "cross",
        "natural", "lateral", "group", "by", "order", "asc", "desc", "nulls", "first", "last",
        "limit", "offset", "fetch", "next", "row", "rows", "only", "having", "distinct",
        "all", "any", "some", "exists", "between", "like", "ilike", "similar", "to", "escape",
        "case", "when", "then", "else", "end", "cast", "insert", "into", "values", "default",
        "update", "set", "delete", "returning", "conflict", "do", "nothing", "excluded",
        "with", "recursive", "union", "intersect", "except", "for", "share", "nowait", "skip",
        "locked", "over", "partition", "filter", "within", "coalesce", "nullif", "greatest",
        "least", "count", "sum", "avg", "min", "max", "now", "current_timestamp", "current_date",
        "current_time", "interval", "epoch", "extract", "text", "int", "integer", "bigint",
        "smallint", "boolean", "bool", "uuid", "timestamp", "timestamptz", "date", "numeric",
        "decimal", "real", "float", "double", "precision", "json", "jsonb", "varchar", "char",
        "bytea", "serial", "bigserial", "array", "unnest", "generate_series", "sqlc",
    )

    private val NON_ALIAS_KEYWORDS: Set<String> = setOf(
        "where", "set", "on", "using", "join", "inner", "left", "right", "full", "outer",
        "cross", "natural", "group", "order", "limit", "offset", "having", "returning",
        "values", "union", "intersect", "except", "for", "and", "or", "as", "into", "select",
    )

    private val AGGREGATE_CALL_RE = Regex(
        """^(?:COALESCE\s*\(\s*)?(?:count|sum|avg|min|max|bool_and|bool_or|array_agg|json_agg|jsonb_agg|string_agg)\s*\(""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Runs deterministic cross-file SQLC001–SQLC008 diagnostics on a project file map.
     */
    fun analyze(rawFiles: Map<String, String>): List<SqlcDiagnostic> {
        val normFiles = linkedMapOf<String, String>()
        for ((k, v) in rawFiles) {
            normFiles[SqlcLexer.normalizePath(k)] = v
        }
        val lineIndices = normFiles.mapValues { SqlcLexer.LineIndex(it.value) }
        val diagnostics = mutableListOf<SqlcDiagnostic>()

        fun emit(filePath: String, rule: RuleId, startOffset: Int, endOffset: Int, message: String) {
            val idx = lineIndices[filePath] ?: return
            diagnostics.add(
                SqlcDiagnostic(
                    ruleId = rule,
                    severity = rule.defaultSeverity,
                    filePath = filePath,
                    span = idx.span(startOffset, endOffset),
                    message = message,
                )
            )
        }

        // 1. Parse sqlc.yaml / sqlc.yml / sqlc.json
        val configPaths = normFiles.keys.filter { SqlcLexer.isSqlcConfigFile(it) }.sorted()
        val packages = mutableListOf<SqlcPackageConfig>()
        for (cp in configPaths) {
            packages.addAll(SqlcConfigParser.parse(cp, normFiles[cp] ?: ""))
        }

        // 2. Extract query blocks from all .sql files
        val queryBlocksByFile = linkedMapOf<String, List<QueryBlock>>()
        for (p in normFiles.keys.sorted()) {
            if (SqlcLexer.isSqlFile(p)) {
                val blks = extractQueryBlocks(p, normFiles[p] ?: "")
                if (blks.isNotEmpty()) {
                    queryBlocksByFile[p] = blks
                }
            }
        }

        // 3. SQLC006: config validation & orphan query file detection
        val coveredQueryFiles = linkedSetOf<String>()
        if (packages.isNotEmpty()) {
            for (pkg in packages) {
                val cfgPath = pkg.configFilePath ?: continue
                if (pkg.engine == null || pkg.engine !in VALID_ENGINES) {
                    emit(
                        cfgPath,
                        RuleId.SQLC006_CONFIG_MISCONFIGURATION,
                        pkg.entryStartOffset,
                        pkg.entryEndOffset,
                        "sqlc package #${pkg.index + 1} is missing a valid 'engine' (expected postgresql, mysql, or sqlite).",
                    )
                }
                if (pkg.schemaPaths.isEmpty()) {
                    emit(
                        cfgPath,
                        RuleId.SQLC006_CONFIG_MISCONFIGURATION,
                        pkg.entryStartOffset,
                        pkg.entryEndOffset,
                        "sqlc package #${pkg.index + 1} is missing a 'schema' path entry.",
                    )
                }
                if (pkg.queryPaths.isEmpty()) {
                    emit(
                        cfgPath,
                        RuleId.SQLC006_CONFIG_MISCONFIGURATION,
                        pkg.entryStartOffset,
                        pkg.entryEndOffset,
                        "sqlc package #${pkg.index + 1} is missing a 'queries' path entry.",
                    )
                }
                for (sp in pkg.schemaPaths) {
                    if (normFiles.keys.none { SqlcLexer.pathMatchesSqlcEntry(it, sp.path) }) {
                        emit(
                            cfgPath,
                            RuleId.SQLC006_CONFIG_MISCONFIGURATION,
                            sp.startOffset,
                            sp.endOffset,
                            "sqlc schema path '${sp.path}' does not match any file or directory in the project.",
                        )
                    }
                }
                for (qp in pkg.queryPaths) {
                    val matched = normFiles.keys.filter { SqlcLexer.pathMatchesSqlcEntry(it, qp.path) }
                    if (matched.isEmpty()) {
                        emit(
                            cfgPath,
                            RuleId.SQLC006_CONFIG_MISCONFIGURATION,
                            qp.startOffset,
                            qp.endOffset,
                            "sqlc queries path '${qp.path}' does not match any file or directory in the project.",
                        )
                    }
                    coveredQueryFiles.addAll(matched)
                }
            }
            for ((qf, blks) in queryBlocksByFile) {
                if (qf !in coveredQueryFiles) {
                    val first = blks.first()
                    emit(
                        qf,
                        RuleId.SQLC006_CONFIG_MISCONFIGURATION,
                        first.headerStartOffset,
                        first.headerEndOffset,
                        "Query file '$qf' contains -- name: queries but is not covered by any sqlc.yaml 'queries' path.",
                    )
                }
            }
        } else {
            val defaultSchema = normFiles.keys
                .filter { SqlcLexer.isSqlFile(it) && it !in queryBlocksByFile }
                .map { PathRef(it, 0, 1) }
                .toMutableList()
            val defaultQueries = queryBlocksByFile.keys
                .map { PathRef(it, 0, 1) }
                .toMutableList()
            packages.add(
                SqlcPackageConfig(
                    index = 0,
                    configFilePath = null,
                    engine = "postgresql",
                    schemaPaths = defaultSchema,
                    queryPaths = defaultQueries,
                )
            )
        }

        // 4. Analyze each sqlc package independently
        for (pkg in packages) {
            val pkgSchemaFiles = linkedMapOf<String, String>()
            for ((fp, content) in normFiles) {
                if (SqlcLexer.isSqlFile(fp) && pkg.schemaPaths.any { SqlcLexer.pathMatchesSqlcEntry(fp, it.path) }) {
                    pkgSchemaFiles[fp] = content
                }
            }
            val pkgQueryFiles = queryBlocksByFile.keys
                .filter { fp -> pkg.queryPaths.any { SqlcLexer.pathMatchesSqlcEntry(fp, it.path) } }
                .sorted()

            val ddl = SqlDdlReplayer.replay(pkgSchemaFiles)
            val seenNames = linkedSetOf<String>()

            for (qf in pkgQueryFiles) {
                for (qb in queryBlocksByFile[qf].orEmpty()) {
                    checkQuery(
                        qb = qb,
                        engine = pkg.engine,
                        schemaTables = ddl.tables,
                        knownViews = ddl.views,
                        seenNames = seenNames,
                        emit = ::emit,
                    )
                }
            }
        }

        return diagnostics.sortedWith(
            compareBy<SqlcDiagnostic>({ it.filePath }, { it.span.startOffset }, { it.ruleId.code })
        )
    }

    fun extractQueryBlocks(filePath: String, rawSql: String): List<QueryBlock> {
        data class HeaderHit(val start: Int, val end: Int, val text: String)
        val headers = mutableListOf<HeaderHit>()
        var i = 0
        val n = rawSql.length
        while (i < n) {
            val ch = rawSql[i]
            if (ch == '\'') {
                i++
                while (i < n) {
                    if (rawSql[i] == '\'' && i + 1 < n && rawSql[i + 1] == '\'') {
                        i += 2
                        continue
                    }
                    if (rawSql[i] == '\'') {
                        i++
                        break
                    }
                    i++
                }
                continue
            }
            if (ch == '/' && i + 1 < n && rawSql[i + 1] == '*') {
                i += 2
                while (i + 1 < n && !(rawSql[i] == '*' && rawSql[i + 1] == '/')) {
                    i++
                }
                i += 2
                continue
            }
            if (ch == '-' && i + 1 < n && rawSql[i + 1] == '-') {
                val lineStart = i
                val nl = rawSql.indexOf('\n', i)
                val lineEnd = if (nl == -1) n else nl
                val lineText = rawSql.substring(lineStart, lineEnd).trim()
                if (NAME_ANNOTATION_PREFIX_RE.containsMatchIn(lineText)) {
                    headers.add(HeaderHit(lineStart, lineEnd, lineText))
                }
                i = if (nl == -1) n else nl + 1
                continue
            }
            i++
        }

        if (headers.isEmpty()) return emptyList()
        val maskedAll = SqlcLexer.maskSqlNonCode(rawSql)
        val blocks = mutableListOf<QueryBlock>()
        for (idx in headers.indices) {
            val h = headers[idx]
            val bodyStart = h.end
            val bodyEnd = if (idx + 1 < headers.size) headers[idx + 1].start else n
            val m = NAME_ANNOTATION_PARSE_RE.find(h.text)
            val qname = m?.groupValues?.getOrNull(1) ?: ""
            val cmd = m?.groupValues?.getOrNull(2) ?: ""
            blocks.add(
                QueryBlock(
                    filePath = filePath,
                    name = qname,
                    command = cmd,
                    rawHeader = h.text,
                    headerStartOffset = h.start,
                    headerEndOffset = maxOf(h.start + 1, h.end),
                    bodyStartOffset = bodyStart,
                    bodyCode = maskedAll.substring(bodyStart, bodyEnd),
                )
            )
        }
        return blocks
    }

    private fun checkQuery(
        qb: QueryBlock,
        engine: String?,
        schemaTables: Map<String, SqlTableState>,
        knownViews: Set<String>,
        seenNames: MutableSet<String>,
        emit: (String, RuleId, Int, Int, String) -> Unit,
    ) {
        // --- SQLC001: annotation validity + per-package duplicate name ---
        if (!VALID_QUERY_NAME_RE.matches(qb.name) || qb.command !in VALID_SQLC_COMMANDS) {
            emit(
                qb.filePath,
                RuleId.SQLC001_INVALID_OR_DUPLICATE_QUERY_ANNOTATION,
                qb.headerStartOffset,
                qb.headerEndOffset,
                "Invalid sqlc annotation '${qb.rawHeader}': command '${qb.command.ifEmpty { "<missing>" }}' must be one of ${VALID_SQLC_COMMANDS.sorted().joinToString(", ")}.",
            )
        } else {
            val key = qb.name.lowercase()
            if (!seenNames.add(key)) {
                emit(
                    qb.filePath,
                    RuleId.SQLC001_INVALID_OR_DUPLICATE_QUERY_ANNOTATION,
                    qb.headerStartOffset,
                    qb.headerEndOffset,
                    "Duplicate sqlc query name '${qb.name}' within the same sqlc.yaml package.",
                )
            }
        }

        val bodyRaw = qb.bodyCode
        val leadWs = bodyRaw.indexOfFirst { !it.isWhitespace() }
        if (leadWs == -1) return
        val code = bodyRaw.substring(leadWs)
        val codeBaseOffset = qb.bodyStartOffset + leadWs

        // --- SQLC002: positional parameter gaps, mixed placeholders, engine mismatch, sqlc.arg conflicts ---
        val pgMatches = PG_PARAM_RE.findAll(code).toList()
        val pgNums = pgMatches.mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()
        if (0 in pgNums) {
            val zeroM = pgMatches.first { it.groupValues[1] == "0" }
            val g1 = zeroM.groups[1]!!
            emit(
                qb.filePath,
                RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH,
                codeBaseOffset + g1.range.first - 1,
                codeBaseOffset + g1.range.last + 1,
                "Invalid positional parameter '\$0' in query '${qb.name}'; PostgreSQL parameters start at \$1.",
            )
        } else if (pgNums.isNotEmpty()) {
            val maxNum = pgNums.max()
            val missing = (1..maxNum).filter { it !in pgNums }
            if (missing.isNotEmpty()) {
                val maxM = pgMatches.first { it.groupValues[1].toIntOrNull() == maxNum }
                val g1 = maxM.groups[1]!!
                emit(
                    qb.filePath,
                    RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH,
                    codeBaseOffset + g1.range.first - 1,
                    codeBaseOffset + g1.range.last + 1,
                    "Positional parameter gap in query '${qb.name}': found \$$maxNum but missing ${missing.joinToString(", ") { "\$$it" }}.",
                )
            }
        }

        val qmarkMatches = QMARK_PARAM_RE.findAll(code).toList()
        val hasQmark = qmarkMatches.isNotEmpty()
        val sqlcArgMatch = SQLC_ARG_RE.find(code)
        val hasSqlcArg = sqlcArgMatch != null

        if (pgNums.isNotEmpty() && hasQmark) {
            val qg = qmarkMatches.first().groups[1]!!
            emit(
                qb.filePath,
                RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH,
                codeBaseOffset + qg.range.first,
                codeBaseOffset + qg.range.last + 1,
                "Query '${qb.name}' mixes PostgreSQL \$N placeholders with '?' placeholders.",
            )
        } else if (hasSqlcArg && (pgNums.isNotEmpty() || hasQmark)) {
            emit(
                qb.filePath,
                RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH,
                codeBaseOffset + sqlcArgMatch!!.range.first,
                codeBaseOffset + sqlcArgMatch.range.last + 1,
                "Query '${qb.name}' mixes sqlc.arg()/sqlc.narg() with raw positional placeholders.",
            )
        } else if (engine == "mysql" && pgNums.isNotEmpty()) {
            val firstPg = pgMatches.first().groups[1]!!
            emit(
                qb.filePath,
                RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH,
                codeBaseOffset + firstPg.range.first - 1,
                codeBaseOffset + firstPg.range.last + 1,
                "Query '${qb.name}' uses PostgreSQL \$N placeholders under engine 'mysql' (use '?').",
            )
        } else if ((engine == "postgresql" || engine == "postgres") && hasQmark) {
            val qg = qmarkMatches.first().groups[1]!!
            emit(
                qb.filePath,
                RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH,
                codeBaseOffset + qg.range.first,
                codeBaseOffset + qg.range.last + 1,
                "Query '${qb.name}' uses '?' placeholder under engine '$engine' (use \$1, \$2, ...).",
            )
        }

        // Strip leading CTEs while preserving exact offset into `code`
        val (mainStmt, mainRelOffset, cteNames) = stripLeadingCtesWithOffset(code)
        val mainBaseOffset = codeBaseOffset + mainRelOffset
        val verbMatch = VERB_RE.find(mainStmt)
        val topVerb = verbMatch?.groupValues?.get(1)?.uppercase() ?: ""
        val returningIdx = findTopLevelKeyword(mainStmt, "RETURNING")
        val hasReturning = returningIdx != -1

        // --- SQLC003: command vs return shape mismatch ---
        if (qb.command in EXEC_COMMANDS) {
            if (topVerb == "SELECT" || topVerb == "VALUES" || hasReturning) {
                val (sOff, eOff) = if (hasReturning) {
                    (mainBaseOffset + returningIdx) to (mainBaseOffset + returningIdx + 9)
                } else {
                    qb.headerStartOffset to qb.headerEndOffset
                }
                emit(
                    qb.filePath,
                    RuleId.SQLC003_COMMAND_RETURN_MISMATCH,
                    sOff,
                    eOff,
                    "Query '${qb.name}' is annotated '${qb.command}' but returns rows (${if (hasReturning) "RETURNING" else topVerb}). Use :one or :many instead.",
                )
            }
        } else if (qb.command in ROW_COMMANDS) {
            if (topVerb != "SELECT" && topVerb != "VALUES" && !hasReturning) {
                emit(
                    qb.filePath,
                    RuleId.SQLC003_COMMAND_RETURN_MISMATCH,
                    qb.headerStartOffset,
                    qb.headerEndOffset,
                    "Query '${qb.name}' is annotated '${qb.command}' but '$topVerb' statement has no SELECT or RETURNING clause.",
                )
            }
        }

        // --- SQLC004: SELECT * in :one/:many queries ---
        if (qb.command in ROW_COMMANDS && topVerb == "SELECT") {
            val selSeg = extractTopLevelSelectList(mainStmt)
            if (selSeg != null) {
                for (item in SqlcLexer.splitTopLevelWithOffsets(selSeg.text, mainBaseOffset + selSeg.startOffset, ',')) {
                    if (STAR_PROJECTION_RE.matches(item.text.trim())) {
                        emit(
                            qb.filePath,
                            RuleId.SQLC004_SELECT_STAR_FRAGILE_SCHEMA,
                            item.startOffset,
                            item.endOffset,
                            "Avoid 'SELECT ${item.text.trim()}' in ${qb.command} query '${qb.name}'; explicit column lists prevent fragile positional struct generation.",
                        )
                        break
                    }
                }
            }
        }

        // --- SQLC007: unsafe top-level UPDATE or DELETE without WHERE ---
        if (topVerb == "UPDATE" || topVerb == "DELETE") {
            if (findTopLevelKeyword(mainStmt, "WHERE") == -1) {
                val vEnd = verbMatch?.range?.last?.plus(1) ?: 6
                emit(
                    qb.filePath,
                    RuleId.SQLC007_UNSAFE_MUTATION_WITHOUT_WHERE,
                    mainBaseOffset,
                    mainBaseOffset + vEnd,
                    "Unsafe $topVerb statement in query '${qb.name}' is missing a WHERE clause (affects every row in table).",
                )
            }
        }

        // --- Table & alias resolution ---
        val aliasToTable = linkedMapOf<String, String>()
        data class TableRefHit(val name: String, val start: Int, val end: Int)
        val referencedTables = mutableListOf<TableRefHit>()

        for (tm in TABLE_REF_RE.findAll(code)) {
            val g2 = tm.groups[2] ?: continue
            val tailAfter = code.substring(g2.range.last + 1).trimStart()
            val matchedHead = tm.value.uppercase()
            if (tailAfter.startsWith("(") && (matchedHead.startsWith("FROM") || matchedHead.startsWith("JOIN"))) {
                continue
            }
            val tname = g2.value.lowercase()
            if (tname in SQL_KEYWORDS) continue
            referencedTables.add(TableRefHit(tname, codeBaseOffset + g2.range.first, codeBaseOffset + g2.range.last + 1))
            aliasToTable[tname] = tname
            val candAlias = tm.groups[3]?.value?.lowercase()
            if (candAlias != null && candAlias !in NON_ALIAS_KEYWORDS) {
                aliasToTable[candAlias] = tname
            }
        }

        // --- SQLC005: undefined table or column against replayed DDL ---
        if (schemaTables.isNotEmpty()) {
            for (ref in referencedTables) {
                if (ref.name !in schemaTables && ref.name !in cteNames && ref.name !in knownViews) {
                    emit(
                        qb.filePath,
                        RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                        ref.start,
                        ref.end,
                        "Table '${ref.name}' in query '${qb.name}' is not defined in replayed schema DDL migrations.",
                    )
                }
            }

            val cleanedForCols = maskSqlcMacrosAndCastsSameLength(code)
            val insertTarget = INSERT_TARGET_RE.find(code)?.groupValues?.get(1)?.lowercase()

            for (qcm in QUALIFIED_COL_RE.findAll(cleanedForCols)) {
                val qual = qcm.groupValues[1].lowercase()
                val colGroup = qcm.groups[2] ?: continue
                val col = colGroup.value.lowercase()
                if (qual in setOf("public", "pg_catalog", "information_schema", "sqlc")) continue
                if (qual == "excluded" && insertTarget != null && insertTarget in schemaTables) {
                    if (col !in schemaTables[insertTarget]!!.columns) {
                        emit(
                            qb.filePath,
                            RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                            codeBaseOffset + colGroup.range.first,
                            codeBaseOffset + colGroup.range.last + 1,
                            "Column 'EXCLUDED.$col' does not exist on table '$insertTarget' after DDL replay.",
                        )
                    }
                    continue
                }
                val targetTbl = aliasToTable[qual]
                if (targetTbl != null && targetTbl in schemaTables) {
                    if (col !in schemaTables[targetTbl]!!.columns) {
                        emit(
                            qb.filePath,
                            RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                            codeBaseOffset + colGroup.range.first,
                            codeBaseOffset + colGroup.range.last + 1,
                            "Column '$qual.$col' does not exist on table '$targetTbl' after replaying schema migrations.",
                        )
                    }
                }
            }

            // INSERT INTO tbl (c1, c2) column list
            if (insertTarget != null && insertTarget in schemaTables) {
                val mInsCols = INSERT_COLS_RE.find(code)
                if (mInsCols != null) {
                    val g1 = mInsCols.groups[1]!!
                    for (seg in SqlcLexer.splitTopLevelWithOffsets(g1.value, codeBaseOffset + g1.range.first, ',')) {
                        val cname = seg.text.trim('"', '`').lowercase()
                        if (cname.isNotEmpty() && cname !in schemaTables[insertTarget]!!.columns) {
                            emit(
                                qb.filePath,
                                RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                                seg.startOffset,
                                seg.endOffset,
                                "Column '$cname' in INSERT INTO $insertTarget does not exist after DDL replay.",
                            )
                        }
                    }
                }
            }

            // UPDATE tbl SET col = ...
            val mUpd = UPDATE_TARGET_RE.find(mainStmt)
            val updTbl = mUpd?.groupValues?.get(1)?.lowercase()
            if (updTbl != null && updTbl in schemaTables) {
                val setIdx = findTopLevelKeyword(mainStmt, "SET")
                if (setIdx != -1) {
                    val setRest = mainStmt.substring(setIdx + 3)
                    var endSet = setRest.length
                    for (kw in listOf("FROM", "WHERE", "RETURNING")) {
                        val kidx = findTopLevelKeyword(setRest, kw)
                        if (kidx != -1 && kidx < endSet) endSet = kidx
                    }
                    for (seg in SqlcLexer.splitTopLevelWithOffsets(
                        setRest.substring(0, endSet),
                        mainBaseOffset + setIdx + 3,
                        ',',
                    )) {
                        val am = ASSIGN_LHS_RE.find(seg.text)
                        if (am != null) {
                            val cname = am.groupValues[1].lowercase()
                            if (cname !in schemaTables[updTbl]!!.columns) {
                                emit(
                                    qb.filePath,
                                    RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                                    seg.startOffset,
                                    seg.startOffset + am.groupValues[1].length,
                                    "Column '$cname' in UPDATE $updTbl SET does not exist after DDL replay.",
                                )
                            }
                        }
                    }
                }
            }

            // Top-level SELECT unqualified columns
            val topFromTables = extractTopLevelFromTables(mainStmt)
            if (topVerb == "SELECT" && topFromTables.isNotEmpty() && topFromTables.all { it in schemaTables }) {
                val validCols = linkedSetOf<String>()
                for (t in topFromTables) {
                    validCols.addAll(schemaTables[t]!!.columns)
                }
                val selSeg = extractTopLevelSelectList(mainStmt)
                if (selSeg != null) {
                    for (seg in SqlcLexer.splitTopLevelWithOffsets(selSeg.text, mainBaseOffset + selSeg.startOffset, ',')) {
                        val expr = TRAILING_AS_RE.replace(seg.text.trim(), "").trim()
                        val mbare = BARE_IDENT_RE.find(expr)
                        if (mbare != null) {
                            val cname = mbare.groupValues[1].lowercase()
                            if (cname !in SQL_KEYWORDS && cname !in validCols) {
                                emit(
                                    qb.filePath,
                                    RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                                    seg.startOffset,
                                    seg.endOffset,
                                    "Column '$cname' in query '${qb.name}' does not exist in ${topFromTables.joinToString(", ")} after DDL replay.",
                                )
                            }
                        }
                    }
                }
                val whereSeg = extractTopLevelWhere(mainStmt)
                if (whereSeg != null) {
                    val wClean = maskSqlcMacrosAndCastsSameLength(whereSeg.text)
                    for (cm in WHERE_COL_RE.findAll(wClean)) {
                        val cg = cm.groups[1] ?: continue
                        val cname = cg.value.lowercase()
                        if (cname !in SQL_KEYWORDS && cname !in validCols) {
                            emit(
                                qb.filePath,
                                RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                                mainBaseOffset + whereSeg.startOffset + cg.range.first,
                                mainBaseOffset + whereSeg.startOffset + cg.range.last + 1,
                                "Column '$cname' in WHERE clause of '${qb.name}' does not exist in ${topFromTables.joinToString(", ")} after DDL replay.",
                            )
                        }
                    }
                }
            }

            // Top-level RETURNING bare columns
            if (hasReturning) {
                val semiIdx = mainStmt.indexOf(';', returningIdx + 9)
                val retEnd = if (semiIdx == -1) mainStmt.length else semiIdx
                val retClause = mainStmt.substring(returningIdx + 9, retEnd)
                val targetTbl = when (topVerb) {
                    "INSERT" -> insertTarget
                    "UPDATE" -> updTbl
                    "DELETE" -> DELETE_TARGET_RE.find(mainStmt)?.groupValues?.get(1)?.lowercase()
                    else -> null
                }
                if (targetTbl != null && targetTbl in schemaTables) {
                    for (seg in SqlcLexer.splitTopLevelWithOffsets(retClause, mainBaseOffset + returningIdx + 9, ',')) {
                        val expr = TRAILING_AS_RE.replace(seg.text.trim(), "").trim()
                        val mbare = BARE_IDENT_RE.find(expr)
                        if (mbare != null) {
                            val cname = mbare.groupValues[1].lowercase()
                            if (cname !in SQL_KEYWORDS && cname !in schemaTables[targetTbl]!!.columns) {
                                emit(
                                    qb.filePath,
                                    RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                                    seg.startOffset,
                                    seg.endOffset,
                                    "Column '$cname' in RETURNING does not exist on table '$targetTbl' after DDL replay.",
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- SQLC008: :one SELECT unbounded result check ---
        if (qb.command in ONE_COMMANDS && topVerb == "SELECT") {
            val topFromForOne = extractTopLevelFromTables(mainStmt)
            val hasUndefinedTopTable = schemaTables.isNotEmpty() && topFromForOne.any {
                it !in schemaTables && it !in cteNames && it !in knownViews
            }
            if (!hasUndefinedTopTable && !isBoundedSingleRowSelect(mainStmt, schemaTables, aliasToTable)) {
                emit(
                    qb.filePath,
                    RuleId.SQLC008_ONE_QUERY_UNBOUNDED_RESULT,
                    qb.headerStartOffset,
                    qb.headerEndOffset,
                    "Query '${qb.name}' is annotated '${qb.command}' without LIMIT 1, an ungrouped aggregate, or a PK/UNIQUE equality filter in WHERE.",
                )
            }
        }
    }

    private data class CteStripResult(
        val mainStmt: String,
        val mainRelOffset: Int,
        val cteNames: Set<String>,
    )

    private fun stripLeadingCtesWithOffset(sql: String): CteStripResult {
        val cteNames = linkedSetOf<String>()
        val mw = WITH_PREFIX_RE.find(sql) ?: return CteStripResult(sql, 0, cteNames)
        var pos = mw.range.last + 1
        val n = sql.length
        while (pos < n) {
            while (pos < n && sql[pos].isWhitespace()) pos++
            val mname = IDENT_START_RE.matchAt(sql, pos) ?: break
            cteNames.add(mname.groupValues[1].lowercase())
            pos = mname.range.last + 1
            while (pos < n && sql[pos].isWhitespace()) pos++
            if (pos < n && sql[pos] == '(') {
                pos = SqlcLexer.extractBalancedParens(sql, pos).second
                while (pos < n && sql[pos].isWhitespace()) pos++
            }
            val mas = AS_CTE_RE.matchAt(sql, pos) ?: break
            pos = mas.range.last + 1
            if (pos < n && sql[pos] == '(') {
                pos = SqlcLexer.extractBalancedParens(sql, pos).second
            }
            while (pos < n && sql[pos].isWhitespace()) pos++
            if (pos < n && sql[pos] == ',') {
                pos++
                continue
            }
            break
        }
        while (pos < n && sql[pos].isWhitespace()) pos++
        return CteStripResult(sql.substring(pos), pos, cteNames)
    }

    private fun findTopLevelKeyword(sql: String, keyword: String): Int {
        val pat = Regex("""\b$keyword\b""", RegexOption.IGNORE_CASE)
        var depth = 0
        var i = 0
        val n = sql.length
        while (i < n) {
            val ch = sql[i]
            if (ch == '(') { depth++; i++; continue }
            if (ch == ')') { depth = maxOf(0, depth - 1); i++; continue }
            if (depth == 0) {
                val m = pat.matchAt(sql, i)
                if (m != null && (i == 0 || !(sql[i - 1].isLetterOrDigit() || sql[i - 1] == '_'))) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun maskSqlcMacrosAndCastsSameLength(sql: String): String {
        var s = SQLC_MACRO_RE.replace(sql) { m -> " ".repeat(m.value.length) }
        s = TYPE_CAST_RE.replace(s) { m -> " ".repeat(m.value.length) }
        s = NAMED_PARAM_RE.replace(s) { m -> " ".repeat(m.value.length) }
        return s
    }

    private fun extractTopLevelSelectList(mainStmt: String): IndexedSegment? {
        val m = SELECT_PREFIX_RE.find(mainStmt) ?: return null
        val start = m.range.last + 1
        val rest = mainStmt.substring(start)
        var endIdx = rest.length
        for (kw in listOf("FROM", "WHERE", "GROUP", "ORDER", "LIMIT", "HAVING", "UNION", "INTERSECT", "EXCEPT")) {
            val idx = findTopLevelKeyword(rest, kw)
            if (idx != -1 && idx < endIdx) endIdx = idx
        }
        val semi = rest.indexOf(';')
        if (semi != -1 && semi < endIdx) endIdx = semi
        val slice = rest.substring(0, endIdx)
        val trimmed = slice.trim()
        if (trimmed.isEmpty()) return null
        val leadTrim = slice.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        return IndexedSegment(trimmed, start + leadTrim, start + leadTrim + trimmed.length)
    }

    private fun extractTopLevelWhere(mainStmt: String): IndexedSegment? {
        val widx = findTopLevelKeyword(mainStmt, "WHERE")
        if (widx == -1) return null
        val start = widx + 5
        val rest = mainStmt.substring(start)
        var endIdx = rest.length
        for (kw in listOf("GROUP", "ORDER", "LIMIT", "OFFSET", "FETCH", "HAVING", "RETURNING", "FOR", "UNION", "INTERSECT", "EXCEPT")) {
            val idx = findTopLevelKeyword(rest, kw)
            if (idx != -1 && idx < endIdx) endIdx = idx
        }
        val semi = rest.indexOf(';')
        if (semi != -1 && semi < endIdx) endIdx = semi
        val slice = rest.substring(0, endIdx)
        val trimmed = slice.trim()
        if (trimmed.isEmpty()) return null
        val leadTrim = slice.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        return IndexedSegment(trimmed, start + leadTrim, start + leadTrim + trimmed.length)
    }

    private fun splitTopLevelAnd(whereClause: String): List<String> {
        if (findTopLevelKeyword(whereClause, "OR") != -1) return emptyList()
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        val n = whereClause.length
        val andPat = Regex("""\bAND\b""", RegexOption.IGNORE_CASE)
        while (i < n) {
            val ch = whereClause[i]
            if (ch == '(') { depth++; i++; continue }
            if (ch == ')') { depth = maxOf(0, depth - 1); i++; continue }
            if (depth == 0) {
                val m = andPat.matchAt(whereClause, i)
                if (m != null && (i == 0 || !(whereClause[i - 1].isLetterOrDigit() || whereClause[i - 1] == '_'))) {
                    parts.add(whereClause.substring(start, i).trim())
                    i = m.range.last + 1
                    start = i
                    continue
                }
            }
            i++
        }
        val tail = whereClause.substring(start).trim()
        if (tail.isNotEmpty()) parts.add(tail)
        return parts
    }

    private fun extractTopLevelFromTables(mainStmt: String): List<String> {
        val fidx = findTopLevelKeyword(mainStmt, "FROM")
        if (fidx == -1) return emptyList()
        val rest = mainStmt.substring(fidx + 4)
        var endIdx = rest.length
        for (kw in listOf("WHERE", "GROUP", "ORDER", "LIMIT", "OFFSET", "FETCH", "HAVING", "FOR", "UNION", "INTERSECT", "EXCEPT")) {
            val kidx = findTopLevelKeyword(rest, kw)
            if (kidx != -1 && kidx < endIdx) endIdx = kidx
        }
        val semi = rest.indexOf(';')
        if (semi != -1 && semi < endIdx) endIdx = semi
        val fromClause = rest.substring(0, endIdx)
        val tables = mutableListOf<String>()
        val mFirst = FIRST_FROM_TABLE_RE.find(fromClause)
        if (mFirst != null) {
            val t = mFirst.groupValues[1].lowercase()
            if (t !in SQL_KEYWORDS) tables.add(t)
        }
        for (jm in JOIN_TABLE_RE.findAll(fromClause)) {
            val t = jm.groupValues[1].lowercase()
            if (t !in SQL_KEYWORDS) tables.add(t)
        }
        return tables
    }

    private fun isBoundedSingleRowSelect(
        mainStmt: String,
        schemaTables: Map<String, SqlTableState>,
        aliasToTable: Map<String, String>,
    ): Boolean {
        if (LIMIT_1_RE.containsMatchIn(mainStmt) || FETCH_1_RE.containsMatchIn(mainStmt)) {
            return true
        }
        if (findTopLevelKeyword(mainStmt, "GROUP") == -1) {
            val selSeg = extractTopLevelSelectList(mainStmt)
            if (selSeg != null) {
                val items = SqlcLexer.splitTopLevel(selSeg.text, ',')
                if (items.isNotEmpty() && items.all { AGGREGATE_CALL_RE.containsMatchIn(it.trim()) }) {
                    return true
                }
            }
        }

        val whereSeg = extractTopLevelWhere(mainStmt) ?: return false
        val conjuncts = splitTopLevelAnd(whereSeg.text)
        if (conjuncts.isEmpty()) return false

        val topTables = extractTopLevelFromTables(mainStmt)
        val eqColsByTable = linkedMapOf<String, MutableSet<String>>()
        val unqualifiedEqCols = linkedSetOf<String>()

        for (pred in conjuncts) {
            val p = pred.trim().trimStart('(').trimEnd(')').trim()
            val meq = EQ_PRED_RE.find(p) ?: continue
            val qual = meq.groups[1]?.value?.lowercase()
            val col = meq.groupValues[2].lowercase()
            if (qual != null && qual in aliasToTable) {
                eqColsByTable.getOrPut(aliasToTable[qual]!!) { linkedSetOf() }.add(col)
            } else {
                unqualifiedEqCols.add(col)
            }
        }

        if (schemaTables.isEmpty()) {
            return "id" in unqualifiedEqCols
        }

        for (tname in topTables) {
            val st = schemaTables[tname] ?: continue
            val colsForT = eqColsByTable[tname].orEmpty() + unqualifiedEqCols
            if (st.uniqueSets.any { uq -> uq.all { it in colsForT } }) {
                return true
            }
        }
        return false
    }
}
