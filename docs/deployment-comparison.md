# PayLink Deployment Comparison (Local vs. Two Cloud Options)

This one-page comparison evaluates PayLink's current local Docker Compose deployment (`docker-compose.yml`) against two cloud deployment options across **cost**, **scaling**, and **risk**. Cost figures are **order-of-magnitude monthly estimates** intended for architectural comparison only—verify current provider pricing before budgeting.

## Stack Baseline

The current local stack runs six containers on the `paylink-net` bridge network:

- `paylink-app` (Spring Boot backend, Java 17, port `8085 -> 8080`, requires Flyway migrations and `/actuator/health` readiness)
- `paylink-mysql` (`mysql:8.0`, persistent `mysql_data` volume, `READ_COMMITTED` isolation, `--log-bin-trust-function-creators=1`)
- `paylink-rabbitmq` (`rabbitmq:3.13-management-alpine`, ports `5672` and `15672`)
- Three mock billers: `paylink-electroco` (`9001`), `paylink-aquaco` (`9002`), and `paylink-topupnet` (`9003`)

## Option Comparison Matrix

| Criterion | Local Deployment (Docker Compose on Laptop) | Cloud Option 1: Single VM (e.g., AWS EC2 / DigitalOcean Droplet + Docker Compose) | Cloud Option 2: Managed Containers (e.g., AWS ECS Fargate / Google Cloud Run + Managed MySQL & MQ) |
|---|---|---|---|
| **Hosting Model** | Developer workstation running Docker Desktop | Self-managed Linux VM (IaaS) running the same `docker-compose.yml` | Serverless/managed container service (PaaS) + managed MySQL (e.g., RDS/Cloud SQL) + managed RabbitMQ (e.g., Amazon MQ / CloudAMQP) |
| **Estimated Monthly Cost** | **$0 incremental cloud cost** (uses existing laptop, electricity, and home internet) | **~$25–$100 / month** fixed (single general-purpose VM + attached SSD volume + snapshots/backups) | **~$100–$400+ / month** baseline + usage (container vCPU/RAM, managed MySQL, managed RabbitMQ, load balancer, outbound egress) |
| **Cost Predictability** | High (no cloud bill) | High (fixed VM tier; predictable unless egress spikes) | Medium (scales up automatically with load, DB storage, and traffic egress) |
| **Scaling (`100 req/s` Target)** | **Vertical only, hard ceiling:** limited by laptop CPU/RAM and Wi-Fi; background OS apps compete for resources | **Manual vertical first:** upgrade VM size with brief downtime; splitting DB/MQ to separate VMs adds manual networking | **Elastic horizontal scaling:** auto-scales `app` replicas behind a load balancer; managed DB read replicas and multi-node MQ reduce contention |
| **Concurrency & Bottlenecks** | Single MySQL container handles wallet row locks (`wallet` lock per payment) and RabbitMQ on one disk | Same single-host resource contention until DB and MQ are moved off the VM | Stateless `app` scales easily, but wallet row locking in MySQL still requires proper indexing, pooling, and tuned DB tier |
| **Availability & SPOF** | **Very low:** laptop sleep, reboot, power loss, or ISP drop takes down the entire stack | **Low–Moderate:** single VM is a single point of failure (SPOF); better uptime than a laptop, no automated multi-AZ failover | **High:** multi-AZ failover options for managed DB/MQ, rolling zero-downtime deployments, automated health-check restarts |
| **Backup & Rollback** | Manual `mysqldump` and Docker tag rollback (`docs/deployment-and-rollback.md`); disk loss wipes local volume | Scheduled VM snapshots + automated `mysqldump` cron to object storage; easy Compose tag rollback | Automated point-in-time DB backups (PITR), immutable container image revisions, one-click traffic/revision rollback |
| **Security & Secrets** | Local defaults in `application.properties` (dev `JWT_SECRET`, unencrypted HTTP, default DB/MQ passwords) | Requires manual firewall (`ufw`/Security Groups), TLS termination (Nginx/Caddy + Let's Encrypt), OS patching, and `.env` secret rotation | Built-in TLS, IAM-scoped secret injection (Secrets Manager/Secret Manager), private VPC subnets, automated host OS patching |
| **Operational Effort** | Very low for team demos (`docker compose up -d --build`) | Moderate (team owns OS patches, TLS renewal, monitoring, disk alerts, and failover) | Low infrastructure maintenance, **higher initial setup** (IaC/Terraform, VPC, IAM, CI/CD push to container registry) |
| **Vendor Lock-In** | None (portable Compose files) | Low (standard Linux + Docker Compose moves between clouds easily) | Moderate–High (proprietary container orchestration, IAM, secret stores, and managed MQ/DB config) |

## Risk Assessment

- **Local Deployment:**
    - *Main risks:* Hardware failure, accidental `docker compose down -v` wiping `mysql_data`, zero TLS/secret hardening, and inability to serve external webhooks (`TopUpNet` callbacks) reliably without tunneling.
    - *Fit:* Ideal for coursework, local development, automated CI verification, and live lab demos.
- **Single VM (IaaS):**
    - *Main risks:* Single host failure takes down `app`, `mysql`, and `rabbitmq` together; unpatched OS or misconfigured firewall ports (`3306`, `15672`) expose sensitive financial services directly to the internet; manual recovery takes longer under pressure.
    - *Fit:* Best low-cost bridge for staging, pilot testing, or external callback integration testing with real HTTPS domains.
- **Managed Containers (PaaS):**
    - *Main risks:* Higher baseline cost even at idle traffic, unexpected billing from misconfigured auto-scaling or excessive logging/egress, and subtle cold-start or connection-pool exhaustion if container replicas scale faster than MySQL `max_connections`.
    - *Fit:* Required path for real financial production traffic handling regulated EGP wallet balances and sustained peak days.

## Recommendation by Stage

1. **Coursework & Phase 2 Demo (Current):** Keep **Local Docker Compose** (already documented in `docs/deployment-and-rollback.md` and validated via GitHub Actions).
2. **External Pilot / Staging (Next Step):** Move to a **Single VM** with a reverse proxy (HTTPS), locked-down firewall rules, externalized `JWT_SECRET` and DB/MQ credentials, and daily off-host DB backups.
3. **Production Payment Traffic:** Adopt **Managed Containers** (ECS Fargate / Cloud Run) backed by **Managed MySQL** (multi-AZ with PITR) and **Managed RabbitMQ**, paired with forward-only Flyway migrations and strict connection-pool limits.

## Migration Path from Current Repo

Because PayLink already uses a clean `Dockerfile`, environment-variable overrides in `application.properties`, stateless JWT authentication, and `/actuator/health`, moving from Local -> VM -> Managed Containers requires **no changes to domain/business code**—only replacing local default secrets, pointing `SPRING_DATASOURCE_URL` and `SPRING_RABBITMQ_HOST` at the target services, and swapping the Docker Compose deploy step for container registry push + revision rollout.