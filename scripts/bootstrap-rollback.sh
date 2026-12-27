#!/usr/bin/env bash
# Record the existing running images as the first rollback baseline.
set -Eeuo pipefail
: "${WS_DEPLOY_ROOT:?Set WS_DEPLOY_ROOT}"
: "${WS_ENV_FILE:?Set WS_ENV_FILE}"
source_root=$(cd "$(dirname "$0")/.." && pwd)
[[ -f "$WS_ENV_FILE" ]] || { echo 'Environment file missing' >&2; exit 1; }
mkdir -p "$WS_DEPLOY_ROOT/releases"
exec 9>"$WS_DEPLOY_ROOT/deploy.lock"
flock -n 9 || exit 1
[[ ! -e "$WS_DEPLOY_ROOT/current" ]] || { echo 'Baseline already exists' >&2; exit 1; }
release="$WS_DEPLOY_ROOT/releases/baseline"
[[ ! -e "$release" ]] || { echo 'Baseline directory exists' >&2; exit 1; }
# The existing release may have a known business defect; require healthy containers
# without changing business data. The candidate release must pass the full smoke test.
mkdir -p "$release"
cp "$source_root/docker-compose.yml" "$release/"
cp -R "$source_root/infra" "$source_root/scripts" "$release/"
ln -s "$WS_ENV_FILE" "$release/.env"
printf 'services:\n' > "$release/baseline.override.yml"
for service in product-service supplier-service warehouse-service inventory-service sales-order-service reporting-service nginx; do
  container=$(docker compose --project-directory "$source_root" -f "$source_root/docker-compose.yml" ps -q "$service")
  [[ -n "$container" ]] || { echo "Missing container: $service" >&2; exit 1; }
  health=$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$container")
  [[ "$health" = healthy ]] || { echo "Unhealthy baseline: $service ($health)" >&2; exit 1; }
  image=$(docker inspect --format '{{.Image}}' "$container")
  [[ "$image" =~ ^sha256:[0-9a-f]{64}$ ]] || { echo 'Invalid image ID' >&2; exit 1; }
  printf '  %s:\n    image: %s\n' "$service" "$image" >> "$release/baseline.override.yml"
done
printf 'latest\n' > "$release/.image-tag"
ln -s "$release" "$WS_DEPLOY_ROOT/current"
echo 'Rollback baseline recorded.'
