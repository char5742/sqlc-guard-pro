package com.autotroph.sqlcguard

import com.autotroph.sqlcguard.core.RuleId
import com.autotroph.sqlcguard.core.SqlcAnalyzer
import com.autotroph.sqlcguard.core.SqlcLexer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

class SqlcBenchmarkTest {

    data class BenchmarkCase(
        val caseId: String,
        val title: String,
        val category: String,
        val expectedRules: Set<RuleId>,
        val files: Map<String, String>,
    )

    private fun buildCorpus(): List<BenchmarkCase> = listOf(
        // TC01: Invalid command :single instead of :one
        BenchmarkCase(
            caseId = "TC01",
            title = "Invalid -- name: command ':single' instead of ':one'",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC001_INVALID_OR_DUPLICATE_QUERY_ANNOTATION),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
    gen:
      go:
        package: "db"
        out: "internal/db"
""".trimIndent(),
                "db/migrations/001_users.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE
);
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: GetUserByEmail :single
SELECT id, email
FROM users
WHERE email = ${'$'}1;
""".trimIndent(),
            ),
        ),
        // TC02: Cross-file duplicate query name in the same sqlc.yaml package
        BenchmarkCase(
            caseId = "TC02",
            title = "Cross-file duplicate query name 'GetUser' in same sqlc package",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC001_INVALID_OR_DUPLICATE_QUERY_ANNOTATION),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
    gen:
      go:
        package: "db"
        out: "internal/db"
""".trimIndent(),
                "db/migrations/001_users.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE
);
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: GetUser :one
SELECT id, email FROM users WHERE id = ${'$'}1;
""".trimIndent(),
                "db/queries/admin.sql" to """
-- name: GetUser :one
SELECT id, email FROM users WHERE email = ${'$'}1;
""".trimIndent(),
            ),
        ),
        // TC03: CLEAN TRAP — same query name in two distinct sqlc.yaml packages + block-commented fake annotation
        BenchmarkCase(
            caseId = "TC03",
            title = "Clean trap: same query name in separate sqlc packages + block-commented annotation",
            category = "clean_trap",
            expectedRules = emptySet(),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/auth/queries"
    schema: "db/auth/schema"
    gen:
      go:
        package: "authdb"
        out: "internal/authdb"
  - engine: "postgresql"
    queries: "db/billing/queries"
    schema: "db/billing/schema"
    gen:
      go:
        package: "billingdb"
        out: "internal/billingdb"
""".trimIndent(),
                "db/auth/schema/001_init.sql" to """
CREATE TABLE accounts (
    id UUID PRIMARY KEY,
    email TEXT NOT NULL UNIQUE
);
""".trimIndent(),
                "db/auth/queries/accounts.sql" to """
/*
-- name: BrokenLegacy :single
SELECT * FROM missing_table;
*/
-- Regular comment explaining the query
-- name: GetAccount :one
SELECT id, email FROM accounts WHERE id = ${'$'}1;
""".trimIndent(),
                "db/billing/schema/001_init.sql" to """
CREATE TABLE customers (
    id UUID PRIMARY KEY,
    stripe_id TEXT NOT NULL UNIQUE
);
""".trimIndent(),
                "db/billing/queries/customers.sql" to """
-- name: GetAccount :one
SELECT id, stripe_id FROM customers WHERE id = ${'$'}1;
""".trimIndent(),
            ),
        ),
        // TC04: Positional parameter gap ($1, $3 skipping $2)
        BenchmarkCase(
            caseId = "TC04",
            title = "Positional parameter gap (${'$'}1 and ${'$'}3 skipping ${'$'}2)",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_orders.sql" to """
CREATE TABLE orders (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    status TEXT NOT NULL
);
""".trimIndent(),
                "db/queries/orders.sql" to """
-- name: ListTenantOrders :many
SELECT id, tenant_id, status
FROM orders
WHERE tenant_id = ${'$'}1
  AND status = ${'$'}3;
""".trimIndent(),
            ),
        ),
        // TC05: Mixed PostgreSQL $1 and ? placeholders
        BenchmarkCase(
            caseId = "TC05",
            title = "Mixed PostgreSQL ${'$'}1 and ? placeholders in single query",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_orders.sql" to """
CREATE TABLE orders (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    status TEXT NOT NULL
);
""".trimIndent(),
                "db/queries/orders.sql" to """
-- name: FilterOrders :many
SELECT id, status
FROM orders
WHERE tenant_id = ${'$'}1 AND status = ?;
""".trimIndent(),
            ),
        ),
        // TC06: CLEAN TRAP — reused $1, $2 inside string literal, clean sqlc.arg()
        BenchmarkCase(
            caseId = "TC06",
            title = "Clean trap: reused ${'$'}1, ${'$'}2 inside string literal, clean sqlc.arg()",
            category = "clean_trap",
            expectedRules = emptySet(),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_tasks.sql" to """
CREATE TABLE tasks (
    id BIGSERIAL PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    reviewer_id BIGINT NOT NULL,
    label TEXT NOT NULL
);
""".trimIndent(),
                "db/queries/tasks.sql" to """
-- name: ListUserTasks :many
SELECT id, label
FROM tasks
WHERE (owner_id = ${'$'}1 OR reviewer_id = ${'$'}1)
  AND label <> 'budget ${'$'}2?';

-- name: GetLatestOwnerTask :one
SELECT id, label
FROM tasks
WHERE owner_id = sqlc.arg(owner_id)
ORDER BY id DESC
LIMIT 1;
""".trimIndent(),
            ),
        ),
        // TC07: :exec query with RETURNING clause
        BenchmarkCase(
            caseId = "TC07",
            title = ":exec query contains RETURNING clause",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC003_COMMAND_RETURN_MISMATCH),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_users.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE
);
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: CreateUser :exec
INSERT INTO users (email)
VALUES (${'$'}1)
RETURNING id, email;
""".trimIndent(),
            ),
        ),
        // TC08: :one UPDATE query missing RETURNING clause
        BenchmarkCase(
            caseId = "TC08",
            title = ":one UPDATE query missing RETURNING clause",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC003_COMMAND_RETURN_MISMATCH),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_users.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE
);
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: UpdateUserEmail :one
UPDATE users
SET email = ${'$'}1
WHERE id = ${'$'}2;
""".trimIndent(),
            ),
        ),
        // TC09: CLEAN TRAP — :exec INSERT..SELECT + :one CTE UPDATE..RETURNING
        BenchmarkCase(
            caseId = "TC09",
            title = "Clean trap: :exec INSERT..SELECT + :one CTE UPDATE..RETURNING",
            category = "clean_trap",
            expectedRules = emptySet(),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_init.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    active BOOLEAN NOT NULL
);
CREATE TABLE audit_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL
);
""".trimIndent(),
                "db/queries/audit.sql" to """
-- name: ArchiveActiveUsers :exec
INSERT INTO audit_logs (user_id)
SELECT id FROM users WHERE active = true;

-- name: DeactivateUser :one
WITH target AS (
    SELECT id FROM users WHERE id = ${'$'}1
)
UPDATE users
SET active = false
WHERE id IN (SELECT id FROM target)
RETURNING id, active;
""".trimIndent(),
            ),
        ),
        // TC10: SELECT * in :many query
        BenchmarkCase(
            caseId = "TC10",
            title = "SELECT * in :many query creates fragile generated struct",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC004_SELECT_STAR_FRAGILE_SCHEMA),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_users.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE,
    bio TEXT
);
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: ListUsers :many
SELECT * FROM users ORDER BY id DESC;
""".trimIndent(),
            ),
        ),
        // TC11: CLEAN TRAP — COUNT(*), EXISTS(SELECT * ...), and commented SELECT *
        BenchmarkCase(
            caseId = "TC11",
            title = "Clean trap: COUNT(*), EXISTS(SELECT * ...), and commented SELECT *",
            category = "clean_trap",
            expectedRules = emptySet(),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_init.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE
);
CREATE TABLE orders (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL
);
""".trimIndent(),
                "db/queries/users.sql" to """
-- Previously: SELECT * FROM users;
-- name: CountUsers :one
SELECT COUNT(*) FROM users;

-- name: ListUsersWithOrders :many
SELECT id, email
FROM users
WHERE EXISTS (
    SELECT * FROM orders WHERE orders.user_id = users.id
);
""".trimIndent(),
            ),
        ),
        // TC12: Query selects column dropped by later ALTER TABLE DROP COLUMN migration
        BenchmarkCase(
            caseId = "TC12",
            title = "Query selects column dropped by later ALTER TABLE DROP COLUMN migration",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_init.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE,
    legacy_token TEXT
);
""".trimIndent(),
                "db/migrations/002_drop_legacy.sql" to """
ALTER TABLE users DROP COLUMN legacy_token;
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: GetUserToken :one
SELECT id, legacy_token
FROM users
WHERE id = ${'$'}1;
""".trimIndent(),
            ),
        ),
        // TC13: CLEAN TRAP — multi-step DDL replay (RENAME/ADD/DROP) + CTE + table alias
        BenchmarkCase(
            caseId = "TC13",
            title = "Clean trap: multi-step DDL replay (RENAME/ADD/DROP) + CTE + table alias",
            category = "clean_trap",
            expectedRules = emptySet(),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_init.sql" to """
CREATE TABLE profiles (
    id BIGSERIAL PRIMARY KEY,
    email TEXT NOT NULL UNIQUE,
    legacy_flag BOOLEAN DEFAULT false
);
""".trimIndent(),
                "db/migrations/002_evolve.sql" to """
ALTER TABLE profiles RENAME COLUMN email TO contact_email;
ALTER TABLE profiles ADD COLUMN bio TEXT;
""".trimIndent(),
                "db/migrations/003_cleanup.sql" to """
ALTER TABLE profiles DROP COLUMN legacy_flag;
""".trimIndent(),
                "db/queries/profiles.sql" to """
-- name: GetProfileByEmail :one
WITH active_profiles AS (
    SELECT p.id, p.contact_email, p.bio
    FROM profiles p
    WHERE p.contact_email = ${'$'}1
)
SELECT id, contact_email, bio
FROM active_profiles
LIMIT 1;
""".trimIndent(),
            ),
        ),
        // TC14: Query references undefined table
        BenchmarkCase(
            caseId = "TC14",
            title = "Query references undefined table 'user_profiles'",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_init.sql" to """
CREATE TABLE profiles (
    id BIGSERIAL PRIMARY KEY,
    display_name TEXT NOT NULL
);
""".trimIndent(),
                "db/queries/profiles.sql" to """
-- name: GetProfile :one
SELECT id, display_name
FROM user_profiles
WHERE id = ${'$'}1;
""".trimIndent(),
            ),
        ),
        // TC15: sqlc.yaml nonexistent schema path + orphan query file
        BenchmarkCase(
            caseId = "TC15",
            title = "sqlc.yaml points schema to missing path and leaves orphan query file",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC006_CONFIG_MISCONFIGURATION),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/missing_schema.sql"
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: GetUser :one
SELECT id FROM users WHERE id = ${'$'}1;
""".trimIndent(),
                "db/orphan/reports.sql" to """
-- name: CountReports :one
SELECT COUNT(*) FROM reports;
""".trimIndent(),
            ),
        ),
        // TC16: sqlc.yaml missing engine field
        BenchmarkCase(
            caseId = "TC16",
            title = "sqlc.yaml omits required engine field",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC006_CONFIG_MISCONFIGURATION),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_users.sql" to """
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY
);
""".trimIndent(),
                "db/queries/users.sql" to """
-- name: GetUser :one
SELECT id FROM users WHERE id = ${'$'}1;
""".trimIndent(),
            ),
        ),
        // TC17: Unsafe DELETE without WHERE (with commented-out -- WHERE trap)
        BenchmarkCase(
            caseId = "TC17",
            title = "Unsafe DELETE missing WHERE clause (commented-out WHERE trap)",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC007_UNSAFE_MUTATION_WITHOUT_WHERE),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_sessions.sql" to """
CREATE TABLE sessions (
    id UUID PRIMARY KEY,
    expires_at TIMESTAMPTZ NOT NULL
);
""".trimIndent(),
                "db/queries/sessions.sql" to """
-- name: PurgeExpiredSessions :exec
DELETE FROM sessions
-- WHERE expires_at < NOW()
;
""".trimIndent(),
            ),
        ),
        // TC18: CLEAN TRAP — ON CONFLICT DO UPDATE upsert + composite UNIQUE :one query
        BenchmarkCase(
            caseId = "TC18",
            title = "Clean trap: ON CONFLICT DO UPDATE upsert + composite UNIQUE :one query",
            category = "clean_trap",
            expectedRules = emptySet(),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_memberships.sql" to """
CREATE TABLE memberships (
    id BIGSERIAL PRIMARY KEY,
    org_id BIGINT NOT NULL,
    slug TEXT NOT NULL,
    role TEXT NOT NULL,
    UNIQUE (org_id, slug)
);
""".trimIndent(),
                "db/queries/memberships.sql" to """
-- name: UpsertMembership :exec
INSERT INTO memberships (org_id, slug, role)
VALUES (${'$'}1, ${'$'}2, ${'$'}3)
ON CONFLICT (org_id, slug) DO UPDATE
SET role = EXCLUDED.role;

-- name: GetMembershipByOrgSlug :one
SELECT id, role
FROM memberships
WHERE org_id = ${'$'}1 AND slug = ${'$'}2;
""".trimIndent(),
            ),
        ),
        // TC19: :one SELECT filtering on non-unique status column without LIMIT 1
        BenchmarkCase(
            caseId = "TC19",
            title = ":one SELECT filtering on non-unique status column without LIMIT 1",
            category = "bug",
            expectedRules = setOf(RuleId.SQLC008_ONE_QUERY_UNBOUNDED_RESULT),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_jobs.sql" to """
CREATE TABLE jobs (
    id BIGSERIAL PRIMARY KEY,
    status TEXT NOT NULL,
    payload TEXT NOT NULL
);
""".trimIndent(),
                "db/queries/jobs.sql" to """
-- name: GetPendingJob :one
SELECT id, payload
FROM jobs
WHERE status = ${'$'}1;
""".trimIndent(),
            ),
        ),
        // TC20: Compound PR: param gap + undefined column + unsafe UPDATE without WHERE
        BenchmarkCase(
            caseId = "TC20",
            title = "Compound PR: param gap (${'$'}1,${'$'}3) + undefined column + unsafe UPDATE without WHERE",
            category = "bug",
            expectedRules = setOf(
                RuleId.SQLC002_PARAMETER_GAP_OR_MISMATCH,
                RuleId.SQLC005_UNDEFINED_TABLE_OR_COLUMN,
                RuleId.SQLC007_UNSAFE_MUTATION_WITHOUT_WHERE,
            ),
            files = mapOf(
                "sqlc.yaml" to """
version: "2"
sql:
  - engine: "postgresql"
    queries: "db/queries"
    schema: "db/migrations"
""".trimIndent(),
                "db/migrations/001_billing.sql" to """
CREATE TABLE subscriptions (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    plan TEXT NOT NULL,
    active BOOLEAN NOT NULL
);
""".trimIndent(),
                "db/queries/billing.sql" to """
-- name: ListTenantSubs :many
SELECT id, stripe_customer_id
FROM subscriptions
WHERE tenant_id = ${'$'}1 AND plan = ${'$'}3;

-- name: ResetAllSubscriptions :exec
UPDATE subscriptions
SET active = false;
""".trimIndent(),
            ),
        ),
    )

    @TestFactory
    fun `all 20 sqlc benchmark cases match 100 percent with 0 percent false positives`(): List<DynamicTest> {
        val corpus = buildCorpus()
        assertEquals(20, corpus.size, "Expected 20 benchmark cases")
        assertEquals(14, corpus.count { it.category == "bug" })
        assertEquals(6, corpus.count { it.category == "clean_trap" })

        return corpus.map { tc ->
            DynamicTest.dynamicTest("${tc.caseId} [${tc.category}]: ${tc.title}") {
                val diagnostics = SqlcAnalyzer.analyze(tc.files)
                val detectedRules = diagnostics.map { it.ruleId }.toSet()
                assertEquals(
                    tc.expectedRules,
                    detectedRules,
                    "Mismatch on ${tc.caseId} (${tc.title}). Diagnostics: $diagnostics",
                )
                for (d in diagnostics) {
                    val fileContent = tc.files[d.filePath]
                    assertTrue(fileContent != null, "Diagnostic filePath '${d.filePath}' must exist in project files")
                    assertTrue(d.span.line >= 1, "Line must be >= 1")
                    assertTrue(d.span.column >= 1, "Column must be >= 1")
                    assertTrue(
                        d.span.startOffset in 0 until fileContent!!.length &&
                            d.span.endOffset > d.span.startOffset &&
                            d.span.endOffset <= fileContent.length,
                        "Invalid span ${d.span} for file length ${fileContent.length}",
                    )
                }
            }
        }
    }

    @Test
    fun `maskSqlNonCode preserves exact file length and newline offsets`() {
        val src = """
            -- line comment with ${'$'}9 and WHERE
            SELECT 'cost is ${'$'}2? ''escaped''' AS note, ${'$'}${'$'}SELECT * FROM fake${'$'}${'$'} AS raw_sql
            /* block
               comment -- name: Fake :single */
            FROM tasks WHERE id = ${'$'}1;
        """.trimIndent()
        val masked = SqlcLexer.maskSqlNonCode(src)
        assertEquals(src.length, masked.length)
        assertEquals(src.count { it == '\n' }, masked.count { it == '\n' })
        assertTrue(!masked.contains("${'$'}9"))
        assertTrue(!masked.contains("${'$'}2?"))
        assertTrue(!masked.contains("Fake"))
        assertTrue(!masked.contains("SELECT * FROM fake"))
        assertTrue(masked.contains("WHERE id = ${'$'}1"))
    }

    @Test
    fun `diagnostic spans point to exact offending source lines and tokens`() {
        val tc04 = buildCorpus().first { it.caseId == "TC04" }
        val diags = SqlcAnalyzer.analyze(tc04.files)
        assertEquals(1, diags.size)
        val d = diags[0]
        assertEquals("db/queries/orders.sql", d.filePath)
        assertEquals(5, d.span.line)
        val snippet = tc04.files["db/queries/orders.sql"]!!.substring(d.span.startOffset, d.span.endOffset)
        assertEquals("${'$'}3", snippet)
    }

    @Test
    fun `sqlc json config parsing validates engine and paths`() {
        val files = mapOf(
            "sqlc.json" to """
                {
                  "version": "2",
                  "sql": [
                    {
                      "engine": "mysql",
                      "queries": ["db/queries"],
                      "schema": ["db/schema.sql"]
                    }
                  ]
                }
            """.trimIndent(),
            "db/schema.sql" to "CREATE TABLE items (id INT PRIMARY KEY, sku VARCHAR(64) NOT NULL);",
            "db/queries/items.sql" to """
                -- name: GetItem :one
                SELECT id, sku FROM items WHERE id = ?;
            """.trimIndent(),
        )
        val diags = SqlcAnalyzer.analyze(files)
        assertEquals(emptyList<Any>(), diags, "Expected clean MySQL sqlc.json project, got: $diags")
    }
}
