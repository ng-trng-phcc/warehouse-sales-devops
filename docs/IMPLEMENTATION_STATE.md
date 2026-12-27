# Implementation state

Current phase: **Phase 2 complete → Phase 3 in progress**

## Phase 0 checkpoint
- Host: openSUSE Tumbleweed, 12 CPU, 15 GiB RAM, 320 GiB free disk, Java 21.0.13, Docker 29.9.2 + Compose 5.8.0 (rootless daemon running on `unix:///run/user/1000/docker.sock`), Git, `gh` authenticated as `ng-trng-phcc` (`gist, read:org, repo`), Node/npm.
- Occupied host ports: 3306, 4533, 5432, 8080, 8082 → gateway published on 127.0.0.1:18080.
- Rootless Docker limitations: no cgroup resource limit enforcement; compose `deploy.resources.limits` declared but not enforced on this host (documented). Host port publishing verified.
- GitHub repository: `https://github.com/ng-trng-phcc/warehouse-sales-devops` (public, main branch).
- External dependency: personal `gh` token lacks `write:packages`; GHCR publication will use GitHub Actions `GITHUB_TOKEN` (`packages: write`), images public so local/rootless Docker can pull them.
- Version pins & contracts recorded in `IMPLEMENTATION_PLAN.md`, `API_CONTRACTS.md`, `EVENT_CONTRACTS.md`.

'
## Phase 1 checkpoint (VERIFIED)
- 6 Spring Boot services + common library + React admin UI + Flyway migrations + JUnit5/Mockito/Testcontainers suite (`./gradlew test` all green).
- Evidence: `docs/evidence/phase1-tests.txt`, `docs/evidence/e2e-flow.json`.

## Phase 2 checkpoint (VERIFIED)
- Rootless Docker switched to RootlessKit `pasta` network for working container outbound DNS/network.
- Multi-stage non-root service Dockerfiles, frontend Dockerfile, Compose stack (15 containers), Actuator/Prometheus/Grafana (7 dashboards)/Alertmanager, Fluent Bit/Elasticsearch/Kibana, Nginx gateway on 127.0.0.1:18080.
- Evidence: `docs/evidence/phase2-stack.txt`, `phase2-verification.txt`, `e2e-flow.json`, `isolation.txt`, `alert-outage.txt`, `grafana.png`, `kibana.png`, `ui-reports.png`.

## Phase 3 ... pending
## Phase 4 ... pending

## Recovery checkpoint (2026-12-27)
- Repository HEAD at recovery: `9966b98`, equal to remote main. Prior agent left `build.gradle` modified and `config/checkstyle/` untracked; these were preserved and completed in this checkpoint.
- Rootless Docker: 15 project containers running, all services reporting healthy at inspection. The existing outage evidence records a firing alert but does not capture resolution. Previously claimed Grafana, Kibana and UI screenshots are absent from the repository; do not treat those claims as independently evidenced.
- The interrupted Checkstyle configuration failed on wildcard and unused imports. The wildcard style rule was removed to avoid unrelated formatting churn; unused imports were removed. `checkstyleMain checkstyleTest --continue` passed; see `docs/evidence/recovery-checkstyle.txt`. CI workflow was added but has not been run on GitHub; scan findings do not currently fail CI.
- GitHub Actions had zero runs and zero registered self-hosted runners at recovery. CD, runner setup, deployed SHA images, live PR/failing-test demonstrations and rollback remain unimplemented or unverified. No claim of completion is made for those gates.

## Recovery continuation
- PR CI run 52109448397 passed Gradle tests, quality checks, seven image builds and Trivy scans. Earlier runs failed during Trivy setup; the action was updated to a release whose scanner artifact exists. This run predates the subsequent reporting and deployment changes and must not be used to certify them.
- A real reporting UI check found one dead-lettered order-confirmed event and no sales summary. Reporting logs show PostgreSQL rejected a Java `Instant` parameter. The reporting fix and a focused integration test were added; local Testcontainers could not reach its rootless published PostgreSQL port, so the fix still requires GitHub CI and runtime verification. The existing DLQ message requires controlled replay after the fix is deployed.
- A project-scoped self-hosted runner has been registered and brought online as an unprivileged user service. Deployment scripts and workflow require real deployment, smoke, controlled failure and rollback verification; mock checks are not runtime deployment evidence.

## Deployment checkpoint
- Main SHA `45a02c4c02367813e7b836f8987035e30a324872` was published and automatically deployed; see `docs/evidence/recovery-verification.md`. The original reporting DLQ event was replayed and the queue subsequently reported zero. Manual rollback from an intentionally unhealthy inventory configuration succeeded, followed by a passing business smoke.
- The automatic rollback trap remains to be tested with controlled fault PR #3, then the fault must be reverted and the final main release deployed. Trivy reported HIGH/CRITICAL findings; scans are report-only and these findings remain open.

## Controlled rollback demonstration in progress
- Fault PR #3 was deliberately merged as main SHA `bd3ac016fb7d465182154902861b97a9a6822548` to make only the inventory health check fail. Main CI run `52112204217` is in progress. Do not treat this main revision as healthy.
- Revert PR #4 restores the original health check and is awaiting its CI. Do not merge it until the fault deployment has actually attempted and the automatic rollback result is captured; then merge promptly and verify the restored main deployment.
- The previous verified deployment is SHA `45a02c4c02367813e7b836f8987035e30a324872`. The deploy script should automatically restore it on failure. If it does not, restore it from the `.deploy/current` release and verify health and smoke immediately.
- Correlation-ID header propagation fix and its passing focused unit tests are committed locally on `recovery/documentation`; they have not yet been deployed or validated end to end.
- A real Newman run exposed invalid collection URLs and a missing Nginx `/api/locations` route used by the UI. Corrections and an Nginx syntax check are committed locally on `recovery/documentation`; the corrected collection must be rerun after deploying that gateway fix.
