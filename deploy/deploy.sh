#!/usr/bin/env bash
# Prepare one immutable bundle, then publish it over a single SCP connection.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
cd "$ROOT_DIR"

VM_USER="${VM_USER:-sylvieshare}"
VM_HOST="${VM_HOST:-136.234.89.150}"
SSH_KEY="${SSH_KEY:-$HOME/.ssh/dndshare}"
target="$VM_USER@$VM_HOST"
ssh_bin="${DNDSHARE_RELEASE_SSH:-ssh}"
scp_bin="${DNDSHARE_RELEASE_SCP:-scp}"
ssh_options=(-i "$SSH_KEY" -o BatchMode=yes -o StrictHostKeyChecking=yes -o ConnectTimeout=15 -o ServerAliveInterval=15 -o ServerAliveCountMax=3)
if [[ -n "${DNDSHARE_RELEASE_BIND_ADDRESS:-}" ]]; then
  ssh_options+=(-o "BindAddress=$DNDSHARE_RELEASE_BIND_ADDRESS")
fi
if [[ -n "${DNDSHARE_RELEASE_KNOWN_HOSTS:-}" ]]; then
  ssh_options+=(-o "UserKnownHostsFile=$DNDSHARE_RELEASE_KNOWN_HOSTS")
fi
# The service unit always uses this deployment tree, even when the
# authenticated operator's own home is different.
remote_shell='env DNDSHARE_DEPLOY_HOME=/home/sylvieshare bash -s'
frontend="$ROOT_DIR/frontend"
output="${DNDSHARE_RELEASE_OUTPUT:-$ROOT_DIR/build/web-release}"
frontend_dist="${DNDSHARE_FRONTEND_DIST:-$frontend/target/dist}"

require_clean() {
  local status
  status="$(git status --porcelain --untracked-files=all)"
  [[ -z "$status" ]] ||
    { echo 'Release requires a clean checkout.' >&2; exit 1; }
}

frontend_checksums() (
  cd "${1:-$frontend_dist}"
  find . -type f -print0 | sort -z | xargs -0 sha256sum
)

cleanup_upload() {
  "$ssh_bin" "${ssh_options[@]}" "$target" "rm -f -- '$DEPLOY_DIR/release.tar.gz'; rmdir -- '$DEPLOY_DIR'" >/dev/null 2>&1 || true
}

# Git does not automatically pass a worktree's core.sshCommand to a fresh
# submodule clone. Scope the inherited transport to this one operation.
prepare_ui_library() (
  local configured
  if [[ -z "${GIT_SSH_COMMAND+x}" && -z "${GIT_SSH+x}" ]] && configured="$(git config --get core.sshCommand)"; then
    export GIT_SSH_COMMAND="$configured"
  fi
  git submodule update --init --recursive -- compose/vendor/android-share-ui
)

prepare() {
  require_clean
  local commit started assets archive_hash client site_manifest go_flags
  client="$(node scripts/release/web-client.mjs --name)"
  commit="$(git rev-parse HEAD)"
  started="$SECONDS"
  mkdir -p "$output"
  rm -f -- "$output/manifest"
  export PATH="$PATH:/usr/local/go/bin:$HOME/go/bin"
  local go_bin="${GO:-go}"
  command -v "$go_bin" >/dev/null 2>&1 || go_bin=/usr/local/go/bin/go

  echo "==> Сборка веба и Go ($commit)"
  # A failed checkout must not leave the signed updates directory half-prepared.
  if [[ "$client" != vue ]]; then
    prepare_ui_library
  fi
  if [[ -n "${1:-}" ]]; then
    [[ "$client" != vue ]] || { echo 'Frozen input requires Compose.' >&2; exit 1; }
    # Reuse a signed release without Vite, Capacitor, or a signing key. Never mix
    # updates from two different releases in the Go embed directory.
    local frozen="$output/compatibility" updates="$ROOT_DIR/internal/clientrelease/updates"
    [[ -d "$updates" && "$(cd "$updates" && pwd -P)" == "$updates" ]] ||
      { echo 'Invalid client updates directory.' >&2; exit 1; }
    [[ -z "$(find "$updates" -mindepth 1 ! -name .gitkeep -print -quit)" ]] ||
      { echo 'Use a fresh release checkout for frozen inputs.' >&2; exit 1; }
    if [[ -f "$frontend/package-lock.json" && -f native/androidApp/build.gradle.kts ]]; then
      node scripts/release/versions.mjs --check
    fi
    node scripts/release/frozen-client.mjs --prepare "$1" "$frozen"
    cp "$frozen"/updates/* "$updates/"
    cp "$frozen/release-info.json" "$output/release-info.json"
    frontend_dist="$frozen/frontend"
    go_flags="$(cat "$frozen/go-flags")"
  else
    node scripts/release/versions.mjs --check
    (
      cd "$frontend"
      if [[ ! -f node_modules/.bin/vite ]]; then npm ci; fi
      npm run build
    )
    node scripts/release/pack-frontend.mjs
    node scripts/release/metadata.mjs > "$output/release-info.json"
    go_flags="$(node scripts/release/metadata.mjs --go-flags)"
    frontend_dist="$frontend/target/dist"
  fi
  frontend_checksums > "$output/frontend.sha256"

  assets="$ROOT_DIR/internal/assets/dist"
  if [[ -e "$assets" || -L "$assets" ]]; then
    [[ -d "$assets" && "$(cd "$assets" && pwd -P)" == "$assets" ]] ||
      { echo 'Invalid embed directory.' >&2; exit 1; }
    rm -rf -- "$assets"
  fi
  mkdir -p "$assets"
  printf '\n' > "$assets/.gitkeep"
  if [[ "$client" == standalone ]]; then
    # The signed update remains available to installed Capacitor clients.
    cp "$frontend_dist/build-info.json" "$assets/"
  else
    cp -R "$frontend_dist/." "$assets/"
  fi
  # Android and signed OTA always consume the original Vue dist.
  if [[ "$client" != vue ]]; then
    (cd compose && bash ./gradlew :shared:wasmJsBrowserDistribution)
  fi
  node scripts/release/web-client.mjs --stage
  if [[ -n "${1:-}" || "$client" == primary || "$client" == standalone ]]; then
    npm ci --prefix compose/scripts --prefer-offline --no-audit --no-fund
    node scripts/release/web-switch-smoke.mjs "$frontend_dist" | tee "$output/web-switch.log"
    frontend_checksums | cmp -s "$output/frontend.sha256" ||
      { echo 'Frozen frontend changed during verification.' >&2; exit 1; }
  fi
  site_manifest="$output"
  if [[ "$client" != vue ]]; then
    # Retention needs the site's full static inventory, while publish rechecks Vue separately.
    site_manifest="$output/site"
    mkdir -p "$site_manifest"
    frontend_checksums "$assets" > "$site_manifest/frontend.sha256"
  fi
  CGO_ENABLED=0 GOOS=linux GOARCH=amd64 "$go_bin" build -trimpath \
    -ldflags="$go_flags" \
    -o "$output/dndshare.new" .

  # Keep old hashed assets available to open tabs. The transfer also includes
  # the service configuration, but it uses just one compressed archive.
  COPYFILE_DISABLE=1 tar -czf "$output/release.tar.gz" \
    -C "$output" dndshare.new release-info.json \
    -C "$site_manifest" frontend.sha256 \
    -C "$assets" static \
    -C "$ROOT_DIR/deploy" dndshare.service dndshare-run.sh fetch-secrets.sh fetch-secrets.py \
    nginx-dndshare.conf nginx-dndshare-http.conf journald-storage.conf certbot-reload-nginx.sh \
    retention.py dndshare-prune.service dndshare-prune.timer
  archive_hash="$(sha256sum "$output/release.tar.gz" | awk '{print $1}')"
  require_clean
  [[ "$(git rev-parse HEAD)" == "$commit" ]] || { echo 'HEAD changed during build.' >&2; exit 1; }
  printf '%s %s\n' "$commit" "$archive_hash" > "$output/manifest"
  echo "==> Архив готов за $((SECONDS - started)) с, $(wc -c < "$output/release.tar.gz") байт"
}

publish() {
  require_clean
  local commit archive_hash staging before started
  read -r commit archive_hash < "$output/manifest" ||
    { echo 'Run deploy.sh --prepare first.' >&2; exit 1; }
  [[ "$commit" =~ ^[0-9a-f]{40}$ && "$commit" == "$(git rev-parse HEAD)" && "$archive_hash" =~ ^[0-9a-f]{64}$ ]] ||
    { echo 'Prepared release does not match HEAD.' >&2; exit 1; }
  if git show-ref --verify --quiet refs/remotes/origin/main; then
    git merge-base --is-ancestor "$commit" origin/main ||
      { echo 'Release must be a committed part of origin/main.' >&2; exit 1; }
  fi
  printf '%s  %s\n' "$archive_hash" "$output/release.tar.gz" | sha256sum -c -
  if [[ -z "${DNDSHARE_FRONTEND_DIST:-}" && -f "$output/compatibility/release-info.json" ]]; then
    frontend_dist="$output/compatibility/frontend"
  fi
  frontend_checksums | cmp -s "$output/frontend.sha256" - ||
    { echo 'Frontend output changed after preparation; rebuild and recheck.' >&2; exit 1; }

  started="$SECONDS"
  staging="$("$ssh_bin" "${ssh_options[@]}" "$target" "$remote_shell" <<'REMOTE'
set -euo pipefail
release_root="${DNDSHARE_DEPLOY_HOME:-$HOME}"
available_bytes=$(df -PB1 "$release_root" | awk 'NR==2 {print $4}')
[[ "$available_bytes" -ge 268435456 ]] || { echo 'Need at least 256 MiB free on the VM.' >&2; exit 1; }
slot="$(cat "$release_root/dndshare-deployment/active" 2>/dev/null || true)"
case "$slot" in ''|blue) port=8080 ;; green) port=8081 ;; *) echo 'Invalid active slot.' >&2; exit 1 ;; esac
health="$(curl -fsS --max-time 2 "http://127.0.0.1:$port/api/health" 2>/dev/null || true)"
before=''
if [[ "$health" == *'"status":"ok"'* ]]; then
  before="$(sed -n 's/.*"commitSha":"\([0-9a-f]\{40\}\)".*/\1/p' <<< "$health")"
fi
printf '%s %s\n' "$(mktemp -d "$release_root/dndshare-deploy.XXXXXX")" "${before:-none}"
REMOTE
)"
  read -r DEPLOY_DIR before <<< "$staging"
  [[ "$DEPLOY_DIR" =~ ^/[a-zA-Z0-9_./-]+/dndshare-deploy\.[a-zA-Z0-9]+$ && "$before" =~ ^(none|[0-9a-f]{40})$ ]] ||
    { echo 'Invalid remote staging response.' >&2; exit 1; }

  # Until activation begins, the uploader owns staging cleanup.
  trap cleanup_upload EXIT
  if [[ "$before" != none && "$before" != "$commit" ]]; then
    git merge-base --is-ancestor "$before" "$commit" || { echo 'Refusing to deploy over a newer or divergent active release.' >&2; exit 1; }
  fi
  echo "==> Передача сжатого архива на $VM_HOST"
  "$scp_bin" "${ssh_options[@]}" "$output/release.tar.gz" "$target:$DEPLOY_DIR/release.tar.gz"
  echo "==> Передача завершена за $((SECONDS - started)) с"
  trap - EXIT
  "$ssh_bin" "${ssh_options[@]}" "$target" "$remote_shell -- install '$commit' '$DEPLOY_DIR' '$archive_hash' '$before'" \
    < "$ROOT_DIR/deploy/activate-release.sh"
}

case "${1:-}" in
  '') prepare; publish ;;
  --prepare) prepare ;;
  --prepare-frozen)
    [[ $# == 2 && -d "$2" ]] || { echo 'Expected a verified client directory.' >&2; exit 2; }
    prepare "$2" ;;
  --publish) publish ;;
  --rollback)
    expected_before="${2:-}"; expected_target="${3:-}"
    [[ -z "$expected_before" || "$expected_before" =~ ^[0-9a-f]{40}$ ]]
    [[ -z "$expected_target" || "$expected_target" =~ ^[0-9a-f]{40}$ ]]
    "$ssh_bin" "${ssh_options[@]}" "$target" "$remote_shell -- rollback '$expected_before' '$expected_target'" < "$ROOT_DIR/deploy/activate-release.sh" ;;
  --state) "$ssh_bin" "${ssh_options[@]}" "$target" "$remote_shell -- state" < "$ROOT_DIR/deploy/activate-release.sh" ;;
  *) echo "Usage: $0 [--prepare | --prepare-frozen DIR | --publish | --rollback]" >&2; exit 2 ;;
esac
