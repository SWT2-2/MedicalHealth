#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/ai_stream_acceptance_$TS.md"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"

ADMIN_USERNAME="${ADMIN_USERNAME:-admin_demo}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-password}"

mkdir -p "$OUT_DIR"

STEP_FAILURES=0
LAST_STATUS=""
LAST_BODY_FILE=""
LAST_HEADER_FILE=""

append() {
  printf '%s\n' "${1:-}" >> "$LOG_FILE"
}

record() {
  local step="$1"
  local endpoint="$2"
  local result="$3"
  printf '| %s | `%s` | %s |\n' "$step" "$endpoint" "$result" >> "$LOG_FILE"
}

redact_if_sensitive() {
  local name="$1"
  local value="$2"
  case "$name" in
    *Token*|*token*)
      if [[ -n "$value" ]]; then
        printf '<redacted-token>'
        return
      fi
      ;;
  esac
  printf '%s' "$value"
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

json_array_contains() {
  local file="$1"
  local path="$2"
  local expected="$3"
  node - "$file" "$path" "$expected" <<'NODE'
const fs = require('fs');
const [file, path, expected] = process.argv.slice(2);
let ok = false;
try {
  const data = JSON.parse(fs.readFileSync(file, 'utf8') || '{}');
  const value = path.split('.').reduce((acc, key) => {
    if (acc === undefined || acc === null) return undefined;
    if (/^\d+$/.test(key)) return acc[Number(key)];
    return acc[key];
  }, data);
  ok = Array.isArray(value) && value.some((item) => String(item) === expected);
} catch (_) {
  ok = false;
}
process.exit(ok ? 0 : 1);
NODE
}

request() {
  local method="$1"
  local path="$2"
  local body="${3:-}"
  local token="${4:-}"
  local idempotency_key="${5:-ai-stream-$TS-$RANDOM}"
  local tmp headers status
  tmp="$(mktemp)"
  headers="$(mktemp)"
  if [[ -n "$body" ]]; then
    status="$(curl -s -D "$headers" -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      -H "Content-Type: application/json" \
      -H "Idempotency-Key: $idempotency_key" \
      ${token:+-H "Authorization: Bearer $token"} \
      --max-time "$CURL_TIMEOUT" \
      --data "$body" || true)"
  else
    status="$(curl -s -D "$headers" -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      -H "Idempotency-Key: $idempotency_key" \
      ${token:+-H "Authorization: Bearer $token"} \
      --max-time "$CURL_TIMEOUT" || true)"
  fi
  LAST_STATUS="$status"
  LAST_BODY_FILE="$tmp"
  LAST_HEADER_FILE="$headers"
}

request_sse() {
  local path="$1"
  local token="${2:-}"
  local tmp headers status
  tmp="$(mktemp)"
  headers="$(mktemp)"
  status="$(curl -s -N -D "$headers" -o "$tmp" -w "%{http_code}" -X GET "$GATEWAY_URL$path" \
    ${token:+-H "Authorization: Bearer $token"} \
    --max-time "$CURL_TIMEOUT" || true)"
  LAST_STATUS="$status"
  LAST_BODY_FILE="$tmp"
  LAST_HEADER_FILE="$headers"
}

assert_success() {
  local step="$1"
  local endpoint="$2"
  local status="$LAST_STATUS"
  local code
  code="$(json_value "$LAST_BODY_FILE" code)"
  if [[ "$status" =~ ^2 && "$code" == "SUCCESS" ]]; then
    record "$step" "$endpoint" "LIVE_ASSERT_PASS HTTP_$status code=$code"
    return 0
  fi
  local message body
  message="$(json_value "$LAST_BODY_FILE" message)"
  body="$(tr '\n' ' ' < "$LAST_BODY_FILE" | cut -c 1-420)"
  record "$step" "$endpoint" "LIVE_ASSERT_FAIL HTTP_$status code=${code:-N/A} message=${message:-N/A} body=${body:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

require_value() {
  local step="$1"
  local name="$2"
  local value="$3"
  if [[ -n "$value" ]]; then
    append "- $step: captured $name=$(redact_if_sensitive "$name" "$value")"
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
  append "- $step: $name mismatch actual=${actual:-N/A} expected=${expected:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

assert_not_equals() {
  local step="$1"
  local name="$2"
  local left="$3"
  local right="$4"
  if [[ -n "$left" && -n "$right" && "$left" != "$right" ]]; then
    append "- $step: $name changed"
    return 0
  fi
  append "- $step: $name did not change"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

assert_body_contains() {
  local step="$1"
  local endpoint="$2"
  local expected="$3"
  if grep -q "$expected" "$LAST_BODY_FILE"; then
    record "$step" "$endpoint" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS contains=$expected"
    return 0
  fi
  record "$step" "$endpoint" "LIVE_ASSERT_FAIL HTTP_$LAST_STATUS missing=$expected"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

init_log() {
  {
    echo "# AI Stream Acceptance Transcript"
    echo
    echo "- generatedAt: $TS"
    echo "- gateway: $GATEWAY_URL"
    echo "- curlTimeoutSeconds: $CURL_TIMEOUT"
    echo
    echo "| Step | Endpoint | Result |"
    echo "|------|----------|--------|"
  } > "$LOG_FILE"
}

run_acceptance() {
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
  require_value "admin login" "accessToken" "$admin_token" || true

  local prompt_body
  prompt_body="{\"scene\":\"MEDICAL_RECORD_DRAFT\",\"name\":\"AI Stream Acceptance $TS\",\"variables\":[\"chiefComplaint\",\"visitCaseId\"],\"outputSchema\":{\"type\":\"object\",\"required\":[\"chiefComplaint\",\"diagnosis\"]},\"safetyRules\":[\"doctor_review_required\"],\"content\":\"根据 visit case inline input 生成门诊病历草稿流式内容，必须等待医生确认后才能形成正式病历。\",\"versionNote\":\"ai stream acceptance draft $TS\"}"
  request POST /api/ai/prompt-templates "$prompt_body" "$admin_token" "ai-stream-prompt-create-$TS"
  assert_success "prompt create for stream scene" "/api/ai/prompt-templates" || true
  template_id="$(json_value "$LAST_BODY_FILE" data.id)"
  prompt_version="$(json_value "$LAST_BODY_FILE" data.latestVersion)"
  require_value "prompt create for stream scene" "templateId" "$template_id" || true
  require_value "prompt create for stream scene" "promptVersion" "$prompt_version" || true

  request POST "/api/ai/prompt-templates/$template_id/publish" "{\"version\":\"$prompt_version\",\"validationSampleIds\":[101],\"publishNote\":\"ai stream acceptance publish $TS\",\"publishedBy\":\"acceptance-admin\"}" "$admin_token" "ai-stream-prompt-publish-$TS"
  assert_success "prompt publish for stream scene" "/api/ai/prompt-templates/{id}/publish" || true
  active_version="$(json_value "$LAST_BODY_FILE" data.activeVersion)"
  assert_equals "prompt publish for stream scene" "activeVersion" "$active_version" "$prompt_version" || true

  business_id="visit-stream-$TS"
  request POST /api/ai/stream-sessions "{\"scene\":\"MEDICAL_RECORD_DRAFT\",\"businessObjectType\":\"VISIT_CASE\",\"businessObjectId\":\"$business_id\",\"patientId\":1001,\"operatorStaffId\":301,\"inlineInput\":{\"chiefComplaint\":\"cough three days\",\"visitCaseId\":\"$business_id\"},\"streamMode\":\"SSE\",\"ragEnabled\":true,\"clientRequestId\":\"stream-$TS\"}" "$admin_token" "ai-stream-create-$TS"
  assert_success "stream create design fields" "/api/ai/stream-sessions" || true
  stream_no="$(json_value "$LAST_BODY_FILE" data.streamSessionNo)"
  ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
  stream_token="$(json_value "$LAST_BODY_FILE" data.streamAccessToken)"
  sse_url="$(json_value "$LAST_BODY_FILE" data.sseUrl)"
  stream_status_url="$(json_value "$LAST_BODY_FILE" data.streamStatusUrl)"
  final_result_url="$(json_value "$LAST_BODY_FILE" data.finalResultUrl)"
  auth_scene="$(json_value "$LAST_BODY_FILE" data.streamAuthClaims.scene)"
  require_value "stream create design fields" "streamSessionNo" "$stream_no" || true
  require_value "stream create design fields" "aiRecordId" "$ai_record_id" || true
  require_value "stream create design fields" "streamAccessToken" "$stream_token" || true
  require_value "stream create design fields" "sseUrl" "$sse_url" || true
  require_value "stream create design fields" "streamStatusUrl" "$stream_status_url" || true
  require_value "stream create design fields" "finalResultUrl" "$final_result_url" || true
  assert_equals "stream create design fields" "streamAuthClaims.scene" "$auth_scene" "MEDICAL_RECORD_DRAFT" || true

  request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"chief complaint: cough three days. \",\"finalChunk\":false}" "$admin_token" "ai-stream-chunk-1-$TS"
  assert_success "stream append chunk" "/api/ai/stream-sessions/{id}/chunks" || true
  first_seq="$(json_value "$LAST_BODY_FILE" data.chunks.0.sequenceNo)"
  first_checksum="$(json_value "$LAST_BODY_FILE" data.chunks.0.checksum)"
  require_value "stream append chunk" "sequenceNo" "$first_seq" || true
  require_value "stream append chunk" "checksum" "$first_checksum" || true

  request GET "/api/ai/stream-sessions/$stream_no/chunks?afterSequence=0" "" "$admin_token"
  assert_success "stream chunks replay" "/api/ai/stream-sessions/{id}/chunks?afterSequence=0" || true
  replay_seq="$(json_value "$LAST_BODY_FILE" data.0.sequenceNo)"
  assert_equals "stream chunks replay" "first sequence" "$replay_seq" "$first_seq" || true

  request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"diagnosis draft: upper respiratory infection pending doctor review.\",\"finalChunk\":true}" "$admin_token" "ai-stream-final-$TS"
  assert_success "stream append final chunk" "/api/ai/stream-sessions/{id}/chunks" || true
  final_status="$(json_value "$LAST_BODY_FILE" data.status)"
  final_text="$(json_value "$LAST_BODY_FILE" data.finalResult)"
  second_event="$(json_value "$LAST_BODY_FILE" data.chunks.1.eventType)"
  assert_equals "stream append final chunk" "status" "$final_status" "COMPLETED" || true
  require_value "stream append final chunk" "finalResult" "$final_text" || true
  assert_equals "stream append final chunk" "second eventType" "$second_event" "final" || true

  request GET "/api/ai/stream-sessions/$stream_no" "" "$admin_token"
  assert_success "stream status completed" "/api/ai/stream-sessions/{id}" || true
  status_value="$(json_value "$LAST_BODY_FILE" data.status)"
  next_sequence="$(json_value "$LAST_BODY_FILE" data.nextSequence)"
  assert_equals "stream status completed" "status" "$status_value" "COMPLETED" || true
  assert_equals "stream status completed" "nextSequence" "$next_sequence" "3" || true

  request GET "/api/ai/stream-sessions/$stream_no/fragments?fromSequence=1&toSequence=2&includePayload=true" "" "$admin_token"
  assert_success "stream fragments replay" "/api/ai/stream-sessions/{id}/fragments" || true
  fragment_terminal="$(json_value "$LAST_BODY_FILE" data.terminalStatus)"
  fragment_next="$(json_value "$LAST_BODY_FILE" data.nextSequence)"
  assert_equals "stream fragments replay" "terminalStatus" "$fragment_terminal" "COMPLETED" || true
  assert_equals "stream fragments replay" "nextSequence" "$fragment_next" "3" || true

  request_sse "$sse_url" "$admin_token"
  if [[ "$LAST_STATUS" =~ ^2 ]]; then
    assert_body_contains "stream SSE events" "/api/ai/stream-sessions/{id}/events" "event:final" || true
    assert_body_contains "stream SSE complete" "/api/ai/stream-sessions/{id}/events" "event:complete" || true
  else
    record "stream SSE events" "/api/ai/stream-sessions/{id}/events" "LIVE_ASSERT_FAIL HTTP_$LAST_STATUS"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi

  request GET "/api/ai/stream-sessions/$stream_no/final-result" "" "$admin_token"
  assert_success "stream final result" "/api/ai/stream-sessions/{id}/final-result" || true
  final_version="$(json_value "$LAST_BODY_FILE" data.finalVersion)"
  final_checksum="$(json_value "$LAST_BODY_FILE" data.checksum)"
  assert_equals "stream final result" "finalVersion" "$final_version" "1" || true
  require_value "stream final result" "checksum" "$final_checksum" || true

  request GET "/api/ai/records?businessObjectType=VISIT_CASE&businessObjectId=$business_id&size=5" "" "$admin_token"
  assert_success "ai records list by business object" "/api/ai/records" || true
  listed_record_id="$(json_value "$LAST_BODY_FILE" data.0.aiRecordId)"
  assert_equals "ai records list by business object" "aiRecordId" "$listed_record_id" "$ai_record_id" || true

  request GET "/api/ai/records/$ai_record_id" "" "$admin_token"
  assert_success "ai record detail" "/api/ai/records/{id}" || true
  boundary_adapter="$(json_value "$LAST_BODY_FILE" data.metadata.springAiBoundary.adapter)"
  require_value "ai record detail" "springAiBoundary.adapter" "$boundary_adapter" || true

  request POST "/api/ai/stream-sessions/$stream_no/read-token" "{\"businessObjectType\":\"VISIT_CASE\",\"businessObjectId\":\"$business_id\",\"scene\":\"MEDICAL_RECORD_DRAFT\",\"reason\":\"TOKEN_EXPIRED\",\"lastKnownSequence\":2}" "$admin_token" "ai-stream-read-token-$TS"
  assert_success "stream read token renew" "/api/ai/stream-sessions/{id}/read-token" || true
  renewed_token="$(json_value "$LAST_BODY_FILE" data.streamAccessToken)"
  require_value "stream read token renew" "renewedStreamAccessToken" "$renewed_token" || true
  assert_not_equals "stream read token renew" "streamAccessToken" "$renewed_token" "$stream_token" || true

  cancel_business_id="visit-stream-cancel-$TS"
  request POST /api/ai/stream-sessions "{\"scene\":\"MEDICAL_RECORD_DRAFT\",\"businessObjectType\":\"VISIT_CASE\",\"businessObjectId\":\"$cancel_business_id\",\"patientId\":1002,\"operatorStaffId\":301,\"inlineInput\":{\"chiefComplaint\":\"cancel test\"},\"streamMode\":\"SSE\",\"clientRequestId\":\"stream-cancel-$TS\"}" "$admin_token" "ai-stream-cancel-create-$TS"
  assert_success "stream create for cancel" "/api/ai/stream-sessions" || true
  cancel_stream_no="$(json_value "$LAST_BODY_FILE" data.streamSessionNo)"
  cancel_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
  require_value "stream create for cancel" "streamSessionNo" "$cancel_stream_no" || true

  request POST "/api/ai/stream-sessions/$cancel_stream_no/cancel" "{\"reason\":\"acceptance reconnect abandoned\",\"lastReceivedSequence\":0}" "$admin_token" "ai-stream-cancel-$TS"
  assert_success "stream cancel" "/api/ai/stream-sessions/{id}/cancel" || true
  cancel_status="$(json_value "$LAST_BODY_FILE" data.status)"
  failure_reason="$(json_value "$LAST_BODY_FILE" data.failureReason)"
  assert_equals "stream cancel" "status" "$cancel_status" "CANCELLED" || true
  require_value "stream cancel" "failureReason" "$failure_reason" || true

  request GET "/api/ai/records?businessObjectType=VISIT_CASE&businessObjectId=$cancel_business_id&size=5" "" "$admin_token"
  assert_success "cancelled stream record list" "/api/ai/records" || true
  cancelled_listed_id="$(json_value "$LAST_BODY_FILE" data.0.aiRecordId)"
  assert_equals "cancelled stream record list" "aiRecordId" "$cancelled_listed_id" "$cancel_record_id" || true
}

init_log
run_acceptance

append
if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append "LIVE_STAGE_ASSERTION_PASS: AI stream create, token, chunks, fragments, SSE, final result, records and cancel flow passed through API Gateway."
  echo "AI_STREAM_ACCEPTANCE_LOG=$LOG_FILE"
  exit 0
fi

append "LIVE_STAGE_ASSERTION_FAIL: $STEP_FAILURES required live assertion(s) failed."
echo "AI_STREAM_ACCEPTANCE_LOG=$LOG_FILE"
exit 1
