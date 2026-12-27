# Agent operating instructions

- Workspace: `/home/white_ember/warehouse-sales-devops` (isolated monorepo; no other projects touched).
- Execution: autonomous phased (0 → 4). Do not ask for phase approval.
- Stack: Java 21, Spring Boot 3.5.x, Gradle Wrapper 9.5.1, PostgreSQL 16, RabbitMQ 4, Nginx, React+Vite, Docker Compose, GH Actions + GHCR, Prometheus/Grafana, Fluent Bit/Elasticsearch/Kibana, Trivy, JUnit5/Mockito/Testcontainers.
- Local Docker daemon: rootless (`DOCKER_HOST=unix:///run/user/1000/docker.sock`), started via `/usr/bin/dockerd-rootless.sh` with `/usr/sbin` in PATH. Never use global prune or sudo.
- Host reserved ports already in use: 3306, 4533, 5432, 8080, 8082. App gateway uses 127.0.0.1:18080.
- Secrets: never commit. Local dev credentials live in `.env` (gitignored); example in `.env.example`.
- CI runs on GitHub-hosted `ubuntu-latest`; CD/deploy runs on a repo-scoped self-hosted runner as unprivileged user `white_ember` with rootless Docker socket. PR workflows NEVER run on the deployment host.
- Keep docs concise and operational. Evidence is stored under `docs/evidence/`.
- Definition of Done: IMPLEMENTED → EXECUTED → VERIFIED → EVIDENCED.
