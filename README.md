# PayLink

**A bill-payment and wallet backend for the Egyptian market, built to survive the ugly parts of paying a bill.**

[![CI](https://github.com/EngYassen06/PayLink-Project/actions/workflows/ci.yml/badge.svg)](https://github.com/EngYassen06/PayLink-Project/actions/workflows/ci.yml)
![Java 17](https://img.shields.io/badge/Java-17-ED8B00)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F)
![MySQL 8](https://img.shields.io/badge/MySQL-8.0-4479A1)
![RabbitMQ 3.13](https://img.shields.io/badge/RabbitMQ-3.13-FF6600)

PayLink sits between a customer's wallet and an external biller. It holds the customer's money, asks the biller to take it, and then has to decide what is true when the biller stops answering, answers twice, answers late, or answers something that does not match what PayLink sent.

That last part is the whole project. A wallet app that only works when every dependency behaves is a demo. This one is built around the assumption that the network will fail in the middle of a financial transaction, and it is organised so that every such failure has a defined, auditable outcome instead of a lost hold or a double charge.

```
Customer ──▶ PayLink ──▶ Biller
   │            │
   │            ├─ holds funds in a ledger, never overwrites a balance
   │            ├─ dispatches through an adapter per biller protocol
   │            ├─ turns an unverifiable answer into Unknown, not a guess
   │            ├─ retries on a ladder, then reconciles against settlement
   │            └─ publishes events through an outbox for notification and commission
   │
   └──────────── SMS / email / push, at-least-once, after the money is settled
```

---

## Table of contents

1. [What PayLink does](#what-paylink-does)
2. [The hard parts, and how they are handled](#the-hard-parts-and-how-they-are-handled)
3. [Architecture](#architecture)
4. [Payment life cycle](#payment-life-cycle)
5. [The money model](#the-money-model)
6. [Biller integration](#biller-integration)
7. [Reliability machinery](#reliability-machinery)
8. [Fraud, limits and account blocks](#fraud-limits-and-account-blocks)
9. [Fees, promotions and agent commission](#fees-promotions-and-agent-commission)
10. [API reference](#api-reference)
11. [Data model](#data-model)
12. [Design patterns](#design-patterns)
13. [Tech stack](#tech-stack)
14. [Running PayLink](#running-paylink)
15. [Configuration](#configuration)
16. [Testing and quality gates](#testing-and-quality-gates)
17. [Deployment](#deployment)
18. [Repository layout](#repository-layout)
19. [Documentation](#documentation)
20. [Scope, and what is deliberately not here](#scope-and-what-is-deliberately-not-here)
21. [Team](#team)

---

## What PayLink does

A customer tops up a wallet, picks a biller service, asks what the bill is, and pays it. Under the surface:

| Capability | What actually happens |
|---|---|
| **Wallet and ledger** | Balances are derived by summing an append-only ledger. No `UPDATE balance` anywhere. Database triggers reject any `UPDATE` or `DELETE` on the ledger. |
| **Bill inquiry** | A read-only path that calls the biller and returns the bill plus a fee preview. It has no dependency on the wallet or ledger, so it cannot move money. |
| **Payment** | Hold funds → dispatch to biller → capture on success, or release and refund on failure. Idempotent on a client-supplied key. |
| **Three biller protocols** | ElectroCo over signed REST/JSON with integer piasters, AquaCo over SOAP-style XML, TopUpNet over async REST with a signed callback. |
| **Unknown handling** | A biller timeout is never treated as a failure. The payment goes `Unknown`, keeps its hold, and is re-queried on a configurable ladder. |
| **Reconciliation** | A settlement file is compared line by line against PayLink's own records, and differences are classified, not just counted. |
| **Fraud controls** | A chain of four checks driven entirely by database configuration, plus a temporary block on velocity. |
| **Fees and commission** | Three fee strategies, promotions, and agent commission as a share of the fee. |
| **Notifications** | SMS, email and push after settlement, with per-attempt persistence and an `UNDELIVERED` terminal state. |
| **Audit** | Every wallet movement and administrative action writes an audit row. Those rows cannot be updated or deleted. |
| **Admin and support** | Biller catalogue management, fee and limit configuration, KYC upgrade, block/unblock, payment lookup by reference, reconciliation reports. |

The API surface is **32 endpoints across 14 controllers**, backed by **245 Java source files** and a **24-table** MySQL schema managed by Flyway.

---

## The hard parts, and how they are handled

These are the decisions that define the codebase. Everything else is supporting work.

### 1. The biller stopped answering. Did the money move?

It might have. The request may have reached the biller and the response may have been lost, or the biller may have crashed before doing anything. PayLink does not pick one:

- The HTTP client is configured with a 10-second connect and read timeout, so a hung biller cannot pin a request thread forever.
- Any non-verifiable outcome becomes `Unknown`, and the hold stays exactly where it is.
- A scheduled worker re-queries the biller at 1, 5 and 15 minutes, and both the offsets and the attempt count are rows in `system_config`.
- After the ladder is exhausted the payment waits for reconciliation, which can confirm or refuse it from the settlement file.

A payment in `Unknown` is **never** refunded automatically. Refunding an unknown payment is how a customer gets paid twice.

### 2. The biller said "success", but is it the success of *this* payment?

Every adapter that reports a terminal result passes it through `BillerAdapter.verifyTerminalResponse`, which requires the response to echo back the payment reference, the amount, the currency and the customer reference (meter number, bill ID or phone number) that PayLink sent. `PaymentService` then re-checks the same fields against the persisted payment.

Anything that does not match becomes `Unknown`. A misrouted or truncated response cannot silently close a payment.

The one deliberate exception: an explicit HTTP 400 or a SOAP client fault is a pre-execution rejection. It carries no echoed fields by construction, so it is honoured as `FAILED` rather than being downgraded.

### 3. The same request arrived twice.

Two layers:

- `POST /api/payments` requires an `Idempotency-Key` header, and the database enforces `UNIQUE (customer_id, idempotency_key)`. A duplicate returns the existing payment with `200` instead of `201`.
- If two identical requests race, the loser hits the unique constraint and recovers by reading the winner's row rather than returning a 500.

Concurrent callbacks from an async biller are deduplicated separately through `callback_event`, keyed on the biller's own event ID where it supplies one and on `paymentRef:status` where it does not. The insert happens in its own transaction, so a duplicate is detected even when the surrounding handler rolls back.

### 4. Two things tried to touch the same wallet at once.

Every wallet mutation begins with a `SELECT ... FOR UPDATE` on the wallet row, and every ledger write carries a **posting key** that is unique per movement (`HOLD:PAYMENT:<id>`, `CHARGE:PAYMENT:<id>`, `RELEASE:PAYMENT:<id>`, `FEE_INCOME:PAYMENT:<id>`, `COMMISSION:PAYMENT:<id>:AGENT:<id>`, `TOPUP:<id>`). If the posting key already exists, the write is a no-op instead of a second movement.

This is what makes retries, duplicate callbacks and concurrent settlement paths safe to run against the same payment. `WalletConcurrencyIntegrationTest` exercises the race against a real MySQL instance.

### 5. The payment committed, then the app died before publishing the event.

That is the dual-write problem, and the answer here is a transactional outbox. `PaymentService`, `UnknownPaymentRetryService` and `TopUpNetCallbackService` all write the `outbox_event` row **inside the same transaction** as the status change. A scheduled publisher then relays pending rows to RabbitMQ.

A crash between commit and publish loses nothing: the row is still there and the next poll picks it up. Consumers are written to tolerate redelivery.

### 6. The biller refuses to talk because it is not configured.

`validateConfiguration()` is called on the adapter **before** any funds are held. A missing API secret rejects the payment up front instead of leaving a hold on a payment that can never be dispatched.

---

## Architecture

PayLink is a **modular monolith**: one Spring Boot deployable, split into domain packages that own their own services, DTOs and repositories.

```
com.paylink.paylink_backend
├── auth            registration, login, JWT filter, security configuration
├── wallet          wallet summary, ledger history, holds, captures, releases, top-ups
├── payment         orchestration, state machine, retry ladder, outbox, callbacks
│   ├── state       one class per life-cycle state
│   └── service     PaymentService, UnknownPaymentRetry*, OutboxEvent*, TopUpNetCallback*
├── biller          biller catalogue, services, input fields, bill inquiry
├── integration     BillerAdapter implementations + factory + gateway facade
├── fee             three fee strategies, fee admin, promotions
├── fraud           chain-of-responsibility handlers, blocks
├── notification    RabbitMQ consumer, templates, mock SMS/email/push providers
├── reconciliation  settlement ingestion, difference classification, nightly scheduler
├── support         KYC upgrade, account block/unblock, payment lookup
├── admin.config    system_config read/update
├── audit           audit writer
└── common          entities, repositories, events, exceptions, RabbitMQ and OpenAPI config
```

Two rules keep the monolith honest:

1. **The critical path is synchronous.** Fraud, fee and wallet calls run in-process inside one database transaction. There is no distributed saga to compensate, because there is nothing distributed about them.
2. **Everything after settlement is asynchronous.** Notifications, commission crediting and reconciliation consume events. A slow SMS provider cannot delay a payment response.

The reasoning behind this shape, and the alternatives that were rejected, are recorded in three ADRs under [`docs/adr/`](docs/adr).

### Request flow for `POST /api/payments`

```mermaid
flowchart TD
    A[POST /api/payments] --> B{Idempotency-Key<br/>already used?}
    B -- yes --> B1[Return existing payment, 200]
    B -- no --> C[Validate service, amount range,<br/>customer reference format]
    C --> D[Resolve caller role:<br/>CUSTOMER, AGENT, or on-behalf]
    D --> E[Fraud chain<br/>block → single limit → daily limit → velocity]
    E -- rejected --> R1[Rejected + audit + PAYMENT_FAILED event]
    E -- passed --> F[Fee or promotion calculation]
    F --> G[Hold funds in ledger<br/>posting key HOLD:PAYMENT:id]
    G -- insufficient --> R1
    G --> H[Commit transaction]
    H --> I[Dispatch to biller adapter<br/>outside the transaction]
    I --> J{Verified terminal answer?}
    J -- SUCCESS --> K[Complete, capture hold,<br/>fee income, commission, outbox]
    J -- FAILED --> L[Fail, release hold, refund]
    J -- no answer --> M[Unknown, hold kept, retry ladder]
```

The dispatch deliberately happens **outside** the transaction that created the hold. A slow biller therefore does not hold a database row lock for ten seconds, and a crash mid-dispatch leaves a `SentToBiller` payment that the retry worker recovers after 60 seconds.

---

## Payment life cycle

Eight states, each a class implementing `PaymentState`. Invalid transitions throw instead of being silently ignored.

```mermaid
stateDiagram-v2
    [*] --> Initiated: POST /api/payments
    Initiated --> FundsHeld: hold posted to ledger
    Initiated --> Rejected: fraud check or insufficient funds
    FundsHeld --> SentToBiller: dispatched to adapter
    SentToBiller --> Completed: verified success
    SentToBiller --> Failed: verified refusal
    SentToBiller --> Unknown: timeout, mismatch, or crash
    Unknown --> Completed: retry or settlement confirms
    Unknown --> Failed: retry or settlement refuses
    Failed --> Refunded: hold released
    Completed --> [*]
    Refunded --> [*]
    Rejected --> [*]
```

| State | Meaning | Who moves it |
|---|---|---|
| `Initiated` | Row created, nothing held yet | `PaymentService.preparePayment` |
| `FundsHeld` | Money is out of available balance and held | `PaymentService` |
| `SentToBiller` | Dispatched, no verified answer yet | `PaymentService` |
| `Completed` | Biller confirmed; hold captured; fee booked | `PaymentService`, retry service, callback service, reconciliation |
| `Failed` | Biller refused | same four paths |
| `Refunded` | Hold released back to available balance | same four paths |
| `Unknown` | No verifiable answer; hold retained | retry service, reconciliation |
| `Rejected` | Never dispatched; refused before any money moved | `PaymentService` |

Every transition also writes a `payment_status_history` row with the from-state, to-state, trigger code and actor. That table has a unique constraint on `(payment_id, to_status)`, which is a deliberate design commitment: **a payment cannot enter the same status twice.** It is why each recovery path checks the current status under a row lock before transitioning, rather than assuming it is the only writer.

---

## The money model

Money is never stored as a balance. `wallet` holds identity and currency; the balance is a query.

```
available_balance = Σ ledger_entry.available_delta
held_balance      = Σ ledger_entry.held_delta
```

Six entry types, each with a fixed sign convention:

| Entry type | `available_delta` | `held_delta` | When |
|---|---|---|---|
| `TOPUP` | `+amount` | `0` | Wallet funded by card simulation or agent cash |
| `HOLD` | `-amount` | `+amount` | Payment accepted, funds reserved |
| `HOLD_RELEASE` | `+amount` | `-amount` | Payment failed, funds returned |
| `CHARGE` | `0` | `-amount` | Payment completed, hold consumed |
| `FEE_INCOME` | `+fee` | `0` | Fee credited to the single `PLATFORM` wallet |
| `COMMISSION` | `+commission` | `0` | Agent's share credited to an `AGENT` wallet |

Why this holds up:

- **Append-only by force.** `TR_ledger_entry_no_update` and `TR_ledger_entry_no_delete` reject mutation at the database, not just in the service layer. The same triggers protect `payment_status_history`, `audit_log`, `biller_interaction` and `callback_event`.
- **Exact arithmetic.** Every monetary column is `DECIMAL`. `BigDecimal` throughout, and the bill amount is canonicalised to scale 2 with `RoundingMode.UNNECESSARY`, so an amount that would need rounding is rejected rather than quietly adjusted.
- **No cascading deletes.** The schema uses no `ON DELETE` actions at all. Financial history cannot disappear because a parent row was removed.
- **Idempotent postings.** The unique posting key is the concurrency control. Replaying any operation is harmless.
- **Platform wallet is singular.** `UX_wallet_single_platform` is a functional unique index, because MySQL would otherwise allow many `NULL` user IDs and therefore many platform wallets.

The one gap worth knowing: `WalletService.refundFunds` throws `UnsupportedOperationException` with the message *"Post-completion refunds are not enabled in the current ledger schema"*. Reversing a **completed** payment is not supported. Reversing a **held** one is, and that is what every failure path uses.

---

## Biller integration

Adding a biller means adding one class and one seed row. `PaymentService` knows nothing about protocols.

```
BillerGateway (facade)
   └── BillerAdapterFactory   resolves by biller code, case-insensitive
         ├── ElectroCoAdapter   REST/JSON, HMAC-signed, integer piasters
         ├── AquaCoAdapter      SOAP-style XML over HTTP, DOM parsing
         └── TopUpNetAdapter    async REST, signed callback
```

| Biller | Service | Protocol | Confirmation | Notes |
|---|---|---|---|---|
| **ElectroCo** | Electricity | REST / JSON, API v2 | Synchronous | HMAC-SHA256 `X-ElectroCo-Signature`; amounts travel as integer piasters; `PENDING` maps to `ACCEPTED` |
| **AquaCo** | Water | SOAP-style XML over HTTP | Synchronous | Hand-built envelope, hardened DOM parser, SOAP `<Fault>` mapped to a refusal; rejects overpayment |
| **TopUpNet** | Mobile top-up | REST / JSON | Asynchronous callback | `202 PENDING`, then a signed callback; HMAC-SHA256 over the exact raw body |
| **NetCo** | Internet | Daily batch CSV | Batch | Seeded **inactive**; no adapter implemented |

### The adapter contract

```java
public interface BillerAdapter {
    String getBillerCode();
    BillerInquiryResponse inquire(BillerInquiryRequest request);
    BillerPayResponse pay(BillerPayRequest request);
    BillerPayResponse queryStatus(String paymentRef);
    default void validateConfiguration() {}
}
```

Three conventions every adapter follows:

1. **Normalise into four outcomes.** `SUCCESS`, `FAILED`, `ACCEPTED` (async, still in flight) and `UNKNOWN` (cannot tell). The rest of the system never sees a protocol-specific status.
2. **Never throw on transport failure.** A timeout becomes `UNKNOWN` with the reason attached. An exception escaping an adapter would mean the payment state depends on where the exception was thrown, which is exactly the ambiguity the design removes.
3. **Verify before claiming a terminal result.** `verifyTerminalResponse` requires echoed fields to match. A response that cannot be tied to the payment is not evidence.

`BillerInquiryService` is separate from the payment path on purpose: it is `@Transactional(readOnly = true)`, runs the adapter call on a bounded daemon thread pool with a timeout, and has no wallet or ledger dependency. Inquiry cannot move money even if it is called in a loop.

### Adding a fourth biller

1. Implement `BillerAdapter`, return the biller code from `getBillerCode()`.
2. Implement `validateConfiguration()` if the adapter needs credentials.
3. Add a `biller` row and its `biller_service` rows with a fee rule.
4. Add the `service_input_field` rows that define the customer reference, and extend the field-key switch in `PaymentService` if the new biller needs a different reference field.

Nothing in `wallet`, `fraud`, `fee`, `notification` or `reconciliation` changes. That is NFR-4, and `docs/adr/ADR-001` explains why the boundary was drawn there.

---

## Reliability machinery

Four independent mechanisms, each covering a failure the others cannot.

| Mechanism | Problem it covers | Where |
|---|---|---|
| **Ledger posting keys** | The same movement attempted twice | `WalletServiceImpl` |
| **Idempotency key + unique constraint** | The same client request sent twice | `PaymentService`, `UQ_payment_customer_idempotency` |
| **Callback deduplication** | The biller delivering the same callback twice | `CallbackEventRecorder`, `callback_event` |
| **Transactional outbox** | Committed payment, unpublished event | `OutboxEventWorker` → RabbitMQ |
| **Retry ladder** | A payment whose outcome is genuinely unknown | `UnknownPaymentRetryWorker` |
| **Settlement reconciliation** | A disagreement nobody noticed | `ReconciliationService` |

### Outbox to RabbitMQ

```
payment committed ──▶ outbox_event (PENDING)  [same transaction]
                            │
                            ▼  every 5s
                     OutboxEventPublisher
                            │
              ┌─────────────┼─────────────┐
              ▼             ▼             ▼
   notification.queue  commission.queue  reconciliation.queue
              │             │             │
              ▼             ▼             ▼
        SMS/email/push   agent credit   event audit
              │
              ▼ (3 failed attempts)
             DLQ
```

The exchange is a durable topic, `paylink.events.exchange`, with routing keys `payment.completed` and `payment.failed`. Each consumer queue has its own dead-letter queue on `paylink.events.dlx`. Publisher confirms and returns are enabled, and listener retry is bounded at three attempts with exponential backoff.

### The retry ladder

`UnknownPaymentRetryWorker` polls every 30 seconds for payments in `Unknown` or `SentToBiller` whose `next_action_at` has passed.

- Default schedule: 1, 5 and 15 minutes, configurable via `retry.unknown.offsets_minutes`.
- Default maximum: 3 attempts, configurable via `retry.unknown.max_attempts`.
- After the ladder is exhausted, `next_action_at` is cleared and the payment is left for reconciliation.
- A payment stuck in `SentToBiller` is first moved to `Unknown` with the trigger `DISPATCH_RECOVERY_UNVERIFIED`, so a crashed dispatch is handled by the same ladder rather than by a special case.

### Reconciliation

A settlement file is a set of records: payment reference, reported amount, reported status. PayLink compares it against its own records and classifies every disagreement:

| Difference type | Meaning |
|---|---|
| `MISSING_IN_PAYLINK` | The biller settled a payment PayLink has no record of |
| `MISSING_IN_SETTLEMENT` | PayLink completed a payment the biller never settled |
| `AMOUNT_MISMATCH` | Both sides know the payment, amounts disagree |
| `STATUS_MISMATCH` | Both sides know the payment, statuses disagree |
| `DUPLICATE_ENTRY` | The same reference appears twice in the file |

Two behaviours are worth calling out:

- **It resolves `Unknown` payments.** A settlement line that confirms or refuses an `Unknown` payment settles it through the same service the retry ladder uses, so the ledger effect is identical whichever path got there first.
- **An `Unknown` payment missing from settlement is failed and refunded**, with the reason recorded. Silence from the biller plus absence from its own settlement file is treated as evidence of non-payment.

Files arrive either through `POST /api/reconciliation/run` with records in the body, or through `ReconciliationScheduler`, which scans `${reconciliation.settlement-dir}` nightly at 02:00 UTC, moves processed files to `processed/` and failures to `failed/`.

---

## Fraud, limits and account blocks

A chain of responsibility, assembled in `FraudService` and evaluated in order. Each link reads its thresholds from `system_config`, so limits change without a redeploy.

```
ActiveBlock ──▶ SinglePaymentLimit ──▶ DailyLimit ──▶ VelocityCheck
   │                  │                    │               │
account_block    global min/max      per-verification     count in window,
still active?    5 .. 10,000 EGP     daily cap, Cairo     then block 10 min
                                     calendar day
```

| Check | Rule | Configuration |
|---|---|---|
| Active block | Refuse if an unexpired, unlifted block exists | `account_block` |
| Single payment | Between 5 and 10,000 EGP | `payment.global_min_amount`, `payment.global_max_amount` |
| Daily limit | 5,000 EGP basic, 30,000 EGP verified, per Cairo calendar day | `limit.daily.basic`, `limit.daily.verified` |
| Velocity | More than 5 payments in 60 seconds blocks for 10 minutes | `velocity.max_payments`, `velocity.window_seconds`, `velocity.block_minutes` |

Three details that are easy to get wrong and are handled here:

- **The rejection must not poison the transaction.** `FraudService.validatePayment` runs with `noRollbackFor = FraudCheckException`, and the velocity block is written in a `REQUIRES_NEW` transaction. Without this, a fraud rejection would mark the caller's transaction rollback-only and surface as a 500 instead of a clean 422 with the payment recorded as `Rejected`.
- **"Day" means Cairo.** `DailyLimit` resolves the start of the day in `Africa/Cairo` and converts to UTC, so a customer's limit resets at local midnight, not at 02:00 or 03:00 local time.
- **"More than 5" means the sixth fails.** The comparison is `>`, so five payments in the window succeed and the sixth is refused.

Support staff can block and unblock accounts through `/api/support/users/{id}/block`, with guards: a reason is required, the expiry must be in the future, nobody can block themselves, and a `SUPPORT` user cannot block an `ADMIN`.

---

## Fees, promotions and agent commission

### Fee calculation

A strategy per rule type, selected by `fee_rule.rule_type`:

| Strategy | Rule | Seeded example |
|---|---|---|
| `FixedFeeStrategy` | Constant amount | Electricity and water: 2.50 EGP |
| `PercentageFeeStrategy` | Rate with optional floor | Mobile top-up: 1.5%, minimum 1 EGP |
| `TieredFeeStrategy` | Amount band lookup, inclusive upper bound | Internet: 2 EGP up to 200, 4 EGP above |

`ConfigurableFeeService` selects the strategy, rounds the fee half-up to scale 2, and returns a `FeeBreakdown` of base, fee and total. A promotion for the biller that is enabled and inside its date window zeroes the fee for that payment.

### Agent commission

An agent can pay on behalf of a customer, or top up a customer's wallet in cash. On a completed agent payment:

- `AgentCommissionCalculator` computes commission as `fee × commission.agent_rate` (seeded at 0.40, i.e. 40%), stored with scale 4.
- The commission is credited to the agent's wallet through the event path, using posting key `COMMISSION:PAYMENT:<id>:AGENT:<agentId>`, so a redelivered event cannot pay an agent twice.
- Role checks prevent spoofing: a customer cannot pass an `agentId`, and an agent cannot pass a different agent's ID.

---

## API reference

Base URL locally: `http://localhost:8085`. Every endpoint except the public ones requires `Authorization: Bearer <token>`.

Interactive documentation is generated by springdoc at `/swagger-ui.html`, with the raw document at `/v3/api-docs`.

### Public

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/auth/register` | Register a customer. Creates a `CUSTOMER` with `BASIC` verification and an EGP wallet |
| `POST` | `/api/auth/login` | Exchange credentials for a JWT (24h default) |
| `POST` | `/api/callbacks/topupnet` | TopUpNet async callback. Authenticated by HMAC signature, not by JWT |
| `GET` | `/health` | Plain-text liveness (`PayLink is UP!`) |
| `GET` | `/actuator/health` | Actuator health, including database and broker components |

### Payments

| Method | Path | Roles | Description |
|---|---|---|---|
| `POST` | `/api/payments` | CUSTOMER, AGENT | Create a payment. **Requires `Idempotency-Key` header.** `201` when created, `200` when replaying an existing one |
| `GET` | `/api/payments/{paymentReference}` | CUSTOMER, AGENT | One payment, scoped to the caller's own email |
| `GET` | `/api/payments` | CUSTOMER, AGENT | Caller's payment history, newest first |

```http
POST /api/payments
Authorization: Bearer <jwt>
Idempotency-Key: 6c1f4b0e-9f3a-4d2e-8b71-5a2e0d9c4f10
Content-Type: application/json

{
  "serviceId": 1,
  "billAmount": 352.50,
  "promotionId": null,
  "inputValues": { "1": "1002345678" }
}
```

`inputValues` maps a `service_input_field` ID to its value. The required field per biller is `meter_number` for ElectroCo, `billId` for AquaCo and `phone_number` for TopUpNet, and its format is validated against the field's `validation_pattern` plus, for TopUpNet, an Egyptian mobile pattern. The key is the field's database ID, so read `/api/billers/{id}/services` to get the real ones for your installation before copying this example.

```json
{
  "paymentReference": "PAY-1c9e7f2a-...",
  "status": "Completed",
  "amount": 352.50,
  "fee": 2.50,
  "totalAmount": 355.00,
  "message": "Payment completed",
  "createdAt": "2026-12-18T11:02:14.883Z"
}
```

### Wallet

| Method | Path | Roles | Description |
|---|---|---|---|
| `GET` | `/api/wallets/me` | CUSTOMER, AGENT | Available and held balance |
| `GET` | `/api/wallets/me/ledger` | CUSTOMER, AGENT | Ledger entries, newest first |
| `POST` | `/api/wallets/me/top-up` | CUSTOMER, AGENT | Self top-up. `SIMULATED_CARD` only |
| `POST` | `/api/agent/customers/{customerId}/top-up` | AGENT | Agent cash top-up for a customer |

### Bills and biller catalogue

| Method | Path | Roles | Description |
|---|---|---|---|
| `POST` | `/api/bills/inquiry` | any authenticated | Bill amount and fee preview. Read-only, cannot move money |
| `GET` | `/api/billers` | any authenticated | Active billers |
| `GET` | `/api/billers/{id}/services` | any authenticated | Services and their required input fields |
| `GET` | `/api/admin/billers` | ADMIN | All billers, including inactive |
| `GET` | `/api/admin/billers/{id}` | ADMIN | One biller |
| `POST` | `/api/admin/billers` | ADMIN | Create a biller |
| `PUT` | `/api/admin/billers/{id}` | ADMIN | Update a biller |
| `PATCH` | `/api/admin/billers/{id}/status` | ADMIN | Activate or deactivate |
| `POST` | `/api/admin/billers/{billerId}/services` | ADMIN | Create a service under a biller |
| `PATCH` | `/api/admin/billers/{billerId}/services/{serviceId}/status` | ADMIN | Activate or deactivate a service |

### Fees, promotions, configuration

| Method | Path | Roles | Description |
|---|---|---|---|
| `GET` | `/api/admin/fees` | ADMIN | Fee rules and tiers |
| `PUT` | `/api/admin/fees` | ADMIN | Replace a fee rule's tiers |
| `POST` | `/api/admin/promotions` | ADMIN | Create a promotion for a biller and date window |
| `GET` | `/api/admin/config` | ADMIN | All `system_config` keys |
| `PUT` | `/api/admin/config/{configKey}` | ADMIN | Update one key. Takes effect immediately |

### Support and reconciliation

| Method | Path | Roles | Description |
|---|---|---|---|
| `GET` | `/api/support/payments/{paymentReference}` | SUPPORT, ADMIN | Payment with full status history |
| `PATCH` | `/api/support/users/{id}/block` | SUPPORT, ADMIN | Block an account with a reason and expiry |
| `PATCH` | `/api/support/users/{id}/unblock` | SUPPORT, ADMIN | Lift a block |
| `PATCH` | `/api/admin/users/{id}/kyc` | ADMIN, SUPPORT | Promote `BASIC` to `VERIFIED` |
| `POST` | `/api/reconciliation/run` | ADMIN, SUPPORT | Reconcile a settlement file |
| `GET` | `/api/reconciliation/reports` | ADMIN, SUPPORT | Past reconciliation reports, filterable |

### Error shape

All errors are produced by one `@RestControllerAdvice`, so the shape is consistent:

```json
{
  "status": 422,
  "error": "Unprocessable Entity",
  "message": "Insufficient available balance to hold funds",
  "path": "/api/payments"
}
```

| Domain exception | Status |
|---|---|
| `ResourceNotFoundException` | `404` |
| `IllegalArgumentException`, validation failure | `400` |
| `FraudCheckException`, `InsufficientFundsException` | `422` |
| `NoActiveHoldException`, `IllegalStateException` | `409` |
| `AccessDeniedException` | `403` |

---

## Data model

24 tables, created by Flyway in `src/main/resources/db/migration`.

| Group | Tables |
|---|---|
| **Identity** | `users`, `wallet`, `account_block`, `top_up` |
| **Catalogue** | `biller`, `biller_service`, `service_input_field`, `fee_rule`, `fee_tier`, `promotion` |
| **Payment** | `payment`, `payment_input_value`, `payment_status_history`, `biller_interaction`, `callback_event` |
| **Money** | `ledger_entry` |
| **Events** | `outbox_event`, `notification`, `notification_attempt` |
| **Reconciliation** | `settlement_file`, `settlement_record`, `reconciliation_difference` |
| **Operations** | `audit_log`, `system_config` |

### Migrations

| Version | Contents |
|---|---|
| `V1__init_schema.sql` | All 24 tables, constraints, foreign keys, immutability triggers |
| `V2__init_indexes.sql` | 36 indexes, including the pending-outbox and next-action-at paths |
| `V3__init_seed.sql` | Mandatory structural rows (the platform wallet) and configurable defaults from the brief |
| `V4__add_duplicate_entry_difference_type.sql` | Widens the difference-type check to allow `DUPLICATE_ENTRY` |
| `V5__seed_aquaco_bill_id_input.sql` | Adds the AquaCo `billId` input field |

### Schema rules that matter

- **`ddl-auto=validate`.** Hibernate validates the schema at startup against the entities. A drift between a migration and an entity fails the boot instead of corrupting data at runtime.
- **Immutability triggers.** `ledger_entry`, `payment_status_history`, `audit_log`, `biller_interaction` and `callback_event` reject `UPDATE` and `DELETE` at the database.
- **Case-sensitive codes.** Tables default to `utf8mb4_0900_bin`, so `Completed` and `completed` are different strings. Status comparisons in the code are written to match exactly. `users.email` alone is case-insensitive.
- **No `ON DELETE` actions anywhere.** Financial history cannot vanish through a cascade.
- **No demo data.** `V3` seeds structure and configuration only. Users, wallets, payments, ledger entries, notifications and settlement files are deliberately absent. The first `ADMIN` must be created through a real registration path, because the password needs a real hash.

`docs/PayLink - Database Design Notes (MySQL edition).pdf` carries the full rationale, constraint tags and the list of implementation assumptions that were left open.

---

## Design patterns

Five patterns carry the design, each solving a specific problem rather than decorating the code.

### 1. State, for the payment life cycle

`PaymentState` with one implementation per status, resolved by `PaymentStateFactory`. Each state exposes only the transitions it permits; everything else throws `IllegalStateException`.

The value is that a new guard rule lives in one class instead of being spread across `if/else` in three services, and an illegal transition is a loud failure rather than a silent status assignment.

### 2. Strategy, for fees

`FeeCalculationStrategy` with `FixedFeeStrategy`, `PercentageFeeStrategy` and `TieredFeeStrategy`. `ConfigurableFeeService` picks by rule type.

Adding a fourth fee model is one class and one enum value. The pricing rules live in the database, so an admin can change them without a release.

### 3. Chain of Responsibility, for fraud

`FraudCheckHandler` with four concrete handlers wired head to tail in `FraudService`. Each handler either throws or delegates to the next.

A new check is a class and one `.setNext()` call. Because the chain is built from injected beans, a handler can be reordered or removed without touching the payment code.

### 4. Adapter and Factory, for billers

`BillerAdapter` hides three genuinely different protocols behind four normalised outcomes. `BillerAdapterFactory` collects every adapter bean at startup and resolves by code. `BillerGateway` is the single facade the payment code depends on.

This is the pattern that makes NFR-4 true: the ElectroCo API v2 migration (renamed fields, piasters, HMAC signing) was confined to `ElectroCoAdapter` and touched nothing outside the integration package.

### 5. Observer, for post-payment effects

`PAYMENT_COMPLETED` and `PAYMENT_FAILED` are domain events. Producers do not know who consumes them. Notification, commission and reconciliation each subscribe to the routing key they care about.

Implemented with a transactional outbox rather than direct publishing, so the event and the state change commit together.

Two supporting patterns are used where they earn their place: **Repository** through Spring Data JPA, and **Transactional Outbox** as described above.

---

## Tech stack

| Layer | Choice |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 4.2 (Web MVC, Data JPA, Validation, Security, Actuator, AMQP) |
| Database | MySQL 8.0 with Flyway migrations |
| Messaging | RabbitMQ 3.13, topic exchange with per-consumer dead-letter queues |
| Auth | JWT via jjwt 0.12.6, BCrypt password hashing, method-level `@PreAuthorize` |
| API docs | springdoc-openapi 3.0.0 |
| Mapping | MapStruct 1.6.3, Lombok |
| XML | Jackson `dataformat-xml` plus a hardened DOM parser for AquaCo |
| Build | Maven wrapper (`./mvnw`), Checkstyle, JaCoCo |
| Runtime | Docker, Docker Compose |
| CI | GitHub Actions |

Three mock billers live in `mocks/`, each an independent Spring Boot application with its own Dockerfile, tests and port. They are not stubs returning constants: the TopUpNet simulator has configurable failure modes, async callback delivery with HMAC signing, and a replay endpoint.

---

## Running PayLink

### Prerequisites

Docker and Docker Compose. Nothing else.

### Start the stack

```bash
git clone https://github.com/EngYassen06/PayLink-Project.git
cd PayLink-Project
cp .env.example .env
```

Fill in every value in `.env`. Compose refuses to start when a required secret is missing, and it is written to refuse: `MYSQL_PASSWORD:?must be set` fails loudly rather than falling back to a default.

```bash
# generate real values, one per installation
openssl rand -hex 32   # JWT_SECRET
openssl rand -hex 24   # ELECTROCO_API_SECRET
openssl rand -hex 24   # TOPUPNET_API_SECRET
openssl rand -hex 24   # TOPUPNET_CALLBACK_SECRET
```

```bash
docker compose up --build
```

Flyway creates the schema on first start. The stack is ready when `paylink-app` reports healthy, roughly 45 to 90 seconds on a cold build.

| What | URL |
|---|---|
| API | `http://localhost:8085` |
| Health | `http://localhost:8085/health` |
| Actuator | `http://localhost:8085/actuator/health` |
| Swagger UI | `http://localhost:8085/swagger-ui.html` |

Only the application is published to the host. MySQL, RabbitMQ and all three mock billers are reachable only on the internal `paylink-net` network, so there is no accidental database or admin port on your machine.

### First payment, end to end

```bash
# 1. register
curl -s -X POST http://localhost:8085/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"fullName":"Test User","email":"test@example.com","phone":"01012345678","password":"Str0ngPass!23"}'

# 2. top up the wallet (SIMULATED_CARD)
curl -s -X POST http://localhost:8085/api/wallets/me/top-up \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"method":"SIMULATED_CARD","amount":500.00}'

# 3. see what the electricity bill is, and what the fee will be
curl -s -X POST http://localhost:8085/api/bills/inquiry \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"billerId":1,"serviceId":1,"inputValues":{"1":"1002345678"},"amount":352.50}'

# 4. pay it
curl -s -X POST http://localhost:8085/api/payments \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" \
  -H 'Content-Type: application/json' \
  -d '{"serviceId":1,"billAmount":352.50,"inputValues":{"1":"1002345678"}}'
```

Repeat step 4 with the **same** `Idempotency-Key` and you get `200` with the original payment instead of a second charge. That is the behaviour worth testing by hand.

The service and field IDs above are illustrative. `V3__init_seed.sql` inserts electricity, water, mobile top-up and an inactive internet service, and `V5` adds the AquaCo `billId` field, but the numeric IDs depend on insertion order. Call `/api/billers` and then `/api/billers/{id}/services` and use the IDs those return.

### Run without Docker

You need MySQL 8 and RabbitMQ on `localhost`, plus a `paylink` database. MySQL must run with `log_bin_trust_function_creators=1` because the migrations create triggers.

```bash
./mvnw spring-boot:run
```

Without RabbitMQ, `/actuator/health` returns `503` because the RabbitMQ health indicator reports the broker down. The payment path still works; notifications and commission do not.

### The mock billers on their own

Each mock is a standalone Maven project:

```bash
cd mocks/electroco && ./mvnw test
cd mocks/AquaCo    && ./mvnw test
cd mocks/toUpNet   && ./mvnw test
```

Their contracts are documented in [`docs/mock-billers.md`](docs/mock-billers.md), which is the authority for field names, signing rules and status values. Two things worth knowing before writing an integration test against them:

- **ElectroCo** signs requests. `POST /api/v2/payments` signs the exact raw JSON bytes; `GET` requests sign `"GET:" + path`. Missing or wrong signatures return `401`.
- **TopUpNet** always calls back to its own configured `TOPUPNET_CALLBACK_URL`, and a `callbackUrl` in the request body is ignored. That is a deliberate anti-SSRF measure in the simulator.

---

## Configuration

### Environment variables

| Variable | Used by | Required |
|---|---|---|
| `MYSQL_DATABASE`, `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD` | MySQL container | Yes |
| `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | RabbitMQ container and app | Yes |
| `JWT_SECRET` | App | Yes in Compose |
| `ELECTROCO_API_SECRET` | App and ElectroCo mock | Yes |
| `TOPUPNET_API_SECRET` | App and TopUpNet mock | Yes |
| `TOPUPNET_CALLBACK_SECRET` | App and TopUpNet mock | Yes |
| `TOPUPNET_CALLBACK_URL` | TopUpNet mock | No, defaults to `http://app:8080/api/callbacks/topupnet` |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | App | No, defaults for local runs |
| `SPRING_RABBITMQ_HOST`, `SPRING_RABBITMQ_PORT` | App | No |
| `JWT_EXPIRATION_MS` | App | No, defaults to 86400000 |
| `NOTIFICATION_MOCK_SMS_FAIL`, `NOTIFICATION_MOCK_PUSH_FAIL`, `NOTIFICATION_MOCK_EMAIL_FAIL` | App | No, default `false`. Set to `true` to exercise the retry and `UNDELIVERED` paths |

The API secrets on the app and on each mock must match, or every call fails authentication.

### `system_config` keys

Business rules live in the database, not in code. Admin updates take effect on the next request.

| Key | Seeded value | Meaning |
|---|---|---|
| `payment.global_min_amount` | `5` | Minimum single payment, EGP |
| `payment.global_max_amount` | `10000` | Maximum single payment, EGP |
| `limit.daily.basic` | `5000` | Daily cap for `BASIC` accounts |
| `limit.daily.verified` | `30000` | Daily cap for `VERIFIED` accounts |
| `commission.agent_rate` | `0.40` | Agent commission as a fraction of the fee |
| `velocity.max_payments` | `5` | Payments allowed inside the window |
| `velocity.window_seconds` | `60` | Velocity window |
| `velocity.block_minutes` | `10` | Duration of an automatic block |
| `biller.default_timeout_seconds` | `10` | Fallback when `biller.timeout_seconds` is null |
| `retry.unknown.offsets_minutes` | `1,5,15` | Re-query ladder for `Unknown` payments |
| `retry.unknown.max_attempts` | `3` | Maximum re-queries before reconciliation |
| `notification.max_retries` | `3` | Attempts before a notification is `UNDELIVERED` |

Other tunables are plain properties: `payment.retry.poll-ms` (30000), `payment.outbox.poll-ms` (5000), `notification.retry.max-attempts` (3), `reconciliation.cron` (`0 0 2 * * *`, UTC) and `reconciliation.settlement-dir` (`./settlements`).

---

## Testing and quality gates

**50 test classes, 292 test methods**, split between fast unit tests and integration tests that run against a real MySQL instance.

| Layer | Approach |
|---|---|
| Unit | Mockito for services and controllers: `PaymentServiceTest`, `UnknownPaymentRetryServiceTest`, `TopUpNetCallbackServiceTest`, `ConfigurableFeeServiceTest`, `DailyLimitTest`, `VelocityCheckTest`, and the rest |
| Adapter | Real HTTP against a local `com.sun.net.httpserver.HttpServer`, so signing, timeouts and malformed responses are exercised without a network dependency |
| Integration | `@SpringBootTest` against MySQL: wallet concurrency, transaction boundaries, callback ordering, retry flows, the full TopUpNet round trip |
| Contract | `AuditCoverageTest` asserts that every wallet movement and admin action actually writes an audit row |

Some of the more interesting cases the suite pins down:

- Two concurrent payments against one wallet, where one must fail cleanly rather than overdraw.
- A callback arriving **before** the dispatch response, which must not throw and must not double-capture.
- A duplicate callback, which must be a no-op.
- A biller response that does not echo the right amount or reference, which must become `Unknown`, not `Completed`.
- The transaction boundary around dispatch, so a biller timeout does not roll back the hold.

### Gates

```bash
./mvnw clean compile
./mvnw checkstyle:check
./mvnw test
./mvnw jacoco:check@check
```

- **Checkstyle** enforces unused and redundant imports, empty blocks, mandatory braces and simplified boolean expressions. `failOnViolation=true`.
- **JaCoCo** enforces a line-coverage ratio of **0.71** over an explicit include list of domain and service classes: payment service and state, wallet, fraud, fee services and strategies, biller services, notification service, reconciliation service, audit, auth, admin config and the JWT filter. The gate is scoped deliberately: it holds the business logic to the bar without failing CI on generated DTOs and configuration classes. The report is uploaded as a CI artifact on every run.

### CI

`.github/workflows/ci.yml` runs two jobs on every push and on pull requests to `main`:

1. **`test-mock-billers`** builds and tests each mock biller in a matrix.
2. **`build-lint-test`** provisions a MySQL 8 service, compiles, lints, runs the full suite, checks coverage, and builds the Docker image.

A third job, **`deploy-local`**, runs on push to `main` on a self-hosted runner: `docker compose up -d --build`, then polls `/actuator/health` for two minutes and prints the app logs if it never comes up.

---

## Deployment

Local Compose is the supported deployment, and it is the one the project was delivered on.

- **[`docs/deployment-and-rollback.md`](docs/deployment-and-rollback.md)** covers the pre-deployment checklist, the health checks, application-only rollback by image tag or commit, and database rollback. Flyway migrations are immutable: the guide uses a compensating forward migration in shared environments and a dump restore locally.
- **[`docs/deployment-comparison.md`](docs/deployment-comparison.md)** compares local Compose against a single VM and managed containers across cost, scaling and risk, with a recommendation per stage and a migration path.

Two operational notes that matter more than they look:

- **Scheduled workers assume one instance.** The outbox publisher, retry worker and reconciliation scheduler are `@Scheduled` and not leader-elected. Running several app replicas will have them all work the same rows. The ledger posting keys and status guards make that harmless rather than corrupting, but it is duplicated work. Extracting the workers or adding a lock is the change to make before scaling out.
- **Backups are not automatic.** The MySQL volume persists across `docker compose down`, but `docker compose down -v` wipes it. Take a dump before any deploy that carries a migration.

---

## Repository layout

```
.
├── src/main/java/com/paylink/paylink_backend/   245 classes, package-per-domain
├── src/main/resources/
│   ├── application.properties                   all defaults, env-overridable
│   └── db/migration/                            V1 schema, V2 indexes, V3 seed, V4-V5
├── src/test/java/                               50 test classes, 292 test methods
├── mocks/
│   ├── electroco/                               REST/JSON, HMAC, piasters   (9001)
│   ├── AquaCo/                                  SOAP-style XML              (9002)
│   └── toUpNet/                                 async REST + callback       (9003)
├── docs/
│   ├── requirements.md                          stakeholders, NFRs, FR-1..FR-28
│   ├── mock-billers.md                          the authoritative biller contracts
│   ├── deployment-and-rollback.md               deploy, verify, roll back
│   ├── deployment-comparison.md                 local vs VM vs managed containers
│   ├── perf-benchmark-results.txt               recorded load test output
│   ├── prompt-log.md                            AI-assisted engineering log, 11 entries
│   ├── adr/                                     ADR-001..003 and the quality analysis
│   ├── design/                                  PlantUML: use case, domain, modules, ERD, sequences, states
│   └── PayLink - Database Design Notes (MySQL edition).pdf
├── scripts/MockBillerPerfTest.java              standalone load generator
├── docker-compose.yml                           6 services on paylink-net
├── Dockerfile                                   multi-stage build, Java 17 JRE runtime
├── pom.xml
└── checkstyle.xml
```

### The performance benchmark

`docs/perf-benchmark-results.txt` records a real run of `scripts/MockBillerPerfTest.java`:

```
Target:        topupnet (http://localhost:9003)
Load:          100 req/s x 60s = 6000 requests, 128 threads
Achieved:      99.92 req/s, 6000/6000 completed
Statuses:      6000 x HTTP 202, 0 unexpected, 0 transport errors
Latency (ms):  p50=45.34  p95=51.18  p99=1854.87  max=2461.51
Verdict:       PASS (>= 95% of target RPS, >= 99% expected status)
```

Read it for what it is: a load test of the **mock TopUpNet biller**, not of PayLink's own `POST /api/payments`. It establishes that the simulator can sustain 100 req/s and that the harness is sound. It does not establish PayLink's own throughput, and the p99 of 1.85 s against a p50 of 45 ms shows the long tail such a test produces.

---

## Documentation

| Document | What it answers |
|---|---|
| [`docs/requirements.md`](docs/requirements.md) | Who the system is for, six non-functional requirements, and FR-1 to FR-28 as user stories with acceptance criteria |
| [`docs/adr/ADR-001-architecture-style.md`](docs/adr/ADR-001-architecture-style.md) | Why a modular monolith rather than microservices |
| [`docs/adr/ADR-002-module-communication.md`](docs/adr/ADR-002-module-communication.md) | Why sync calls for the critical path and an outbox for everything after it |
| [`docs/adr/ADR-003-data-ownership.md`](docs/adr/ADR-003-data-ownership.md) | Why one schema with logical module ownership |
| [`docs/adr/quality-analysis.md`](docs/adr/quality-analysis.md) | Performance, availability and modifiability, with the trade-offs named |
| [`docs/mock-billers.md`](docs/mock-billers.md) | Exact contracts for all three mock billers, including signing |
| [`docs/deployment-and-rollback.md`](docs/deployment-and-rollback.md) | Deploy, verify, roll back, tear down |
| [`docs/deployment-comparison.md`](docs/deployment-comparison.md) | Cost, scaling and risk across three deployment options |
| [`docs/prompt-log.md`](docs/prompt-log.md) | Eleven AI-assisted engineering entries, each recording what was generated, why it was wrong, and what was changed |
| `docs/design/*.puml` | Use case, domain class, module, ERD, payment sequence, refund sequence, state machine |
| `docs/PayLink - Database Design Notes (MySQL edition).pdf` | Table-by-table design rationale, constraint tags, and the assumptions left open |

The prompt log is worth a look if you are evaluating the engineering process rather than just the code. It records rejected AI output with the specific defect that caused the rejection: a rollback-poisoning fraud check, an off-by-one velocity threshold, a callback race that returned a 500, a memory-unbounded dedup set. The fixes are in the history.

---

## Scope, and what is deliberately not here

PayLink is a university year-work project, built in two phases by a four-person team: requirements and DevOps foundation by 25 November 2026, the working system with tests, patterns, ADRs and a change request by 18 December 2026. It runs end to end against three mock billers on a laptop. It is not a production payment processor, and the gaps are known rather than hidden.

**Not implemented**

| Gap | Detail |
|---|---|
| Post-completion refunds | `WalletService.refundFunds` throws `UnsupportedOperationException`. Reversing a **held** payment works and is used by every failure path; reversing a **completed** one is not supported. FR-27 (refund request with support approval) is not delivered. |
| Admin daily financial totals | FR-28 has no endpoint. Per-customer daily spend exists as a query used by `DailyLimit`, but there is no admin totals view. |
| NetCo internet biller | Seeded inactive with no adapter. The `TIERED` fee rule exists and is tested, but no active service uses it. |
| Real payment rails | Self top-up is `SIMULATED_CARD` only. There is no card gateway integration. Agent cash top-up is the only other funding path. |
| Real notification providers | SMS, email and push go to mock senders that log and can be told to fail on demand. The retry and `UNDELIVERED` machinery around them is real. |
| Settlement file ingestion | Records arrive in a request body or a mounted directory. No SFTP, no biller pull API. |

**Known limitations**

- **Token lifecycle.** JWTs are issued and validated, but there is no refresh token, no logout, and no revocation list. `application.properties` carries a development default for `JWT_SECRET`, so an installation that forgets to override it shares a signing key with every other such installation. Compose refuses to start without it, which is the mitigation.
- **CORS is not configured.** The backend is built for a same-origin or server-side client. A browser frontend on another origin needs an explicit configuration.
- **No HTTP-layer rate limiting.** Velocity is enforced per account inside the payment path, which protects wallets but not the API surface.
- **Scheduled workers are single-instance.** As described under [Deployment](#deployment).
- **One database, one broker.** Both are single points of failure in this deployment, which `docs/adr/quality-analysis.md` states plainly rather than working around.
- **Statuses are strings, not an enum.** `payment.status` is a `VARCHAR(12)` with a check constraint, and the state machine resolves it through `PaymentStateFactory`. It works, and it is why every transition is explicit, but a typo is a runtime failure rather than a compile error.

---

## Team

| Name | ID |
|---|---|
| Ahmed Bakr | 20250907 |
| Ahmed Emad | 20250916 |
| Mohamed Mahmoud | 20250915 |
| Yassen Mohamed | 20240663 |

### Working conventions

- `main` is protected. Work happens on feature branches and merges by pull request: 60 merges out of 182 commits.
- A teammate reviews every pull request before merge.
- AI assistance is disclosed in the commit message when it wrote more than half of a change, and every AI-assisted interaction is recorded in `docs/prompt-log.md`.
