# Query Guard for sqlc

**Real-Time `sqlc` Query, Schema Migration & `sqlc.yaml` Verifier for GoLand, IntelliJ IDEA & JetBrains IDEs**

`sqlc` turns raw SQL queries into type-safe Go, TypeScript, and Python code—but broken `-- name:` commands, skipped `$2` placeholders, dropped migration columns, unsafe `UPDATE`/`DELETE` statements without `WHERE`, and unbounded `:one` queries only surface when you run `sqlc generate` or fail at production runtime.

**Query Guard for sqlc** embeds a deterministic, 100% local, comment- and string-aware SQL/DDL/YAML analysis engine directly into **GoLand, IntelliJ IDEA, WebStorm, DataGrip, PyCharm, and Rider (2024.2+)**—giving instant red/yellow squiggles as you type with zero external CLI invocations.

---

## Rule Catalog (`SQLC001`–`SQLC008`)

| Rule | Severity | What It Catches | Why Standard Editors Miss It |
| :--- | :--- | :--- | :--- |
| **`SQLC001`** | `ERROR` | Invalid/malformed `-- name:` commands (e.g. `:single` instead of `:one`/`:many`/`:exec`/`:execrows`/`:execresult`/`:copyfrom`/`:batchexec`/`:batchone`/`:batchmany`) and cross-file duplicate query names in the same `sqlc.yaml` package | Plain SQL highlighting treats `-- name:` as an opaque comment and ignores `sqlc.yaml` package boundaries. |
| **`SQLC002`** | `ERROR` | PostgreSQL `$N` and SQLite `?N` positional parameter gaps (`$1`, `$3` skipping `$2`), `$0`/`?0`, mixed `$1`/`?`/`?1` placeholders, engine placeholder mismatches across PostgreSQL/MySQL/SQLite, and `sqlc.arg()` conflicts | Fails `sqlc generate` or binds wrong parameters at runtime; naive regexes false-positive on `$2` inside string literals. |
| **`SQLC003`** | `ERROR` | `:exec` / `:execrows` / `:execresult` / `:batchexec` queries with `RETURNING` or top-level `SELECT`, or `:one`/`:many` queries missing `SELECT`/`RETURNING` | Silently discards returned rows or breaks codegen; cleanly allows `INSERT ... SELECT` on `:exec`. |
| **`SQLC004`** | `WARNING` | `SELECT *`, `alias.*`, and `RETURNING *` in `:one`/`:many` queries against evolving schemas | Creates fragile positional structs when columns are added/reordered; cleanly ignores `COUNT(*)` and `EXISTS(SELECT * ...)`. |
| **`SQLC005`** | `ERROR` | Undefined table or column references compared against deterministically replayed `schema/*.sql` DDL migrations (`CREATE TABLE`, MySQL `UNIQUE KEY`, `ALTER TABLE ADD/DROP/RENAME COLUMN`, `RENAME TO`, `DROP TABLE`), including `WITH RECURSIVE` CTEs and MySQL `ON DUPLICATE KEY UPDATE` | Static editors don't replay sequential migration histories or track CTEs and table aliases. |
| **`SQLC006`** | `ERROR` | `sqlc.yaml` / `sqlc.json` pointing `schema` or `queries` to nonexistent paths, missing/invalid `engine`, or orphan `-- name:` `.sql` files uncovered by any config entry | Queries silently omitted from code generation or broken CI builds. |
| **`SQLC007`** | `ERROR` | Unsafe top-level `UPDATE` or `DELETE` missing a `WHERE` clause (even when a commented-out `-- WHERE` is present) | Catastrophic table-wide mutation in production; cleanly allows `INSERT ... ON CONFLICT DO UPDATE` and MySQL `ON DUPLICATE KEY UPDATE`. |
| **`SQLC008`** | `WARNING` | `:one` / `:batchone` `SELECT` query lacking `LIMIT 1`, ungrouped aggregate (`COUNT`/`SUM`), or PK/UNIQUE equality filter in `WHERE` | Runtime multi-row failures (`more than one row`) or unexpected `sql.ErrNoRows`. |

---

## IDE Features

- **Real-Time Editor Squiggles**: Instant cross-file feedback while editing `.sql`, `sqlc.yaml`, `sqlc.yml`, and `sqlc.json` files—reads unsaved editor buffers directly with 1:1 comment-preserving source offsets.
- **Project-Wide Diagnostics Panel (`sqlc Guard` Tool Window)**: Trigger via **Tools → Scan sqlc Queries & Schema** or the tool window's **Scan Project** button. Double-click any finding to jump directly to the exact file, line, and column.
- **Universal JetBrains Platform Compatibility**: Built purely on standard IntelliJ Platform APIs for **GoLand, IntelliJ IDEA, WebStorm, DataGrip, PyCharm, and Rider (2024.2+)**.
- **100% Local & Private**: Zero external network calls, zero telemetry, zero source code uploads.

---

## Installation & Licensing

Install directly from **JetBrains Marketplace** (`Settings / Preferences → Plugins → Marketplace → "Query Guard for sqlc"`):

- **Free Trial**: Full 30-day free evaluation trial via JetBrains Marketplace.
- **Personal Subscription**: $5/month or $49/year (includes Perpetual Fallback License after 12 consecutive months).
- **Commercial (Organization) Subscription**: $12/user/month or $119/user/year.
- **Vendor**: `autotroph`
- **Issue Tracker & Support**: [https://github.com/char5742/sqlc-guard-pro/issues](https://github.com/char5742/sqlc-guard-pro/issues)
- **End User License Agreement (EULA)**: [EULA.md](EULA.md)
- **Privacy Policy**: [PRIVACY.md](PRIVACY.md)

---

*Disclaimer: Query Guard for sqlc is an independent static analysis product by autotroph and is not affiliated with, endorsed by, or sponsored by the sqlc project or its maintainers.*
