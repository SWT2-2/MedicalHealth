#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="${OUT_DIR:-/tmp/medicalhealth-exceptions}"
GATEWAY_URL="$(acceptance_gateway_url)"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"
TS="$(date +%Y%m%d%H%M%S)"
FILE="$OUT_DIR/exception_scenarios_$TS.md"

mkdir -p "$OUT_DIR"

FAILURES=0

append() {
  printf '%s\n' "$1" >> "$FILE"
}

http_status() {
  local method="$1"
  local path="$2"
  local body="${3:-}"
  local token="${4:-}"
  local tmp
  tmp="$(mktemp)"
  if [[ -n "$body" ]]; then
    curl -sS -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      -H "Content-Type: application/json" \
      -H "Idempotency-Key: exception-$TS-$RANDOM" \
      ${token:+-H "Authorization: Bearer $token"} \
      --max-time "$CURL_TIMEOUT" \
      --data "$body" || true
  else
    curl -sS -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      -H "Idempotency-Key: exception-$TS-$RANDOM" \
      ${token:+-H "Authorization: Bearer $token"} \
      --max-time "$CURL_TIMEOUT" || true
  fi
}

record_static() {
  local scenario="$1"
  local check="$2"
  local observed="$3"
  append "| $scenario | \`$check\` | $observed |"
}

record_expect() {
  local scenario="$1"
  local reproduce="$2"
  local observed="$3"
  local expected_regex="$4"
  if [[ "$observed" =~ $expected_regex ]]; then
    append "| $scenario | \`$reproduce\` | PASS HTTP_$observed |"
  else
    append "| $scenario | \`$reproduce\` | FAIL HTTP_$observed expected=$expected_regex |"
    FAILURES=$((FAILURES + 1))
  fi
}

{
  echo "# Exception Scenario Evidence"
  echo
  echo "- generatedAt: $TS"
  echo "- gateway: $GATEWAY_URL"
  echo "- mode: strict-live"
  echo "- curlTimeoutSeconds: $CURL_TIMEOUT"
  echo
  echo "| Scenario | Reproduce | Observed |"
  echo "|----------|-----------|----------|"
} > "$FILE"

tracked_generated="$(git -C "$ROOT_DIR" ls-files | grep -E '(^|/)(target|dist|build|node_modules)(/|$)|\.(class|jar|war|log)$' || true)"
if [[ -z "$tracked_generated" ]]; then
  record_static "Generated output tracking" "git ls-files generated-output scan" "PASS no generated output tracked"
else
  record_static "Generated output tracking" "git ls-files generated-output scan" "FAIL generated output is tracked"
  FAILURES=$((FAILURES + 1))
fi

duplicate_flyway="$(find "$ROOT_DIR/backend-services" -path '*/src/main/resources/db/migration/*.sql' -printf '%h/%f\n' | sed -E 's#(.*/)(V[0-9_]+)__.*#\1\2#' | sort | uniq -d || true)"
if [[ -z "$duplicate_flyway" ]]; then
  record_static "Flyway version uniqueness" "migration version scan" "PASS unique migration versions per service"
else
  record_static "Flyway version uniqueness" "migration version scan" "WARN duplicate version(s): $duplicate_flyway"
fi

health_status="$(http_status GET /actuator/health)"
record_expect "Gateway health" "GET /actuator/health" "$health_status" "^(2|3)"

if [[ "$health_status" == "000" ]]; then
  append ""
  append "STRICT_LIVE_FAIL: gateway unavailable; exception scenarios were not downgraded to mock."
  echo "EXCEPTION_EVIDENCE=$FILE"
  exit 1
fi

unauth_status="$(http_status GET /api/auth/me)"
record_expect "Unauthorized API access" "GET /api/auth/me without Bearer token" "$unauth_status" "^(401|403)"

bad_stream_status="$(http_status GET /api/ai/stream-sessions/not-exist/events)"
record_expect "Missing AI stream session" "GET /api/ai/stream-sessions/not-exist/events" "$bad_stream_status" "^(4|5)"

missing_idempotency_status="$(http_status POST /api/ai/stream-sessions \
  '{"scenario":"MEDICAL_RECORD_DRAFT","businessType":"VISIT","businessId":"exception","input":{}}')"
record_expect "Missing or unauthorized AI write" "POST /api/ai/stream-sessions without auth/session setup" \
  "$missing_idempotency_status" "^(401|403|400|422)"

archive_blocking_status="$(http_status POST '/api/case-archives/check?visitCaseId=0' '{}')"
record_expect "Archive blocking check" "POST /api/case-archives/check?visitCaseId=0" \
  "$archive_blocking_status" "^(2|4)"

notification_pull_status="$(http_status GET /api/notifications/pull)"
record_expect "Notification pull without token" "GET /api/notifications/pull without Bearer token" \
  "$notification_pull_status" "^(401|403)"

ops_status="$(http_status GET /api/ops/events/dead-letters)"
record_expect "Ops dead-letter without token" "GET /api/ops/events/dead-letters without Bearer token" \
  "$ops_status" "^(401|403)"

append ""
if [[ "$FAILURES" -eq 0 ]]; then
  append "STRICT_LIVE_EXCEPTION_PASS: all executable exception scenarios matched expected failure boundaries."
  echo "EXCEPTION_EVIDENCE=$FILE"
  exit 0
fi

append "STRICT_LIVE_EXCEPTION_FAIL: $FAILURES scenario(s) did not match expected failure boundaries."
echo "EXCEPTION_EVIDENCE=$FILE"
exit 1
