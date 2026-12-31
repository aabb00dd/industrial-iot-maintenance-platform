# Architecture and data flow

ForgeWatch packages the API, condition processor and simulator in one Java 21 Maven artifact. Spring profiles select the process boundary. The API owns equipment registration and maintenance workflows. The processor owns live condition state, telemetry and alert episodes. The simulator publishes synthetic measurements.

~~~mermaid
flowchart LR
    Browser[React console] --> Gateway[Nginx same-origin gateway]
    Gateway -->|OIDC authorization code + PKCE| Keycloak[Keycloak]
    Gateway -->|REST with access token| API[Spring Boot API]
    API -->|JWT signing keys and technician directory| Keycloak
    API -->|JPA and SQL| DB[(PostgreSQL)]
    API -->|Versioned asset metadata| Redis[(Redis)]
    Simulator[Java fleet simulator] -->|Machine-keyed JSON| Kafka[(Kafka telemetry.v1)]
    Kafka -->|Consumer group| Worker[Java condition processor]
    Worker -->|Atomic history, state and alert changes| DB
    Worker -->|Permanently invalid records| DLQ[(Kafka telemetry.v1.dlt)]
    API --> Metrics[Prometheus]
    Worker --> Metrics
    Simulator --> Metrics
    Metrics --> Grafana[Grafana]
~~~

## Telemetry and condition transitions

~~~mermaid
sequenceDiagram
    participant S as Simulator
    participant K as Kafka
    participant W as Processor
    participant D as PostgreSQL
    S->>K: Publish event keyed by machine ID
    K->>W: Deliver partition record
    alt Invalid payload, timestamp, key or machine
        W->>K: Publish original record to dead-letter topic
        W->>K: Advance source offset after dead-letter acknowledgement
    else Valid payload
        W->>D: Lock equipment, insert immutable telemetry by event ID
        alt Duplicate ID
            D-->>W: No new row or side effects
        else Historical sample
            D-->>W: Store history, preserve condition and alert state
        else New watermark
            W->>D: Update equipment and reconcile alert episodes
        end
        D-->>W: Commit
        W->>K: Advance source offset
    end
~~~

When storage fails, the transaction rolls back and the listener retries with exponential backoff from 500 ms to 10 seconds. An invalid record advances only after Kafka acknowledges its dead-letter copy. PostgreSQL uniqueness and the equipment row lock make replay safe. A crash can still duplicate a dead-letter record between publishing it and committing the source offset. The independent staleness scan rechecks state inside the same equipment lock. An event-time watermark orders events by timestamp and UUID. Historical arrivals are queryable and preserve issued alerts.

An alert episode persists while a rule is abnormal. Severity changes and condition clearance create audit entries. Resolution requires clearance. If the condition returns before resolution, the episode reactivates. A later recurrence after resolution creates a new episode. Deterioration uses an explicit four-sample rising-vibration rule.

## PostgreSQL entities

~~~mermaid
erDiagram
    THRESHOLDS ||--o{ EQUIPMENT : configures_by_machine_type
    EQUIPMENT ||--o{ TELEMETRY : records
    EQUIPMENT ||--o{ ALERT : raises
    EQUIPMENT ||--o{ WORK_ORDER : receives
    ALERT ||--o{ ALERT_AUDIT : records
    ALERT o|--o| WORK_ORDER : can_create
    WORK_ORDER ||--o{ WORK_ORDER_AUDIT : records
    EQUIPMENT {
        varchar id PK
        varchar machine_type
        bigint revision
        timestamptz last_event_at
        uuid last_event_id
        varchar condition
    }
    TELEMETRY {
        uuid event_id PK
        varchar equipment_id FK
        timestamptz event_at
        float temperature
        float vibration
        boolean synthetic
    }
    ALERT {
        uuid id PK
        varchar equipment_id FK
        varchar rule
        timestamptz cleared_at
        timestamptz resolved_at
    }
    WORK_ORDER {
        uuid id PK
        varchar equipment_id FK
        uuid alert_id FK
        varchar technician_subject
        varchar support_subject
        timestamptz scheduled_for
        bigint version
    }
~~~

## Engineering decisions

- **At-least-once delivery.** Kafka and PostgreSQL have independent commits. A database event-ID constraint and per-equipment watermark make duplicate delivery safe without a distributed transaction coordinator.
- **Optimistic work-order updates.** The client sends the displayed version. Hibernate writes with a version predicate, and the controller reports HTTP 409 for stale or conflicting writes. The audit insert shares the work-order transaction. Two technicians can share an order through primary and support assignments, which authorize using their immutable Keycloak subjects.
- **Cache boundaries.** Redis caches versioned equipment metadata for five minutes. PostgreSQL remains the source of truth for live measurements and current revisions. A commit invalidates the previous revision, while revision keys also prevent serving it when Redis is unavailable during the edit.
- **Dashboard updates.** React Query refreshes active equipment, alert, and work-order views every five seconds and refetches on reconnect. Polling fits the rate and keeps authenticated connections stateless. The historical endpoint caps the returned samples. Raw mode returns the most recent points in the window. Averaged mode covers the full window with fixed-width time buckets.
- **Indexes.** Telemetry history uses the composite equipment/timestamp/event-ID index. A partial unique index enforces one open alert per equipment and rule. Another partial unique index enforces one work order per originating alert. Schedule indexes use stable identity subjects. The history index comparison is reproduced by [query-plans.sql](../scripts/query-plans.sql).
