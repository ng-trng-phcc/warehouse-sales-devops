# Warehouse & Sales DevOps

Academic monorepo with six Java 21 / Spring Boot services, a React UI, PostgreSQL databases owned by each service, RabbitMQ events and an Nginx gateway. See [architecture](docs/ARCHITECTURE.md), [API contracts](docs/API_CONTRACTS.md), [event contracts](docs/EVENT_CONTRACTS.md) and the [acceptance matrix](docs/ACCEPTANCE_MATRIX.md). Mermaid diagrams are in `docs/diagrams/`.

## Local development

Requirements: Java 21, Docker with Compose, Node 22, and sufficient memory for Elasticsearch and Kibana. Configure `.env` from `.env.example` with local credentials; never commit `.env`. For rootless Docker, set `DOCKER_HOST` to the user socket and `DOCKER_LOG_DIR` to its container log directory. Rootless hosts without delegated cgroups cannot enforce Compose resource limits.

```sh
cp .env.example .env
# Edit .env before starting; choose strong, local-only credentials.
./gradlew build
npm --prefix frontend ci
npm --prefix frontend run build
docker compose up -d --build
```

Gateway/UI: `http://127.0.0.1:18080`; Prometheus: `http://127.0.0.1:19090`; Grafana: `http://127.0.0.1:13000`; Kibana: `http://127.0.0.1:15601`. The local stack binds these ports to loopback. Local Testcontainers tests require that host connections to rootless published ports work; during recovery this host returned connection refused, while GitHub-hosted CI passed the same integration tests. PostgreSQL and RabbitMQ state lives in named volumes; the database initialization script runs only on a new volume. Do not delete volumes to redeploy.

## CI and deployment

Use a feature branch and pull request; CI builds, tests, checks quality, builds images and uploads Trivy results. A successful `main` push builds and publishes `ghcr.io/ng-trng-phcc/ws-<service>:<full-commit-sha>` including `ws-frontend`. GitHub Actions invokes deployment after successful main CI. PRs run only on GitHub-hosted runners; deployment uses the project-scoped `warehouse-sales-deploy` runner.

On the deployment host, set `DOCKER_HOST`, `WS_DEPLOY_ROOT` and `WS_ENV_FILE` in the runner's local environment. `WS_ENV_FILE` points to a host-only `.env`, and `WS_DEPLOY_ROOT` holds release snapshots. Before the first deployment, with the existing stack healthy, run `scripts/bootstrap-rollback.sh` once to record its image IDs. The deploy script pulls SHA-tagged application images, waits for health and runs `scripts/smoke.py`; on failure it attempts to restore the last successful release. `scripts/rollback.sh` manually switches to the prior release and runs the smoke test. Rollback restores container images and configuration; it does not reverse database migrations. Only backward-compatible migrations are safe for image rollback.

The smoke test creates real demo receipts and orders and assumes seeded product, supplier and location IDs of 1; run it only against the designated demo data. It checks stock movement, order reporting, reconciliation and DLQ growth. It requires available capacity. The repository does not contain host credentials. Import `postman/Warehouse-Sales.postman_collection.json` for a manual API demonstration; its seeded IDs have the same limitation.

## Operations

```sh
docker compose ps
docker compose logs --tail=100 reporting-service
python3 scripts/smoke.py
```

For a service outage, inspect container health, Prometheus targets and alerts, then search Kibana's `Warehouse & Sales Logs` data view by `correlationId`, `service` or `level`. Preserve failed events in the reporting dead-letter queue until their cause is fixed and a controlled replay is planned. `docker compose up -d <service>` can restore a stopped service; avoid global Docker cleanup. See [implementation state](docs/IMPLEMENTATION_STATE.md) and [evidence](docs/evidence/) for verified results and outstanding work.

## Demonstration runbook

1. **Successful Pull Request CI**: open a PR from a feature branch; inspect the GitHub Actions `CI` workflow (`test` + `images` jobs, `gradle-reports` and `trivy-reports` artifacts). Evidence: [PR #5](https://github.com/ng-trng-phcc/warehouse-sales-devops/pull/5), [run 52114838900](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52114838900).
2. **Controlled failing-test rejection**: introduce a failing assertion on a disposable PR and confirm CI stops before image build/publication. Evidence: [PR #2](https://github.com/ng-trng-phcc/warehouse-sales-devops/pull/2), [run 52110017804](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52110017804).
3. **Merge, image build, tagging and GHCR publication**: merge to `main` and confirm all seven immutable `ghcr.io/ng-trng-phcc/ws-<component>:<full-sha>` images are pushed after tests and scans pass. Evidence: [run 52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412).
4. **Automated Linux deployment**: confirm the `Deploy` workflow runs on the self-hosted `warehouse-sales-deploy` runner, pulls SHA-tagged images, waits healthy, and passes `scripts/smoke.py`. Evidence: [run 52116178417](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52116178417).
5. **Real business requests in Grafana**: open `http://127.0.0.1:13000`, view `Warehouse & Sales — Overview` and `inventory-service — Service Metrics`, send requests (`newman run postman/Warehouse-Sales.postman_collection.json --env-var baseUrl=http://127.0.0.1:18080/api`), and observe request-rate/latency updates. Evidence: `docs/evidence/grafana-overview.png`, `docs/evidence/grafana-inventory.png`.
6. **Correlated logs in Kibana**: open `http://127.0.0.1:15601/app/discover`, select `Warehouse & Sales Logs`, and search `correlationId: "smoke-a54be09cead5"` (or a new smoke ID) to trace HTTP and RabbitMQ outbox events across `inventory-service`, `sales-order-service`, and `reporting-service`. Evidence: `docs/evidence/kibana-correlation.png`.
7. **Service outage, alert detection, diagnosis and recovery**: run `docker stop warehouse-sales-devops-supplier-service-1`, observe `ServiceDown` firing in Prometheus (`http://127.0.0.1:19090/alerts`) and Alertmanager (`http://127.0.0.1:19093`), restore with `docker start warehouse-sales-devops-supplier-service-1`, and confirm health and alert resolution. Evidence: `docs/evidence/alert-outage.txt`.
8. **Controlled faulty release and automatic rollback**: merge a controlled unhealthy health-check change on a demo PR and verify `Deploy` detects the failure and restores the previous release automatically, then revert. Evidence: [PR #3](https://github.com/ng-trng-phcc/warehouse-sales-devops/pull/3), [run 52112520013](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52112520013), [PR #4](https://github.com/ng-trng-phcc/warehouse-sales-devops/pull/4).

## Security posture note

Trivy scans run in CI for all seven images (`trivy-reports` artifact) in report-only mode (`exit-code: 0`). HIGH and CRITICAL findings remain open and are summarized in [security-summary.md](docs/evidence/security-summary.md).
