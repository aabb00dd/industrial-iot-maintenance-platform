# Release notes

## Recommended release: v1.0.0

This recommendation matches the existing backend `1.0.0-SNAPSHOT` and frontend `1.0.0` versions. No release tag is created by this change. Treat this as a first tagged release only after maintainers have reviewed the verification evidence and confirmed the release scope.

### Included in this release preparation

- Reorganized the README to document the project purpose, architecture, stack, verified benchmark results, local installation, test commands, deployment scope, limitations, and license status.
- Added a repository `LICENSE` notice naming `aabb00dd` and the year 2026. No open-source license was inferred or granted because the repository did not previously contain a license; third-party and reused material keeps its own license and attribution.
- Added these release notes with reproduction commands and known limitations.
- No application behavior or dependency versions are changed by this release-preparation update.

### Verification

Run the same checks used by the repository's CI workflow:

```bash
mvn -f backend/pom.xml -B -Pjunit5 test
mvn -f backend/pom.xml -B verify -DskipUnitTests=true
cd frontend
npm ci
npm run lint
npm test
npm run build
cd ..
./scripts/init-env.sh
docker compose up --build --wait --wait-timeout 240
python3 scripts/verify.py
cd frontend
set -a
source ../.env
set +a
npx playwright install chromium
npm run e2e
```

The backend integration suite requires Docker. The system verification and browser tests require the Compose stack. The system verification deliberately interrupts services and should run only in a disposable development environment.

For this release-preparation change, local verification passed 5 backend unit tests, 2 backend integration tests, 2 frontend tests, frontend lint, frontend build, and the production dependency audit. `npm ci` reported no vulnerabilities; npm also marked the locked development-only ESLint 9.39.5 version as deprecated. The local Compose build could not download the Spring Boot parent POM because the Docker build environment rejected the certificate chain; consequently, the Compose-based system and browser suites were not rerun locally. Before this documentation-only change, CI run [#10](https://github.com/aabb00dd/industrial-iot-maintenance-platform/actions/runs/52974908475) passed the backend and frontend checks, full Compose startup, browser workflows, Kafka/concurrency/outage verification, source secret scan, and application image/dependency scans. Subsequent main-branch [CI run 53000579505](https://github.com/aabb00dd/industrial-iot-maintenance-platform/actions/runs/53000579505) passed all four jobs, including full Compose verification, browser workflows and security checks.

Recorded results for the existing application are documented in [verification](docs/verification.md) and [benchmarks](docs/benchmarks.md). The benchmark observed 25.05, 95.11, and 128.72 persisted telemetry events per second for target rates of 25, 100, and 250 events per second. At the highest target, all 4,500 events were persisted after a 34.96-second drain; results are topology-specific and are not a production capacity guarantee. The post-upgrade repeat eventually persisted all 6,750 records with zero HTTP errors across 2,160 requests, but P95 latency rose to 1,015.64–1,592.82 ms across the stages under shared-host contention. See the benchmark report for both runs; the comparison does not isolate the effect of dependency upgrades.

### Known limitations

- The supported Compose setup is a development deployment with a single Kafka broker and PostgreSQL instance, Keycloak development mode, and plaintext Kafka listeners.
- Telemetry is synthetic; threshold rules and benchmark measurements have not been validated against real equipment or operational safety requirements.
- Telemetry retention and partitioning are not configured. Production-grade redundancy, recovery, transport security, external secrets, and operational access controls remain deployment responsibilities.
- The recorded npm installation reported that development-only ESLint 9.39.5 was deprecated. Lint passed; a compatibility-tested upgrade of ESLint and its related plugins remains a separate dependency-maintenance task.
- The repository currently has no open-source reuse license. Do not redistribute or reuse project code under an assumed license; obtain maintainer guidance before selecting license terms. Third-party components remain governed by their own licenses.
