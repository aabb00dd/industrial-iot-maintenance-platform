# Verification report

The test stack used PostgreSQL 17.12, Kafka 4.1.1, Keycloak 26.5.6 and Grafana 12.4.0, with Java 21 and a Chromium browser. Cloud Docker storage constrained a local full Compose run, so local experiments ran the application JVMs, Nginx, Kafka, Keycloak, Prometheus and Grafana directly, with PostgreSQL and Redis in containers. GitHub Actions built the application images and ran the complete Compose topology on its own runner.

## Reproduce

~~~bash
./scripts/init-env.sh
docker compose up --build --wait --wait-timeout 240
python3 scripts/verify.py
~~~

The script uses signed access tokens from the development Keycloak realm. It creates a unique synthetic machine, publishes records to the real Kafka broker and checks responses and database-backed effects through the API. It temporarily stops the worker, database and cache to exercise recovery. Keep the environment dedicated to verification when running outage scenarios.

## Observed behavior

| Scenario | Expected | Observed |
|---|---|---|
| Authentication and roles | Deny anonymous access and unauthorized actions | HTTP 401 without a token and HTTP 403 for an operator requesting work orders. Signed administrator, technician and operator tokens returned the expected roles. |
| Duplicate and late events | Keep one immutable row per event ID and preserve latest state | Two unique inputs produced two historical rows despite a replay. The older reading left the newer critical temperature and its single alert intact. |
| Invalid Kafka payload | Forward to the dead-letter topic | The original verification record was read from the DLT and its counter appeared in Prometheus. |
| Alert lifecycle | Acknowledge, wait for clearance, then resolve | Operator acknowledgement succeeded. Early resolution returned 409. Normal telemetry cleared the condition, and a technician resolved it. |
| Concurrent maintenance updates | Commit a single update and retain service audit | A primary technician and a supporting technician submitted the same version. One received 200 and one received 409. Completion produced a service-history entry and three audit entries. |
| Processor interruption | Drain queued records on recovery | Queued telemetry became visible after the consumer resumed. |
| PostgreSQL interruption | Return a controlled API error and retry Kafka processing | The API returned 503. Prometheus observed the processing failure and telemetry was persisted after PostgreSQL returned. |
| Redis interruption | Keep reading and updating the database | Reads and edits succeeded while Redis was stopped. The new equipment revision was visible. |
| Missing telemetry | Mark equipment offline and create an incident | After the stale interval, the equipment moved to offline and a missing-telemetry incident appeared. |

[Recorded reliability assertions](evidence/reliability.txt)

Five unit tests passed under JUnit 5. The Spring and Testcontainers integration suite uses the JUnit version supported by Spring Framework 7. Two frontend component and form-validation tests passed. The patched local browser suite passed all three operator, administrator and technician workflows, including the longer chart range.

[Grafana capture showing the recorded failure and load window](evidence/grafana.png)

GitHub Actions built the Docker images, started the full Compose stack, and passed the backend integration, frontend, browser, Kafka, concurrency and outage checks in [the application verification run](https://github.com/aabb00dd/industrial-iot-maintenance-platform/actions/runs/52972379277). That run also passed the packaged Java and backend OS scans. Subsequent changes patched the frontend image and gave the secret scanner an archive of committed files. See the [security evidence](evidence/security-scan.json) and [PR checks](https://github.com/aabb00dd/industrial-iot-maintenance-platform/pull/1/checks).
