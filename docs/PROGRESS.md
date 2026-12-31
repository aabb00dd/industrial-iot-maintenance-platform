# Project progress

- **Implemented:** Java 21 API, Kafka simulator and processor, PostgreSQL and Flyway, revision-aware Redis cache, Keycloak roles, React operations and maintenance console, Compose and monitoring.
- **Verified:** Five Java unit tests, Testcontainers, two frontend tests, three Playwright workflows and all scripted Kafka, database, Redis, role and concurrency scenarios. GitHub Actions booted the full Compose stack successfully on run 52895083684.
- **Evidence saved:** Real dashboard screenshots, reliability log, three benchmark stages, and PostgreSQL query plans. The Grafana panels were recaptured from stored Prometheus samples during the load and outage window.
- **Open:** Verify bucketed historical telemetry and the patched dependency baseline. Trivy found high/critical findings on Spring Boot 3.5.16; the project moves to 4.2.1 to get maintained fixes.
- **Environment decision:** The local managed Docker daemon uses VFS and ran out of storage when creating the Kafka container. Use the existing GitHub Actions runner for Compose and Testcontainers. Local evidence uses native services and the existing PostgreSQL and Redis containers.
- **Next:** Run focused history tests and scan the final Java artifact. Use GitHub Actions for the complete Compose and image checks.
