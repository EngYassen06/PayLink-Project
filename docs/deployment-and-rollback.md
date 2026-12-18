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
   ```
   *(On Windows CMD, replace `./mvnw` with `mvnw.cmd`.)*
2. Ensure Docker Desktop / Docker Engine is running and ports `3306`, `5672`, `15672`, `8085`, `9001`, `9002`, and `9003` are free.
3. Back up the current database before deploying a change that includes a new Flyway migration:
   ```bash
   docker exec paylink-mysql mysqldump -u root -proot_password paylink > backup_pre_deploy.sql
   ```
4. Tag the currently working `app` image so it can be restored quickly if needed (verify the exact image name with `docker images` first):
   ```bash
   docker tag paylink-project-app:latest paylink-project-app:previous
   ```

> **Known runtime prerequisite:** `Dockerfile` builds with `mvn clean package -DskipTests`. A production `@Service` implementation of `com.paylink.paylink_backend.integration.BillerGateway` must exist under `src/main` for `paylink-app` to start outside the test classpath. Without it, `paylink-app` fails context startup with `No qualifying bean of type 'com.paylink.paylink_backend.integration.BillerGateway'`.

## 3. Local Deployment Steps

1. Pull the target branch or release tag:
   ```bash
   git checkout main
   git pull origin main
   ```
2. Build and start the full stack:
   ```bash
   docker compose up -d --build
   ```
3. Watch startup logs until Flyway migrations finish and Spring Boot starts on port `8080` (mapped to `8085`):
   ```bash
   docker compose logs -f app
   ```

## 4. Health Check & Post-Deployment Verification

### Container Status
```bash
docker compose ps
```
Expected: `paylink-mysql` and `paylink-rabbitmq` report `healthy`; `paylink-electroco`, `paylink-aquaco`, `paylink-topupnet`, and `paylink-app` report `Up`.

### Spring Boot Actuator Health Endpoint (`/actuator/health`)
`management.endpoints.web.exposure.include=health,info` and `management.endpoint.health.show-details=when_authorized` are configured in `application.properties`, and `/actuator/health` is permitted publicly in `SecurityConfig`.

- **Unauthenticated check (public):**
  ```bash
  curl -i http://localhost:8085/actuator/health
  ```
  Expected HTTP `200 OK`:
  ```json
  {"status":"UP"}
  ```
- **Authenticated check (shows DB, RabbitMQ, and disk component details):**
  ```bash
  curl -i -H "Authorization: Bearer <JWT_TOKEN>" http://localhost:8085/actuator/health
  ```
  Expected HTTP `200 OK` with `"status":"UP"` and healthy `db` and `rabbit` components.

- **Additional smoke checks:**
   - Simple health endpoint: `curl -i http://localhost:8085/health`
   - Swagger UI: `http://localhost:8085/swagger-ui.html`
   - RabbitMQ Management UI: `http://localhost:15672` (`paylink_user` / `paylink_pass`)

## 5. Rollback Procedure

### A. Application-Only Rollback (No Incompatible DB Migration)

Use this when the deployment fails smoke checks or introduces a bug, and no destructive Flyway migration was applied:

1. **Option 1 — Re-run previous image tag:**
   ```bash
   docker tag paylink-project-app:previous paylink-project-app:latest
   docker compose up -d --no-build app
   ```
2. **Option 2 — Rebuild from the previous known-good Git commit:**
   ```bash
   git log --oneline -n 5
   git checkout <LAST_GOOD_COMMIT_SHA>
   docker compose up -d --build app
   ```
3. Re-verify health:
   ```bash
   curl -i http://localhost:8085/actuator/health
   docker compose logs --tail=100 app
   ```

### B. Database Rollback (When a New Flyway Migration Was Applied)

Flyway runs with `spring.jpa.hibernate.ddl-auto=validate`, and already applied migrations are immutable. Never edit or delete an existing migration file.

- **Preferred in shared environments (forward fix):** Add a new compensating migration `V<n+1>__revert_...sql` and deploy the reverted app commit together with it.
- **Local full restore from pre-deployment dump:**
   1. Stop the app container so no writes occur during restore:
      ```bash
      docker compose stop app
      ```
   2. Recreate the `paylink` database and import the dump taken in Section 2:
      ```bash
      docker exec -i paylink-mysql mysql -u root -proot_password -e "DROP DATABASE paylink; CREATE DATABASE paylink;"
      docker exec -i paylink-mysql mysql -u root -proot_password paylink < backup_pre_deploy.sql
      ```
   3. Start the previous `app` version:
      ```bash
      docker compose up -d --no-build app
      ```
   4. Verify `http://localhost:8085/actuator/health` returns `200 OK` with `{"status":"UP"}`.

## 6. Clean Teardown (Local Only)

- Stop containers while keeping database data:
  ```bash
  docker compose down
  ```
- Stop containers **and wipe the MySQL volume** (fresh database on next boot):
  ```bash
  docker compose down -v
  ```