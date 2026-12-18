# PayLink Technical Documentation

**Document date:** 2026-12-17  
**Project:** PayLink bill-payment and digital-wallet backend  
**Evidence standard:** This guide describes the checked-in implementation. A business requirement or README statement is not treated as implemented unless the current source supports it.

> **Scope note:** This is a source-grounded reference, not a claim that every planned product feature is complete. Where the source does not establish behavior, the text says so. Endpoint examples use illustrative identifiers, amounts, and tokens.

## Contents

- [1. Project overview](#1-project-overview)
- [2. Technologies and runtime architecture](#2-technologies-and-runtime-architecture)
- [3. API conventions and access control](#3-api-conventions-and-access-control)
- [4. PayLink API reference](#4-paylink-api-reference)
- [5. Mock-biller API reference](#5-mock-biller-api-reference)
- [6. Execution flows](#6-execution-flows)
- [7. Payment lifecycle and ledger](#7-payment-lifecycle-and-ledger)
- [8. Biller integration layer](#8-biller-integration-layer)
- [9. Database and domain model](#9-database-and-domain-model)
- [10. Security](#10-security)
- [11. Tests and validation](#11-tests-and-validation)
- [12. Implementation notes, gaps, and discrepancies](#12-implementation-notes-gaps-and-discrepancies)
- [13. Source map](#13-source-map)

## 1. Project overview

PayLink is a Java/Spring backend for Egyptian-pound wallet funding and bill payment. Customers can hold a wallet balance, submit a payment against a configured biller service, and review their payment history. The payment path applies fees and fraud checks, places funds on hold in a ledger, calls a protocol-specific biller adapter, and either captures the hold, releases it following a definitive refusal, or preserves it while the outcome remains unknown. It also contains account-support operations, reconciliation of settlement records, and asynchronous notification and commission processing.

The repository includes three independent mock billers:

| Mock | Domain | Protocol | Local container port |
|---|---|---|---:|
| ElectroCo | Electricity | REST/JSON | 9001 |
| AquaCo | Water | SOAP-style XML over HTTP | 9002 |
| TopUpNet | Mobile top-up | REST/JSON with callback | 9003 |

NetCo appears in seeded catalog/configuration data as an inactive `BATCH_CSV` biller; no NetCo adapter or CSV ingest API was found in the current implementation.

### Business capabilities found in code

- Customer registration and login, customer wallets, and signed bearer JWTs.
- Simulated-card and agent-cash wallet top-ups; balances are derived from ledger entries.
- Biller and service catalog administration, fee rules, and promotions.
- Payment initiation with idempotency, dynamic service-input collection, biller integration, and payment status history.
- Unknown-outcome retries and TopUpNet callback handling.
- Account blocks, customer KYC promotion, and support payment lookup.
- Transactional outbox publication to RabbitMQ for completed/failed payment events.
- Mock SMS, email, and push notification senders with retry/status recording.
- Settlement reconciliation from JSON request records against stored PayLink payments.

The following are **not** implemented as described in the README or requirements: a customer-facing bill-inquiry REST endpoint; a CSV settlement upload/parser; a production SMS/email/push provider; a post-completion refund ledger operation; and a persistent settlement/event projection driven by the reconciliation RabbitMQ listener.

## 2. Technologies and runtime architecture

### Technology stack

| Area | Implementation |
|---|---|
| Language/runtime | Java 17 for the main application, ElectroCo, and TopUpNet; Java 21 for AquaCo |
| Framework | Spring Boot 4.2.0; Spring MVC, Spring Data JPA, Bean Validation, Spring Security, Actuator |
| Persistence | MySQL 8 / InnoDB, Hibernate schema validation, Flyway SQL migrations |
| Messaging | Spring AMQP with RabbitMQ durable exchanges, queues, bindings, and dead-letter queues |
| Authentication | JJWT HMAC-signed JWT, BCrypt password encoder |
| External biller clients | Spring `RestClient`; AquaCo XML parsing via DOM and SOAP-style envelopes |
| API description | Springdoc OpenAPI / Swagger UI |
| Mapping/boilerplate | MapStruct and Lombok |
| Testing | JUnit/Spring test starters, Mockito-style tests, local HTTP test servers, RabbitMQ test support |
| Packaging | Maven wrappers per application; Dockerfiles and Docker Compose |
| CI | GitHub Actions: main app build/checkstyle/tests with MySQL and an independent mock-biller test matrix |

### Runtime topology

```mermaid
flowchart LR
  Client[Web or mobile client] -->|HTTPS in deployment / HTTP locally| App[PayLink Spring Boot app :8080]
  App -->|JPA and SQL| DB[(MySQL 8)]
  App -->|AMQP| MQ[(RabbitMQ)]
  App -->|REST JSON| Electro[ElectroCo :9001]
  App -->|SOAP XML| Aqua[AquaCo :9002]
  App -->|Async REST JSON| TopUp[TopUpNet :9003]
  TopUp -->|HMAC-signed JSON callback| App
  MQ --> Notify[Notification consumer]
  MQ --> Commission[Commission consumer]
  MQ --> Recon[Reconciliation event listener]
```

In the Compose network, biller URLs are `http://electroco:9001`, `http://aquaco:9002`, and `http://topupnet:9003`; TopUpNet's configured callback URL is `http://app:8080/api/callbacks/topupnet`. The TopUpNet simulator is internal to the Compose network and does not publish port 9003. Compose supplies local-development defaults for `TOPUPNET_API_SECRET` and `TOPUPNET_CALLBACK_SECRET`; both can be overridden via environment variables. The app publishes port 8080 as host port 8085. The main app defaults to MySQL and RabbitMQ on `localhost` when run outside Compose.

`GET /health` is a simple application-controller response. `/actuator/health` includes Spring health contributors and can return HTTP 503 when RabbitMQ or another configured dependency is unhealthy. Running locally therefore requires MySQL and RabbitMQ, not just the Java process.

### Package/module responsibilities

| Package | Responsibility |
|---|---|
| `auth` | Registration/login, JWT generation/validation, security filter chain |
| `wallet` | Wallet summary, funding/top-ups, ledger-derived balances, holds/captures/releases |
| `payment` | Payment orchestration, state transitions, callback processing, retries, outbox, commissions |
| `integration` | Biller adapter contract, factory, gateway, ElectroCo/AquaCo/TopUpNet clients |
| `biller` | Biller catalog and service management; DTOs and MapStruct mapping |
| `fee` | Configurable fixed/percentage/tiered fee strategies; fee and promotion administration |
| `fraud` | Chain of checks for blocks, single-payment limit, daily limit, and velocity |
| `notification` | Payment event consumption, templates, channel dispatch, attempts and mock senders |
| `support` | Account blocking/unblocking and customer KYC verification |
| `reconciliation` | Settlement record ingestion/comparison, reports, discrepancies, event listener |
| `audit` | Audit record creation for selected administrative actions |
| `common` | JPA entities/repositories, RabbitMQ configuration/events, exceptions and shared response |
| `mocks/*` | Independently runnable biller simulators with their own persistence/configuration/tests |

### Cross-module communication

1. Synchronous REST requests reach controllers and application services.
2. Payment orchestration calls `BillerGateway`; the factory selects one registered adapter by normalized biller code.
3. Spring Data/JPA repositories persist payment/domain data. Wallet balance is computed by summing ledger deltas.
4. On terminal payment completion/failure, `PaymentService` saves an outbox event in the same transaction as the state/ledger work.
5. `OutboxEventWorker` polls pending events; `OutboxEventPublisher` publishes to RabbitMQ; notification, commission, and reconciliation listeners receive the messages.
6. TopUpNet sends a separate HTTP callback directly to `/api/callbacks/topupnet`. The receiver processes it synchronously and returns `200 OK`.

## 3. API conventions and access control

### Content types and headers

- PayLink REST request/response bodies are JSON (`Content-Type: application/json`, `Accept: application/json`).
- Protected PayLink endpoints require `Authorization: Bearer <JWT>`.
- `POST /api/payments` additionally requires `Idempotency-Key: <opaque key>`; the database allows at most 64 characters.
- TopUpNet callback JSON is authenticated with an HMAC-SHA256 `X-Callback-Signature` header.
- AquaCo accepts `text/xml` or `application/xml` on `POST /ws/water` and emits `text/xml`.
- ElectroCo and TopUpNet mocks use JSON for REST request/response bodies.

### Authentication policy

`SecurityConfig` permits `/health`, `/actuator/health`, Swagger/OpenAPI paths, `/api/auth/**`, and `/api/callbacks/**`. All other request paths require authentication. Method-level checks further restrict administration/support/agent endpoints. See [Security](#10-security) for JWT and role detail.

### Standard PayLink error response

Controller/service exceptions are translated by `GlobalExceptionHandler` to JSON with this shape (the `validationErrors` field is absent/null except for Bean Validation failures):

```json
{
  "timestamp": "2026-12-17T10:20:30Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Service ID is required",
  "path": "/api/payments",
  "validationErrors": {
    "serviceId": "Service ID is required"
  }
}
```

| Exception class | HTTP status | Error label / behavior |
|---|---:|---|
| `ResourceNotFoundException` | 404 | `Not Found` |
| `DuplicateResourceException` | 409 | `Conflict` |
| `IllegalStateException` | 409 | `Conflict` |
| `NoActiveHoldException` | 409 | `Conflict` |
| `IllegalArgumentException` | 400 | `Bad Request` |
| `MethodArgumentNotValidException` | 400 | `Validation Failed`, per-field `validationErrors` |
| `InsufficientFundsException` | 422 | `Insufficient Funds` |
| `FraudCheckException` | 422 | Uses fraud reason code as error label when present |
| `InvalidCredentialsException` | 401 | `Unauthorized` |
| `AccessDeniedException` | 401 unauthenticated / 403 authenticated | `Authentication is required` / permission denied |
| Other `Exception` reaching controller advice | 500 | `Internal Server Error`; the implementation includes the exception message |

Security-filter rejections can occur before MVC exception advice. Framework binding/transport errors not covered by the explicit validation handler may follow the global generic handler.

## 4. PayLink API reference

Base URL in Compose: `http://localhost:8085`. The handlers below are from `src/main/java/com/paylink/paylink_backend`.

### Endpoint directory

| Method | Path | Controller method | Access | Request | Success |
|---|---|---|---|---|---|
| POST | `/api/auth/register` | `AuthController.register` | Public | `RegisterRequest` JSON | 201 `AuthResponse` |
| POST | `/api/auth/login` | `AuthController.login` | Public | `LoginRequest` JSON | 200 `AuthResponse` |
| GET | `/api/billers` | `BillerController.getActiveBillers` | Authenticated | None | 200 `BillerDto[]` |
| GET | `/api/billers/{id}/services` | `BillerController.getServicesByBillerId` | Authenticated | Integer `id` path | 200 `BillerServiceDto` |
| GET | `/api/admin/billers` | `BillerController.getAllBillers` | `ADMIN` | None | 200 `BillerDto[]` |
| GET | `/api/admin/billers/{id}` | `BillerController.getBillerById` | `ADMIN` | Integer `id` path | 200 `BillerDto` |
| POST | `/api/admin/billers` | `BillerController.createNewBiller` | `ADMIN` | `CreateBillerRequest` JSON | 201 `BillerDto` |
| PUT | `/api/admin/billers/{id}` | `BillerController.updateBiller` | `ADMIN` | Integer `id`; `CreateBillerRequest` JSON | 200 `BillerDto` |
| PATCH | `/api/admin/billers/{id}/status` | `BillerController.updateBillerStatus` | `ADMIN` | `isActive` JSON | 200 `BillerDto` |
| POST | `/api/admin/billers/{billerId}/services` | `BillerController.createBillerService` | `ADMIN` | Integer `billerId`; `CreateBillerServiceRequest` JSON | 201 `BillerServiceResponse` |
| PATCH | `/api/admin/billers/{billerId}/services/{serviceId}/status` | `BillerController.updateBillerServiceStatus` | `ADMIN` | IDs; `isActive` JSON | 200 `BillerServiceResponse` |
| GET | `/api/wallets/me` | `WalletController.getMyWallet` | `CUSTOMER`, `AGENT` | None | 200 `WalletSummaryResponse` |
| POST | `/api/wallets/me/top-up` | `WalletController.topUpMyWallet` | `CUSTOMER`, `AGENT` | `TopUpRequest` JSON | 200 `WalletSummaryResponse` |
| POST | `/api/agent/customers/{customerId}/top-up` | `WalletController.topUpCustomerWallet` | `AGENT` | `customerId`; `AgentCashTopUpRequest` JSON | 200 `WalletSummaryResponse` |
| GET | `/api/wallets/me/ledger` | `WalletController.getMyLedgerHistory` | `CUSTOMER`, `AGENT` | None | 200 `LedgerEntryResponse[]` |
| POST | `/api/payments` | `PaymentController.createPayment` | Authenticated | `Idempotency-Key`; `PaymentRequest` JSON | 201 new; 200 idempotent replay |
| GET | `/api/payments/{paymentReference}` | `PaymentController.getPayment` | Authenticated; own payment only | Reference path | 200 `PaymentResponse` |
| GET | `/api/payments` | `PaymentController.getPaymentHistory` | Authenticated; own payments | No query parameters | 200 `PaymentResponse[]` |
| GET | `/api/support/payments/{paymentReference}` | `SupportPaymentController.getPaymentWithHistory` | `SUPPORT`, `ADMIN` | Reference path | 200 `PaymentLookupResponse` |
| POST | `/api/callbacks/topupnet` | `TopUpNetCallbackController.receiveCallback` | Public route; valid `X-Callback-Signature` HMAC required | `TopUpNetCallbackRequest` JSON | 200 empty body; 401 missing/invalid signature; 400 invalid callback |
| PATCH | `/api/admin/users/{id}/kyc` | `KycController.verifyUser` | `ADMIN` | Customer `id` path; no body | 200 message JSON |
| PATCH | `/api/support/users/{id}/block` | `AccountBlockController.blockUser` | `SUPPORT`, `ADMIN` | `BlockUserRequest` JSON | 200 message JSON |
| PATCH | `/api/support/users/{id}/unblock` | `AccountBlockController.unblockUser` | `SUPPORT`, `ADMIN` | User `id` path; no body | 200 message JSON |
| GET | `/api/admin/fees` | `FeeAdminController.getAllFees` | `ADMIN` | None | 200 `FeeRule[]` |
| PUT | `/api/admin/fees` | `FeeAdminController.updateFee` | `ADMIN` | `FeeUpdateRequest` JSON | 200 `FeeRule` |
| POST | `/api/admin/promotions` | `PromotionAdminController.createPromotion` | `ADMIN` | `PromotionCreateRequest` JSON | 200 `Promotion` |
| POST | `/api/reconciliation/run` | `ReconciliationController.runReconciliation` | `ADMIN` | `RunReconciliationRequest` JSON | 201 `ReconciliationReportResponse` |
| GET | `/api/reconciliation/reports` | `ReconciliationController.getReports` | `ADMIN` | Optional `billerId`, `settlementDate` query | 200 report array |
| GET | `/health` | `HealthController.health` | Public | None | 200 plain text |
| GET | `/actuator/health` | Spring Actuator | Public | None | 200 or 503 health document |
| GET | `/actuator/info` | Spring Actuator | Authenticated under current security matchers | None | Exposed by Actuator; exact response depends on info contributors |

Swagger/OpenAPI routes (`/swagger-ui/**`, `/swagger-ui.html`, `/v3/api-docs/**`) are also public tooling endpoints. No application endpoints using `DELETE` were found.

### Request fields and validation

#### Authentication

`POST /api/auth/register`

```json
{
  "fullName": "Mina Hassan",
  "email": "mina@example.test",
  "phone": "01012345678",
  "password": "example-password"
}
```

| Field | Type | Required and validation |
|---|---|---|
| `fullName` | string | Required, nonblank |
| `email` | string | Required, nonblank, valid email syntax |
| `phone` | string | Required, nonblank; normalized by trimming, no phone-format validator |
| `password` | string | Required, nonblank, minimum 6 characters |

Registration creates a `CUSTOMER` with `BASIC` verification and an EGP customer wallet. Client-supplied role/verification is not accepted. Duplicate email/phone returns 409. `POST /api/auth/login` takes required `email` (valid email) and `password` (nonblank); invalid credentials return 401.

Both return:

```json
{
  "token": "<signed-JWT>",
  "email": "mina@example.test",
  "fullName": "Mina Hassan",
  "role": "CUSTOMER"
}
```

#### Wallet

`TopUpRequest` for `POST /api/wallets/me/top-up`:

| Field | Type | Required and validation |
|---|---|---|
| `amount` | decimal | Required, at least 1.00; service rejects more than two fractional digits |
| `method` | enum string | Required: `SIMULATED_CARD` or `AGENT_CASH`; this self endpoint accepts only `SIMULATED_CARD` |
| `agentId` | integer or null | Optional; must be null for self-service simulated-card top-up |

`AgentCashTopUpRequest` has `amount` (required decimal, minimum 1.00). The path identifies the credited customer; the authenticated AGENT is recorded as the top-up agent. The service validates roles and user existence.

Wallet summary response:

```json
{
  "walletId": 14,
  "userId": 31,
  "currency": "EGP",
  "availableBalance": 1250.00,
  "heldBalance": 75.00
}
```

Ledger rows contain `entryId`, `entryType`, `availableDelta`, `heldDelta`, nullable `paymentId`, nullable `topUpId`, and `createdAt`. The endpoint returns the entire descending ledger list; no pagination/query filters are implemented.

#### Payment

`POST /api/payments` takes a required `Idempotency-Key` header and:

```json
{
  "serviceId": 2,
  "billAmount": 75.00,
  "promotionId": null,
  "inputValues": {
    "1": "MTR-10001"
  },
  "agentId": null
}
```

| Field | Type | Required and validation |
|---|---|---|
| `serviceId` | integer | Required; referenced service must exist |
| `billAmount` | decimal | Required, greater than 0; fraud checks then enforce configured global range |
| `promotionId` | integer/null | Optional in DTO; current orchestration does not use this request value |
| `inputValues` | object map of integer field IDs to string values | Optional map structurally; a required, active input configured on the service must have a nonblank value |
| `agentId` | integer/null | Optional; if supplied, must resolve to a user with `AGENT` role |

The `Idempotency-Key` is scoped to the authenticated customer in the database uniqueness rule. Replays return the original payment response with HTTP 200 without repeating a hold/payment; first requests return HTTP 201 even if the resulting payment is `Unknown`.

```json
{
  "paymentReference": "PAY-1b9cc0e3-...",
  "status": "Completed",
  "amount": 75.00,
  "fee": 2.50,
  "totalAmount": 77.50,
  "message": "Payment completed",
  "createdAt": "2026-12-17T10:20:30Z"
}
```

`GET /api/payments/{paymentReference}` returns the same projection but only for the authenticated customer. `GET /api/payments` returns that projection for the authenticated customer's payments, newest first. Missing/foreign reference is 404.

`PaymentLookupResponse` from the support endpoint has `{ "payment": <PaymentResponse>, "statusHistory": [...] }`. Each history row contains `fromStatus`, `toStatus`, `trigger`, `changedBy` (display name or null for system changes), and `changedAt`.

#### Biller catalog administration

`CreateBillerRequest` (POST and PUT):

| Field | Type | Required and validation |
|---|---|---|
| `name` | string | Nonblank, maximum 100 |
| `code` | string | Nonblank, maximum 30; normalized uppercase |
| `integrationType` | string | Required; exactly `REST_JSON`, `SOAP_XML`, `ASYNC_REST`, or `BATCH_CSV` |
| `timeoutSeconds` | integer/null | Optional; if set, positive |
| `callbackWaitSeconds` | integer/null | Optional; if set, positive |

Create-service JSON fields: `code` (nonblank, max 50), `name` (nonblank, max 100), `category` (nonblank, max 30), `minAmount` and `maxAmount` (required positive decimals; minimum cannot exceed maximum), `feeRuleId` (required positive integer and must exist). New service is created inactive. `PATCH .../status` bodies for billers/services are `{ "isActive": true }`; the Boolean is required.

`BillerDto` fields: `id`, `code`, `name`, `integrationType`, `isActive`, `timeoutSeconds`, `callbackWaitSeconds`, `createdAt`. `BillerServiceDto` fields: `billerId`, `billerCode`, `billerName`, `services[]`; each `ServiceDto` exposes `id`, `name`, `category`, `minAmount`, `maxAmount`, `isActive`, and `inputFields[]`. Input-field objects expose `id`, `fieldKey`, `label`, `dataType`, `required`, `validationPattern`, and `displayOrder`. The service DTO does not expose a service code.

Failures include 400 validation/invalid range, 404 unknown biller/service/fee rule, and 409 duplicate biller/service code. Catalog methods use repositories and mappers; service creation/status updates are transactional.

#### Support, fees, promotions, and reconciliation

- `BlockUserRequest`: `reason` required/nonblank/max 500 chars; `blockedUntil` optional ISO-8601 instant and must be future if present. No body is used to unblock.
- KYC and block/unblock successes return `{"message":"Customer verified successfully"}`, `{"message":"User blocked successfully"}`, or `{"message":"User unblocked successfully"}`.
- `FeeUpdateRequest`: `{ "id": 1, "fixedAmount": 2.50, "percentageRate": null, "minFee": null, "tiers": null }`. Rule-type-dependent validation is in the controller: FIXED requires nonnegative `fixedAmount`; PERCENTAGE requires nonnegative `percentageRate` and `minFee`; TIERED requires nonempty tiers, nonnegative fees, positive non-null bounds, and a final tier whose `upperBound` is null. A tier has `{ "upperBound": 200.00, "feeAmount": 2.00 }`. The update endpoint returns the JPA `FeeRule` entity; its fields are `id`, `name`, `ruleType`, `fixedAmount`, `percentageRate`, `minFee`, `createdAt`.
- `PromotionCreateRequest`: `billerId`, `name`, `startsAt`, `endsAt`, optional `isEnabled`. The controller requires a biller ID, nonblank name, both dates, and `endsAt` strictly after `startsAt`; omitted `isEnabled` becomes false. It returns a saved `Promotion` entity (ID, biller reference, name, dates, enabled flag, created time). This endpoint returns HTTP 200, not 201.
- `RunReconciliationRequest`: `billerId` integer required; `settlementDate` ISO date required; `fileName` nonblank/max 260; `records` required list. Each record requires `paymentReference` nonblank/max 40, positive `reportedAmount`, and nonblank `reportedStatus` max 30.
- `GET /api/reconciliation/reports` accepts optional integer `billerId` and ISO date `settlementDate`. It has no pagination.

Reconciliation result fields are `settlementFileId`, `billerId`, `billerCode`, `settlementDate`, `fileName`, `status`, `receivedAt`, `totalRecords`, `matchedCount`, `differenceCount`, and `discrepancies[]`. Each discrepancy contains `differenceId`, nullable `settlementRecordId`, nullable `paymentId`, `paymentReference`, `differenceType`, `detail`, `reviewStatus`, and `createdAt`.

Example:

```json
{
  "settlementFileId": 8,
  "billerId": 2,
  "billerCode": "AQUACO",
  "settlementDate": "2026-12-16",
  "fileName": "aquaco-2026-12-16.csv",
  "status": "DISCREPANCIES_FOUND",
  "receivedAt": "2026-12-17T10:20:30Z",
  "totalRecords": 2,
  "matchedCount": 1,
  "differenceCount": 1,
  "discrepancies": [{
    "differenceId": 41,
    "settlementRecordId": 9,
    "paymentId": 17,
    "paymentReference": "PAY-...",
    "differenceType": "AMOUNT_MISMATCH",
    "detail": "Amount mismatch ...",
    "reviewStatus": "OPEN",
    "createdAt": "2026-12-17T10:20:30Z"
  }]
}
```

Reconciliation HTTP errors include 400 invalid payload, 404 unknown biller, 409 duplicate file, and 403 for a non-admin authenticated caller.

## 5. Mock-biller API reference

Mock services have no authentication configured. Their status/error payloads are part of the simulator contract and differ from the PayLink error format. The source of truth is each mock's controller, DTO, service, and `docs/mock-billers.md`; note the callback-path discrepancy in [Section 12](#12-implementation-notes-gaps-and-discrepancies).

### ElectroCo (port 9001; Java 17)

| Method/path | Handler | Request | Success / errors |
|---|---|---|---|
| GET `/health` | `HealthController.health` | None | 200 `{"status":"UP","service":"electroco"}` |
| GET `/api/v1/bills/{meterNumber}` | `BillController.getBill` | Meter path | 200 bill; 404 meter/bill not found |
| PUT `/api/v1/bills/{meterNumber}/reading` | `BillController.updateReading` | `{"currentReading": 1580.5}`; required decimal, no lower bound annotation | 200 bill; 400 invalid reading/body; 404 meter missing |
| POST `/api/v1/payments` | `PaymentController.submitPayment` | See schema below | 200 payment response, including simulated `FAILED`; 400 validation/business request error; 404 missing meter; 409 reused reference with different data |
| GET `/api/v1/payments/{paymentRef}` | `PaymentController.getPaymentStatus` | Reference path | 200 status; 404 unknown reference |
| GET `/api/v1/settlement` | `SettlementController.getSettlement` | None | 200 settlement summary |
| GET `/api/v1/admin/config` | `SimulationController.getConfig` | None | 200 current simulation settings |
| PATCH `/api/v1/admin/config` | `SimulationController.updateConfig` | Nullable `delayMs` (0..60000), nullable `failureMode` enum | 200 updated settings; 400 validation/invalid enum |

Payment request:

```json
{"paymentRef":"PAY-101","meterNumber":"MTR-10001","amount":50.00}
```

All three fields are required; `paymentRef` and `meterNumber` nonblank; `amount` at least 0.01. Response fields: `paymentRef`, `meterNumber`, decimal `amount`, `currency`, enum `status` (`SUCCESS`, `FAILED`, `PENDING`), and `message`. The simulator actually returns `SUCCESS` or `FAILED` from its payment service. Payment reference reuse is idempotent only when meter and amount match; otherwise 409. Exact amount must match the generated bill. The bill response has `meterNumber`, `customerName`, `amountDue`, `currency` (`EGP`), and bill `status`.

Settlement response fields: `currency`, `totalTransactions`, `successfulTransactions`, `failedTransactions`, `totalSuccessfulAmount`, and `transactions[]`; each transaction has `paymentRef`, `meterNumber`, `amount`, `status`, `createdAt`.

### AquaCo (port 9002; Java 21)

There is a single HTTP route: `POST /ws/water` (`WaterSoapController.processSoap`), accepting `text/xml` or `application/xml` and responding as `text/xml`. Operations are selected by child element in the SOAP body. All non-health/admin/settlement business operations use configured simulated delay (random 2000-4000 ms by default) and can return an HTTP 503 SOAP fault in `ALWAYS_FAIL` mode.

Envelope form:

```xml
<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
  <soap:Body>
    <GetWaterBillRequest><accountNumber>ACC-10001</accountNumber></GetWaterBillRequest>
  </soap:Body>
</soap:Envelope>
```

| SOAP operation | Required XML values | Successful body/result | Fault HTTP status examples |
|---|---|---|---|
| `GetWaterBillRequest` | `accountNumber` | `GetWaterBillResponse`: `billId`, `accountNumber`, `subscriberName`, `address`, `consumptionCubicMeters`, `amount`, `currency`, `billingPeriod`, `dueDate`, `status` (`UNPAID`/`PAID`), `paymentRef` (null until paid) | 400 missing account; 404 no bill |
| `PayWaterBillRequest` | `billId`, `paymentRef`, decimal `amount` | `PayWaterBillResponse`: `billId`, `accountNumber`, `paymentRef`, `amount`, `currency`, `status`, `paidAt`, `message` | 400 invalid/partial/overpayment; 404 unknown bill; 409 reference reused for a different bill or paid with different ref |
| `GetPaymentStatusRequest` | `paymentRef` | `GetPaymentStatusResponse`: `paymentRef`, `billId`, `status`, `amount`, `paidAt` | 400 missing ref; 404 unknown ref |
| `GetSettlementRequest` | Empty marker element | `GetSettlementResponse`: `currency`, `totalPaidBills`, `totalCollectedAmount`, `transactions[]` of payment responses | 200 |
| `UpdateAdminConfigRequest` | Optional `delayMs`, `failureMode` | `UpdateAdminConfigResponse`: `delayMs`, `failureMode`, `message` | 200; invalid XML can return malformed request fault |
| `HealthCheckRequest` | Empty marker element | `HealthCheckResponse`: `status`, `service`, `timestamp` | 200 |

Faults use a SOAP `Fault` with `faultcode` and `faultstring`; malformed XML is returned as HTTP 400 with a `soap:Client` fault. `ALWAYS_FAIL` returns HTTP 503 and a SOAP server fault. AquaCo data is in-memory repository data; the mock tests reset configuration/data between requests.

### TopUpNet (port 9003; Java 17)

| Method/path | Handler | Request | Success / errors |
|---|---|---|---|
| GET `/health` | `HealthController.health` | None | 200 `status`, `service`, `timestamp` |
| POST `/api/v1/topups` | `TopUpController.topUp` | `TopUpRequest` JSON; `X-API-Key` header | 202 `TopUpResponse`; 400 validation; 401 unauthorized; 409 conflicting reuse of reference |
| GET `/api/v1/topups/{paymentRef}` | `TopUpController.getStatus` | Reference path | 200 `TopUpResponse`; 404 unknown reference |
| POST `/api/v1/topups/{paymentRef}/callback` | `TopUpController.replayCallback` | No body | 202 empty; 404 unknown transaction; 409 no final callback payload |
| GET `/api/v1/settlement` | `SettlementController.getSettlement` | None | 200 settlement summary |
| GET `/api/v1/admin/config` | `AdminConfigController.getConfig` | None | 200 delay/failure mode/message |
| PATCH `/api/v1/admin/config` | `AdminConfigController.updateConfig` | Nullable `delayMs`, `failureMode` | 200 updated config; no Bean Validation constraints are declared |

Request:

```json
{
  "paymentRef": "PAY-102",
  "phoneNumber": "01012345678",
  "amount": 50.00
}
```

`POST /api/v1/topups` requires `X-API-Key` matching the configured `TOPUPNET_API_SECRET`. `paymentRef` and `phoneNumber` are nonblank. Phone must match `^01[0125][0-9]{8}$`; amount is required and constrained to 5.00..1000.00. A legacy caller-supplied `callbackUrl` is ignored. Response fields are `paymentRef`, `phoneNumber`, `operator`, `amount`, `currency`, `status` (`PENDING`, `SUCCESS`, `FAILED`), `callbackDelivered`, and `message`.

TopUpNet atomically stores by payment reference, phone, and amount. A repeated request with the same phone and amount returns the stored transaction; a different phone or amount yields 409. New requests are processed asynchronously. After delay, the worker stores a final state and callback payload, then POSTs that exact JSON only to the configured `TOPUPNET_CALLBACK_URL`. The callback replay endpoint re-signs and POSTs the stored payload to that same fixed URL without changing the transaction state/timestamps and returns 202.

Settlement fields: `currency`, `totalTransactions`, `successfulTransactions`, `failedTransactions`, `pendingTransactions`, `totalSuccessfulAmount`, and `transactions[]` (`TopUpResponse`).

### Exact TopUpNet callback contract (mock to PayLink)

| Property | Implemented value |
|---|---|
| HTTP request | `POST` to the configured `TOPUPNET_CALLBACK_URL`; callers cannot select the destination |
| Default PayLink receiver | `http://app:8080/api/callbacks/topupnet` in Compose; the PayLink route is `/api/callbacks/topupnet` |
| Headers | `Content-Type: application/json`; `X-Callback-Signature` containing lowercase hex HMAC-SHA256 of the exact raw body |
| Signature key | Shared `TOPUPNET_CALLBACK_SECRET`; PayLink rejects missing/invalid signatures with 401 before parsing or settlement |
| Callback status values | Lowercase `"success"` or `"failed"` |
| Receiver success | HTTP 200 with no response body |
| Duplicate processing | Payment-state guard ignores callbacks after a terminal state and logs; no second hold/capture/release/outbox posting |

Body emitted by `TopUpAsyncWorker` and accepted by `TopUpNetCallbackRequest`:

```json
{
  "paymentRef": "PAY-102",
  "phoneNumber": "01012345678",
  "operator": "VODAFONE",
  "amount": 50.00,
  "currency": "EGP",
  "status": "success",
  "failureReason": null,
  "completedAt": "2026-12-17T10:20:30Z"
}
```

`paymentRef`, `phoneNumber`, `operator`, `currency`, `status` are required nonblank strings; `amount` is required decimal; `completedAt` is required ISO-8601 instant; `failureReason` is nullable string. The service validates the payment reference, TopUpNet biller, amount, stored wallet currency, stored `phone_number`, and a completion time no earlier than payment creation or more than five minutes in the future. Valid duplicates are ignored and logged.

## 6. Execution flows

### Registration and login

```mermaid
sequenceDiagram
  actor Client
  participant C as AuthController
  participant S as AuthService
  participant U as UserRepository
  participant W as WalletRepository
  participant J as JwtService
  Client->>C: POST /api/auth/register or /login
  C->>S: Validated request
  S->>U: Normalize email/phone and check duplicates or load by email
  S->>S: BCrypt encode / verify password
  opt Registration
    S->>U: Save CUSTOMER/BASIC user
    S->>W: Save EGP customer wallet
  end
  S->>J: Sign JWT (email subject, role claim, expiry)
  J-->>C: AuthResponse
  C-->>Client: 201 registration / 200 login
```

Registration work is `@Transactional`: user and wallet creation participate in one database transaction. Login reads the user and verifies the BCrypt hash; failed credentials are 401.

### Payment creation and completion

1. `PaymentController.createPayment` requires the idempotency header and obtains the authenticated email from the SecurityContext.
2. `PaymentService.createPaymentWithStatus` first returns an existing payment for the same customer/key. Otherwise it loads the customer, their wallet, and service; resolves a required active service input value; optionally resolves an AGENT; finds an active promotion for that service's biller; calculates fee; and creates an `Initiated` payment and status-history row.
3. Input values are persisted using the `(payment_id, field_id)` key. Fraud checks run under a wallet lock. Insufficient funds/fraud transition the payment to `Rejected`, record history/outbox, and throw (transactions are configured not to roll back those expected exception paths).
4. `WalletService.holdFunds` locks the customer's wallet and writes one `HOLD` ledger row for bill amount plus fee. The application transitions `Initiated -> FundsHeld -> SentToBiller` and persists each status-history event.
5. The gateway calls the adapter. `SUCCESS` transitions to `Completed`, captures the hold, snapshots agent commission when applicable, and saves an outbox event. `FAILED` transitions through `Failed -> Refunded`, releases the hold, and records the failed event. Timeout, network/5xx, adapter `UNKNOWN`, or TopUpNet `ACCEPTED` falls into `Unknown`; funds remain held and a retry is scheduled.
6. The controller returns `PaymentResponse`. Terminal-event consumers act asynchronously after outbox publication.

```mermaid
sequenceDiagram
  actor Client
  participant PC as PaymentController
  participant PS as PaymentService
  participant F as FraudService chain
  participant W as WalletService / ledger
  participant G as BillerGateway + adapter
  participant DB as MySQL
  participant O as Outbox worker / publisher
  participant MQ as RabbitMQ
  participant C as Notification and commission consumers
  Client->>PC: POST /api/payments + Idempotency-Key
  PC->>PS: createPaymentWithStatus
  PS->>DB: Check idempotency and load user, wallet and service
  PS->>PS: fee/promotion + customer input
  PS->>DB: Insert Initiated payment with input values and history
  PS->>F: validatePayment (wallet lock)
  F-->>PS: pass or fraud/limit rejection
  PS->>W: holdFunds(total)
  W->>DB: Lock wallet and insert HOLD once
  PS->>DB: Record sent-to-biller state after holding funds
  PS->>G: pay(payment reference, service reference, amount)
  alt confirmed
    G-->>PS: SUCCESS
    PS->>W: captureHold
    W->>DB: insert CHARGE
    PS->>DB: Completed + history + outbox
  else definitive refusal
    G-->>PS: FAILED
    PS->>W: releaseHold
    W->>DB: insert HOLD_RELEASE
    PS->>DB: Record failed and refunded states with history and outbox
  else ambiguous or accepted
    G-->>PS: UNKNOWN/ACCEPTED/exception
    PS->>DB: Unknown with nextActionAt and held funds
  end
  PS-->>Client: 201 PaymentResponse
  O->>DB: Lock and claim pending outbox event
  O->>MQ: Publish payment event
  O->>DB: Mark event PUBLISHED
  MQ-->>C: Deliver event asynchronously
```

The payment-create method itself has a database transaction. Service helpers also use transactions; with Spring's default propagation they generally join the caller transaction unless explicitly configured otherwise. The biller HTTP call is external and cannot be rolled back with the database; unknown-state retries and callbacks address the resulting uncertainty.

### Unknown-status retry

`UnknownPaymentRetryWorker` polls every configured `payment.retry.poll-ms` (default 30 seconds), selecting `Unknown` payments whose `nextActionAt` is due. It asks `PaymentRepository.findQueryInfo` for biller/reference, then `BillerGateway.queryStatus`.

- `SUCCESS`: lock payment, transition `Unknown -> Completed`, capture hold, record history and outbox, snapshot/emit commission information if applicable.
- `FAILED`: only a definitive adapter refusal transitions `Unknown -> Failed -> Refunded`; release hold once and save failed outbox.
- `ACCEPTED`, `UNKNOWN`, missing lookup data, caught exception/timeout: remain `Unknown`; increment retry count and schedule the next configured offset. After the configured maximum (seed default 3) clear `nextActionAt`; funds remain held for reconciliation.
- The default offsets are `1,5,15` minutes. A 12-second delayed-status integration test exercises the strict adapter timeout path and verifies that the payment stays Unknown and is not refunded.

### TopUpNet callback

`TopUpNetCallbackController.receiveCallback` verifies the raw-body HMAC-SHA256 signature before parsing and validating JSON, delegates to `PaymentService.processTopUpNetCallback`, then returns 200. The service validates lowercase terminal status, locks the payment row by reference, checks biller, amount, wallet currency, stored phone number, and completion time, and only processes states `SentToBiller` or `Unknown`.

- `success`: transition to `Completed`, clear retry action, capture hold, write history/outbox, and prepare commission if agent-associated.
- `failed`: transition to `Failed`, persist failure reason, clear retry action, release hold, transition to `Refunded`, and write failure outbox.
- Any callback after a terminal/non-waiting state is logged and ignored. Row locking and the state check provide application-level idempotency.
- Unknown payment reference returns 404; invalid status, transaction details, or completion time returns 400. The route is `permitAll` at the Spring Security layer but requires a valid HMAC signature at the controller.

### Notifications and commission

Payment completion/failure outbox events are published by a scheduled worker every 5 seconds by default (up to 100 pending per poll). `OutboxEventPublisher` locks a pending row, deserializes `PAYMENT_COMPLETED`/`PAYMENT_FAILED`, sends to `paylink.events.exchange` with routing key `payment.completed` or `payment.failed`, and marks the row PUBLISHED in a transaction.

RabbitMQ bindings fan payment events to:

- `notification.payment.queue`: `NotificationEventConsumer` delegates to `NotificationService`, which resolves user/payment, renders a template, and calls all registered channel senders. Existing `SENT`/`UNDELIVERED` notifications are not resent. Attempts are recorded; transient failures retry up to `notification.retry.max-attempts` (default 3). The current senders are mock/logging providers.
- `commission.payment.queue`: `CommissionOutboxProcessor` checks the event/payment, then credits an AGENT wallet with an idempotent `COMMISSION` ledger row. Commission is 40% of fee in current payment calculations.
- `reconciliation.payment.queue`: `PaymentEventConsumer` only logs and keeps an in-memory bounded set of processed keys. It does not persist event projections; settlement comparison independently queries authoritative payment records.

Queues are durable and configured with DLX/DLQ bindings. Spring Rabbit listener retry is enabled with 1s initial interval, multiplier 2, max 10s, and 3 retries. The outbox allows retry if publishing fails before the row is marked published. Consumers should be understood as at-least-once delivery; database uniqueness/idempotency guards protect notification/commission side effects.

### Reconciliation

`POST /api/reconciliation/run` accepts settlement records directly as JSON; no CSV file is uploaded or parsed. `ReconciliationService` runs transactionally:

1. Validate biller and reject duplicate `(biller_id, file_name)`.
2. Save `SettlementFile` in `PROCESSING`.
3. For each supplied record, match the exact PayLink `paymentReference`; persist a settlement row.
4. Record `MISSING_IN_PAYLINK` for unknown references, `DUPLICATE_ENTRY` for repeated matching references, `STATUS_MISMATCH` for incompatible terminal statuses, and `AMOUNT_MISMATCH` when reported amount differs from the payment bill amount.
5. Query completed PayLink payments in the biller's settlement date window and mark absent references `MISSING_IN_SETTLEMENT`.
6. Set file status `MATCHED` or `DISCREPANCIES_FOUND`, audit the operation, and return a report.

Compatible success spellings are `COMPLETED`, `SUCCESS`, `SETTLED`; failure spellings are `FAILED`, `FAILURE`, `REJECTED`. A payment status other than `Completed`, `Failed`, or `Rejected` does not match these settlement outcomes. Differences are stored `OPEN`; no HTTP review/resolve endpoint was found.

## 7. Payment lifecycle and ledger

### Status vocabulary and transitions

PayLink stores payment status as a string, constrained in MySQL to:

`Initiated`, `FundsHeld`, `SentToBiller`, `Completed`, `Failed`, `Unknown`, `Rejected`, `Refunded`.

The primary implemented paths are:

```text
Initiated -> FundsHeld -> SentToBiller -> Completed
                                      -> Failed -> Refunded
                                      -> Unknown -> Completed
                                                 -> Failed -> Refunded
Initiated -> Rejected
```

`PaymentStateFactory` selects a state class, whose permitted actions reject illegal transitions with `IllegalStateException` (409). `Unknown` is deliberately not treated as a definitive refusal. `Accepted` is an adapter outcome, not a persisted PayLink payment status; the current payment orchestration treats any response other than explicit `SUCCESS` or `FAILED` as `Unknown`.

### Ledger semantics

Wallet balances are projections of `ledger_entry` deltas, not mutable balance columns:

- available balance = sum of `available_delta` for the wallet
- held balance = sum of `held_delta` for the wallet
- top-up: `TOPUP`, positive available delta
- payment hold: `HOLD`, available decreases and held increases by total bill plus fee
- successful charge: `CHARGE`, held decreases
- definitive pre-completion refusal: `HOLD_RELEASE`, held decreases and available increases
- agent commission: `COMMISSION`, positive delta to the agent wallet

Posting keys are unique and used for idempotency (for example `HOLD:PAYMENT:<id>`, `CHARGE:PAYMENT:<id>`, and `COMMISSION:PAYMENT:<id>:AGENT:<id>`). The ledger schema is append-only via database triggers. `FEE_INCOME` is allowed by the schema enum/check but no Java writer was found.

### Idempotency, callbacks, timeouts, and refunds

- API creation idempotency is `(customer_id, idempotency_key)` and payment reference is independently unique.
- ElectroCo mock payments are idempotent by biller reference plus request data; AquaCo replays an exact same bill/reference payment; TopUpNet stores a transaction keyed by reference and rejects conflicting phone/amount.
- Main application gateway timeout/connect/read limits are 10 seconds. An unknown payment retains the hold and is retried/reconciled, not automatically refunded.
- TopUpNet callback terminal transitions are guarded by a row lock plus current-state check; duplicates log and have no second ledger posting.
- The `Refunded` status currently follows release of a held payment before final capture; `WalletService.refundFunds` explicitly throws `UnsupportedOperationException` for post-completion refunds. No completed-payment refund flow is implemented.
- Settlement reconciliation records and reports differences but does not automatically settle, refund, or change payment state.

## 8. Biller integration layer

### Shared interface and selection

`BillerAdapter` defines:

- `getBillerCode()`
- `inquire(BillerInquiryRequest)`
- `pay(BillerPayRequest)`
- `queryStatus(String paymentRef)`

Unified inquiry records contain biller code/reference, customer name, amount, currency, and status. Unified payment responses contain string status, biller reference, and message. Status outcomes used by adapters are `SUCCESS`, `FAILED`, `ACCEPTED`, and `UNKNOWN`.

`BillerAdapterFactory` constructor-injects the registered adapter list, normalizes codes by trim/uppercase, and maps each code to an adapter. `BillerGatewayImpl` delegates inquiry/payment/status calls. Unknown codes throw `UnsupportedBillerException`. There is no biller-code switch in the factory.

| Adapter | Biller code | Protocol/request path | Timeout | Key mapping |
|---|---|---|---|---|
| `ElectroCoAdapter` | `ELECTROCO` | GET `/api/v1/bills/{meterNumber}`, POST `/api/v1/payments`, GET `/api/v1/payments/{paymentRef}` | 10s connect and read | 4xx on payment is `FAILED`; lookup errors, 5xx, connection/timeout, unexpected statuses are `UNKNOWN`; only `PENDING` maps to `ACCEPTED` |
| `AquaCoAdapter` | `AQUACO` | SOAP XML POST `/ws/water` with inquiry/payment/status operation tags | 10s connect and read | `PAID` maps success; payment SOAP faults/4xx map `FAILED`; status faults and HTTP errors map `UNKNOWN`; DOM parser disables DTD/external entity/XInclude expansion |
| `TopUpNetAdapter` | `TOPUPNET` | POST `/api/v1/topups`, GET `/api/v1/topups/{paymentRef}` | 10s connect and read | Sends `X-API-Key`; pending -> `ACCEPTED`; success -> `SUCCESS`; failed -> `FAILED`; status lookup errors -> `UNKNOWN` |

Default service base URLs are configured through `biller.electroco.base-url`, `biller.aquaco.base-url`, and `biller.topupnet.base-url`. TopUpNet request authentication uses `biller.topupnet.api-secret`; callback signing uses `biller.topupnet.callback-secret`. The simulator's fixed callback destination is configured by `TOPUPNET_CALLBACK_URL`.

### ElectroCo wire format

Request uses `paymentRef`, `meterNumber`, and decimal `amount`. A normal response has `paymentRef`, `meterNumber`, `amount`, `currency`, `status`, and `message`. Inquiry uses the meter path and returns meter number/customer name/amount due/currency/bill status. No app API endpoint currently invokes inquiry.

### AquaCo wire format

- Inquiry XML uses `GetWaterBillRequest/accountNumber`.
- Payment XML uses `PayWaterBillRequest/billId`, `paymentRef`, and `amount`.
- Status XML uses `GetPaymentStatusRequest/paymentRef`.
- Response/fault structures are documented under [AquaCo](#aquaco-port-9002-java-21).
- XML content uses escaped user values. DOM parsing is namespace-aware and sets `disallow-doctype-decl=true`, external general/parameter entities false, XInclude false, entity expansion false, and external DTD/schema access empty.

### TopUpNet wire format

The adapter sends `{paymentRef, phoneNumber, amount}` with `X-API-Key` and consumes the asynchronous response schema described earlier. `inquire` currently returns a synthetic `ACCEPTED` inquiry record locally; it does not call a TopUpNet inquiry endpoint.

### Fault isolation / behavior boundaries

Each adapter constructs its own `RestClient` configured for 10-second connect/read timeouts. Adapters convert remote status/transport errors to unified outcomes rather than throwing for common HTTP/network failures. PaymentService treats exceptions escaping the adapter as `Unknown`. Adapters are isolated in separate classes and the factory allows another Spring `BillerAdapter` bean to be registered without changing payment/wallet logic.

## 9. Database and domain model

### Migration-managed schema

Flyway applies `V1__init_schema.sql` (tables, constraints, append-only triggers), `V2__init_indexes.sql`, `V3__init_seed.sql`, and `V4__add_duplicate_entry_difference_type.sql`. Hibernate uses `ddl-auto=validate`; it is not the schema author. The current SQL has 24 distinct `CREATE TABLE` definitions (the README calls this 25 while enumerating 24).

### Entity inventory and relationships

| Table / entity | Purpose and principal links |
|---|---|
| `users` / `User` | Identity, role, verification level, contact info, password hash; owns at most one wallet; relates to customer/agent payments, blocks, audit actions |
| `wallet` / `Wallet` | CUSTOMER/AGENT wallet belongs to one user; one PLATFORM wallet has no user; currency fixed to EGP |
| `account_block` / `AccountBlock` | MANUAL or VELOCITY block for a user, optional expiry/unblock actor |
| `top_up` / `TopUp` | Funding record for wallet; optional agent only for `AGENT_CASH`; links to a TOPUP ledger entry |
| `fee_rule` / `FeeRule` | FIXED/PERCENTAGE/TIERED calculation configuration |
| `fee_tier` / `FeeTier` | Tier upper bound and fee; child of fee rule |
| `biller` / `Biller` | Unique code, protocol type, active flag, timeouts |
| `biller_service` / `BillerService` | Service under a biller, with fee rule, amount limits, active flag |
| `service_input_field` / `ServiceInputField` | Required/dynamic input definition under one service; key unique per service |
| `promotion` / `Promotion` | Biller promotion time window and enablement; optional link from a payment |
| `payment` / `Payment` | Customer, wallet, biller service, optional agent/promotion, amount/fee/status/ref/idempotency/retry snapshots |
| `payment_input_value` / `PaymentInputValue` | Input data submitted for one payment and one field; composite key and FKs enforce same service |
| `payment_status_history` / `PaymentStatusHistory` | Append-only status transition/audit trail with actor, trigger, time |
| `ledger_entry` / `LedgerEntry` | Append-only available/held deltas for a payment XOR a top-up |
| `callback_event` | Biller-scoped unique callback event key; table exists for durable deduplication |
| `biller_interaction` | Append-only biller request/status/callback log, optional payment/event association |
| `outbox_event` / `OutboxEvent` | Transactionally stored pending/published payment event and payload |
| `notification` / `Notification` | One user/payment/event/channel delivery state |
| `notification_attempt` / `NotificationAttempt` | Individual notification attempt and outcome |
| `audit_log` / `AuditLog` | User/system actor and action/reason, polymorphic entity identifier |
| `system_config` / `SystemConfig` | Key/value settings and updater |
| `settlement_file` / `SettlementFile` | Biller settlement file metadata and processing status |
| `settlement_record` / `SettlementRecord` | Individual reported payment row, optionally matched to PayLink payment |
| `reconciliation_difference` / `ReconciliationDifference` | Discrepancy links to file, record, payment, optional reviewer |

Core relationships:

```mermaid
erDiagram
  USERS ||--o| WALLET : owns
  USERS ||--o{ PAYMENT : customer
  USERS o|--o{ PAYMENT : agent
  WALLET ||--o{ LEDGER_ENTRY : posts
  PAYMENT ||--o{ LEDGER_ENTRY : charges
  TOP_UP ||--o| LEDGER_ENTRY : credits
  BILLER ||--o{ BILLER_SERVICE : offers
  BILLER ||--o{ PROMOTION : defines
  BILLER_SERVICE ||--o{ SERVICE_INPUT_FIELD : requires
  FEE_RULE ||--o{ FEE_TIER : tiers
  FEE_RULE ||--o{ BILLER_SERVICE : prices
  BILLER_SERVICE ||--o{ PAYMENT : paid_by
  PROMOTION o|--o{ PAYMENT : applied
  PAYMENT ||--o{ PAYMENT_INPUT_VALUE : receives
  SERVICE_INPUT_FIELD ||--o{ PAYMENT_INPUT_VALUE : supplies
  PAYMENT ||--o{ PAYMENT_STATUS_HISTORY : transitions
  PAYMENT ||--o{ OUTBOX_EVENT : emits
  PAYMENT ||--o{ NOTIFICATION : triggers
  USERS ||--o{ NOTIFICATION : receives
  NOTIFICATION ||--o{ NOTIFICATION_ATTEMPT : attempts
  USERS ||--o{ ACCOUNT_BLOCK : blocked
  BILLER ||--o{ SETTLEMENT_FILE : receives
  SETTLEMENT_FILE ||--o{ SETTLEMENT_RECORD : contains
  PAYMENT o|--o{ SETTLEMENT_RECORD : matches
  SETTLEMENT_FILE ||--o{ RECONCILIATION_DIFFERENCE : has
  SETTLEMENT_RECORD o|--o{ RECONCILIATION_DIFFERENCE : explains
  PAYMENT o|--o{ RECONCILIATION_DIFFERENCE : explains
  BILLER ||--o{ CALLBACK_EVENT : deduplicates
  BILLER ||--o{ BILLER_INTERACTION : records
  PAYMENT o|--o{ BILLER_INTERACTION : relates
  CALLBACK_EVENT o|--o{ BILLER_INTERACTION : identifies
  USERS o|--o{ AUDIT_LOG : acts
  USERS o|--o{ SYSTEM_CONFIG : updates
```

`callback_event` and `biller_interaction` are in the schema but the current callback handler does not write them. The diagrams describe SQL relationships, not every implemented repository operation.

### Important constraints and indexes

- Unique user email and phone; one wallet per non-platform user; one platform wallet via functional unique index.
- `payment_reference` globally unique; `(customer_id,idempotency_key)` unique; payment wallet/customer composite FK prevents charging another user's wallet.
- Service input values have composite FKs to the payment's service and the field's service.
- Ledger `posting_key` unique; exactly one payment or top-up source; `top_up_id` unique; allowed entry types/sign rules checked; update/delete blocked by triggers.
- Callback event primary key `(biller_id,event_key)`; biller interactions intentionally append duplicates.
- Notification unique key `(payment,user,event,channel)`; attempt number unique per notification.
- Settlement file `(biller_id,file_name)` unique; matched settlement records use composite payment ID/reference FK.
- Operational indexes support wallet balance/history, payment customer/status/next retry, outbox/notification pending polls, and reconciliation lookup.

### Seed data and exact domains

V3 seeds a single platform EGP wallet; system config; fixed 2.50 EGP, 1.5%-minimum-1 EGP, and tiered 2/4 EGP rules; ElectroCo, AquaCo, TopUpNet active; NetCo inactive; and service entries Electricity, Water, Mobile top-up, Internet. It seeds required input fields only for ElectroCo `meter_number` and TopUpNet `phone_number`; no AquaCo bill-ID field is seeded.

Important values:

| Domain | Values |
|---|---|
| Roles | `CUSTOMER`, `AGENT`, `ADMIN`, `SUPPORT` |
| Verification | `BASIC`, `VERIFIED` |
| Payment status | `Initiated`, `FundsHeld`, `SentToBiller`, `Completed`, `Failed`, `Unknown`, `Rejected`, `Refunded` |
| Top-up method/status | `SIMULATED_CARD`, `AGENT_CASH`; `PENDING`, `COMPLETED`, `FAILED` |
| Ledger type | `TOPUP`, `HOLD`, `HOLD_RELEASE`, `CHARGE`, `FEE_INCOME`, `COMMISSION` |
| Fee rule | `FIXED`, `PERCENTAGE`, `TIERED` |
| Biller protocol | `REST_JSON`, `SOAP_XML`, `ASYNC_REST`, `BATCH_CSV` |
| Notification channel/status | `SMS`, `EMAIL`, `PUSH`; `PENDING`, `SENT`, `UNDELIVERED` |
| Reconciliation difference | `STATUS_MISMATCH`, `AMOUNT_MISMATCH`, `MISSING_IN_SETTLEMENT`, `MISSING_IN_PAYLINK`, `DUPLICATE_ENTRY` |

### Transaction boundaries

- Registration wraps user and wallet insertion in one transaction.
- Payment creation and its status/history/input/outbox writes are transactional; wallet ledger operations use database transactions and wallet row locks.
- TopUpNet callback locks the payment row and performs status/ledger/outbox changes in one service transaction.
- Reconciliation run and support KYC/block changes are transactional and also record audit activity.
- Outbox publisher locks an event and publishes/marks it within its service transaction. Rabbit delivery itself is external and may be redelivered.
- TopUpNet mock transactions and all mock data are in-memory; restarting those simulators does not preserve their records.

## 10. Security

### JWT flow and roles

`AuthService` normalizes email, BCrypt-encodes passwords, and asks `JwtService` to sign a token. The token subject is email and the `role` claim is the user's role; expiry is configured by `jwt.expiration-ms` (default 86,400,000 ms / 24 hours). `JwtAuthenticationFilter` reads `Authorization: Bearer ...`, verifies signature/expiry, and creates `ROLE_<role>` authority. Sessions are stateless and CSRF is disabled.

`SecurityConfig` grants public access only to authentication, callback, health, and API-doc routes listed in Section 3. All other requests need an authenticated token. `@PreAuthorize` controls the specific admin/support/agent endpoints documented in the API table.

Passwords are stored as BCrypt hashes. Registration cannot choose a privileged role. The default JWT signing key in `application.properties` is a development fallback; deployment must override it via `JWT_SECRET`. Compose database/JWT credentials are development-only.

### Callback and input security

- TopUpNet callback route is `permitAll` in Spring Security but requires `X-Callback-Signature`, an HMAC-SHA256 signature using `TOPUPNET_CALLBACK_SECRET`, before the controller processes it. The simulator also requires `X-API-Key` using `TOPUPNET_API_SECRET` on initiation requests.
- Callback settlement validates reference, biller, amount, wallet currency, stored phone number, status, and completion timestamp before changing payment state or wallet holds.
- AquaCo adapter's XML parser disables DTD/external entities and disallows external DTD/schema access.
- Main API uses Bean Validation selectively; fee/promotion rules also have manual validation. Dynamic service input values are stored and forwarded as text; service-specific pattern validation is exposed by catalog DTO but `PaymentService` does not apply the configured pattern.
- ElectroCo and AquaCo mock endpoints and TopUpNet's admin/simulation endpoints do not configure authentication. TopUpNet initiation requires its API key; Compose keeps the simulator internal to the Docker network.

## 11. Tests and validation

The checked-in tests are a mix of unit tests, MVC/controller tests, integration tests against local HTTP servers, database concurrency/integration tests, and Spring application-context tests. Main-app tests cover:

| Test class(es) | Coverage evidenced by test names/scenarios |
|---|---|
| `PaylinkBackendApplicationTests`, `HealthControllerTest` | Application context and `/health` |
| `auth/AuthServiceTest`, `auth/JwtServiceTest` | Customer registration/wallet creation, duplicate email, login/password failures, JWT signing/validation |
| `wallet/WalletServiceTest`, `wallet/WalletConcurrencyIT` | Top-ups, amount precision, holds/capture/releases, commission, concurrent wallet locking and ledger ownership |
| `payment/PaymentControllerTest`, `payment/PaymentServiceTest`, `payment/PaymentStateTest` | HTTP response/statuses, idempotency, fraud/insufficient funds, all payment outcomes, dynamic customer input through real adapters, callbacks, valid transitions |
| `payment/UnknownPaymentRetryServiceTest`, `UnknownPaymentRetryWorkerTest`, `UnknownPaymentRetryIntegrationTest` | Retry scheduling, success/refusal/unknown responses, max attempts, worker resilience, 12-second timeout keeps hold and payment Unknown |
| `payment/OutboxEventPublisherTest`, `OutboxEventWorkerTest`, `OutboxProcessorTest`, `OutboxCommissionFlowTest` | Outbox serialization/publish, retry behavior, commission consumer and duplicate safety |
| `integration/BillerIntegrationTests` | ElectroCo JSON, AquaCo SOAP, TopUpNet async/status, 503/fault mapping, fault isolation, test-only adapter extension |
| `fraud/service/*Test` (`ActiveBlockTest`, `DailyLimitTest`, `FraudServiceTest`, `VelocityBlockRecorderTest`, `VelocityCheckTest`) | Fraud chain, account blocks, configured limits, velocity block recording |
| `fee/ConfigurableFeeServiceTest`, `FeeAdminControllerTest`, `PromotionAdminControllerTest` | Fixed/percentage/tiered computation, boundaries/rounding, admin rule validation, promotion validation |
| `biller/service/BillerServiceTest` | Biller/service creation, activation, duplicate handling, lookups |
| `support/AccountBlockServiceTest`, `KycServiceTest`, `KycControllerTest` | Manual blocks/unblocks, validation/audit, KYC eligibility and role restrictions |
| `notification/NotificationServiceTest`, `NotificationTemplateServiceTest`, `NotificationEventConsumerTest`, `MockNotificationSendersTest` | Templates, channels, retries, idempotent dispatch, missing recipients, consumer delegation |
| `reconciliation/ReconciliationServiceTest`, `ReconciliationControllerTest`, `PaymentEventConsumerTest` | Settlement match/difference cases, duplicate file/line, admin permissions, event listener idempotency |
| `common/RabbitMqConfigTest` | Durable topology/bindings and event JSON conversion |

Each mock module has a Spring context test and integration tests:

- ElectroCo `ElectrocoIntegrationTest`: bill calculation/inquiry, not-found, idempotency/double-pay protection, simulation failure, settlement.
- AquaCo `AquaIntegrationTests`: SOAP inquiry/payment validation, reference conflict, payment-status lookup, inquiry reference field, simulation failure.
- TopUpNet `TopUpIntegrationTests`: asynchronous status/callback, idempotency conflict, failure mode, callback replay with same payload and unchanged stored transaction.

Test strategy boundaries: the main adapter integration tests use locally hosted test HTTP endpoints instead of calling external billers. TopUpNet/AquaCo/ElectroCo tests exercise mock application routes. There are no production provider tests or load/performance benchmarks proving NFR-2 throughput.

## 12. Implementation notes, gaps, and discrepancies

These are source observations, not proposed changes:

1. **README API overview is stale.** It says only registration/login/health are implemented, while controllers implement wallet, catalog/admin, payment, callback, support, and reconciliation routes documented here.
2. **README table count differs from DDL.** It says 25 tables but enumerates 24 names; the four SQL migrations currently define 24 distinct tables.
3. **Callback path differs in existing mock documentation.** `docs/mock-billers.md` gives `/api/callbacks/topup`; `TopUpNetAdapter` and the PayLink controller use `/api/callbacks/topupnet`. The latter is the running code contract.
4. **Inquiry is not exposed by the app.** `BillerAdapter.inquire` and all adapter implementations exist, but no PayLink controller route calls the inquiry gateway.
5. **AquaCo input is not seeded.** `PaymentService` requires an active required service field to derive the biller reference. V3 seeds `meter_number` and `phone_number`, but not AquaCo `bill_id`; consequently the default seeded water service has no required reference and payment creation fails before holding funds until the catalog data is augmented.
6. **Payment DTO has unused request data.** `promotionId` is accepted but `PaymentService` selects the first currently active promotion for the biller's ID instead. Also, configured `ServiceInputField.validationPattern` is not applied on payment submission.
7. **TopUpNet accepted state is not persisted as a dedicated payment status.** Adapter returns `ACCEPTED`; `PaymentService` stores it as `Unknown` and schedules a status retry, while the callback can still complete payments in `SentToBiller` or `Unknown`.
8. **Callback event tables are not used by current callback code.** The `callback_event`/`biller_interaction` tables are not written by the current callback code; duplicate protection is the locked payment status check and an application log. The TopUpNet callback itself is HMAC-authenticated despite the route being `permitAll`.
9. **Fee income is not posted by current Java code.** `FEE_INCOME` is present in schema/type constraints, payment holds include bill plus fee, but no Java ledger writer for `FEE_INCOME` was found. The README's claim that fee income is credited is not evidenced by current implementation.
10. **Post-completion refunds are not available.** `WalletServiceImpl.refundFunds` throws `UnsupportedOperationException`. `Refunded` currently follows release of an un-captured hold after definitive failure.
11. **Settlement ingestion is JSON, not file parsing.** The API accepts a settlement file name and record list in one JSON request; no upload/CSV parser was found. Difference review/resolve endpoints were also not found.
12. **NetCo is catalog-only.** It is seeded inactive with `BATCH_CSV`; only the three mock adapters are Spring components. NetCo is not currently payable through the factory.
13. **Reconciliation RabbitMQ listener is observational.** It keeps a bounded in-memory key set and logs; settlement comparisons query payment rows directly.
14. **Admin objects use raw JPA entity responses.** Fee and promotion endpoints return entities rather than dedicated response DTOs, making their JSON shape more coupled to persistence mapping.
15. **Some configured domains exceed current behavior.** Schema supports `PAYMENT_FUNDS_HELD` outbox type and callback interaction/event storage, but the outbox publisher only resolves completed/failed events and the callback service does not persist callback-event rows.
16. **No throughput evidence.** AquaCo runs virtual threads, but its simulated request latency still calls `Thread.sleep`; the repository contains no load test demonstrating 100 req/s at service level.
17. **Agent attribution is not tied to caller role.** Payment creation checks that a supplied `agentId` belongs to an AGENT, but does not check that the authenticated caller is that agent or otherwise authorized to attribute the payment to them.
18. **Some configured fraud/commission values are not applied literally.** Velocity checking counts recent payment rows and uses `recentCount >= maxPayments` after the current `Initiated` payment has already been inserted. The commission path uses a hard-coded 0.40 rate rather than reading the seeded `commission.agent_rate` setting.

## 13. Source map

Key implementation and traceability paths (relative to repository root):

| Concern | Files |
|---|---|
| Main entry/config | `src/main/java/com/paylink/paylink_backend/PaylinkBackendApplication.java`; `src/main/resources/application.properties`; `Dockerfile`; `docker-compose.yml` |
| API/security | `auth/AuthController.java`, `auth/AuthService.java`, `auth/JwtService.java`, `auth/JwtAuthenticationFilter.java`, `auth/SecurityConfig.java` |
| Biller catalog | `biller/controllers/BillerController.java`, `biller/services/BillerService.java`, `biller/dtos/*`, `biller/mappers/*` |
| Payment | `payment/controller/PaymentController.java`, `payment/controller/SupportPaymentController.java`, `payment/service/PaymentService.java`, `payment/state/*`, `payment/dtos/*` |
| Adapters | `integration/BillerAdapter.java`, `BillerAdapterFactory.java`, `BillerGateway.java`, `BillerGatewayImpl.java`, `ElectroCoAdapter.java`, `AquaCoAdapter.java`, `TopUpNetAdapter.java` |
| Wallet/ledger | `wallet/WalletController.java`, `wallet/WalletServiceImpl.java`, `wallet/PaymentReferenceResolver.java`, `common/entity/LedgerEntry.java`, `common/repository/LedgerEntryRepository.java` |
| Fraud | `fraud/service/FraudService.java`, `FraudCheckHandler.java`, `ActiveBlock.java`, `SinglePaymentLimit.java`, `DailyLimit.java`, `VelocityCheck.java` |
| Callback/retry/outbox | `payment/controller/TopUpNetCallbackController.java`, `payment/service/UnknownPaymentRetryService.java`, `UnknownPaymentRetryWorker.java`, `OutboxEventWorker.java`, `OutboxEventPublisher.java` |
| Messaging/notifications | `common/RabbitMqConfig.java`, `notification/messaging/NotificationEventConsumer.java`, `notification/service/NotificationService.java`, `payment/CommissionOutboxProcessor.java` |
| Reconciliation | `reconciliation/controller/ReconciliationController.java`, `reconciliation/service/ReconciliationService.java`, `reconciliation/messaging/PaymentEventConsumer.java` |
| Database | `src/main/resources/db/migration/V1__init_schema.sql` through `V4__add_duplicate_entry_difference_type.sql` |
| Mocks | `mocks/electroco/src/main/java`, `mocks/AquaCo/src/main/java`, `mocks/toUpNet/src/main/java`; tests under each `src/test/java` |
| Contract/spec/docs | `docs/requirements.md`, `docs/mock-billers.md`, `README.md` |

