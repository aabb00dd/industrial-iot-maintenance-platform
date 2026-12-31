# Project progress

- The Java 21 API, telemetry simulator and processor, PostgreSQL and Redis integration, Keycloak roles, React console, Docker Compose stack, and Prometheus and Grafana dashboards are implemented.
- Five JUnit 5 unit tests, two Testcontainers integration tests, two frontend tests, three Playwright workflows and the fault-recovery scenarios have passed. GitHub Actions built both images, started all Compose services and passed the full functional suite.
- Checked-in evidence includes live application and Grafana screenshots, reliability assertions, two three-stage load runs, and the PostgreSQL query plan. Local scans reported zero high or critical Java, frontend OS findings with available fixes, and repository secrets.
- The managed Cloud Docker daemon uses VFS and exhausted its available storage when creating the Kafka container. The hosted runner provides full Compose verification. The local setup used native JVM services and the existing PostgreSQL and Redis containers.
- The development deployment uses synthetic data and a single Kafka broker and database server. The [benchmark report](benchmarks.md) records the observed ingest backlog and the [security guide](security.md) covers production hardening.
- Review and merge the [pull request](https://github.com/aabb00dd/industrial-iot-maintenance-platform/pull/1) after its [CI checks](https://github.com/aabb00dd/industrial-iot-maintenance-platform/pull/1/checks).
