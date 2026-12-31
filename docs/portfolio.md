# Portfolio copy

**Repository description**  
Industrial IoT monitoring and maintenance platform built with Java 21, Spring Boot, Kafka, PostgreSQL, Keycloak and React.

**GitHub topics**  
java-21, spring-boot, apache-kafka, postgresql, industrial-iot, condition-monitoring, maintenance-management, keycloak, react, testcontainers, prometheus, grafana, docker-compose

## CV bullets

- Built a Java 21 and Spring Boot Industrial IoT platform that streams synthetic machine telemetry through Kafka into PostgreSQL and exposes equipment, alerts and maintenance workflows through a React console.
- Implemented at-least-once telemetry processing with database-backed idempotency, event-time ordering, retry backoff and a dead-letter topic. Verified duplicate, delayed and malformed events against a running broker.
- Developed role-restricted incident and work-order workflows with Keycloak, Spring Security, JPA optimistic locking and an audit trail. Verified assignment boundaries and concurrent updates by two technicians.
- Instrumented request latency, Kafka lag, ingestion, cache behavior and JVM metrics with Micrometer, Prometheus and Grafana. Added Testcontainers and Playwright coverage and a reproducible Compose environment.

## LinkedIn description

I built ForgeWatch to explore how an industrial team can turn a stream of machine readings into a maintenance workflow people can trust. The Java 21 and Spring Boot backend processes Kafka events, stores telemetry in PostgreSQL and raises condition alerts in a React console. Keycloak enforces role permissions, and work orders record technician assignments, schedules and service activity. I exercised duplicate and late telemetry, outage recovery and conflicting updates, and captured the results alongside reproducible load tests and Grafana dashboards in the repository.
