# PayLink Local Deployment & Rollback Guide

This guide documents how to deploy, verify, and roll back the PayLink backend stack locally using Docker Compose.

## 1. Architecture & Services

All services run on the `paylink-net` Docker bridge network defined in `docker-compose.yml`:

| Service | Container Name | Image / Build | Host Ports | Notes |
|---|---|---|---|---|
| `mysql` | `paylink-mysql` | `mysql:8.0` | `3306` | Database `paylink`, persisted via `mysql_data` volume, `--log-bin-trust-function-creators=1` enabled for Flyway triggers |
| `rabbitmq` | `paylink-rabbitmq` | `rabbitmq:3.13-management-alpine` | `5672` (AMQP), `15672` (UI) | Credentials `paylink_user` / `paylink_pass` |
| `electroco` | `paylink-electroco` | `./mocks/electroco` | `9001` | ElectroCo mock biller |
| `aquaco` | `paylink-aquaco` | `./mocks/AquaCo` | `9002` | AquaCo mock biller |
| `topupnet` | `paylink-topupnet` | `./mocks/toUpNet` | `9003` | TopUpNet mock biller |
| `app` | `paylink-app` | `.` (`Dockerfile`) | `8085` -> `8080` | Waits for `mysql` and `rabbitmq` healthy status and mock billers started |

### Environment Variables (`app`)

Configured in `docker-compose.yml` with fallbacks in `src/main/resources/application.properties`:

- `SPRING_DATASOURCE_URL` (`jdbc:mysql://mysql:3306/paylink?useSSL=false&allowPublicKeyRetrieval=true`)
- `SPRING_DATASOURCE_USERNAME` (`paylink_user`)
- `SPRING_DATASOURCE_PASSWORD` (`paylink_pass`)
- `SPRING_RABBITMQ_HOST` (`rabbitmq`)
- `SPRING_RABBITMQ_PORT` (`5672`)
- `SPRING_RABBITMQ_USERNAME` (`paylink_user`)
- `SPRING_RABBITMQ_PASSWORD` (`paylink_pass`)
- `JWT_SECRET` (override in non-local environments; defaults to local dev key in `application.properties`)
- `JWT_EXPIRATION_MS` (default `86400000` ms / 24h)
- `NOTIFICATION_MOCK_SMS_FAIL`, `NOTIFICATION_MOCK_PUSH_FAIL`, `NOTIFICATION_MOCK_EMAIL_FAIL` (default `false`)

## 2. Pre-Deployment Checklist

1. Confirm the commit passes CI locally:
   ```bash
   ./mvnw clean compile
   ./mvnw checkstyle:check
   ./mvnw test
   ./mvnw jacoco:check@check