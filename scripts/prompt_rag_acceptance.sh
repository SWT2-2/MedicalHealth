#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/prompt_rag_acceptance_$TS.md"
STRICT_LIVE="${STRICT_LIVE:-1}"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"

ADMIN_USERNAME="${ADMIN_USERNAME:-admin_demo}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-password}"

mkdir -p "$OUT_DIR"

STEP_FAILURES=0
LAST_STATUS=""
LAST_BODY_FILE=""

append() {
  printf '%s\n' "$1" >> "$LOG_FILE"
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

request() {
  local method="$1"
  local path="$2"
  local body="${3:-}"
  local token="${4:-}"
  local idempotency_key="${5:-prompt-rag-$TS-$RANDOM}"
  local tmp
  tmp="$(mktemp)"
  local status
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
  local status="$LAST_STATUS"
  local code
  code="$(json_value "$LAST_BODY_FILE" code)"
  if [[ "$status" =~ ^2 && "$code" == "SUCCESS" ]]; then
    record "$step" "$endpoint" "LIVE_ASSERT_PASS HTTP_$status code=$code"
    return 0
  fi
  local message
  message="$(json_value "$LAST_BODY_FILE" message)"
  local body
  body="$(tr '\n' ' ' < "$LAST_BODY_FILE" | cut -c 1-360)"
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

init_log() {
  {
    echo "# Prompt/RAG Acceptance Transcript"
    echo
    echo "- generatedAt: $TS"
    echo "- gateway: $GATEWAY_URL"
    echo "- strictLive: $STRICT_LIVE"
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

  local create_body
  create_body="{\"scene\":\"TRIAGE\",\"name\":\"Prompt RAG Acceptance $TS\",\"variables\":[\"chiefComplaint\",\"keyword\"],\"outputSchema\":{\"type\":\"object\",\"required\":[\"recommendedDepartmentName\",\"urgency\"]},\"safetyRules\":[\"doctor_review_required\",\"no_final_diagnosis\"],\"content\":\"根据 cough remaining 和患者主诉生成分诊建议，必须返回推荐科室、紧急程度和医生复核提示。\",\"versionNote\":\"acceptance draft $TS\"}"
  request POST /api/ai/prompt-templates "$create_body" "$admin_token" "prompt-create-$TS"
  assert_success "prompt create draft" "/api/ai/prompt-templates" || true
  template_id="$(json_value "$LAST_BODY_FILE" data.id)"
  draft_version="$(json_value "$LAST_BODY_FILE" data.latestVersion)"
  require_value "prompt create draft" "templateId" "$template_id" || true
  require_value "prompt create draft" "draftVersion" "$draft_version" || true

  local patch_body
  patch_body="{\"name\":\"Prompt RAG Acceptance Edited $TS\",\"variables\":[\"chiefComplaint\",\"keyword\",\"duration\"],\"outputSchema\":{\"type\":\"object\",\"required\":[\"recommendedDepartmentName\",\"urgency\",\"summary\"]},\"safetyRules\":[\"doctor_review_required\",\"include_rag_reference\"],\"content\":\"结合 cough remaining 知识库上下文和患者主诉生成分诊建议，输出推荐科室、紧急程度、摘要和医生复核提示。\",\"editNote\":\"acceptance edit from $draft_version\",\"baseVersion\":\"$draft_version\"}"
  request PATCH "/api/ai/prompt-templates/$template_id" "$patch_body" "$admin_token" "prompt-patch-$TS"
  assert_success "prompt patch new draft version" "/api/ai/prompt-templates/{id}" || true
  edited_version="$(json_value "$LAST_BODY_FILE" data.latestVersion)"
  require_value "prompt patch new draft version" "editedVersion" "$edited_version" || true

  request GET "/api/ai/prompt-templates/$template_id/versions" "" "$admin_token"
  assert_success "prompt versions list" "/api/ai/prompt-templates/{id}/versions" || true

  request POST "/api/ai/prompt-templates/$template_id/publish" "{\"version\":\"$edited_version\",\"validationSampleIds\":[1,2],\"publishNote\":\"acceptance publish $TS\",\"publishedBy\":\"acceptance-admin\"}" "$admin_token" "prompt-publish-$TS"
  assert_success "prompt publish" "/api/ai/prompt-templates/{id}/publish" || true
  active_version="$(json_value "$LAST_BODY_FILE" data.activeVersion)"
  assert_equals "prompt publish" "activeVersion" "$active_version" "$edited_version" || true

  request GET /api/ai/prompt-templates "" "$admin_token"
  assert_success "prompt templates list" "/api/ai/prompt-templates" || true

  source_key="prompt-rag-$TS"
  request POST /api/ai/knowledge/documents "{\"title\":\"Prompt RAG Knowledge $TS\",\"scenario\":\"TRIAGE\",\"sourceType\":\"ACCEPTANCE\",\"sourceKey\":\"$source_key\",\"versionLabel\":\"v1\",\"keywords\":[\"cough\",\"remaining\",\"triage\"],\"content\":\"cough remaining symptoms should prefer respiratory medicine triage. persistent fever increases urgency and requires doctor review.\"}" "$admin_token"
  assert_success "knowledge document import" "/api/ai/knowledge/documents" || true
  document_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "knowledge document import" "documentId" "$document_id" || true

  request GET "/api/ai/knowledge/documents/$document_id/chunks" "" "$admin_token"
  assert_success "knowledge chunks list" "/api/ai/knowledge/documents/{id}/chunks" || true

  request POST "/api/ai/knowledge/documents/$document_id/embedding-jobs" "" "$admin_token"
  assert_success "embedding job create" "/api/ai/knowledge/documents/{id}/embedding-jobs" || true
  job_no="$(json_value "$LAST_BODY_FILE" data.jobNo)"
  require_value "embedding job create" "jobNo" "$job_no" || true

  request POST "/api/ai/knowledge/embedding-jobs/$job_no/execute" "" "$admin_token"
  assert_success "embedding job execute" "/api/ai/knowledge/embedding-jobs/{jobNo}/execute" || true
  index_version="$(json_value "$LAST_BODY_FILE" data.indexVersion)"
  require_value "embedding job execute" "indexVersion" "$index_version" || true

  request PUT "/api/ai/knowledge/vector-indexes/$index_version/enabled?enabled=true" "" "$admin_token"
  assert_success "vector index enabled" "/api/ai/knowledge/vector-indexes/{indexVersion}/enabled" || true

  request POST "/api/ai/knowledge/vector-indexes/$index_version/activate" "" "$admin_token"
  assert_success "vector index activate" "/api/ai/knowledge/vector-indexes/{indexVersion}/activate" || true

  request POST /api/ai/knowledge/rag/query "{\"scenario\":\"TRIAGE\",\"keyword\":\"cough remaining\",\"topK\":3}" "$admin_token"
  assert_success "rag query hit" "/api/ai/knowledge/rag/query" || true
  rag_hit="$(json_value "$LAST_BODY_FILE" data.hit)"
  assert_equals "rag query hit" "hit" "$rag_hit" "true" || true

  request POST /api/ai/scenes/invoke "{\"scenario\":\"TRIAGE\",\"businessType\":\"PROMPT_RAG_ACCEPTANCE\",\"businessId\":\"$TS\",\"patientId\":1001,\"operatorStaffId\":1,\"input\":{\"keyword\":\"cough remaining\",\"chiefComplaint\":\"cough remaining fever\"}}" "$admin_token" "ai-invoke-$TS"
  assert_success "ai invoke with prompt and rag" "/api/ai/scenes/invoke" || true
  ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
  ai_prompt_version="$(json_value "$LAST_BODY_FILE" data.promptVersion)"
  ai_rag_hit="$(json_value "$LAST_BODY_FILE" data.ragHit)"
  require_value "ai invoke with prompt and rag" "aiRecordId" "$ai_record_id" || true
  assert_equals "ai invoke with prompt and rag" "promptVersion" "$ai_prompt_version" "$edited_version" || true
  assert_equals "ai invoke with prompt and rag" "ragHit" "$ai_rag_hit" "true" || true

  request GET "/api/ai/records/$ai_record_id" "" "$admin_token"
  assert_success "ai record detail" "/api/ai/records/{id}" || true
  record_prompt_version="$(json_value "$LAST_BODY_FILE" data.promptVersion)"
  assert_equals "ai record detail" "promptVersion" "$record_prompt_version" "$edited_version" || true
}

init_log
run_acceptance

append ""
append "## Result"
append ""
if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append "LIVE_STAGE_ASSERTION_PASS: prompt template management, RAG indexing, query and AI invocation passed through API Gateway."
  echo "PROMPT_RAG_ACCEPTANCE_LOG=$LOG_FILE"
  exit 0
fi

append "LIVE_STAGE_ASSERTION_FAIL: $STEP_FAILURES required live assertion(s) failed."
echo "PROMPT_RAG_ACCEPTANCE_LOG=$LOG_FILE"
if [[ "$STRICT_LIVE" == "1" ]]; then
  exit 1
fi
