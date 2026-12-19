#!/bin/sh
# Login smoke test through nginx. Requires ADMIN_PASSWORD in the environment.
# The documented local placeholder password is change-me. This script does not print it.
set -eu

BASE="${BASE_URL:-http://127.0.0.1}"
USERNAME="${ADMIN_USERNAME:-admin}"

if [ -z "${ADMIN_PASSWORD:-}" ]; then
  echo "smoke-login failed: ADMIN_PASSWORD is required" >&2
  exit 1
fi

WORKDIR=$(mktemp -d)
trap 'rm -rf "$WORKDIR"' EXIT
JAR="$WORKDIR/cookies.txt"

fail() {
  echo "smoke-login failed: $1" >&2
  exit 1
}

cookie_value() {
  awk -v name="$2" '$6 == name { value = $7 } END { print value }' "$1"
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
session=$(cookie_value "$JAR" "JSESSIONID")
[ -n "$session" ] || fail "POST /login did not set JSESSIONID"

code=$(curl -sS -o /dev/null -w '%{http_code}' \
  -H "Content-Type: application/x-www-form-urlencoded" \
  --data-urlencode "username=$USERNAME" \
  --data-urlencode "password=$ADMIN_PASSWORD" \
  "$BASE/login")
[ "$code" = "403" ] || fail "POST /login without CSRF returned $code"

code=$(curl -sS -b "$JAR" -o /dev/null -w '%{http_code}' "$BASE/api/v1/admin/plans")
[ "$code" = "200" ] || fail "GET /api/v1/admin/plans with session returned $code"

code=$(curl -sS -o /dev/null -w '%{http_code}' "$BASE/api/v1/admin/plans")
[ "$code" = "401" ] || fail "GET /api/v1/admin/plans without session returned $code"

code=$(curl -sS -o /dev/null -w '%{http_code}' "$BASE/internal/v1/snapshot")
[ "$code" = "404" ] || fail "GET /internal/v1/snapshot returned $code"

code=$(curl -sS -o /dev/null -w '%{http_code}' "$BASE/actuator/health")
[ "$code" = "404" ] || fail "GET /actuator/health returned $code"

echo "smoke-login: ok"
