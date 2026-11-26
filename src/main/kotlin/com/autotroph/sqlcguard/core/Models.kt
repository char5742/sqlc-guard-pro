package com.autotroph.sqlcguard.core

enum class Severity(val label: String) {
    ERROR("ERROR"),
    WARNING("WARNING"),
    WEAK_WARNING("INFO"),
}

enum class RuleId(
    val code: String,
    val title: String,
    val defaultSeverity: Severity,
    val summary: String,
) {
    SQLC001_INVALID_OR_DUPLICATE_QUERY_ANNOTATION(
        code = "SQLC001",
        title = "Invalid or duplicate sqlc query annotation",
        defaultSeverity = Severity.ERROR,
        summary = "Invalid/malformed -- name: annotation (missing/unknown command) or duplicate query name in the same sqlc package",
    ),
    SQLC002_PARAMETER_GAP_OR_MISMATCH(
        code = "SQLC002",
        title = "Parameter gap, mix, or engine mismatch",
        defaultSeverity = Severity.ERROR,
        summary = "Positional parameter gap (\$1, \$3 skipping \$2), mixed \$N/? placeholders, engine mismatch, or sqlc.arg() conflict",
    ),
    SQLC003_COMMAND_RETURN_MISMATCH(
        code = "SQLC003",
        title = "Command vs. return shape mismatch",
        defaultSeverity = Severity.ERROR,
        summary = ":exec* query returning rows (top-level SELECT or RETURNING), or :one/:many query missing SELECT/RETURNING",
    ),
    SQLC004_SELECT_STAR_FRAGILE_SCHEMA(
        code = "SQLC004",
        title = "Fragile SELECT * in :one/:many query",
        defaultSeverity = Severity.WARNING,
        summary = "SELECT * in :one/:many query creates fragile positional struct generation against evolving schemas",
    ),
    SQLC005_UNDEFINED_TABLE_OR_COLUMN(
        code = "SQLC005",
        title = "Undefined table or column (DDL replay)",
        defaultSeverity = Severity.ERROR,
        summary = "Query references an undefined table or column compared against replayed schema/*.sql DDL migrations",
    ),
    SQLC006_CONFIG_MISCONFIGURATION(
        code = "SQLC006",
        title = "sqlc configuration misconfiguration",
        defaultSeverity = Severity.ERROR,
        summary = "sqlc.yaml/sqlc.json points schema/queries to nonexistent paths, omits engine, or leaves orphan query files uncovered",
    ),
    SQLC007_UNSAFE_MUTATION_WITHOUT_WHERE(
        code = "SQLC007",
        title = "Unsafe UPDATE or DELETE without WHERE",
        defaultSeverity = Severity.ERROR,
        summary = "Top-level UPDATE or DELETE query missing a WHERE clause (catastrophic table-wide mutation)",
    ),
    SQLC008_ONE_QUERY_UNBOUNDED_RESULT(
        code = "SQLC008",
        title = "Unbounded :one SELECT query",
        defaultSeverity = Severity.WARNING,
        summary = ":one SELECT query lacks LIMIT 1, ungrouped aggregate, or primary-key/unique equality filter in WHERE",
    ),
}

data class TextSpan(
    val startOffset: Int,
    val endOffset: Int,
    val line: Int,
    val column: Int,
)

data class SqlcDiagnostic(
    val ruleId: RuleId,
    val severity: Severity,
    val filePath: String,
    val span: TextSpan,
    val message: String,
)

data class IndexedSegment(
    val text: String,
    val startOffset: Int,
    val endOffset: Int,
)

data class PathRef(
    val path: String,
    val startOffset: Int,
    val endOffset: Int,
)

data class SqlcPackageConfig(
    val index: Int,
    val configFilePath: String?,
    val entryStartOffset: Int = 0,
    val entryEndOffset: Int = 1,
    val engine: String? = null,
    val engineStartOffset: Int = 0,
    val engineEndOffset: Int = 1,
    val schemaPaths: MutableList<PathRef> = mutableListOf(),
    val queryPaths: MutableList<PathRef> = mutableListOf(),
    var packageName: String? = null,
)

data class SqlTableState(
    val name: String,
    val columns: MutableSet<String> = linkedSetOf(),
    val uniqueSets: MutableList<Set<String>> = mutableListOf(),
)

data class QueryBlock(
    val filePath: String,
    val name: String,
    val command: String,
    val rawHeader: String,
    val headerStartOffset: Int,
    val headerEndOffset: Int,
    val bodyStartOffset: Int,
    val bodyCode: String, // 1:1 length with original slice, comments & string interiors masked
)
