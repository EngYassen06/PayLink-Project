# ADR-001: Architecture Style — Modular Monolith

- **Status:** Accepted
- **Date:** 2026-12-17

## Context
PayLink is a bill-payment platform supporting customer wallets, multi-biller integrations (sync and async), fraud validation, fee/promotion calculation, agent commissions, notifications, and reconciliation. The system is built by a small engineering team under a tight delivery timeline, while requiring strict financial consistency (ACID holds, captures, refunds, and idempotency).

## Options Considered

### Option A: Modular Monolith (Selected)
A single Spring Boot deployable organized into cohesive domain packages (`payment`, `wallet`, `fraud`, `fee`, `integration`, `notification`, `reconciliation`), each encapsulating its own services, DTOs, and repositories.

- **Pros:**
    - ACID database transactions across payment creation, wallet holds, status history, and outbox recording without distributed sagas.
    - Zero network latency or serialization overhead for internal domain calls (e.g., `PaymentService` -> `FraudService`, `FeeService`, `WalletService`).
    - Simple local development, testing, CI/CD, and deployment (single JAR + MySQL + RabbitMQ).
    - Preserves clear package boundaries, allowing future extraction of high-load modules (e.g., `notification` or `integration`) into standalone services.
- **Cons:**
    - All modules scale together as a single deployable unit.
    - Requires team discipline (code reviews, Checkstyle) to prevent tight coupling across module boundaries.

### Option B: Microservices Architecture
Deploying each domain (`payment`, `wallet`, `fraud`, `notification`, etc.) as an independent service with its own runtime and network API.

- **Pros:**
    - Independent scaling and deployment per service.
    - Strong physical isolation between bounded contexts.
- **Cons:**
    - High operational overhead (service discovery, distributed tracing, multiple CI/CD pipelines, inter-service auth).
    - Distributed financial transactions require complex Saga/2PC patterns, increasing failure modes for wallet holds and refunds.
    - Disproportionate complexity for team size and project scope.

## Decision
Adopt a **Modular Monolith** in Spring Boot.

## Consequences
- Financial operations remain strongly consistent via local `@Transactional` boundaries.
- Modules interact only through public service interfaces or asynchronous domain events (`PAYMENT_COMPLETED`, `PAYMENT_FAILED`).
- Future horizontal scaling can be achieved by running multiple stateless instances behind a load balancer, or by extracting event-driven modules such as `notification`.