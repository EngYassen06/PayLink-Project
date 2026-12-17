# PayLink — Quality Attribute Analysis

This document analyzes how PayLink's architecture satisfies three core quality attributes: **Performance**, **Availability**, and **Modifiability**.

---

## 1. Performance

### Scenarios & Architectural Tactics
- **Non-blocking post-payment side effects:** Payment creation does not wait for SMS/Email/Push delivery or agent commission crediting. Instead, events are persisted to `outbox_event` and processed asynchronously via RabbitMQ, keeping the synchronous `POST /api/payments` path fast and predictable.
- **Bounded external latency:** Outbound biller HTTP calls enforce a strict **10-second timeout**. Slow billers (e.g., ElectroCo taking >10s) cannot exhaust Tomcat worker threads; the payment transitions to `Unknown` and is resolved asynchronously by `UnknownPaymentRetryService`.
- **Database indexing & targeted locking:** Unique indexes on `idempotency_key` and `payment_reference` ensure $O(\log n)$ lookups. Pessimistic row locks (`findByIdForUpdate`) are scoped narrowly to state-transition updates in retry/callback flows to avoid table-wide contention.

### Trade-offs & Bottlenecks
- **Outbox polling vs. latency:** Polling `outbox_event` introduces a small delay before notifications fire, trading immediate delivery for guaranteed durability.
- **Shared DB contention:** Under heavy concurrent load, `wallets` and `payments` rows could become hot spots; connection pooling (HikariCP) and short transaction scopes mitigate this.

---

## 2. Availability & Fault Tolerance

### Scenarios & Architectural Tactics
- **Idempotency under retries (`HC1` / `FR-10`):** Duplicate client requests carrying the same `Idempotency-Key` return the existing payment (`200 OK`) without double-charging or re-invoking the biller, including under concurrent race conditions.
- **Graceful degradation on biller timeouts (`HC2`):** When a biller times out, funds remain safely `Held` (neither prematurely captured nor lost) and the payment enters `Unknown`. A background retry worker queries the biller with configurable backoff offsets (default `1, 5, 15` minutes) before handing off to reconciliation.
- **Duplicate callback resilience (`HC6` / `FR-14`):** Asynchronous biller callbacks (e.g., TopUpNet) are deduplicated via the `callback_event` table so repeated webhook deliveries never trigger duplicate captures, refunds, or events.
- **At-least-once event delivery:** Using the Transactional Outbox + RabbitMQ ensures that temporary RabbitMQ or notification-service downtime does not lose payment events; messages are delivered once the downstream recovers.

### Trade-offs
- **Single MySQL instance:** Currently a single point of failure in local/dev deployment; in production, MySQL primary-replica failover with automated backups is required.

---

## 3. Modifiability

### Scenarios & Architectural Tactics
- **Adding new billers:** Biller-specific integration logic is isolated behind the `BillerGateway` abstraction, allowing new billers (sync or async) to be added without modifying `PaymentService`.
- **Evolving payment lifecycle rules (State Pattern):** Valid transitions (`Initiated` -> `FundsHeld` -> `Completed` / `Failed` / `Unknown` -> `Refunded`) are encapsulated in `PaymentState` implementations via `PaymentStateFactory`. Adding a new state or guard rule is localized instead of scattered across `if/else` blocks.
- **Adding or tuning fraud rules (Chain of Responsibility):** Fraud checks (daily limit, velocity, etc.) are composed as independent handlers in `FraudService` and driven by `system_config` values, allowing new rules to be plugged in or re-configured without altering payment orchestration.
- **Error handling & validation:** Centralized `@RestControllerAdvice` (`GlobalExceptionHandler`) maps domain exceptions (`FraudCheckException` -> `422`, `IllegalStateException` -> `409`, `ResourceNotFoundException` -> `404`) consistently across all endpoints.

### Trade-offs
- **Modular Monolith discipline:** Because all modules share a codebase, preserving low coupling relies on enforcing package boundaries during PR reviews and CI checks (`checkstyle:check`).