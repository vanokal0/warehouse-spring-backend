#!/usr/bin/env bash
# Read-only smoke checks against a deployed backend: health, warehouses list and the MA343 floorplan.
# Usage: smoke-test.sh <base-url>
set -euo pipefail

base="${1:?usage: smoke-test.sh <base-url>}"
base="${base%/}"
READY_TIMEOUT_SECONDS="${READY_TIMEOUT_SECONDS:-300}"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
failures=0
summary=()

http_get() { curl -sS --max-time 30 -o "$2" -w '%{http_code}' "$base$1" 2>/dev/null || echo 000; }

check() {
  local name="$1" path="$2" filter="$3" out="$tmp/body.json" code
  code=$(http_get "$path" "$out")
  if [ "$code" = "200" ] && jq -e "$filter" "$out" >/dev/null 2>&1; then
    echo "PASS $name: GET $path -> $code"
    summary+=("| $name | \`GET $path\` | $code | ✅ |")
  else
    echo "::error::Smoke check '$name' failed: GET $path -> HTTP $code"
    head -c 500 "$out" 2>/dev/null || true
    echo
    summary+=("| $name | \`GET $path\` | $code | ❌ |")
    failures=$((failures + 1))
  fi
}

echo "Waiting for $base/api/action-logs to return HTTP 200..."
deadline=$((SECONDS + READY_TIMEOUT_SECONDS))
until [ "$(http_get /api/action-logs "$tmp/ready.json")" = "200" ]; do
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::$base did not become ready within ${READY_TIMEOUT_SECONDS}s"
    exit 1
  fi
  sleep 10
done

check "health (Postgres + MongoDB)" /api/action-logs 'type == "array"'
check "warehouses" /api/warehouses 'type == "array" and length > 0 and any(.[]; .number == "MA343")'
check "MA343 floorplan" /api/warehouses/MA343/floorplan \
  '.warehouseNumber == "MA343" and .width > 0 and .height > 0 and (.tiles | length) == .height
   and (.rooms | length) > 0 and (.shelves | length) > 0'

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "### Smoke checks: $base"
    echo "| Check | Request | HTTP | Result |"
    echo "|---|---|---|---|"
    printf '%s\n' "${summary[@]}"
  } >> "$GITHUB_STEP_SUMMARY"
fi

if [ "$failures" -gt 0 ]; then
  echo "$failures smoke check(s) failed"
  exit 1
fi
echo "All smoke checks passed."
