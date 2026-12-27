# Implementation plan (phased)

- Phase 0: host preflight, workspace, GitHub repo, version pinning, contracts, acceptance matrix. ✅
- Phase 1: Gradle monorepo (`common` + 6 services), Flyway migrations, REST APIs, outbox/listeners, React admin UI, unit/integration tests, E2E verification.
- Phase 2: Multi-stage non-root Dockerfiles, Compose stack (Postgres, RabbitMQ, Nginx, 6 services, UI, Prometheus, Alertmanager, Grafana, Fluent Bit, Elasticsearch, Kibana), dashboards, alerts, correlated logs.
- Phase 3: GitHub Actions CI (ubuntu-latest) + GHCR publish + self-hosted restricted CD runner with healthchecks, smoke tests and automatic rollback.
- Phase 4: Full scenario verification, reports, evidence, README and runbook.

## Version pins
Java 21, Gradle Wrapper 9.5.1 (cached locally), Spring Boot 3.5.7, PostgreSQL 16.9-alpine, RabbitMQ 4.1-alpine, Nginx 1.29-alpine, Node 22 / Vite 7, Prometheus 3.5.0, Alertmanager 0.28.1, Grafana 12.2.0, Fluent Bit 4.1.0, Elasticsearch & Kibana 8.18.4, Trivy action 0.36.0.
