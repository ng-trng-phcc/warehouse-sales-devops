#!/usr/bin/env bash
# Run only on the dedicated Linux deployment host, after the CI workflow succeeds.
set -Eeuo pipefail
: "${WS_DEPLOY_ROOT:?Set WS_DEPLOY_ROOT to the project deployment directory}"
: "${WS_ENV_FILE:?Set WS_ENV_FILE to the host-only .env file}"
: "${IMAGE_TAG:?Set IMAGE_TAG to the verified full commit SHA}"
[[ "$IMAGE_TAG" =~ ^[0-9a-f]{40}$ ]] || { echo 'Expected a full commit SHA' >&2; exit 1; }
[[ -f "$WS_ENV_FILE" ]] || { echo 'Deployment environment file is missing' >&2; exit 1; }
source_root=$(cd "$(dirname "$0")/.." && pwd)
mkdir -p "$WS_DEPLOY_ROOT/releases"
exec 9>"$WS_DEPLOY_ROOT/deploy.lock"
flock -n 9 || { echo 'Another deployment is running' >&2; exit 1; }
release="$WS_DEPLOY_ROOT/releases/$IMAGE_TAG"
[[ ! -e "$release" ]] || { echo 'Release already exists; refusing to overwrite' >&2; exit 1; }
mkdir -p "$release"
cp "$source_root/docker-compose.yml" "$release/"
cp -R "$source_root/infra" "$source_root/scripts" "$release/"
ln -s "$WS_ENV_FILE" "$release/.env"
previous=$(readlink -f "$WS_DEPLOY_ROOT/current" || true)
[[ -n "$previous" && -f "$previous/.image-tag" ]] || { echo "A verified rollback baseline is required" >&2; exit 1; }
compose() {
  local tag=$1 directory=$2
  shift 2
  local files=(-f "$directory/docker-compose.yml")
  [[ ! -f "$directory/baseline.override.yml" ]] || files+=(-f "$directory/baseline.override.yml")
  IMAGE_TAG="$tag" docker compose --project-directory "$directory" "${files[@]}" "$@"
}
components=(product-service supplier-service warehouse-service inventory-service sales-order-service reporting-service nginx)
workloads=("${components[@]}" grafana)
rollback() {
  if [[ -n "$previous" && -f "$previous/.image-tag" ]]; then
    local previous_tag
    previous_tag=$(cat "$previous/.image-tag")
    echo "Restoring $previous_tag" >&2
    compose "$previous_tag" "$previous" up -d --no-deps --no-build --wait --wait-timeout 240 "${workloads[@]}" || echo 'Rollback failed; manual intervention required' >&2
  else
    echo 'No previous deployment recorded; manual recovery required' >&2
  fi
}
compose "$IMAGE_TAG" "$release" pull "${components[@]}"
trap 'rollback' ERR
compose "$IMAGE_TAG" "$release" up -d --no-deps --no-build --wait --wait-timeout 240 "${workloads[@]}"
python3 "$release/scripts/smoke.py"
printf '%s\n' "$IMAGE_TAG" > "$release/.image-tag"
ln -sfn "$previous" "$WS_DEPLOY_ROOT/previous.next"
mv -Tf "$WS_DEPLOY_ROOT/previous.next" "$WS_DEPLOY_ROOT/previous"
ln -sfn "$release" "$WS_DEPLOY_ROOT/current.next"
mv -Tf "$WS_DEPLOY_ROOT/current.next" "$WS_DEPLOY_ROOT/current"
trap - ERR
echo "Deployment verified: $IMAGE_TAG"
