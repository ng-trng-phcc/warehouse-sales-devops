# Requirements and acceptance mapping

| ID | Mandatory requirement | Implementation location | Verification | Evidence |
|---|---|---|---|---|
| R01 | Six independently deployable microservices | `{product,supplier,warehouse,inventory,sales-order,reporting}-service/` | 6 containers, 6 DBs, 6 health endpoints | `docs/evidence/phase2-stack.txt` |
| R02 | One PostgreSQL, six owned DBs + service credentials | `infra/postgres/init.sh`, `docker-compose.yml` | Query pg_database + deny cross-DB access | `docs/evidence/isolation.txt` |
| R03 | REST sync + RabbitMQ async events | `common`, service controllers, `outbox` relay, reporting listener | E2E flow via gateway | `docs/evidence/e2e-flow.json` |
| R04 | Receipt associated with supplier → confirm → stock increase | `inventory-service` receipts API | POST receipt, confirm, check balance | `docs/evidence/e2e-flow.json` |
| R05 | Publish inventory events; reporting updated by events | `common/`, `reporting-service` consumer | Compare report movements with events | `docs/evidence/ui-reports.png`, `docs/evidence/recovery-verification.md` |
| R06 | Sales order create/confirm, validate & deduct available stock | `sales-order-service`, `inventory-service` deduction API | Confirm order → balance decreases | `docs/evidence/e2e-flow.json`, `docs/evidence/recovery-verification.md` |
| R07 | No negative stock, atomic updates, no overselling | `inventory-service` `@Transactional` + row locks + DB CHECK | Concurrency test | [CI run 52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412) |
| R08 | Idempotent inventory ops & event consumers | unique idempotency keys, `processed_events` | Duplicate request/event tests | [CI run 52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412) |
| R09 | Confirmed transactions immutable; corrections via adjustment/reversal | DB trigger + dedicated endpoints | Attempt update rejected; reversal succeeds | [CI run 52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412) |
| R10 | Storage capacity unit model | `warehouse-service` capacity + `inventory-service` check | Over-capacity receipt rejected | [CI run 52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412) |
| R11 | Reliable publication, bounded retry, reconciliation | Outbox relay, HTTP timeouts/retries, DLQ, reconciler | Outbox drained, DLQ count, reconciliation endpoint | `docs/evidence/recovery-verification.md`, `docs/evidence/ui-reports.png` |
| R12 | Functional UI screens (products, suppliers, warehouses/locations, inventory, receipts/issues/adjustments, orders, reports) | `frontend/src/` | Browser screen check + screenshots | `docs/evidence/ui-warehouses.png`, `docs/evidence/ui-reports.png` |
| R13 | Actuator + Prometheus + Grafana dashboards (CPU, memory, JVM, rate, latency, errors, health) | `infra/prometheus`, `infra/grafana` | Live metrics delta + dashboard screenshots | `docs/evidence/grafana-overview.png`, `docs/evidence/grafana-inventory.png` |
| R14 | Functional alert (service down / elevated errors) | `infra/prometheus/alerts.yml`, Alertmanager | Stop service, observe firing & resolution | `docs/evidence/alert-outage.txt` |
| R15 | Correlated logs (timestamp, service, level, correlationId) + EFK | `common/`, `infra/fluent-bit`, `infra/elasticsearch` | Search Kibana for `smoke-a54be09cead5` | `docs/evidence/kibana-correlation.png` |
| R16 | Multi-stage non-root Dockerfiles + Compose (networks, volumes, env, healthchecks, restart, limits) | `docker/`, `docker-compose.yml` | `docker compose config`, inspect user | `docs/evidence/phase2-verification.txt` |
| R17 | CI on PR & main: Gradle build/unit/integration/quality, image build, Trivy, reports | `.github/workflows/ci.yml` | Real PR & main runs + Trivy summary | [CI run 52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412), `docs/evidence/security-summary.md` |
| R18 | GHCR immutable SHA tags + automated CD + health/smoke + rollback | `.github/workflows/deploy.yml`, `scripts/deploy.sh`, `scripts/rollback.sh` | Real merge deploy + faulty release rollback | [Deploy run 52116178417](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52116178417), [Rollback run 52112520013](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52112520013) |
| R19 | Tests: JUnit5, Mockito, Testcontainers; Postman collection | `*-service/src/test`, `postman/` | 17/17 CI tests + Newman 10/10 live | [CI run 52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412), `docs/evidence/recovery-verification.md` |
| R20 | Documentation, runbook, API/event contracts, acceptance matrix | `docs/`, `README.md` | Review | `docs/ACCEPTANCE_MATRIX.md` |

## Excluded by scope
Auth/authorization, payments, shipping, accounting, multi-tenancy, customer management, Kubernetes, Kafka, service mesh, distributed tx coordinators, event sourcing, GitOps, distributed tracing.
