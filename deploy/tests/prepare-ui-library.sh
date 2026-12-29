#!/usr/bin/env bash
# Exercise checkout ordering and transport selection without a remote or signing key.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
dir="$(mktemp -d)"
trap 'rm -rf -- "$dir"' EXIT
mkdir -p "$dir"/{deploy,bin,client,internal/clientrelease/updates}
cp "$root/deploy/deploy.sh" "$dir/deploy/"
export PATH="$dir/bin:$PATH"
export TRACE="$dir/trace"
export DNDSHARE_RELEASE_OUTPUT="$dir/output"

cat > "$dir/bin/git" <<'GIT'
#!/usr/bin/env bash
case "$1" in
  status) exit 0 ;;
  rev-parse) echo aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa ;;
  config) [[ "$*" == "config --get core.sshCommand" ]] || exit 3
          [[ -n "${CONFIGURED:-}" ]] || exit 1
          printf '%s\n' "$CONFIGURED" ;;
  submodule)
    [[ "$*" == "submodule update --init --recursive -- compose/vendor/android-share-ui" ]] || exit 4
    printf '%s\n' "${GIT_SSH_COMMAND:-fallback}|${GIT_SSH:-default}" >> "$TRACE"
    exit 42 ;;
  *) exit 5 ;;
esac
GIT
cat > "$dir/bin/node" <<'NODE'
#!/usr/bin/env bash
if [[ "$*" == 'scripts/release/web-client.mjs --name' ]]; then echo split; exit 0; fi
echo premature-prepare >> "$TRACE"
exit 6
NODE
chmod +x "$dir/bin/git" "$dir/bin/node"
check_checkout() {
  local expected="$1" code=0
  : > "$TRACE"
  bash "$dir/deploy/deploy.sh" --prepare-frozen "$dir/client" > /dev/null || code=$?
  [[ "$code" == 42 && "$(cat "$TRACE")" == "$expected" ]]
  [[ ! -e "$dir/output/compatibility" && ! -e "$dir/output/manifest" ]]
}
unset GIT_SSH_COMMAND GIT_SSH CONFIGURED
check_checkout 'fallback|default'
export CONFIGURED='ssh -i "/example path/fixture" -o BatchMode=yes'
check_checkout "$CONFIGURED|default"
GIT_SSH_COMMAND='ssh -o BatchMode=yes' check_checkout 'ssh -o BatchMode=yes|default'
GIT_SSH='/example/custom-ssh' check_checkout 'fallback|/example/custom-ssh'
echo 'UI checkout transport and early failure OK'
