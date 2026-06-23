#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/medical_tech_ai_acceptance_$TS.md"
CURL_TIMEOUT="${CURL_TIMEOUT:-25}"

PATIENT_PHONE="${PATIENT_PHONE:-13800000000}"
PATIENT_PASSWORD="${PATIENT_PASSWORD:-password}"
DOCTOR_USERNAME="${DOCTOR_USERNAME:-doctor_demo}"
DOCTOR_PASSWORD="${DOCTOR_PASSWORD:-password}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin_demo}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-password}"
EXAM_DOCTOR_USERNAME="${EXAM_DOCTOR_USERNAME:-exam_doctor_demo}"
EXAM_DOCTOR_PASSWORD="${EXAM_DOCTOR_PASSWORD:-password}"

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

json_find_id() {
  local file="$1"
  local field="$2"
  local expected="$3"
  node - "$file" "$field" "$expected" <<'NODE'
const fs = require('fs');
const [file, field, expected] = process.argv.slice(2);
let out = '';
try {
  const body = JSON.parse(fs.readFileSync(file, 'utf8') || '{}');
  const data = Array.isArray(body.data) ? body.data : [];
  const row = data.find((item) => item && String(item[field]) === expected);
  if (row && row.id !== undefined && row.id !== null) out = String(row.id);
} catch (_) {}
process.stdout.write(out);
NODE
}

request() {
  local method="$1"
  local path="$2"
  local body="${3:-}"
  local token="${4:-}"
  local idempotency_key="${5:-medical-tech-ai-$TS-$RANDOM}"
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
  append "- $step: $name mismatch actual=${actual:-N/A} expected=${expected:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

assert_contains() {
  local step="$1"
  local name="$2"
  local actual="$3"
  local expected="$4"
  if [[ "$actual" == *"$expected"* ]]; then
    append "- $step: $name contains $expected"
    return 0
  fi
  append "- $step: $name missing $expected actual=${actual:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

init_log() {
  {
    echo "# Medical Tech AI Acceptance Transcript"
    echo
    echo "- generatedAt: $TS"
    echo "- gateway: $GATEWAY_URL"
    echo "- curlTimeoutSeconds: $CURL_TIMEOUT"
    echo
    echo "| Step | Endpoint | Result |"
    echo "|------|----------|--------|"
  } > "$LOG_FILE"
}

register_fresh_patient() {
  local unique_phone="135${TS:6:8}"
  local unique_id="medical-tech-$TS-$RANDOM"
  request POST /api/patient/register "{\"realName\":\"Medical Tech Acceptance Patient $TS\",\"phone\":\"$unique_phone\",\"gender\":\"UNKNOWN\",\"password\":\"$PATIENT_PASSWORD\",\"birthDate\":\"1990-01-01\",\"idDocumentType\":\"ID_CARD\",\"idDocumentNo\":\"$unique_id\",\"address\":\"medical tech acceptance\",\"emergencyContactName\":\"Acceptance Contact\",\"emergencyContactPhone\":\"13900000000\"}" "" "medical-tech-patient-register-$TS"
  assert_success "patient registration" "/api/patient/register" || true
  registered_status="$(json_value "$LAST_BODY_FILE" data.accountBindingStatus)"
  require_value "patient registration" "accountBindingStatus" "$registered_status" || true
  PATIENT_PHONE="$unique_phone"
}

login_all() {
  request GET /actuator/health
  if [[ "$LAST_STATUS" == "000" ]]; then
    record "health" "/actuator/health" "LIVE_ASSERT_FAIL HTTP_000 gateway unavailable"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  else
    record "health" "/actuator/health" "LIVE_PROBE HTTP_$LAST_STATUS"
  fi

  register_fresh_patient

  request POST /api/patient/login "{\"username\":\"$PATIENT_PHONE\",\"password\":\"$PATIENT_PASSWORD\"}"
  assert_success "patient login" "/api/patient/login" || true
  patient_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  patient_id="$(json_value "$LAST_BODY_FILE" data.patientId)"
  require_value "patient login" "patientToken" "$patient_token" || true
  require_value "patient login" "patientId" "$patient_id" || true

  request POST /api/auth/login "{\"username\":\"$DOCTOR_USERNAME\",\"password\":\"$DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"DOCTOR\"}"
  assert_success "doctor login" "/api/auth/login" || true
  doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "doctor login" "doctorToken" "$doctor_token" || true

  request POST /api/auth/login "{\"username\":\"$EXAM_DOCTOR_USERNAME\",\"password\":\"$EXAM_DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"EXAM_DOCTOR\"}"
  assert_success "exam doctor login" "/api/auth/login" || true
  medical_tech_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "exam doctor login" "medicalTechToken" "$medical_tech_token" || true

  request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
  assert_success "admin login" "/api/auth/login" || true
  admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "admin login" "adminToken" "$admin_token" || true
}

publish_prompt() {
  local scene="$1"
  local name="$2"
  local create_body template_id version active_version
  create_body="{\"scene\":\"$scene\",\"name\":\"$name $TS\",\"variables\":[\"taskId\",\"itemName\",\"imageId\"],\"outputSchema\":{\"type\":\"object\"},\"safetyRules\":[\"review_required\"],\"content\":\"为 $scene 场景生成结构化医技 AI 结果，必须包含复核提示、风险等级和可追溯依据。\",\"versionNote\":\"medical tech ai acceptance $TS\"}"
  request POST /api/ai/prompt-templates "$create_body" "$admin_token" "medical-tech-ai-prompt-$scene-$TS"
  assert_success "prompt create $scene" "/api/ai/prompt-templates" || true
  template_id="$(json_value "$LAST_BODY_FILE" data.id)"
  version="$(json_value "$LAST_BODY_FILE" data.latestVersion)"
  require_value "prompt create $scene" "templateId" "$template_id" || true
  require_value "prompt create $scene" "version" "$version" || true
  request POST "/api/ai/prompt-templates/$template_id/publish" "{\"version\":\"$version\",\"validationSampleIds\":[1],\"publishNote\":\"medical tech ai acceptance\",\"publishedBy\":\"acceptance-admin\"}" "$admin_token" "medical-tech-ai-publish-$scene-$TS"
  assert_success "prompt publish $scene" "/api/ai/prompt-templates/{id}/publish" || true
  active_version="$(json_value "$LAST_BODY_FILE" data.activeVersion)"
  assert_equals "prompt publish $scene" "activeVersion" "$active_version" "$version" || true
}

create_visit_context() {
  request POST /api/patient/pre-consultations "{\"chiefComplaint\":\"cough and fever\",\"symptomDescription\":\"cough for two days with low fever\",\"medicalHistory\":\"none\",\"visitPurpose\":\"medical tech ai acceptance\"}" "$patient_token"
  assert_success "pre consultation create" "/api/patient/pre-consultations" || true
  session_id="$(json_value "$LAST_BODY_FILE" data.sessionId)"
  require_value "pre consultation create" "sessionId" "$session_id" || true
  request POST "/api/patient/pre-consultations/$session_id/triage" "{}" "$patient_token"
  assert_success "pre consultation triage" "/api/patient/pre-consultations/{id}/triage" || true

  local demo_schedule_date
  demo_schedule_date="$(date -u -d "+$((10#${TS:12:2} + 24)) day" +%F)"
  request POST /api/catalog/schedules "{\"doctorProfileId\":1,\"departmentId\":1,\"scheduleDate\":\"$demo_schedule_date\",\"timeSlot\":\"MORNING\",\"totalQuota\":20,\"remainingQuota\":20,\"registrationFee\":25.00,\"status\":\"OPEN\"}" "$admin_token"
  if [[ "$(json_value "$LAST_BODY_FILE" code)" == "SUCCESS" ]]; then
    record "schedule create" "/api/catalog/schedules" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS code=SUCCESS"
    schedule_id="$(json_value "$LAST_BODY_FILE" data.scheduleId)"
    department_id="$(json_value "$LAST_BODY_FILE" data.departmentId)"
    department_name="$(json_value "$LAST_BODY_FILE" data.departmentName)"
    doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.doctorProfileId)"
    doctor_staff_id="$(json_value "$LAST_BODY_FILE" data.staffId)"
    doctor_name="$(json_value "$LAST_BODY_FILE" data.doctorName)"
    appointment_date="$(json_value "$LAST_BODY_FILE" data.scheduleDate)"
    time_slot="$(json_value "$LAST_BODY_FILE" data.timeSlot)"
    registration_fee="$(json_value "$LAST_BODY_FILE" data.registrationFee)"
  else
    record "schedule create" "/api/catalog/schedules" "LIVE_SKIP fallback to available schedule"
    request GET "/api/catalog/schedules/available?doctorProfileId=1" "" "$patient_token"
    assert_success "schedule lookup" "/api/catalog/schedules/available" || true
    schedule_id="$(json_value "$LAST_BODY_FILE" data.0.scheduleId)"
    department_id="$(json_value "$LAST_BODY_FILE" data.0.departmentId)"
    department_name="$(json_value "$LAST_BODY_FILE" data.0.departmentName)"
    doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.0.doctorProfileId)"
    doctor_staff_id="$(json_value "$LAST_BODY_FILE" data.0.staffId)"
    doctor_name="$(json_value "$LAST_BODY_FILE" data.0.doctorName)"
    appointment_date="$(json_value "$LAST_BODY_FILE" data.0.scheduleDate)"
    time_slot="$(json_value "$LAST_BODY_FILE" data.0.timeSlot)"
    registration_fee="$(json_value "$LAST_BODY_FILE" data.0.registrationFee)"
  fi
  require_value "schedule" "scheduleId" "$schedule_id" || true

  request POST /api/registration/create "{\"preConsultationSessionId\":$session_id,\"scheduleId\":$schedule_id,\"departmentId\":$department_id,\"departmentName\":\"$department_name\",\"doctorProfileId\":$doctor_profile_id,\"doctorStaffId\":${doctor_staff_id:-null},\"doctorName\":\"$doctor_name\",\"doctorTitle\":\"Acceptance Doctor\",\"appointmentDate\":\"$appointment_date\",\"timeSlot\":\"$time_slot\",\"registrationFee\":${registration_fee:-0}}" "$patient_token"
  assert_success "registration create" "/api/registration/create" || true
  registration_id="$(json_value "$LAST_BODY_FILE" data.id)"
  registration_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "registration create" "registrationId" "$registration_id" || true
  require_value "registration create" "chargeBillId" "$registration_bill_id" || true

  request POST "/api/billing/charge-bills/$registration_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"medtech-reg-$TS\"}" "$patient_token"
  assert_success "registration payment" "/api/billing/charge-bills/{id}/pay" || true

  request POST "/api/registrations/queue/call-next?doctorProfileId=$doctor_profile_id&appointmentDate=$appointment_date" "" "$doctor_token"
  assert_success "queue call next" "/api/registrations/queue/call-next" || true
  queue_ticket_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "queue call next" "queueTicketId" "$queue_ticket_id" || true
  request POST "/api/registrations/queue/$queue_ticket_id/accept" "" "$doctor_token"
  assert_success "queue accept" "/api/registrations/queue/{ticketId}/accept" || true

  request GET "/api/outpatient/visit-cases/by-registration?registrationId=$registration_id" "" "$doctor_token"
  assert_success "visit case lookup" "/api/outpatient/visit-cases/by-registration" || true
  visit_case_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "visit case lookup" "visitCaseId" "$visit_case_id" || true

  request PUT "/api/outpatient/visit-cases/$visit_case_id/initial-consultation" "{\"chiefComplaint\":\"cough and fever\",\"presentIllness\":\"cough for two days with low fever\",\"physicalExam\":\"throat congestion\"}" "$doctor_token"
  assert_success "doctor initial consultation" "/api/outpatient/visit-cases/{id}/initial-consultation" || true
  request POST "/api/outpatient/visit-cases/$visit_case_id/diagnoses" "{\"diagnosisCode\":\"J06.900\",\"diagnosisName\":\"acute upper respiratory infection\",\"primaryDiagnosis\":true}" "$doctor_token"
  assert_success "doctor diagnosis" "/api/outpatient/visit-cases/{id}/diagnoses" || true
}

wait_for_medical_task() {
  local charge_bill_id="$1"
  local attempt
  medical_task_id=""
  for attempt in $(seq 1 12); do
    request GET "/api/medical-tech/tasks?taskType=EXAMINATION" "" "$medical_tech_token"
    if [[ "$LAST_STATUS" =~ ^2 && "$(json_value "$LAST_BODY_FILE" code)" == "SUCCESS" ]]; then
      medical_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$charge_bill_id")"
      if [[ -n "$medical_task_id" ]]; then
        record "medical tech task lookup" "/api/medical-tech/tasks?taskType=EXAMINATION" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS taskId=$medical_task_id attempt=$attempt"
        return 0
      fi
    fi
    sleep 2
  done
  record "medical tech task lookup" "/api/medical-tech/tasks?taskType=EXAMINATION" "LIVE_ASSERT_FAIL no task for chargeBillId=$charge_bill_id"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

run_acceptance() {
  login_all
  publish_prompt "EXAMINATION_REPORT_ASSIST" "Medical Tech Report"
  publish_prompt "IMAGE_ANALYSIS" "Medical Tech Image"
  create_visit_context

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"EXAMINATION\",\"itemId\":1,\"itemName\":\"Chest CT\",\"quantity\":1,\"instructions\":\"medical tech AI acceptance examination\"}" "$doctor_token"
  assert_success "examination order confirm" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  examination_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  medical_order_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "examination order confirm" "chargeBillId" "$examination_bill_id" || true
  require_value "examination order confirm" "medicalOrderId" "$medical_order_id" || true

  request POST "/api/billing/charge-bills/$examination_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"medtech-exam-$TS\"}" "$patient_token"
  assert_success "examination order payment" "/api/billing/charge-bills/{id}/pay" || true
  payment_record_id="$(json_value "$LAST_BODY_FILE" data.paymentRecordId)"
  require_value "examination order payment" "paymentRecordId" "$payment_record_id" || true

  wait_for_medical_task "$examination_bill_id" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/accept" "" "$medical_tech_token"
  assert_success "medical tech accept" "/api/medical-tech/tasks/{id}/accept" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/start" "" "$medical_tech_token"
  assert_success "medical tech start" "/api/medical-tech/tasks/{id}/start" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/complete" "{\"executionSummary\":\"Image captured and ready for AI review\"}" "$medical_tech_token"
  assert_success "medical tech complete" "/api/medical-tech/tasks/{id}/complete" || true

  request POST "/api/medical-tech/tasks/$medical_task_id/ai-preliminary-reports/generate" "{\"extraInput\":{\"imageId\":\"img-$TS\",\"finding\":\"chest CT acceptance\"}}" "$medical_tech_token"
  assert_success "ai preliminary report generate" "/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate" || true
  report_id="$(json_value "$LAST_BODY_FILE" data.id)"
  report_ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
  report_status="$(json_value "$LAST_BODY_FILE" data.status)"
  require_value "ai preliminary report generate" "reportId" "$report_id" || true
  require_value "ai preliminary report generate" "aiRecordId" "$report_ai_record_id" || true
  assert_equals "ai preliminary report generate" "status" "$report_status" "READY_FOR_REVIEW" || true

  request POST "/api/medical-tech/ai-preliminary-reports/$report_id/review" "{\"action\":\"ADOPT\",\"reviewComment\":\"AI report adopted after medical tech review\"}" "$medical_tech_token"
  assert_success "ai preliminary report review" "/api/medical-tech/ai-preliminary-reports/{id}/review" || true
  reviewed_report_status="$(json_value "$LAST_BODY_FILE" data.status)"
  assert_equals "ai preliminary report review" "status" "$reviewed_report_status" "ADOPTED" || true

  request POST "/api/medical-tech/tasks/$medical_task_id/image-analysis" "{\"extraInput\":{\"imageId\":\"img-$TS\",\"imageWidth\":1024,\"imageHeight\":768}}" "$medical_tech_token"
  assert_success "image analysis generate" "/api/medical-tech/tasks/{id}/image-analysis" || true
  analysis_id="$(json_value "$LAST_BODY_FILE" data.id)"
  analysis_ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
  overlay_json="$(json_value "$LAST_BODY_FILE" data.overlayJson)"
  analysis_status="$(json_value "$LAST_BODY_FILE" data.reviewStatus)"
  require_value "image analysis generate" "analysisId" "$analysis_id" || true
  require_value "image analysis generate" "aiRecordId" "$analysis_ai_record_id" || true
  assert_equals "image analysis generate" "reviewStatus" "$analysis_status" "READY_FOR_REVIEW" || true
  assert_contains "image analysis generate" "overlayJson" "$overlay_json" "checksum" || true
  assert_contains "image analysis generate" "overlayJson" "$overlay_json" "boxes" || true

  request POST "/api/medical-tech/image-analysis/$analysis_id/review" "{\"action\":\"MODIFY\",\"modifiedFindingText\":\"Medical tech reviewed finding: no obvious acute lesion\",\"reviewComment\":\"Overlay checked and accepted\",\"version\":0}" "$medical_tech_token"
  assert_success "image analysis review" "/api/medical-tech/image-analysis/{id}/review" || true
  analysis_review_status="$(json_value "$LAST_BODY_FILE" data.reviewStatus)"
  assert_equals "image analysis review" "reviewStatus" "$analysis_review_status" "MODIFIED_ADOPTED" || true

  request POST "/api/medical-tech/tasks/$medical_task_id/final-result" "{\"resultContent\":\"Chest CT: no obvious acute lesion. AI preliminary report and image overlay reviewed.\",\"conclusion\":\"No obvious acute abnormality\"}" "$medical_tech_token"
  assert_success "medical tech final result" "/api/medical-tech/tasks/{id}/final-result" || true
  final_result_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "medical tech final result" "finalResultId" "$final_result_id" || true

  request GET "/api/ai/records/$report_ai_record_id" "" "$doctor_token"
  assert_success "report ai record detail" "/api/ai/records/{id}" || true
  report_ai_scene="$(json_value "$LAST_BODY_FILE" data.scenario)"
  assert_equals "report ai record detail" "scenario" "$report_ai_scene" "EXAMINATION_REPORT_ASSIST" || true

  request GET "/api/ai/records/$analysis_ai_record_id" "" "$doctor_token"
  assert_success "image ai record detail" "/api/ai/records/{id}" || true
  image_ai_scene="$(json_value "$LAST_BODY_FILE" data.scenario)"
  assert_equals "image ai record detail" "scenario" "$image_ai_scene" "IMAGE_ANALYSIS" || true
}

init_log
run_acceptance

append
if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append "LIVE_STAGE_ASSERTION_PASS: medical-tech task, AI preliminary report, image overlay analysis, reviews and final result passed through API Gateway."
  echo "MEDICAL_TECH_AI_ACCEPTANCE_LOG=$LOG_FILE"
  exit 0
fi

append "LIVE_STAGE_ASSERTION_FAIL: $STEP_FAILURES required live assertion(s) failed."
echo "MEDICAL_TECH_AI_ACCEPTANCE_LOG=$LOG_FILE"
exit 1
