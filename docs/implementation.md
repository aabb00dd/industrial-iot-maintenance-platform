# Implementation and verification plan

| Milestone | Acceptance criteria |
|---|---|
| Data and telemetry | PostgreSQL migrates from empty storage. Kafka consumes machine-keyed synthetic events and preserves state across duplicates, late arrivals, invalid payloads and recoverable database failures. |
| API and dashboard | Three OIDC roles enforce server-side permissions. Equipment, telemetry, condition alerts and work orders are usable from the dashboard. Concurrent work order writes return a conflict. |
| Delivery | Compose provisions the complete stack. CI builds, tests, scans and exercises critical browser workflows. |
| Evidence | Record actual reliability, load and query-plan results, then capture the running dashboard and Grafana. Review documented behavior and prepare a feature-branch PR. |
