# ADR-003: Data Ownership — Shared MySQL Schema with Logical Module Ownership

- **Status:** Accepted
- **Date:** 2026-12-17

## Context
PayLink persists tightly related financial entities (`users`, `wallets`, `wallet_transactions`, `payments`, `payment_status_history`, `outbox_event`, `callback_event`, `notifications`, `notification_attempts`). The system needs strong referential integrity, atomic multi-table updates (e.g., `payments` + `payment_status_history` + `outbox_event`), and clean Flyway schema migrations.

## Options Considered

### Option A: Shared MySQL Database with Logical Module Ownership (Selected)
A single MySQL 8 database managed by Flyway (`V1__init_schema.sql`), where each module logically owns its tables and repositories (e.g., `payment` owns `payments`, `payment_status_history`, `outbox_event`; `notification` owns `notifications`, `notification_attempts`). Cross-module access goes through service interfaces rather than direct cross-module writes.

- **Pros:**
    - Single ACID transaction boundary across `payment`, `wallet`, and `outbox_event`.
    - Database-level foreign keys and unique constraints (`UQ_idempotency_key`, `UQ_notification_attempt_number`) enforce invariants reliably.
    - Simple schema evolution via Flyway (`ddl-auto=validate` guarantees JPA entities stay aligned with SQL).
- **Cons:**
    - No physical barrier preventing a developer from querying another module's table directly; must be enforced via PR reviews.
    - Single database instance can become a write bottleneck under extreme scale.

### Option B: Database-per-Module (Physical Isolation)
Each module runs against its own separate database schema/instance with no cross-module foreign keys.

- **Pros:**
    - Strict physical data ownership; zero accidental cross-module joins.
    - Independent database tuning and scaling per module.
- **Cons:**
    - Breaks local ACID transactions between `payment`, `wallet`, and `outbox_event`.
    - Requires data duplication and eventual consistency for basic lookups (e.g., validating a user or biller service during payment creation).
    - Unnecessary operational overhead inside a Modular Monolith.

## Decision
Use a **single MySQL 8 database with logical module ownership** enforced through package-scoped repositories and service interfaces.

## Consequences
- Each module writes only to its own tables through its own Spring Data JPA repositories.
- Shared reference entities (`User`, `BillerService`, `Promotion`) reside in `common` and are read-only from consuming modules.
- Flyway migrations remain the single source of truth for schema changes, validated at startup with Hibernate `ddl-auto=validate`.