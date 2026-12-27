# Acceptance matrix (100 points)

Status means the whole category is verified; partial progress remains IN PROGRESS. See [recovery verification](evidence/recovery-verification.md) and [implementation state](IMPLEMENTATION_STATE.md) for details and caveats.

| Category | Points | Status | Current evidence and remaining work |
|---|---:|---|---|
| Analysis and microservices architecture | 10 | IN PROGRESS | Six services and owned databases are running; diagrams and contracts exist. Review final requirements coverage. |
| Application functionality | 10 | IN PROGRESS | Receipt and stock deduction previously executed; a sales-report event defect was found. Fix passed PR tests but requires deployed runtime verification and DLQ recovery. |
| Docker and Docker Compose | 10 | IN PROGRESS | Six application containers were healthy; validate final release and re-deployment documentation. |
| CI pipeline | 10 | IN PROGRESS | [PR CI](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52109922085) passed tests, quality, seven image builds and scans; [intentional failure](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52110017804) rejected. Main workflow remains failing on registry publication; Trivy findings remain open. |
| CD and deployment | 15 | IN PROGRESS | Five images published on first attempt; two registry pushes returned denied and are being retried. Automated deployment, smoke and real rollback are not yet verified. |
| Monitoring | 10 | IN PROGRESS | Grafana data source returned real metrics; seven dashboards exist; prior service-down alert fired and resolved. Demonstrate metrics changing after requests. |
| Logging | 10 | IN PROGRESS | Kibana search found six correlated documents across two services; preserve durable visual evidence and verify the final deployment. |
| Testing, security and resilience | 10 | IN PROGRESS | Gradle and integration tests passed in CI; report-only Trivy scans found HIGH and CRITICAL vulnerabilities. Diagnose DLQ and verify recovery/rollback. |
| Documentation | 5 | IN PROGRESS | README, contracts, diagrams, Postman collection and state docs exist. Review final deployment instructions and execute the collection. |
| Demonstration | 10 | IN PROGRESS | PR success and controlled failing-test rejection recorded. Complete GHCR, automated deploy, metrics, outage and actual rollback demonstrations. |
