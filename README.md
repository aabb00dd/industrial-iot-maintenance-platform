# ForgeWatch

ForgeWatch is an industrial monitoring and maintenance platform for a synthetic production fleet. It takes machine telemetry through Kafka into PostgreSQL, detects abnormal conditions, presents the current state in a React console and gives technicians a traceable path from alert to completed service.

## Run locally

Requires Docker Engine with Compose v2, Git, Bash and OpenSSL. The stack builds Java and TypeScript in containers. Allow several gigabytes for image storage, especially with Docker’s VFS storage driver.

~~~bash
git clone https://github.com/aabb00dd/industrial-iot-maintenance-platform.git
cd industrial-iot-maintenance-platform
./scripts/init-env.sh
docker compose up --build --wait --wait-timeout 240
~~~

Open the [operations console](http://localhost:3000), the [REST contract](http://localhost:3000/swagger-ui/index.html), [Prometheus](http://localhost:9090) or the [Grafana dashboard](http://localhost:3100/d/forgewatch-ops/forgewatch-operations). All listen on loopback by default. Once started, the simulator continuously sends labeled synthetic telemetry for eight equipment records.

| Console account | Role | Password entry in .env |
|---|---|---|
| admin | Administrator | DEMO_ADMIN_PASSWORD |
| technician | Primary technician | DEMO_TECH_PASSWORD |
| support | Supporting technician | DEMO_SUPPORT_PASSWORD |
| operator | Operator | DEMO_OPERATOR_PASSWORD |

Set SIMULATOR_PERIOD_MS in .env to change the publish interval. The default is 1,800 ms per fleet cycle. Set SIMULATOR_FAULTS=false for steady-state telemetry, then recreate the simulator with docker compose up -d simulator. Use the default fault patterns for the browser test suite.

The Grafana username is admin and uses GRAFANA_PASSWORD. The local Keycloak bootstrap username is keycloak-admin and uses KEYCLOAK_ADMIN_PASSWORD. The setup script generates passwords in a Git-ignored file and preserves that file across runs. Realm initialization applies on an empty Keycloak volume. Stop the stack with docker compose down. Volumes preserve data between runs.

## What it does

- Register and edit equipment with unique identifiers, line and location details, operating state and maintenance history. Search, filter, sort and page through the registry server-side.
- Process machine-keyed telemetry with six Kafka partitions, a consumer group, database-backed duplicate detection, event-time ordering, retry backoff and a dead-letter topic.
- Detect high temperature, high vibration, underutilisation, missing events and a rising vibration trend. Configure thresholds per machine type, acknowledge episodes, and resolve cleared incidents.
- Create work orders from the console or directly from alerts. Assign primary and supporting technicians, schedule work, add deadlines and record service notes. PostgreSQL transactions and JPA version checks protect concurrent updates.
- Enforce Keycloak roles and assigned-work boundaries in the API. Monitor operation with Prometheus and the provisioned Grafana dashboard.

## Screenshots

![Operations overview showing real synthetic telemetry and active alerts](docs/evidence/operations.png)

[Equipment detail and historical telemetry](docs/evidence/equipment.png) · [Grafana during failure verification and load testing](docs/evidence/grafana.png)

## Stack and design

| Layer | Technologies |
|---|---|
| Services | Java 21, Spring Boot, Maven, Spring Data JPA, Hibernate, Spring Kafka, Servlet REST, OpenAPI |
| Data and identity | PostgreSQL, Flyway, Kafka, Redis, Keycloak, OAuth 2.0/OIDC, Spring Security |
| Interface | React, TypeScript, React Query, Recharts, Nginx |
| Delivery and evidence | Docker Compose, GitHub Actions, JUnit 5, Mockito, Testcontainers, Playwright, Actuator, Micrometer, Prometheus, Grafana |

See the [component architecture, telemetry flow and ER diagram](docs/architecture.md), [security model](docs/security.md), and [API and Kafka examples](docs/examples.md).

## Tests and verification

~~~bash
# Unit tests and Testcontainers on a host with Java 21, Maven and Docker.
mvn -f backend/pom.xml -Pjunit5 test
mvn -f backend/pom.xml verify -DskipUnitTests=true

# Frontend checks.
cd frontend
npm ci
npm run lint
npm test
npm run build
cd ..

# Container stack, role permissions, replay, failure recovery and work-order conflicts.
python3 scripts/verify.py

# Playwright browser workflows against the running development stack.
set -a
source .env
set +a
cd frontend
npx playwright install chromium
npm run e2e
~~~

The [verification report](docs/verification.md) records execution. The [benchmark report](docs/benchmarks.md) includes measured load and PostgreSQL query plans. Portfolio copy is available in [portfolio.md](docs/portfolio.md).

## Deployment scope and future work

The development topology uses one Kafka broker and one PostgreSQL server. Redis is a disposable cache. The simulator and alerts use deterministic rules over synthetic data. PostgreSQL telemetry is retained indefinitely in this configuration and chart requests cap sample counts. The longer chart ranges use bucketed averages. For a production rollout, implement telemetry partitioning and retention, exercise recovery on replicated infrastructure, add broker ACLs and TLS, provision identity with external secrets, and test using real sensor data and realistic fault patterns.
