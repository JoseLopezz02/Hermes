# Database rules (PostgreSQL)

## Access

- Only Spring `JdbcClient`. No JPA, Hibernate, Spring Data JDBC, Spring Data JPA or MyBatis.
- SQL lives in Java text blocks with named parameters, written so it can be pasted into `psql` and checked with `EXPLAIN ANALYZE`.
- Map rows to records (`.query(MyRecord.class)`) or with a small explicit `RowMapper`.
- Avoid N+1 queries: a use case loads what it needs in a fixed number of queries.

## Migrations

- Flyway, in `backend/src/main/resources/db/migration/`, named `V<number>__<description>.sql`.
- Never edit a migration once it is committed. Add a new one.

## Schema

- Names in `snake_case`.
- Enforce rules in the database as well as in Java: `NOT NULL`, `CHECK` (for example `amount > 0`), foreign keys, unique and partial unique indexes.
- Money: a `bigint` in minor units plus a `char(3)` currency column.
- Times: `timestamptz`.
- Ledger tables are append-only: no `UPDATE` or `DELETE` on them in application code.

## Concurrency

- Never read a row, check it in Java, then write it without a lock. Use one conditional statement (`UPDATE ... WHERE ...` and check the row count), or `SELECT ... FOR UPDATE`.
- Idempotency keys: `INSERT ... ON CONFLICT DO NOTHING RETURNING ...`.
- Outbox: rows are written in the same transaction as the change they announce. Workers claim rows with `FOR UPDATE SKIP LOCKED`.
- Choose the isolation level on purpose. With `SERIALIZABLE`, retry on serialization failures.
