# ADR-002: Inter-Module Communication — Hybrid Sync Calls + Transactional Outbox & RabbitMQ

- **Status:** Accepted
- **Date:** 2026-12-17

## Context
PayLink has two distinct categories of inter-module interactions:
1. **Critical-path synchronous steps** during payment execution: fraud checks, fee calculation, and wallet fund holds/captures/releases, which must succeed or fail atomically before responding to the user.
2. **Post-payment side effects**: sending multi-channel notifications (SMS/Email/Push) and crediting agent commissions, which must be reliable ("at-least-once") without blocking the payment HTTP response or failing if a downstream consumer is temporarily unavailable.

## Options Considered

### Option A: Hybrid In-Process Sync Calls + Transactional Outbox with RabbitMQ (Selected)
- Critical-path modules (`FraudService`, `FeeService`, `WalletService`) are invoked synchronously in-process.
- Post-payment events (`PAYMENT_COMPLETED`, `PAYMENT_FAILED`) are persisted into an `outbox_event` table inside the **same database transaction** as the payment state update, then relayed asynchronously to RabbitMQ by a scheduled publisher.

- **Pros:**
    - Eliminates the dual-write problem: a payment cannot commit without its corresponding event being recorded.
    - Decouples `payment` from `notification` and `commission` consumers; slow SMS/email providers never delay payment responses.
    - Built-in durability and retryability via RabbitMQ queues and dead-letter handling.
- **Cons:**
    - Introduces slight eventual consistency (milliseconds to seconds) between payment completion and notification delivery / commission crediting.
    - Requires an outbox table, relay worker, and idempotent consumers to handle at-least-once delivery.

### Option B: Pure Synchronous In-Process Calls
`PaymentService` directly calls `NotificationService` and commission crediting inside the payment request thread.

- **Pros:**
    - Simplest implementation; no message broker or outbox table required.
- **Cons:**
    - Tight coupling between payment core and downstream side effects.
    - Notification provider latency or outages degrade or fail payment API responses.

### Option C: Direct RabbitMQ Publishing (Without Outbox)
`PaymentService` commits to MySQL and immediately calls `RabbitTemplate.convertAndSend(...)`.

- **Pros:**
    - Lower latency and no polling worker.
- **Cons:**
    - Vulnerable to the dual-write failure: if the app crashes or RabbitMQ is unreachable after DB commit, the event is permanently lost (customer never notified, agent never paid commission).

## Decision
Use **synchronous in-process calls** for critical-path validations and wallet operations, and the **Transactional Outbox pattern with RabbitMQ** for asynchronous post-payment events.

## Consequences
- `PaymentService` and `UnknownPaymentRetryService` always write `OutboxEvent` records within the same `@Transactional` boundary as status transitions.
- Consumers (e.g., `NotificationService`) must be idempotent to safely handle duplicate deliveries.