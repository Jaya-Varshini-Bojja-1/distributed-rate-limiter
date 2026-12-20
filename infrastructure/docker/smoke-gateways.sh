#!/bin/sh
# Check both gateways are ready with their own instance ids, and that nginx
# still hides internal and actuator routes. Does not print secrets.
set -eu

BASE="${BASE_URL:-http://127.0.0.1}"

fail() {
  echo "smoke-gateways failed: $1" >&2
  exit 1
}

wait_ready() {
  container="$1"
  expected="$2"
  attempt=0
  while [ "$attempt" -lt 30 ]; do
    body=$(docker exec "$container" curl -fsS http://127.0.0.1:8080/actuator/health/readiness 2>/dev/null || true)
    if printf '%s' "$body" | python3 -c 'import json,sys
raw=sys.stdin.read()
if not raw:
    sys.exit(1)
body=json.loads(raw)
instance=body["components"]["snapshot"]["details"]["instanceId"]
sys.exit(0 if instance==sys.argv[1] else 1)' "$expected"; then
      return 0
    fi
    attempt=$((attempt + 1))
    sleep 2
  done
  fail "$container did not report instanceId $expected"
}

docker exec ratelimiter-gateway curl -fsS -o /dev/null http://127.0.0.1:8080/actuator/health/liveness \
  || fail "gateway liveness"
docker exec ratelimiter-gateway-2 curl -fsS -o /dev/null http://127.0.0.1:8080/actuator/health/liveness \
  || fail "gateway-2 liveness"

wait_ready ratelimiter-gateway gw-1
wait_ready ratelimiter-gateway-2 gw-2

code=$(curl -sS -o /dev/null -w '%{http_code}' "$BASE/internal/v1/snapshot")
[ "$code" = "404" ] || fail "GET /internal/v1/snapshot returned $code"

code=$(curl -sS -o /dev/null -w '%{http_code}' "$BASE/actuator/health")
[ "$code" = "404" ] || fail "GET /actuator/health returned $code"

echo "smoke-gateways: ok"
