# Decision log

| Date | Decision | Rationale |
|---|---|---|
| 2026-12-27 | Rootless Docker via `dockerd-rootless.sh` with `/usr/sbin` in PATH | No sudo; rootless daemon verified with container run and host port publish. |
| 2026-12-27 | Gradle 9.5.1 cached distribution, Spring Boot 3.5.7 | Pre-cached Gradle avoids extra download; Java 21 baseline. |
| 2026-12-27 | Single Gradle multi-project with `common` library | Six independently deployable bootJars/images, one fast build & test command. |
| 2026-12-27 | Transactional outbox + idempotent consumer with DLQ | Simplest reliable publication/consumption without distributed tx coordinator. |
| 2026-12-27 | Capacity enforced by inventory service using warehouse-service `capacity_units` | Warehouse owns capacity metadata; inventory owns balances → single lock domain, no cross-DB access. |
| 2026-12-27 | Prometheus alert rules + Alertmanager (no extra tracing/mesh) | Functional service-down/error alerts with minimal footprint. |
| 2026-12-27 | Repo-scoped self-hosted Actions runner for CD on main only | Real automated Linux deployment; PR workflows stay on GitHub-hosted runners. |
| 2026-12-27 | Immutable SHA/version GHCR tags via Actions `GITHUB_TOKEN` | Personal token lacks `write:packages`; Actions token has `packages: write`. |
