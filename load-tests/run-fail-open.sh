#!/bin/sh
# Stop Redis, run the fail-open k6 script, then start Redis again.
# Requires API_KEY. Does not print it.
#
# A non-zero k6 status, SIGINT, or SIGTERM still attempts to start Redis.
# SIGKILL cannot be trapped. If that happens, start Redis manually:
#   docker compose --env-file .env -f infrastructure/docker/docker-compose.yml start redis
set -eu

ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
cd "$ROOT"

if [ -z "${API_KEY:-}" ]; then
  echo "run-fail-open failed: API_KEY is required" >&2
  exit 1
fi

if ! command -v k6 >/dev/null 2>&1; then
  echo "run-fail-open failed: k6 is not on PATH" >&2
  exit 1
fi

COMPOSE="docker compose --env-file .env -f infrastructure/docker/docker-compose.yml"
status=0
restored=0
child=

finish() {
  if [ "$restored" -ne 0 ]; then
    return
  fi
  restored=1
  trap - EXIT INT TERM
  set +e
  if [ -n "$child" ]; then
    kill "$child" 2>/dev/null
    wait "$child" 2>/dev/null
  fi
  $COMPOSE start redis
  start_status=$?
  if [ "$start_status" -ne 0 ]; then
    echo "run-fail-open failed: could not start Redis" >&2
    if [ "$status" -eq 0 ]; then
      status=$start_status
    fi
  fi
  exit "$status"
}

trap 'status=$?; finish' EXIT
trap 'status=130; finish' INT
trap 'status=143; finish' TERM

$COMPOSE stop redis
sleep 2
set +e
k6 run --include-system-env-vars "$ROOT/load-tests/fail-open.js" &
child=$!
wait "$child"
status=$?
set -e
finish
