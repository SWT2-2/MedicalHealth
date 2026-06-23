#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/schedule_ai_acceptance_$TS.md"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"

ADMIN_USERNAME="${ADMIN_USERNAME:-admin_demo}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-password}"

mkdir -p "$OUT_DIR"

STEP_FAILURES=0
LAST_STATUS=""
LAST_BODY_FILE=""

append() {
  printf '%s\n' "${1:-}" >> "$LOG_FILE"
}

record() {
  local step="$1"
  local endpoint="$2"
  local result="$3"
  printf '| %s | `%s` | %s |\n' "$step" "$endpoint" "$result" >> "$LOG_FILE"
}

json_value() {
  local file="$1"
  local path="$2"
  node - "$file" "$path" <<'NODE'
const fs = require('fs');
const [file, path] = process.argv.slice(2);
let value;
try {
  const data = JSON.parse(fs.readFileSync(file, 'utf8') || '{}');
  value = path.split('.').reduce((acc, key) => {
    if (acc === undefined || acc === null) return undefined;
    if (/^\d+$/.test(key)) return acc[Number(key)];
    return acc[key];
  }, data);
} catch (_) {
  value = undefined;
}
if (value !== undefined && value !== null) process.stdout.write(String(value));
NODE
}

json_item_id_by_status() {
  local file="$1"
  local status="$2"
  node - "$file" "$status" <<'NODE'
const fs = require('fs');
const [file, status] = process.argv.slice(2);
let out = '';
try {
  const body = JSON.parse(fs.readFileSync(file, 'utf8') || '{}');
  const items = body?.data?.items || [];
  const row = items.find((item) => String(item.itemStatus) === status);
  if (row?.id !== undefined && row?.id !== null) out = String(row.id);
} catch (_) {}
process.stdout.write(out);
NODE
}

json_item_id_not_status() {
  local file="$1"
  local status="$2"
  node - "$file" "$status" <<'NODE'
const fs = require('fs');
const [file, status] = process.argv.slice(2);
let out = '';
try {
  const body = JSON.parse(fs.readFileSync(file, 'utf8') || '{}');
  const items = body?.data?.items || [];
  const row = items.find((item) => String(item.itemStatus) !== status);
  if (row?.id !== undefined && row?.id !== null) out = String(row.id);
} catch (_) {}
process.stdout.write(out);
NODE
}

request() {
  local method="$1"
  local path="$2"
  local body="${3:-}"
  local token="${4:-}"
  local idempotency_key="${5:-schedule-ai-$TS-$RANDOM}"
  local tmp status
  tmp="$(mktemp)"
  if [[ -n "$body" ]]; then
    status="$(curl -s -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      -H "Content-Type: application/json" \
      -H "Idempotency-Key: $idempotency_key" \
      ${token:+-H "Authorization: Bearer $token"} \
      --max-time "$CURL_TIMEOUT" \
      --data "$body" || true)"
  else
    status="$(curl -s -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      -H "Idempotency-Key: $idempotency_key" \
      ${token:+-H "Authorization: Bearer $token"} \
      --max-time "$CURL_TIMEOUT" || true)"
  fi
  LAST_STATUS="$status"
  LAST_BODY_FILE="$tmp"
}

assert_success() {
  local step="$1"
  local endpoint="$2"
  local code message body
  code="$(json_value "$LAST_BODY_FILE" code)"
  if [[ "$LAST_STATUS" =~ ^2 && "$code" == "SUCCESS" ]]; then
    record "$step" "$endpoint" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS code=$code"
    return 0
  fi
  message="$(json_value "$LAST_BODY_FILE" message)"
  body="$(tr '\n' ' ' < "$LAST_BODY_FILE" | cut -c 1-420)"
  record "$step" "$endpoint" "LIVE_ASSERT_FAIL HTTP_$LAST_STATUS code=${code:-N/A} message=${message:-N/A} body=${body:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

assert_success_or_state_conflict() {
  local step="$1"
  local endpoint="$2"
  local code message body
  code="$(json_value "$LAST_BODY_FILE" code)"
  if [[ "$LAST_STATUS" =~ ^2 && "$code" == "SUCCESS" ]]; then
    record "$step" "$endpoint" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS code=$code"
    return 0
  fi
  if [[ "$LAST_STATUS" == "409" && "$code" == "STATE_CONFLICT" ]]; then
    message="$(json_value "$LAST_BODY_FILE" message)"
    record "$step" "$endpoint" "LIVE_ASSERT_PASS expected_state_conflict HTTP_$LAST_STATUS code=$code message=${message:-N/A}"
    return 2
  fi
  message="$(json_value "$LAST_BODY_FILE" message)"
  body="$(tr '\n' ' ' < "$LAST_BODY_FILE" | cut -c 1-420)"
  record "$step" "$endpoint" "LIVE_ASSERT_FAIL HTTP_$LAST_STATUS code=${code:-N/A} message=${message:-N/A} body=${body:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

require_value() {
  local step="$1"
  local name="$2"
  local value="$3"
  if [[ -n "$value" ]]; then
    case "$name" in
      *Token|token|accessToken)
        append "- $step: captured $name=<redacted>"
        ;;
      *)
        append "- $step: captured $name=$value"
        ;;
    esac
    return 0
  fi
  append "- $step: missing required $name"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

assert_equals() {
  local step="$1"
  local name="$2"
  local actual="$3"
  local expected="$4"
  if [[ "$actual" == "$expected" ]]; then
    append "- $step: $name matched $expected"
    return 0
  fi
  append "- $step: $name expected $expected but got ${actual:-<empty>}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

assert_positive() {
  local step="$1"
  local name="$2"
  local value="$3"
  if [[ "$value" =~ ^[0-9]+$ && "$value" -gt 0 ]]; then
    append "- $step: $name positive $value"
    return 0
  fi
  append "- $step: $name expected positive integer but got ${value:-<empty>}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

future_date() {
  node - "$TS" <<'NODE'
const ts = process.argv[2] || '';
const numericTs = Number(ts.replace(/\D/g, '').slice(-10)) || Date.now();
const offset = 45 + (numericTs % 180);
const d = new Date();
d.setUTCDate(d.getUTCDate() + offset);
process.stdout.write(d.toISOString().slice(0, 10));
NODE
}

append "# Schedule AI Acceptance Transcript"
append
append "- generatedAt: $TS"
append "- gateway: $GATEWAY_URL"
append "- curlTimeoutSeconds: $CURL_TIMEOUT"
append
append "| Step | Endpoint | Result |"
append "|------|----------|--------|"

request GET /actuator/health
if [[ "$LAST_STATUS" == "000" ]]; then
  record "health" "/actuator/health" "LIVE_ASSERT_FAIL HTTP_000 gateway unavailable"
  STEP_FAILURES=$((STEP_FAILURES + 1))
else
  record "health" "/actuator/health" "LIVE_PROBE HTTP_$LAST_STATUS"
fi

request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
assert_success "admin login" "/api/auth/login" || true
admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
require_value "admin login" "adminToken" "$admin_token" || true

schedule_date="$(future_date)"
request POST /api/catalog/schedules "{\"doctorProfileId\":1,\"departmentId\":1,\"scheduleDate\":\"$schedule_date\",\"timeSlot\":\"MORNING\",\"totalQuota\":16,\"remainingQuota\":16,\"registrationFee\":25.00,\"status\":\"OPEN\"}" "$admin_token" "schedule-ai-conflict-seed-$TS"
seed_result=0
assert_success_or_state_conflict "formal schedule seed" "/api/catalog/schedules" || seed_result=$?
if [[ "$seed_result" -eq 0 ]]; then
  seeded_schedule_id="$(json_value "$LAST_BODY_FILE" data.scheduleId)"
  require_value "formal schedule seed" "seededScheduleId" "$seeded_schedule_id" || true
else
  append "- formal schedule seed: continuing; an existing schedule may already provide the conflict"
fi
require_value "formal schedule seed" "scheduleDate" "$schedule_date" || true

request POST /api/catalog/schedule-suggestions "{\"departmentId\":1,\"startDate\":\"$schedule_date\",\"endDate\":\"$schedule_date\",\"doctorProfileIds\":[1],\"constraints\":{\"historicalVisits\":42,\"preferredSlots\":[\"MORNING\",\"AFTERNOON\"],\"acceptanceTs\":\"$TS\"},\"stream\":false}" "$admin_token" "schedule-ai-draft-$TS"
assert_success "schedule suggestion create" "/api/catalog/schedule-suggestions" || true
draft_id="$(json_value "$LAST_BODY_FILE" data.id)"
ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
draft_status="$(json_value "$LAST_BODY_FILE" data.status)"
item_count="$(json_value "$LAST_BODY_FILE" data.items.length)"
require_value "schedule suggestion create" "draftId" "$draft_id" || true
require_value "schedule suggestion create" "aiRecordId" "$ai_record_id" || true
assert_equals "schedule suggestion create" "status" "$draft_status" "READY_FOR_REVIEW" || true

request GET "/api/ai/records/$ai_record_id" "" "$admin_token"
assert_success "ai schedule record detail" "/api/ai/records/{id}" || true
ai_scene="$(json_value "$LAST_BODY_FILE" data.scenario)"
assert_equals "ai schedule record detail" "scenario" "$ai_scene" "SCHEDULE_SUGGESTION" || true

request POST "/api/catalog/schedule-suggestions/$draft_id/conflicts/check" "{}" "$admin_token" "schedule-ai-conflict-check-$TS"
assert_success "schedule conflict check" "/api/catalog/schedule-suggestions/{id}/conflicts/check" || true
conflict_count="$(json_value "$LAST_BODY_FILE" data.conflictCount)"
applicable_count="$(json_value "$LAST_BODY_FILE" data.applicableItemCount)"
assert_positive "schedule conflict check" "conflictCount" "$conflict_count" || true
assert_positive "schedule conflict check" "applicableItemCount" "$applicable_count" || true

request GET "/api/catalog/schedule-suggestions/$draft_id" "" "$admin_token"
assert_success "schedule suggestion get after conflict" "/api/catalog/schedule-suggestions/{id}" || true
conflict_item_id="$(json_item_id_by_status "$LAST_BODY_FILE" "CONFLICT")"
pending_item_id="$(json_item_id_by_status "$LAST_BODY_FILE" "PENDING")"
require_value "schedule suggestion get after conflict" "conflictItemId" "$conflict_item_id" || true
require_value "schedule suggestion get after conflict" "pendingItemId" "$pending_item_id" || true

request PATCH "/api/catalog/schedule-suggestions/$draft_id/items/$conflict_item_id" "{\"excluded\":true,\"aiReason\":\"Acceptance excluded conflicting morning item\"}" "$admin_token" "schedule-ai-item-edit-$TS"
assert_success "schedule item exclude conflict" "/api/catalog/schedule-suggestions/{id}/items/{itemId}" || true

request POST "/api/catalog/schedule-suggestions/$draft_id/apply" "{\"applyReason\":\"Acceptance partial apply after conflict check\",\"itemIds\":[$pending_item_id],\"applyAll\":false}" "$admin_token" "schedule-ai-apply-$TS"
assert_success "schedule suggestion partial apply" "/api/catalog/schedule-suggestions/{id}/apply" || true
apply_status="$(json_value "$LAST_BODY_FILE" data.status)"
assert_equals "schedule suggestion partial apply" "status" "$apply_status" "APPLIED" || true

request GET "/api/catalog/schedules/available?departmentId=1&startDate=$schedule_date&endDate=$schedule_date" "" "$admin_token"
assert_success "available schedules verify" "/api/catalog/schedules/available" || true

if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append
  append "LIVE_STAGE_ASSERTION_PASS: AI schedule draft generation, ai-service record, conflict check, item edit, partial apply and schedule visibility passed through API Gateway."
  printf '%s\n' "$LOG_FILE"
  exit 0
fi

append
append "LIVE_STAGE_ASSERTION_FAIL: $STEP_FAILURES failure(s)."
printf '%s\n' "$LOG_FILE"
exit 1
