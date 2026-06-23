#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
TS="$(date -u +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/spring_ai_acceptance_$TS.md"
DEPENDENCY_EVIDENCE="$OUT_DIR/spring_ai_dependency_evidence_$TS.txt"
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

write_dependency_evidence() {
  {
    echo "# Spring AI dependency evidence"
    echo "generatedAt=$TS"
    echo "source=backend-services/ai-service/pom.xml"
    rg -n "spring-ai-(client-chat|model|vector-store|openai)|spring-ai-bom" \
      "$ROOT_DIR/backend-services/ai-service/pom.xml" \
      "$ROOT_DIR/backend-services/pom.xml" || true
  } > "$DEPENDENCY_EVIDENCE"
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

request() {
  local method="$1"
  local path="$2"
  local body="${3:-}"
  local token="${4:-}"
  local idempotency_key="${5:-spring-ai-$TS-$RANDOM}"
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

require_text() {
  local step="$1"
  local file="$2"
  local pattern="$3"
  if grep -Fq -- "$pattern" "$file"; then
    record "$step" "$file" "LIVE_ASSERT_PASS found=$pattern"
  else
    record "$step" "$file" "LIVE_ASSERT_FAIL missing=$pattern"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi
}

require_value() {
  local step="$1"
  local name="$2"
  local value="$3"
  if [[ -n "$value" ]]; then
    case "$name" in
      *Token*|*token*|accessToken|refreshToken)
        append "- $step: captured $name=<redacted-token>"
        ;;
      *)
        append "- $step: captured $name=${value:0:120}"
        ;;
    esac
  else
    append "- $step: missing required $name"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi
}

assert_json_contains() {
  local step="$1"
  local name="$2"
  local actual="$3"
  local expected="$4"
  if [[ "$actual" == *"$expected"* ]]; then
    append "- $step: $name contains $expected"
  else
    append "- $step: $name missing expected=$expected actual=${actual:-N/A}"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi
}

{
  echo "# Spring AI Acceptance Transcript"
  echo
  echo "- generatedAt: $TS"
  echo "- gateway: $GATEWAY_URL"
  echo "- dependencyEvidence: $DEPENDENCY_EVIDENCE"
  echo
  echo "| Step | Endpoint/File | Result |"
  echo "|------|---------------|--------|"
} > "$LOG_FILE"

write_dependency_evidence

require_text "dependency spring-ai-client-chat" "$DEPENDENCY_EVIDENCE" "spring-ai-client-chat"
require_text "dependency spring-ai-model" "$DEPENDENCY_EVIDENCE" "spring-ai-model"
require_text "dependency spring-ai-vector-store" "$DEPENDENCY_EVIDENCE" "spring-ai-vector-store"
require_text "source ChatClient boundary" "$ROOT_DIR/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java" "org.springframework.ai.chat.client.ChatClient"
require_text "source PromptTemplate boundary" "$ROOT_DIR/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java" "org.springframework.ai.chat.prompt.PromptTemplate"
require_text "source EmbeddingModel boundary" "$ROOT_DIR/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java" "org.springframework.ai.embedding.EmbeddingModel"
require_text "source VectorStore boundary" "$ROOT_DIR/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java" "org.springframework.ai.vectorstore.VectorStore"

request GET /actuator/health
record "health" "/actuator/health" "LIVE_PROBE HTTP_$LAST_STATUS"

request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
assert_success "admin login" "/api/auth/login" || true
admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
require_value "admin login" "accessToken" "$admin_token"

prompt_body="{\"scene\":\"TRIAGE\",\"name\":\"Spring AI Acceptance $TS\",\"variables\":[\"chiefComplaint\",\"keyword\"],\"outputSchema\":{\"type\":\"object\",\"required\":[\"recommendedDepartmentName\",\"urgency\"]},\"safetyRules\":[\"doctor_review_required\",\"spring_ai_adapter\"],\"content\":\"结合 {chiefComplaint} 和 {keyword} 生成分诊建议，必须输出推荐科室、紧急程度和医生复核提示。\",\"versionNote\":\"spring ai acceptance\"}"
request POST /api/ai/prompt-templates "$prompt_body" "$admin_token" "spring-ai-prompt-create-$TS"
assert_success "prompt create" "/api/ai/prompt-templates" || true
template_id="$(json_value "$LAST_BODY_FILE" data.id)"
version="$(json_value "$LAST_BODY_FILE" data.latestVersion)"
require_value "prompt create" "templateId" "$template_id"
require_value "prompt create" "version" "$version"

request POST "/api/ai/prompt-templates/$template_id/publish" "{\"version\":\"$version\",\"validationSampleIds\":[1],\"publishNote\":\"spring ai acceptance\",\"publishedBy\":\"spring-ai-acceptance\"}" "$admin_token" "spring-ai-prompt-publish-$TS"
assert_success "prompt publish" "/api/ai/prompt-templates/{id}/publish" || true

invoke_body="{\"scenario\":\"TRIAGE\",\"businessType\":\"GAP01\",\"businessId\":\"spring-ai-$TS\",\"patientId\":1,\"operatorStaffId\":1,\"input\":{\"chiefComplaint\":\"咳嗽三天\",\"keyword\":\"cough spring ai\"}}"
request POST /api/ai/scenes/invoke "$invoke_body" "$admin_token" "spring-ai-scene-invoke-$TS"
assert_success "ai scene invoke" "/api/ai/scenes/invoke" || true
ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
boundary_adapter="$(json_value "$LAST_BODY_FILE" data.metadata.springAiBoundary.adapter)"
boundary_chat="$(json_value "$LAST_BODY_FILE" data.metadata.springAiBoundary.chatClient)"
boundary_prompt="$(json_value "$LAST_BODY_FILE" data.metadata.springAiBoundary.promptTemplate)"
boundary_embedding="$(json_value "$LAST_BODY_FILE" data.metadata.springAiBoundary.embeddingModel)"
boundary_vector="$(json_value "$LAST_BODY_FILE" data.metadata.springAiBoundary.vectorStore)"
provider="$(json_value "$LAST_BODY_FILE" data.metadata.provider)"
require_value "ai scene invoke" "aiRecordId" "$ai_record_id"
require_value "ai scene invoke" "springAiBoundary.adapter" "$boundary_adapter"
require_value "ai scene invoke" "provider" "$provider"
assert_json_contains "ai scene invoke" "adapter" "$boundary_adapter" "SpringAi"
assert_json_contains "ai scene invoke" "chatClient" "$boundary_chat" "Spring AI ChatClient"
assert_json_contains "ai scene invoke" "promptTemplate" "$boundary_prompt" "PromptTemplate"
assert_json_contains "ai scene invoke" "embeddingModel" "$boundary_embedding" "Spring AI EmbeddingModel"
assert_json_contains "ai scene invoke" "vectorStore" "$boundary_vector" "Spring AI VectorStore"

request GET "/api/ai/records/$ai_record_id" "" "$admin_token"
assert_success "ai record detail" "/api/ai/records/{id}" || true
detail_boundary="$(json_value "$LAST_BODY_FILE" data.metadata.springAiBoundary.adapter)"
require_value "ai record detail" "springAiBoundary.adapter" "$detail_boundary"

if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append
  append "LIVE_STAGE_ASSERTION_PASS: Spring AI dependencies, adapter boundary, prompt rendering, scene invocation, metadata persistence and record detail passed through API Gateway."
  echo "$LOG_FILE"
else
  append
  append "LIVE_STAGE_ASSERTION_FAIL: Spring AI acceptance failed count=$STEP_FAILURES."
  echo "$LOG_FILE"
  exit 1
fi
