# Requirements and acceptance mapping

| ID | Mandatory requirement | Implementation location | Verification | Evidence |
|---|---|---|---|---|
| R01 | Six independently deployable microservices | `services/{product,supplier,warehouse,inventory,sales-order,reporting}-service` | 6 containers, 6 DBs, 6 health endpoints | `docs/evidence/phase2-stack.txt` |
| R02 | One PostgreSQL, six owned DBs + service credentials | `infra/postgres/init.sql`, `docker-compose.yml` | Query pg_database + deny cross-DB access | `docs/evidence/isolation.txt` |
| R03 | REST sync + RabbitMQ async events | `common`, service controllers, `outbox` relay, reporting listener | E2E flow via gateway | `docs/evidence/e2e-flow.json` |
| R04 | Receipt associated with supplier → confirm → stock increase | `inventory-service` receipts API | POST receipt, confirm, check balance | `docs/evidence/e2e-flow.json` |
| R05 | Publish inventory events; reporting updated by events | `common/outbox`, `reporting-service` consumer | Compare report movements with events | `docs/evidence/reporting-consistency.txt` |
| R06 | Sales order create/confirm, validate & deduct available stock | `sales-order-service`, `inventory-service` deduction API | Confirm order → balance decreases | `docs/evidence/e2e-flow.json` |
| R07 | No negative stock, atomic updates, no overselling | `inventory-service` `@Transactional` + row locks + DB CHECK | Concurrency test | `docs/evidence/concurrency.txt` |
| R08 | Idempotent inventory ops & event consumers | unique idempotency keys, `processed_events` | Duplicate request/event tests | `docs/evidence/idempotency.txt` |
| R09 | Confirmed transactions immutable; corrections via adjustment/reversal | DB trigger + dedicated endpoints | Attempt update rejected; reversal succeeds | `docs/evidence/immutability.txt` |
| R10 | Storage capacity unit model | `warehouse-service` capacity + `inventory-service` check | Over-capacity receipt rejected | `docs/evidence/capacity.txt` |
| R11 | Reliable publication, bounded retry, reconciliation | Outbox relay, HTTP timeouts/retries, DLQ, reconciler | Outbox drained, DLQ count, reconciliation endpoint | `docs/evidence/reliability.txt` |
| R12 | Functional UI screens (products, suppliers, warehouses/locations, inventory, receipts/issues/adjustments, orders, reports) | `frontend/src/` | UI screenshot + API calls | `docs/evidence/ui.png` |
| R13 | Actuator + Prometheus + Grafana dashboards (CPU, memory, JVM, rate, latency, errors, health) | `infra/prometheus`, `infra/grafana` | Grafana API dashboard check + screenshot | `docs/evidence/grafana.png` |
| R14 | Functional alert (service down / elevated errors) | `infra/prometheus/alerts.yml`, Alertmanager | Stop service, observe firing alert | `docs/evidence/alert.png` |
| R15 | Correlated logs (timestamp, service, level, correlationId) + EFK | `common/logging`, `infra/fluent-bit`, `infra/elasticsearch` | Search Kibana/ES for correlation id | `docs/evidence/kibana.png` |
| R16 | Multi-stage non-root Dockerfiles + Compose (networks, volumes, env, healthchecks, restart, limits) | `docker/`, `docker-compose.yml` | `docker compose config`, inspect user | `docs/evidence/compose.txt` |
| R17 | CI on PR & main: Gradle build/unit/integration/quality, image build, Trivy, reports | `.github/workflows/ci.yml` | Real PR run | `docs/evidence/ci-pr.txt` |
| R18 | GHCR immutable SHA tags + automated CD + health/smoke + rollback | `.github/workflows/cd.yml`, `scripts/deploy.sh`, `scripts/rollback.sh` | Real merge deploy + faulty release rollback | `docs/evidence/cd-deploy.txt`, `docs/evidence/rollback.txt` |
| R19 | Tests: JUnit5, Mockito, Testcontainers; Postman collection | `services/*/src/test`, `postman/` | `./gradlew test` | `docs/evidence/tests/` |
| R20 | Documentation, runbook, API/event contracts, acceptance matrix | `docs/`, `README.md` | Review | `docs/ACCEPTANCE_MATRIX.md` |

## Excluded by scope
Auth/authorization, payments, shipping, accounting, multi-tenancy, customer management, Kubernetes, Kafka, service mesh, distributed tx coordinators, event sourcing, GitOps, distributed tracing.
