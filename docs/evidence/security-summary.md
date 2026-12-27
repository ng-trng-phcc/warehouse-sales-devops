# Security Scan Summary (Trivy)

Source: GitHub Actions main CI run [52115612412](https://github.com/ng-trng-phcc/warehouse-sales-devops/actions/runs/52115612412) (`6771f5c0e73cbdadce41498d5a9104ac6be5ce89`).
Scan mode: report-only (`severity: HIGH,CRITICAL`, `exit-code: 0`); raw table artifacts are uploaded to the CI run as `trivy-reports`.

| Image | Target | HIGH | CRITICAL |
|---|---|---:|---:|
| `ws-frontend` | `(alpine 3.23.4)` | 77 | 1 |
| `ws-inventory-service` | `(alpine 3.24.4)` | 19 | 0 |
| `ws-inventory-service` | `Java (jar)` | 30 | 13 |
| `ws-product-service` | `(alpine 3.24.4)` | 19 | 0 |
| `ws-product-service` | `Java (jar)` | 30 | 13 |
| `ws-reporting-service` | `(alpine 3.24.4)` | 19 | 0 |
| `ws-reporting-service` | `Java (jar)` | 30 | 13 |
| `ws-sales-order-service` | `(alpine 3.24.4)` | 19 | 0 |
| `ws-sales-order-service` | `Java (jar)` | 30 | 13 |
| `ws-supplier-service` | `(alpine 3.24.4)` | 19 | 0 |
| `ws-supplier-service` | `Java (jar)` | 30 | 13 |
| `ws-warehouse-service` | `(alpine 3.24.4)` | 19 | 0 |
| `ws-warehouse-service` | `Java (jar)` | 30 | 13 |

## Notes
- The findings above reflect the pinned base images (`alpine` 3.23.4 / 3.24.4) and Spring Boot / transitive JAR dependencies reported by Trivy at CI run time.
- Because the CI scan runs with `exit-code: 0`, these findings do **not** block CI/CD and remain **open** for remediation before any non-academic or internet-facing deployment.
- Recommended remediation: rebuild with updated base images (`apk upgrade` / newer JRE & Nginx Alpine tags) and bump Spring Boot / vulnerable transitive dependencies, then consider gating on `CRITICAL` fixes.
