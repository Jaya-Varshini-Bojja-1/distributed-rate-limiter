#!/bin/sh
# Create a load-test plan, client, and one API key through nginx.
# Prints API_KEY, CLIENT_ID, and CAPACITY. Does not write them to disk.
# Requires ADMIN_PASSWORD. The documented local placeholder is change-me.
set -eu

BASE="${BASE_URL:-http://127.0.0.1}"
USERNAME="${ADMIN_USERNAME:-admin}"
CAPACITY="${CAPACITY:-20}"

if [ -z "${ADMIN_PASSWORD:-}" ]; then
  echo "prepare failed: ADMIN_PASSWORD is required" >&2
  exit 1
fi

for name in ratelimiter-gateway ratelimiter-gateway-2; do
  running=$(docker inspect -f '{{.State.Running}}' "$name" 2>/dev/null || true)
  if [ "$running" != "true" ]; then
    echo "prepare failed: $name is not running" >&2
    exit 1
  fi
done

WORKDIR=$(mktemp -d)
trap 'rm -rf "$WORKDIR"' EXIT
JAR="$WORKDIR/cookies.txt"

fail() {
  echo "prepare failed: $1" >&2
  exit 1
}

cookie_value() {
  awk -v name="$2" '$6 == name { value = $7 } END { print value }' "$1"
}

json_field() {
  python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]])' "$1" "$2"
}

code=$(curl -sS -c "$JAR" -o /dev/null -w '%{http_code}' "$BASE/login")
[ "$code" = "204" ] || fail "GET /login returned $code"
token=$(cookie_value "$JAR" "XSRF-TOKEN")
[ -n "$token" ] || fail "GET /login did not set XSRF-TOKEN"

code=$(curl -sS -b "$JAR" -c "$JAR" -o /dev/null -w '%{http_code}' \
  -H "X-XSRF-TOKEN: $token" \
  -H "Content-Type: application/x-www-form-urlencoded" \
  --data-urlencode "username=$USERNAME" \
  --data-urlencode "password=$ADMIN_PASSWORD" \
  "$BASE/login")
[ "$code" = "204" ] || fail "POST /login returned $code"
token=$(cookie_value "$JAR" "XSRF-TOKEN")
[ -n "$token" ] || fail "POST /login did not set XSRF-TOKEN"

STAMP=$(date +%s)
code=$(curl -sS -b "$JAR" -c "$JAR" -o "$WORKDIR/plan.json" -w '%{http_code}' \
  -H "X-XSRF-TOKEN: $token" \
  -H "Content-Type: application/json" \
  -d "{\"code\":\"LT${STAMP}\",\"name\":\"Load test ${STAMP}\",\"description\":\"k6\",\"defaultPolicy\":{\"capacity\":${CAPACITY},\"refillTokens\":1,\"refillPeriodSeconds\":86400}}" \
  "$BASE/api/v1/admin/plans")
[ "$code" = "201" ] || fail "POST /api/v1/admin/plans returned $code"
token=$(cookie_value "$JAR" "XSRF-TOKEN")
PLAN_ID=$(json_field "$WORKDIR/plan.json" id)

code=$(curl -sS -b "$JAR" -c "$JAR" -o "$WORKDIR/client.json" -w '%{http_code}' \
  -H "X-XSRF-TOKEN: $token" \
  -H "Content-Type: application/json" \
  -d "{\"name\":\"load-test-${STAMP}\",\"planId\":${PLAN_ID}}" \
  "$BASE/api/v1/admin/clients")
[ "$code" = "201" ] || fail "POST /api/v1/admin/clients returned $code"
token=$(cookie_value "$JAR" "XSRF-TOKEN")
CLIENT_ID=$(json_field "$WORKDIR/client.json" id)

code=$(curl -sS -b "$JAR" -c "$JAR" -o "$WORKDIR/key.json" -w '%{http_code}' \
  -H "X-XSRF-TOKEN: $token" \
  -H "Content-Type: application/json" \
  -d '{"label":"load-test"}' \
  "$BASE/api/v1/admin/clients/${CLIENT_ID}/api-keys")
[ "$code" = "201" ] || fail "POST api-keys returned $code"
API_KEY=$(json_field "$WORKDIR/key.json" apiKey)
[ -n "$API_KEY" ] || fail "API key was empty"

echo "Waiting 15s so both gateways can refresh the snapshot."
sleep 15

echo "API_KEY=${API_KEY}"
echo "CLIENT_ID=${CLIENT_ID}"
echo "CAPACITY=${CAPACITY}"
