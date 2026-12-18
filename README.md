# PayLink

PayLink is a bill-payment and wallet backend for the Egyptian market, similar to Fawry or Vodafone Cash. Customers pay electricity, water, mobile and internet bills from a digital wallet. PayLink holds the money, calls the biller, and handles every failure on the way: timeouts, duplicate requests, late callbacks and settlement mismatches.

This is a university year-work project (Java / Spring Boot), built in two phases:

| Phase | Scope | Due |
|-------|-------|-----|
| 1 | Requirements, design, DevOps foundation (Docker, CI) | 25 November 2026 |
| 2 | Final system: working payments, tests, 5 design patterns, ADRs, ElectroCo v2 change request, local deployment | 18 December 2026 |

## What PayLink does

A payment follows these steps:

1. Login and limit check (5,000 EGP/day for basic accounts, 30,000 EGP/day for verified).
2. Bill inquiry against the biller, then fee calculation.
3. Fraud checks (daily limit, velocity, blocked account).
4. The total is moved from the available balance to a held balance.
5. The payment is sent to the biller with a unique reference.
6. On confirmation the hold becomes a final charge, the fee is credited and agent commission is recorded.
7. The customer gets an SMS and a push notification.
8. A nightly reconciliation compares PayLink's records with the biller's settlement file.

Payment life cycle: `Initiated -> FundsHeld -> SentToBiller -> Completed | Failed | Unknown`, then `Failed -> Refunded`. `Initiated -> Rejected` on a failed fraud check or insufficient funds. A payment in `Unknown` is never refunded automatically.

Balances are never overwritten. Every balance change is a ledger entry, and the balance is computed from the ledger. All money uses exact decimal types.

### Billers (mock servers)

| Biller | Service | Protocol |
|--------|---------|----------|
| ElectroCo | Electricity | REST, JSON, immediate confirmation |
| AquaCo | Water | SOAP-style XML over HTTP, slower, rejects overpayment |
| TopUpNet | Mobile top-up | REST, JSON, async callback |
| NetCo (optional) | Internet | Daily batch CSV |

## Tech stack

- Java 17, Spring Boot 4.2 (Web MVC, Data JPA, Validation, Actuator, Security)
- MySQL 8 with Flyway migrations
- JWT authentication (jjwt) with BCrypt and role-based access
- springdoc OpenAPI (Swagger UI)
- Spring AMQP (RabbitMQ) for the event-driven parts planned for Phase 2
- Docker and Docker Compose
- GitHub Actions CI, Checkstyle, JaCoCo

## Getting started

Requirements: Docker and Docker Compose. Before starting the shared Compose deployment, configure installation-specific credentials in a local `.env` file:

```bash
git clone https://github.com/EngYassen06/PayLink-Project.git
cd PayLink-Project
cp .env.example .env
# Replace every placeholder in .env with installation-specific credentials.
docker compose up --build
```

This starts MySQL, RabbitMQ, PayLink, and the three mock billers. Flyway creates the schema on first start. TopUpNet is reachable by the application on the internal Docker network only; it does not publish port 9003 to the host.

| What | URL |
|------|-----|
| Health check | http://localhost:8085/health or http://localhost:8085/actuator/health |
| Swagger UI | http://localhost:8085/swagger-ui.html |

Only the PayLink application is published to the host (port 8085). MySQL, RabbitMQ, and all mock billers are reachable only within the internal Docker network; their database, management, simulator, and admin ports are not published.

The `.env.example` file lists required Compose variables for MySQL, RabbitMQ, TopUpNet, and the JWT signing key. Compose refuses to start when any required secret is missing; generate unique values for each installation and do not commit `.env`. TopUpNet initiation requests use the `X-API-Key` header. The simulator sends callbacks only to its configured `TOPUPNET_CALLBACK_URL` (default `http://app:8080/api/callbacks/topupnet`) and signs each exact JSON body with HMAC-SHA256 in `X-Callback-Signature`. The `TOPUPNET_API_SECRET` and `TOPUPNET_CALLBACK_SECRET` values must match the corresponding PayLink configuration.

### Run without Docker

Start MySQL 8 with the `paylink` database and RabbitMQ before launching locally. The app connects to both on localhost by default; without RabbitMQ, `/actuator/health` can return `503` because the RabbitMQ health indicator reports the broker as unavailable. Docker Compose starts both dependencies with the app.

```bash
./mvnw spring-boot:run
```

Defaults are in `src/main/resources/application.properties`. Override them with `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `JWT_SECRET` and `JWT_EXPIRATION_MS`. For local runs with TopUpNet enabled, configure matching `TOPUPNET_API_SECRET` and `TOPUPNET_CALLBACK_SECRET` values for PayLink and the simulator.

MySQL needs `log_bin_trust_function_creators=1` because the migrations create triggers. Docker Compose and CI already set it.

### Tests and checks

```bash
./mvnw test                # unit and integration tests (needs MySQL)
./mvnw checkstyle:check    # lint
```

## API

Implemented so far:

| Method | Path | Description |
|--------|------|-------------|
| POST | `/api/auth/register` | Register a customer (basic verification level) |
| POST | `/api/auth/login` | Log in and receive a JWT |
| GET | `/health` | Health check |

All other endpoints require a `Bearer` token. The full API will be documented in OpenAPI as modules are added.

## Project structure

```
src/main/java/com/paylink/paylink_backend/
  auth/            registration, login, JWT, security config
  wallet/          wallet and ledger
  biller/          biller catalog
  payment/         payment life cycle and idempotency
  integration/     one adapter per biller (gateway interfaces)
  fee/             fee calculation and promotions
  notification/    SMS, email and push with retry
  fraud/           daily limit, velocity and block rules
  reconciliation/  settlement file comparison
  audit/           audit log
  support/         support employee tools
  common/          shared entities, repositories, events, exceptions
src/main/resources/db/migration/   Flyway migrations (schema, indexes, seed)
docs/                              requirements and design
mocks/                             mock billers
```

Modules with only a `.gitkeep` are planned and not implemented yet.

## Database

25 tables, created by `V1__init_schema.sql`: users, wallet, ledger_entry, payment, payment_status_history, payment_input_value, biller, biller_service, service_input_field, fee_rule, fee_tier, promotion, top_up, account_block, callback_event, biller_interaction, outbox_event, notification, notification_attempt, audit_log, system_config, settlement_file, settlement_record and reconciliation_difference. `V2` adds indexes and `V3` adds the mandatory structural and default configuration data. Design notes are in `docs/PayLink - Database Design Notes (MySQL edition).pdf`.

## Documentation

- [Requirements](docs/requirements.md): stakeholders, 6 non-functional requirements and the user stories (FR-1 to FR-28) with priorities
- [Mock biller contracts](docs/mock-billers.md): ElectroCo, AquaCo, and TopUpNet API and callback contracts
- `docs/design/` (PlantUML sources):
  - `use-case-diagram.puml`
  - `domain-class-diagram.puml`
  - `moduleDiagram.puml`
  - `PayBillSequenceDiagram.puml`
  - `RefundFailedPayment.puml`
  - `PaymentStateDiagram`
  - `paylink-erd.puml`

## CI/CD

The GitHub Actions workflow (`.github/workflows/ci.yml`) runs on every push and on pull requests to `main`. It builds, runs Checkstyle, runs the tests against a MySQL service, and builds the Docker image on `main` and on pull requests.

## Team workflow

- `main` is protected. Work happens on feature branches and is merged by pull request.
- A teammate reviews every pull request before merge.
- Name the AI tool in the commit message when AI wrote more than half of a change.

## Business rules (from the project brief)

| Rule | Value |
|------|-------|
| Single payment | 5 to 10,000 EGP |
| Fee, electricity and water | 2.50 EGP fixed |
| Fee, mobile top-up | 1.5%, minimum 1 EGP |
| Fee, internet | 2 EGP up to 200 EGP, 4 EGP above |
| Agent commission | 40% of the service fee |
| Velocity rule | More than 5 payments in 60 s blocks the account for 10 min |
| Biller timeout | 10 s, then the payment becomes `Unknown` |
| Unknown retries | Re-queried after 1, 5 and 15 minutes |
| Notification retry | 3 retries, then marked undelivered |

## Team

| Name | ID |
|---|---|
| _Ahmed Bakr_ | _20250907_ |
| _Ahmed Emad_ | _20250916_ |
| _Mohamed Mahmoud_ | _20250915_ |
| _Yassen Moahmed_ | _20240663_ |
