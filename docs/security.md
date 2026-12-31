# Security model

| Capability | Administrator | Technician | Operator |
|---|---:|---:|---:|
| View equipment, readings and alert history | Yes | Yes | Yes |
| Acknowledge alert | Yes | Yes | Yes |
| Resolve cleared alert | Yes | Yes |  |
| Register equipment and edit condition limits | Yes |  |  |
| Browse and update all work orders | Yes |  |  |
| Create own orders and update assigned orders | Yes | Yes |  |
| Assign primary and support technicians | Yes |  |  |
| Manage Keycloak realm users | Yes |  |  |

The frontend uses Keycloak authorization code with PKCE and keeps access tokens in memory. Spring Security pins the accepted issuer and API audience, validates timestamps, and verifies JWT signatures against the configured Keycloak JWKS endpoint. Application role checks and technician-subject ownership rules run on the server. An authenticated technician receives 404 for another technician’s work order. Keycloak realm user management is a separate capability.

The API accepts bearer credentials only and does not create sessions. Nginx keeps the UI, API and identity provider same-origin. SQL parameters cover all inputs and sort options map to fixed SQL fragments. React renders submitted labels and notes as text. Bean validation applies at request and event boundaries. Structured application logs carry request IDs and route templates, while error responses avoid stack traces and SQL messages.

## Local verification and deployment boundaries

The supplied Compose file provisions a development realm, test users, optional synthetic seed equipment and a development-only confidential password-grant client used by the verification script. All credentials are generated into a Git-ignored file. The browser client requires PKCE. The Keycloak bootstrap account controls the local identity server. The console admin account uses permissions scoped to the ForgeWatch realm.

For an operational deployment, use Keycloak production mode with persistent external PostgreSQL, HTTPS, a fixed issuer, narrowly scoped client registrations, and an external secrets store. Remove the development realm seed, password-grant client and simulator. Use TLS and broker ACLs for Kafka, restricted database identities, a protected artifact registry, and access controls between services. Restrict Keycloak admin, Actuator and observability endpoints to authorized networks. Kafka/Redis and Grafana/Prometheus ports use private or loopback access in the supplied environment. Kafka runs with one development replica. Configure database backup, telemetry retention, incident procedures and monitoring before collecting real operational data.

## Verification

Trivy identified high and critical issues in the original Spring Boot 3.5 dependency graph. The backend now uses Spring Boot 4.2.1, with explicit fixed versions of the Kafka LZ4 and Snappy codecs. The follow-up scan analyzed 142 packaged Java dependencies and reported zero high or critical findings. The repository scan reported zero high or critical exposed secrets. The frontend image uses Nginx 1.30.9 on Alpine 3.24 with patched BusyBox packages. The built frontend image reported zero fixable high or critical OS findings. Gitleaks scans a Git archive of tracked source in CI. The release executable is pinned and checksum verified. CI also audits production npm dependencies and scans both application images. [Local scan evidence](evidence/security-scan.json)
