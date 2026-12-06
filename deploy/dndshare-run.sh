#!/usr/bin/env bash
#
# Wrapper для systemd ExecStart: читает учётные данные и запускает бинарь.
# exec заменяет shell на приложение — systemd следит именно за процессом dndshare.
#
set -euo pipefail

SCRIPT_DIR="$(cd -- "${1:-$(dirname "${BASH_SOURCE[0]}")}" && pwd -P)"
port="${PORT:?PORT must be set by the slot environment}"
host="${HTTP_HOST:-127.0.0.1}"
pool_limit="${DB_POOL_MAX_CONNS:-10}"
candidate="${DEPLOYMENT_CANDIDATE:-true}"
db_url="${DB_URL:?DB_URL must be set by systemd}"
db_user="${DB_USER:?DB_USER must be set by systemd}"
secure_cookie="${SESSION_SECURE_COOKIE:?SESSION_SECURE_COOKIE must be set by systemd}"

case "${DNDSHARE_SECRET_SOURCE:-lockbox}" in
  systemd)
    ENV_FILE="${CREDENTIALS_DIRECTORY:?systemd credential directory required}/dndshare-env"
    ;;
  lockbox)
    ENV_FILE="${DNDSHARE_DEPLOY_HOME:-$HOME}/dndshare-deployment/runtime-$port.env"
    "$SCRIPT_DIR/fetch-secrets.sh" "$ENV_FILE"
    ;;
  *)
    echo 'Unknown dndShare credential source' >&2
    exit 1
    ;;
esac

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a
# Infrastructure settings from the unit take precedence over entries in the credential file.
export DB_URL="$db_url" DB_USER="$db_user" SESSION_SECURE_COOKIE="$secure_cookie"
export PORT="$port" HTTP_HOST="$host" DB_POOL_MAX_CONNS="$pool_limit" DEPLOYMENT_CANDIDATE="$candidate"

exec "$SCRIPT_DIR/dndshare"
