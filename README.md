# ForgeWatch

ForgeWatch is a development platform for monitoring industrial equipment and coordinating maintenance. It processes synthetic sensor telemetry, detects abnormal conditions, and gives operators and technicians a traceable workflow from alert to completed service.

> **Scope:** This repository provides a demonstration and development deployment, not a production-ready industrial control system. Do not connect it to safety-critical equipment without an independent security, reliability, and operational review.

## Features

- Ingest machine-keyed telemetry from Kafka, retain event history in PostgreSQL, and handle duplicate and out-of-order events.
- Detect high temperature, high vibration, underutilisation, rising vibration, and missing telemetry; manage alert acknowledgement and resolution.
- Register equipment, inspect telemetry history, and manage maintenance work orders with primary/support technician assignments and optimistic concurrency checks.
- Enforce Keycloak roles and assigned-work boundaries in the API.
- Observe service health and application metrics with Prometheus and Grafana.

## Screenshots

![Operations overview showing synthetic telemetry and active alerts](docs/evidence/operations.png)

[Equipment detail and telemetry history](docs/evidence/equipment.png) · [Grafana operations dashboard](docs/evidence/grafana.png)

## Architecture

```mermaid
flowchart LR
    Browser[React console] --> Proxy[Nginx gateway]
    Browser -->|OIDC authorization code + PKCE| Identity[Keycloak]
    Proxy -->|REST + access token| API[Spring Boot API]
    API -->|JWT validation and technician directory| Identity
    API --> DB[(PostgreSQL)]
    API --> Cache[(Redis metadata cache)]
    Simulator[Java simulator] -->|Synthetic telemetry| Kafka[(Kafka)]
    Kafka --> Processor[Java condition processor]
    Processor -->|Telemetry, condition and alert state| DB
    Processor -->|Invalid events| DLT[Kafka dead-letter topic]
    API --> Metrics[Prometheus]
    Processor --> Metrics
    Simulator --> Metrics
    Metrics --> Grafana[Grafana]
```

The API, telemetry processor, and simulator are Spring Boot process profiles in one Java artifact. PostgreSQL is authoritative for equipment, telemetry, alerts, and work orders; Redis caches versioned equipment metadata. Kafka is configured for at-least-once delivery, with database idempotency for telemetry events. See the [architecture and data flow](docs/architecture.md) and [security model](docs/security.md) for details.

See also the [API and Kafka examples](docs/examples.md), [implementation notes](docs/implementation.md), and [portfolio summary](docs/portfolio.md).

## Technology

| Area | Technologies |
|---|---|
| Backend | Java 21, Spring Boot, Maven, Spring Data JPA, Flyway, Spring Kafka, OpenAPI |
| Data and identity | PostgreSQL, Kafka, Redis, Keycloak, OAuth 2.0 / OIDC |
| Web console | React, TypeScript, React Query, Recharts, Nginx |
| Operations and testing | Docker Compose, GitHub Actions, JUnit 5, Testcontainers, Vitest, Playwright, Prometheus, Grafana |

## Verified results

The benchmark report documents synthetic load tests on a three-logical-CPU environment. These are observations for the recorded setup, not production capacity guarantees.

### Original benchmark

| Target Kafka input | Persisted rate | HTTP P95 | HTTP errors | Peak sampled Kafka lag |
|---:|---:|---:|---:|---:|
| 25 events/s | 25.05 events/s | 43.83 ms | 0 / 180 | 0 |
| 100 events/s | 95.11 events/s | 59.61 ms | 0 / 630 | 11 |
| 250 events/s | 128.72 events/s | 122.93 ms | 0 / 1,350 | 640 |

At the 250 events/s target, all 4,500 submitted records were eventually persisted, but the processor took 34.96 seconds to drain them. A warm-cache history query returned 120 readings in 0.059 ms with the composite index enabled, versus 1.256 ms with index paths disabled in the recorded comparison. Methodology and raw output are in [benchmarks](docs/benchmarks.md); end-to-end checks and observed failure behavior are in the [verification report](docs/verification.md).

### Post-upgrade benchmark

The repeat used Spring Boot 4.2.1 and Kafka client 4.4.0 while dependency verification was active on the shared host.

| Target Kafka input | Observed persisted rate | HTTP P95 | HTTP errors | Peak sampled Kafka lag | Rows persisted during observation |
|---:|---:|---:|---:|---:|---:|
| 25 events/s | 15.74 events/s | 1,015.64 ms | 0 / 180 | 67 | 450 / 450 |
| 100 events/s | 32.05 events/s | 1,592.82 ms | 0 / 630 | 386 | 1,668 / 1,800 |
| 250 events/s | 62.18 events/s | 1,141.42 ms | 0 / 1,350 | 1,015 | 3,059 / 4,500 |

Later counts confirmed all 6,750 submitted records eventually persisted. Both runs recorded zero HTTP errors across 2,160 requests each. The repeat showed higher latency and backlog, but shared-host contention and different producer durations prevent attributing the difference solely to the dependency upgrade. See the [original raw results](docs/evidence/benchmark.json) and [repeat raw results](docs/evidence/benchmark-patched.json).

## Run the development stack

Requirements: Docker Engine with Docker Compose v2, Git, Bash, and OpenSSL. Compose builds the application containers. Allow several gigabytes for container images and data.

```bash
git clone https://github.com/aabb00dd/industrial-iot-maintenance-platform.git
cd industrial-iot-maintenance-platform
./scripts/init-env.sh
docker compose up --build --wait --wait-timeout 240
```

The setup script generates local credentials in `.env`, which is ignored by Git, and preserves an existing `.env`. The console and observability endpoints are bound to loopback by default:

- [Operations console](http://localhost:3000)
- [OpenAPI / Swagger UI](http://localhost:3000/swagger-ui/index.html)
- [Prometheus](http://localhost:9090)
- [Grafana dashboard](http://localhost:3100/d/forgewatch-ops/forgewatch-operations)

Local console accounts are `admin`, `technician`, `support`, and `operator`; their generated passwords are in `.env` as `DEMO_ADMIN_PASSWORD`, `DEMO_TECH_PASSWORD`, `DEMO_SUPPORT_PASSWORD`, and `DEMO_OPERATOR_PASSWORD`. The Keycloak bootstrap password is `KEYCLOAK_ADMIN_PASSWORD`, and Grafana uses `GRAFANA_PASSWORD`. The Grafana username is `admin`.

To stop the services, run `docker compose down`. This preserves named data volumes; `docker compose down --volumes` removes them. The simulator publishes synthetic data every 1,800 ms by default; configure `SIMULATOR_PERIOD_MS` and `SIMULATOR_FAULTS` in `.env`.

## Tests and checks

The CI workflow runs the following backend and frontend checks. The backend integration tests require Docker for Testcontainers.

```bash
# From the repository root; requires Java 21 and Maven
mvn -f backend/pom.xml -B -Pjunit5 test
mvn -f backend/pom.xml -B verify -DskipUnitTests=true

# Frontend lint, component tests, and production build
cd frontend
npm ci
npm run lint
npm test
npm run build
```

With the Compose stack running, run the system verification script from the repository root:

```bash
python3 scripts/verify.py
```

The browser end-to-end tests also require the stack and Playwright's Chromium browser:

```bash
cd frontend
set -a
source ../.env
set +a
npx playwright install chromium
npm run e2e
```

The system verification script intentionally stops and restarts services to exercise recovery. Run it only against a development environment dedicated to testing. CI additionally audits production npm dependencies, scans tracked source for secrets, and scans application images and Java dependencies for vulnerabilities. Workflow configuration and prior verification evidence are available in [`.github/workflows/ci.yml`](.github/workflows/ci.yml) and [the verification report](docs/verification.md).

## Deployment and limitations

The supported deployment instructions in this repository are for the local Docker Compose development stack. It seeds a development Keycloak realm and uses a single Kafka broker and PostgreSQL instance. Kafka uses development plaintext listeners, Keycloak runs in development mode, the simulator generates synthetic data, and telemetry retention is not configured. The platform uses deterministic threshold rules rather than a validated predictive-maintenance model.

Before any production use, configure HTTPS, production-mode identity and external secret management; use Kafka TLS and ACLs, replicated and backed-up data services, access controls for administrative and observability endpoints, a telemetry retention/partitioning policy, and recovery procedures. Validate the system against real workloads and safety requirements. Further deployment boundaries are documented in [security guidance](docs/security.md).

## License

No open-source license has been selected for this repository. The [`LICENSE`](LICENSE) file records the copyright holder and states that it does not grant reuse rights; it does not relicense third-party dependencies or other reused material.
