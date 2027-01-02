#!/usr/bin/env bash
set -eu
command="$(basename "$1")"; shift
state="$DNDSHARE_DEPLOY_HOME/mock"
root="$DNDSHARE_DEPLOY_HOME/dndshare-deployment"
case "$command" in
sudo) exec "$@" ;;
nginx)
  if [[ -f "$state/fail-config" ]]; then rm "$state/fail-config"; exit 1; fi
  ;;
systemctl)
  printf '%s\n' "$*" >> "$state/operations"
  action="$1"; unit="${2:-}"
  case "$action" in
  is-active)
    case "${3:-}" in dndshare@blue|dndshare) test -f "$state/up-8080" ;; dndshare@green) test -f "$state/up-8081" ;; *) exit 1 ;; esac
    ;;
  start|stop)
    case "$unit" in dndshare@blue|dndshare) port=8080; slot=blue ;; dndshare@green) port=8081; slot=green ;; *) exit 2 ;; esac
    if [[ "$action" == stop ]]; then rm -f "$state/up-$port";
    else cat "$root/slots/$slot/commit" > "$state/up-$port"; fi
    ;;
  reload)
    if [[ -f "$state/fail-reload" ]]; then rm "$state/fail-reload"; exit 1; fi
    sed -n 's/.*127.0.0.1:\([0-9]*\).*/\1/p' "$DNDSHARE_SYSTEM_ROOT/nginx/conf.d/dndshare-upstream.conf" > "$state/proxy"
    ;;
  esac
  ;;
curl)
  address='' output='' host=dndshare.ru
  while [[ $# -gt 0 ]]; do
    case "$1" in
      -o) output="$2"; shift ;;
      -H) host="${2#Host: }"; shift ;;
      https://*) address="$1"; host="${1#https://}"; host="${host%%/*}" ;;
      http://*) address="$1" ;;
    esac
    shift
  done
  port="$(sed -n 's#http://127.0.0.1:\([0-9]*\)/.*#\1#p' <<< "$address")"
  if [[ "$address" == *'/internal/deployment/activate?'* ]]; then
    echo "activate $port" >> "$state/operations"
    [[ "$port" != 8081 || ! -f "$state/fail-activate" ]] || exit 22
    other=8080; [[ "$port" != 8080 ]] || other=8081
    [[ ! -f "$state/up-$other" ]] || { echo 'Recovery ran before the old instance stopped' >&2; exit 1; }
    echo '{"active":true}'
    exit 0
  fi
  route="/${address#*://*/}"
  endpoint=direct
  if [[ -z "$port" ]]; then
    [[ ! -f "$state/fail-proxy" ]] || exit 22
    port="$(cat "$state/proxy")"
    endpoint=proxy
  fi
  [[ "$port" != 8081 || ! -f "$state/fail-health" ]] || exit 22
  [[ -f "$state/up-$port" ]] || exit 22
  commit="$(cat "$state/up-$port")"
  if [[ -z "$output" ]]; then
    printf '{"status":"ok","commitSha":"%s"}\n' "$commit"
    exit 0
  fi
  printf '%s %s %s%s\n' "$port" "$endpoint" "$host" "$route" >> "$state/operations"
  directory="$root/releases/$commit"
  entry=compose.html
  if [[ -f "$directory/index.html" && ( "$host" != new.dndshare.ru || ! -f "$directory/compose.html" ) ]] ||
    [[ "$port" == 8081 && "$host" == new.dndshare.ru && -f "$state/wrong-entry" ]]; then
    entry=index.html
  elif [[ -f "$directory/legacy.html" && "$host" == legacy.dndshare.ru ]]; then
    entry=legacy.html
  fi
  case "$route" in
    /api/health) printf '{"status":"ok","commitSha":"%s"}\n' "$commit" > "$output" ;;
    /handbook) cp "$directory/$entry" "$output" ;;
    /dnd-worker.js)
      if [[ "$entry" != compose.html || ( "$endpoint" == proxy && "$host" == new.dndshare.ru && -f "$state/wrong-worker" ) ]]; then
        printf 'self.registration.unregister()\n' > "$output"
      else
        cp "$directory/dnd-worker.js" "$output"
      fi
      ;;
    /static/*/start.js)
      cp "$directory$route" "$output"
      if [[ "$endpoint" == proxy && "$host" == new.dndshare.ru && -f "$state/redirect-loader" ]]; then
        printf 302
        exit 0
      fi
      ;;
    *) exit 22 ;;
  esac
  printf 200
  ;;
*) echo "Unexpected mock command: $command" >&2; exit 2 ;;
esac
