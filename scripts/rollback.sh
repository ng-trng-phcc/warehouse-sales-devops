#!/usr/bin/env bash
set -Eeuo pipefail
: "${WS_DEPLOY_ROOT:?Set WS_DEPLOY_ROOT}"
exec 9>"$WS_DEPLOY_ROOT/deploy.lock"
flock -n 9 || exit 1
current=$(readlink -f "$WS_DEPLOY_ROOT/current")
target=$(readlink -f "$WS_DEPLOY_ROOT/previous")
[[ -f "$current/.image-tag" && -f "$target/.image-tag" ]] || { echo 'No previous release available' >&2; exit 1; }
components=(product-service supplier-service warehouse-service inventory-service sales-order-service reporting-service nginx grafana)
apply() {
  local dir=$1 tag
  tag=$(cat "$dir/.image-tag")
  local files=(-f "$dir/docker-compose.yml")
  [[ ! -f "$dir/baseline.override.yml" ]] || files+=(-f "$dir/baseline.override.yml")
  IMAGE_TAG="$tag" docker compose --project-directory "$dir" "${files[@]}" up -d --no-deps --no-build --wait --wait-timeout 240 "${components[@]}"
}
trap 'echo "Rollback failed; attempting to restore current release" >&2; apply "$current" || true' ERR
apply "$target"
python3 "$target/scripts/smoke.py"
ln -sfn "$current" "$WS_DEPLOY_ROOT/previous.next"
mv -Tf "$WS_DEPLOY_ROOT/previous.next" "$WS_DEPLOY_ROOT/previous"
ln -sfn "$target" "$WS_DEPLOY_ROOT/current.next"
mv -Tf "$WS_DEPLOY_ROOT/current.next" "$WS_DEPLOY_ROOT/current"
trap - ERR
echo "Rollback verified: $(cat "$target/.image-tag")"
