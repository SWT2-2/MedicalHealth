#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT_DIR/deliverables/acceptance}"
GATEWAY_URL="${GATEWAY_URL:-http://127.0.0.1:8080}"
MODE="${MODE:-live}"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/p0_acceptance_$TS.md"
STRICT_LIVE="${STRICT_LIVE:-1}"
CURL_TIMEOUT="${CURL_TIMEOUT:-30}"

PATIENT_PHONE="${PATIENT_PHONE:-13800000000}"
PATIENT_PASSWORD="${PATIENT_PASSWORD:-password}"
DOCTOR_USERNAME="${DOCTOR_USERNAME:-doctor_demo}"
DOCTOR_PASSWORD="${DOCTOR_PASSWORD:-password}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin_demo}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-password}"
EXAM_DOCTOR_USERNAME="${EXAM_DOCTOR_USERNAME:-exam_doctor_demo}"
EXAM_DOCTOR_PASSWORD="${EXAM_DOCTOR_PASSWORD:-password}"
TREATMENT_USERNAME="${TREATMENT_USERNAME:-treatment_demo}"
TREATMENT_PASSWORD="${TREATMENT_PASSWORD:-password}"
PHARMACY_USERNAME="${PHARMACY_USERNAME:-pharmacy_demo}"
PHARMACY_PASSWORD="${PHARMACY_PASSWORD:-password}"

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

mock_record() {
  local step="$1"
  local endpoint="$2"
  local result="$3"
  record "$step" "$endpoint" "MOCK_MATERIAL - $result"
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

json_first_id() {
  local file="$1"
  node - "$file" <<'NODE'
const fs = require('fs');
let out = '';
try {
  const body = JSON.parse(fs.readFileSync(process.argv[2], 'utf8') || '{}');
  const data = Array.isArray(body.data) ? body.data : [];
  if (data.length && data[0] && data[0].id !== undefined && data[0].id !== null) out = String(data[0].id);
} catch (_) {}
process.stdout.write(out);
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
  const rows = Array.isArray(body.data) ? body.data : [];
  const row = rows.find((item) => item && String(item[field]) === String(expected));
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
  local tmp
  tmp="$(mktemp)"
  local status
  local headers=(-H "Idempotency-Key: acceptance-$TS-$RANDOM")
  if [[ -n "$body" ]]; then
    status="$(curl -s -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      -H "Content-Type: application/json" \
      "${headers[@]}" \
      ${token:+-H "Authorization: Bearer $token"} \
      --max-time "$CURL_TIMEOUT" \
      --data "$body" || true)"
  else
    status="$(curl -s -o "$tmp" -w "%{http_code}" -X "$method" "$GATEWAY_URL$path" \
      "${headers[@]}" \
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
  record "$step" "$endpoint" "LIVE_ASSERT_FAIL HTTP_$status code=${code:-N/A} message=${message:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

require_value() {
  local step="$1"
  local name="$2"
  local value="$3"
  if [[ -n "$value" ]]; then
    append "- $step: captured $name=$value"
    return 0
  fi
  append "- $step: missing required $name"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

require_empty_value() {
  local step="$1"
  local name="$2"
  local value="$3"
  if [[ -z "$value" ]]; then
    append "- $step: $name is empty as expected"
    return 0
  fi
  append "- $step: expected empty $name but got $value"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

init_log() {
  {
    echo "# P0 Acceptance Transcript"
    echo
    echo "- generatedAt: $TS"
    echo "- gateway: $GATEWAY_URL"
    echo "- mode: $MODE"
    echo "- strictLive: $STRICT_LIVE"
    echo "- curlTimeoutSeconds: $CURL_TIMEOUT"
    echo
    echo "| Step | Endpoint | Result |"
    echo "|------|----------|--------|"
  } > "$LOG_FILE"
}

run_mock() {
  mock_record "health" "/actuator/health" "gateway unavailable or mock mode selected"
  mock_record "patient registration" "/api/patient/register" "new patient profile is created as UNBOUND and is not treated as a logged-in account"
  mock_record "patient login" "/api/patient/login" "seeded bound patient signs in; live mode must capture accessToken and patientId"
  mock_record "pre consultation" "/api/patient/pre-consultations -> /messages -> /triage" "AI mock returns respiratory triage and department recommendation"
  mock_record "registration and payment" "/api/registration/create -> /api/billing/charge-bills/{id}/pay" "registration bill is paid and queue ticket is created"
  mock_record "queue" "/api/registrations/queue/call-next -> /{ticketId}/accept" "doctor receives waiting patient"
  mock_record "doctor visit" "/api/outpatient/visit-cases/by-registration -> /initial-consultation -> /diagnoses -> /medical-orders/confirm" "diagnosis and medical orders are confirmed"
  mock_record "medical tech" "/api/medical-tech/tasks?taskType=EXAMINATION -> /sample-collect -> /accept -> /start -> /ai-preliminary-reports/generate -> /final-result" "exam or lab result is completed after AI preliminary report"
  mock_record "treatment" "/api/treatment/tasks?taskType=TREATMENT -> /accept -> /start -> /execution-records -> /complete" "treatment execution is recorded and closed"
  mock_record "prescription" "/api/prescriptions -> /ai-review -> /confirm" "AI review is bound before prescription confirmation"
  mock_record "billing governance" "/api/billing/refunds + /invoices + /settlements" "refund, invoice, and settlement boundaries are documented for cashier acceptance"
  mock_record "pharmacy" "/api/pharmacy/dispense-orders -> /prepare -> /dispense" "paid prescription is dispensed"
  mock_record "medical record archive" "/api/medical-records/drafts/generate -> /api/medical-records -> /api/case-archives/archive" "AI draft, formal record, and archive are completed"
  mock_record "notification websocket" "/ws/notifications + /api/notifications/pull" "WebSocket boundary documented, pull fallback available"
  mock_record "AI and RAG" "/api/ai/stream-sessions + /events + /api/ai/knowledge/rag/query" "SSE and RAG boundaries documented with mock fallback"
  mock_record "ops governance" "/api/ops/events/outbox + /inbox + /dead-letters" "event aggregation, replay, and skip boundaries are documented"
  append ""
  append "## Result"
  append ""
  append "MOCK_MATERIAL_GENERATED: this is an offline transcript, not a live E2E business assertion."
  echo "P0_ACCEPTANCE_LOG=$LOG_FILE"
}

run_live() {
  request GET /actuator/health
  if [[ "$LAST_STATUS" == "000" ]]; then
    record "health" "/actuator/health" "LIVE_ASSERT_FAIL HTTP_000 gateway unavailable"
    STEP_FAILURES=$((STEP_FAILURES + 1))
    return
  fi
  record "health" "/actuator/health" "LIVE_PROBE HTTP_$LAST_STATUS"

  local unique_phone="139${TS:4:10}"
  local unique_id="110101${TS:0:8}${TS:8:6}"
  request POST /api/patient/register "{\"realName\":\"Acceptance Patient $TS\",\"phone\":\"$unique_phone\",\"gender\":\"UNKNOWN\",\"birthDate\":\"1990-01-01\",\"idDocumentType\":\"ID_CARD\",\"idDocumentNo\":\"$unique_id\",\"address\":\"acceptance\",\"emergencyContactName\":\"Acceptance Contact\",\"emergencyContactPhone\":\"13900000000\"}"
  assert_success "patient registration" "/api/patient/register" || true
  local registered_status
  registered_status="$(json_value "$LAST_BODY_FILE" data.accountBindingStatus)"
  require_value "patient registration" "accountBindingStatus" "$registered_status" || true

  request POST /api/patient/login "{\"username\":\"$PATIENT_PHONE\",\"password\":\"$PATIENT_PASSWORD\"}"
  assert_success "patient login" "/api/patient/login" || true
  local patient_token patient_id
  patient_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  patient_id="$(json_value "$LAST_BODY_FILE" data.patientId)"
  require_value "patient login" "accessToken" "$patient_token" || true
  require_value "patient login" "patientId" "$patient_id" || true
  if [[ -z "$patient_token" ]]; then
    append ""
    append "## Live Stop"
    append ""
    append "Patient BFF login did not produce a token. Fix demo seed binding or set PATIENT_PHONE/PATIENT_PASSWORD to a bound patient before live E2E."
    return
  fi

  request POST /api/auth/login "{\"username\":\"$DOCTOR_USERNAME\",\"password\":\"$DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"DOCTOR\"}"
  assert_success "doctor login" "/api/auth/login" || true
  local doctor_token
  doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "doctor login" "accessToken" "$doctor_token" || true

  request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
  assert_success "admin login" "/api/auth/login" || true
  local admin_token
  admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "admin login" "accessToken" "$admin_token" || true

  request POST /api/auth/login "{\"username\":\"$EXAM_DOCTOR_USERNAME\",\"password\":\"$EXAM_DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"EXAM_DOCTOR\"}"
  assert_success "exam doctor login" "/api/auth/login" || true
  local exam_doctor_token
  exam_doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "exam doctor login" "accessToken" "$exam_doctor_token" || true

  request POST /api/auth/login "{\"username\":\"$TREATMENT_USERNAME\",\"password\":\"$TREATMENT_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"TREATMENT\"}"
  assert_success "treatment login" "/api/auth/login" || true
  local treatment_token
  treatment_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "treatment login" "accessToken" "$treatment_token" || true

  request POST /api/auth/login "{\"username\":\"$PHARMACY_USERNAME\",\"password\":\"$PHARMACY_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"PHARMACY\"}"
  assert_success "pharmacy login" "/api/auth/login" || true
  local pharmacy_token
  pharmacy_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "pharmacy login" "accessToken" "$pharmacy_token" || true

  request POST /api/patient/pre-consultations "{\"chiefComplaint\":\"cough and fever\",\"symptomDescription\":\"cough for two days with low fever\",\"medicalHistory\":\"none\",\"visitPurpose\":\"outpatient assessment\"}" "$patient_token"
  assert_success "pre consultation create" "/api/patient/pre-consultations" || true
  local session_id
  session_id="$(json_value "$LAST_BODY_FILE" data.sessionId)"
  require_value "pre consultation create" "sessionId" "$session_id" || true

  if [[ -n "$session_id" ]]; then
    request POST "/api/patient/pre-consultations/$session_id/messages" "{\"content\":\"Temperature 37.8C, sore throat, no chest pain\"}" "$patient_token"
    assert_success "pre consultation message" "/api/patient/pre-consultations/{id}/messages" || true
    request POST "/api/patient/pre-consultations/$session_id/triage" "{}" "$patient_token"
    assert_success "pre consultation triage" "/api/patient/pre-consultations/{id}/triage" || true
  fi

  request GET "/api/catalog/schedules/available" "" "$patient_token"
  assert_success "schedule lookup" "/api/catalog/schedules/available" || true
  local schedule_id department_id department_name doctor_profile_id doctor_staff_id doctor_name appointment_date time_slot registration_fee
  schedule_id="$(json_value "$LAST_BODY_FILE" data.0.scheduleId)"
  department_id="$(json_value "$LAST_BODY_FILE" data.0.departmentId)"
  department_name="$(json_value "$LAST_BODY_FILE" data.0.departmentName)"
  doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.0.doctorProfileId)"
  doctor_staff_id="$(json_value "$LAST_BODY_FILE" data.0.staffId)"
  doctor_name="$(json_value "$LAST_BODY_FILE" data.0.doctorName)"
  appointment_date="$(json_value "$LAST_BODY_FILE" data.0.scheduleDate)"
  time_slot="$(json_value "$LAST_BODY_FILE" data.0.timeSlot)"
  registration_fee="$(json_value "$LAST_BODY_FILE" data.0.registrationFee)"
  require_value "schedule lookup" "scheduleId" "$schedule_id" || true

  if [[ -n "$schedule_id" ]]; then
    request POST /api/registration/create "{\"preConsultationSessionId\":${session_id:-null},\"scheduleId\":$schedule_id,\"departmentId\":$department_id,\"departmentName\":\"$department_name\",\"doctorProfileId\":$doctor_profile_id,\"doctorStaffId\":${doctor_staff_id:-null},\"doctorName\":\"$doctor_name\",\"doctorTitle\":\"Acceptance Doctor\",\"appointmentDate\":\"$appointment_date\",\"timeSlot\":\"$time_slot\",\"registrationFee\":${registration_fee:-0}}" "$patient_token"
    assert_success "registration create" "/api/registration/create" || true
  fi
  local registration_id="" charge_bill_id="" queue_ticket_id=""
  registration_id="$(json_value "$LAST_BODY_FILE" data.id)"
  charge_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "registration create" "registrationId" "$registration_id" || true
  require_value "registration create" "chargeBillId" "$charge_bill_id" || true

  if [[ -n "$charge_bill_id" ]]; then
    request POST "/api/billing/charge-bills/$charge_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"p0-$TS\"}" "$patient_token"
    assert_success "registration payment" "/api/billing/charge-bills/{id}/pay" || true
  fi

  if [[ -n "$registration_id" ]]; then
    request GET /api/registration/list "" "$patient_token"
    assert_success "registration paid status" "/api/registration/list" || true
    queue_ticket_id="$(json_value "$LAST_BODY_FILE" data.0.queueTicketId)"
    require_value "registration paid status" "queueTicketId" "$queue_ticket_id" || true
  fi

  if [[ -n "$doctor_profile_id" ]]; then
    request POST "/api/registrations/queue/call-next?doctorProfileId=$doctor_profile_id&appointmentDate=$appointment_date" "" "$doctor_token"
    assert_success "queue call next" "/api/registrations/queue/call-next" || true
    queue_ticket_id="$(json_value "$LAST_BODY_FILE" data.id)"
  fi
  if [[ -n "$queue_ticket_id" ]]; then
    request POST "/api/registrations/queue/$queue_ticket_id/accept" "" "$doctor_token"
    assert_success "queue accept" "/api/registrations/queue/{ticketId}/accept" || true
  fi

  local visit_case_id
  if [[ -n "$registration_id" ]]; then
    request GET "/api/outpatient/visit-cases/by-registration?registrationId=$registration_id" "" "$doctor_token"
    assert_success "visit case lookup" "/api/outpatient/visit-cases/by-registration" || true
    visit_case_id="$(json_value "$LAST_BODY_FILE" data.id)"
    require_value "visit case lookup" "visitCaseId" "$visit_case_id" || true
  fi
  local examination_bill_id treatment_bill_id
  if [[ -n "${visit_case_id:-}" ]]; then
    request PUT "/api/outpatient/visit-cases/$visit_case_id/initial-consultation" "{\"chiefComplaint\":\"cough and fever\",\"presentIllness\":\"cough for two days with low fever\",\"physicalExam\":\"throat congestion\"}" "$doctor_token"
    assert_success "doctor initial consultation" "/api/outpatient/visit-cases/{id}/initial-consultation" || true
    request POST "/api/outpatient/visit-cases/$visit_case_id/diagnoses" "{\"diagnosisCode\":\"J06.900\",\"diagnosisName\":\"acute upper respiratory infection\",\"primaryDiagnosis\":true}" "$doctor_token"
    assert_success "doctor diagnosis" "/api/outpatient/visit-cases/{id}/diagnoses" || true
    request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"EXAMINATION\",\"itemId\":1,\"itemName\":\"Chest CT\",\"quantity\":1,\"instructions\":\"rule out lung infection\"}" "$doctor_token"
    assert_success "medical order examination" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
    examination_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
    require_value "medical order examination" "chargeBillId" "$examination_bill_id" || true
    if [[ -n "${examination_bill_id:-}" ]]; then
      request POST "/api/billing/charge-bills/$examination_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"exam-$TS\"}" "$patient_token"
      assert_success "medical order examination payment" "/api/billing/charge-bills/{id}/pay" || true
    fi
    request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"TREATMENT\",\"itemId\":3,\"itemName\":\"Nebulization\",\"quantity\":1,\"instructions\":\"execute as ordered\"}" "$doctor_token"
    assert_success "medical order treatment" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
    treatment_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
    require_value "medical order treatment" "chargeBillId" "$treatment_bill_id" || true
    if [[ -n "${treatment_bill_id:-}" ]]; then
      request POST "/api/billing/charge-bills/$treatment_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"treat-$TS\"}" "$patient_token"
      assert_success "medical order treatment payment" "/api/billing/charge-bills/{id}/pay" || true
    fi
  fi

  request GET "/api/medical-tech/tasks?taskType=EXAMINATION" "" "$exam_doctor_token"
  assert_success "medical tech task lookup" "/api/medical-tech/tasks?taskType=EXAMINATION" || true
  local medical_task_id
  medical_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "${examination_bill_id:-}")"
  if [[ -n "$medical_task_id" ]]; then
    request POST "/api/medical-tech/tasks/$medical_task_id/accept" "" "$exam_doctor_token"
    assert_success "medical tech accept" "/api/medical-tech/tasks/{id}/accept" || true
    request POST "/api/medical-tech/tasks/$medical_task_id/start" "" "$exam_doctor_token"
    assert_success "medical tech start" "/api/medical-tech/tasks/{id}/start" || true
    request POST "/api/medical-tech/tasks/$medical_task_id/ai-preliminary-reports/generate" "{\"forceDegraded\":true,\"extraInput\":{\"acceptance\":\"p0\"}}" "$exam_doctor_token"
    assert_success "medical tech AI preliminary" "/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate" || true
    request POST "/api/medical-tech/tasks/$medical_task_id/complete" "{\"executionSummary\":\"Acceptance examination completed\"}" "$exam_doctor_token"
    assert_success "medical tech complete" "/api/medical-tech/tasks/{id}/complete" || true
    request POST "/api/medical-tech/tasks/$medical_task_id/final-result" "{\"resultContent\":\"No obvious abnormality\",\"conclusion\":\"follow clinical assessment\"}" "$exam_doctor_token"
    assert_success "medical tech final result" "/api/medical-tech/tasks/{id}/final-result" || true
  else
    record "medical tech task lookup" "/api/medical-tech/tasks?taskType=EXAMINATION" "LIVE_ASSERT_FAIL no generated task found; outbox/payment event consumption prerequisite missing"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi

  request GET "/api/treatment/tasks?taskType=TREATMENT" "" "$treatment_token"
  assert_success "treatment task lookup" "/api/treatment/tasks?taskType=TREATMENT" || true
  local treatment_task_id
  treatment_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "${treatment_bill_id:-}")"
  if [[ -n "$treatment_task_id" ]]; then
    request POST "/api/treatment/tasks/$treatment_task_id/accept" "" "$treatment_token"
    assert_success "treatment accept" "/api/treatment/tasks/{id}/accept" || true
    request POST "/api/treatment/tasks/$treatment_task_id/start" "" "$treatment_token"
    assert_success "treatment start" "/api/treatment/tasks/{id}/start" || true
    request POST "/api/treatment/tasks/$treatment_task_id/execution-records" "{\"executionContent\":\"Nebulization executed\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "treatment execution record" "/api/treatment/tasks/{id}/execution-records" || true
    request POST "/api/treatment/tasks/$treatment_task_id/complete" "{\"executionSummary\":\"Nebulization completed\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "treatment complete" "/api/treatment/tasks/{id}/complete" || true
  else
    record "treatment task lookup" "/api/treatment/tasks?taskType=TREATMENT" "LIVE_ASSERT_FAIL no generated task found; order-payment event prerequisite missing"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi

  local prescription_id ai_review_id prescription_bill_id
  if [[ -n "${visit_case_id:-}" && -n "$patient_id" ]]; then
    request POST /api/prescriptions "{\"visitCaseId\":$visit_case_id,\"registrationId\":${registration_id:-null},\"patientId\":$patient_id,\"departmentId\":${department_id:-null},\"diagnosisSummary\":\"acute upper respiratory infection\",\"items\":[{\"drugId\":2,\"drugName\":\"Ibuprofen Tablet\",\"dosage\":\"0.2g\",\"usageMethod\":\"oral\",\"frequency\":\"three times daily\",\"durationDays\":3,\"quantity\":1,\"unitPrice\":12.00,\"remarks\":\"use when fever occurs\"}]}" "$doctor_token"
    assert_success "prescription create" "/api/prescriptions" || true
    prescription_id="$(json_value "$LAST_BODY_FILE" data.id)"
    require_value "prescription create" "prescriptionId" "$prescription_id" || true
  fi
  if [[ -n "${prescription_id:-}" ]]; then
    request POST "/api/prescriptions/$prescription_id/ai-review" "{\"riskLevel\":\"LOW\",\"medicationSuggestions\":\"take as instructed\",\"interactionWarnings\":\"no obvious interaction\",\"rawResult\":\"acceptance mock review\"}" "$doctor_token"
    assert_success "prescription AI review" "/api/prescriptions/{id}/ai-review" || true
    ai_review_id="$(json_value "$LAST_BODY_FILE" data.id)"
    require_value "prescription AI review" "aiReviewId" "$ai_review_id" || true
    request POST "/api/prescriptions/$prescription_id/confirm" "{\"aiReviewRecordId\":$ai_review_id}" "$doctor_token"
    assert_success "prescription confirm" "/api/prescriptions/{id}/confirm" || true
    prescription_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  fi
  if [[ -n "${prescription_bill_id:-}" ]]; then
    request POST "/api/billing/charge-bills/$prescription_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"rx-$TS\"}" "$patient_token"
    assert_success "prescription payment" "/api/billing/charge-bills/{id}/pay" || true
  fi

  request GET /api/pharmacy/dispense-orders "" "$pharmacy_token"
  assert_success "pharmacy order lookup" "/api/pharmacy/dispense-orders" || true
  local dispense_order_id
  dispense_order_id="$(json_find_id "$LAST_BODY_FILE" prescriptionId "${prescription_id:-}")"
  if [[ -n "$dispense_order_id" ]]; then
    request POST "/api/pharmacy/dispense-orders/$dispense_order_id/prepare" "{\"remarks\":\"acceptance prepare\"}" "$pharmacy_token"
    assert_success "pharmacy prepare" "/api/pharmacy/dispense-orders/{id}/prepare" || true
    request POST "/api/pharmacy/dispense-orders/$dispense_order_id/dispense" "{\"remarks\":\"acceptance dispense\"}" "$pharmacy_token"
    assert_success "pharmacy dispense" "/api/pharmacy/dispense-orders/{id}/dispense" || true
  else
    record "pharmacy order lookup" "/api/pharmacy/dispense-orders" "LIVE_ASSERT_FAIL no dispense order found; PrescriptionPaidEvent consumption prerequisite missing"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi

  if [[ -n "${visit_case_id:-}" && -n "$patient_id" ]]; then
    local record_content
    record_content="\"content\":{\"chiefComplaint\":\"cough and fever\",\"presentIllness\":\"cough for two days with low fever\",\"pastHistory\":\"denied\",\"physicalExam\":\"throat congestion\",\"auxiliaryExamSummary\":\"Chest CT shows no obvious abnormality\",\"treatmentSummary\":\"treatment and dispensing completed\",\"diagnosis\":\"acute upper respiratory infection\",\"treatmentAdvice\":\"drink water and return if symptoms worsen\"}"
    request POST /api/medical-records/drafts/generate "{\"visitCaseId\":$visit_case_id,\"patientId\":$patient_id,\"doctorStaffId\":${doctor_staff_id:-null},\"departmentId\":${department_id:-null},\"ragHit\":true,\"aiDegraded\":true,$record_content}" "$doctor_token"
    assert_success "medical record AI draft" "/api/medical-records/drafts/generate" || true
    local draft_id record_id
    draft_id="$(json_value "$LAST_BODY_FILE" data.id)"
    request POST /api/medical-records "{\"draftId\":${draft_id:-null},\"visitCaseId\":$visit_case_id,\"patientId\":$patient_id,\"doctorStaffId\":${doctor_staff_id:-null},\"departmentId\":${department_id:-null},$record_content}" "$doctor_token"
    assert_success "medical record save" "/api/medical-records" || true
    record_id="$(json_value "$LAST_BODY_FILE" data.id)"
    require_value "medical record save" "recordId" "$record_id" || true
    request POST "/api/case-archives/check?visitCaseId=$visit_case_id" "{\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"notificationFailed\":false,\"aiDegraded\":true,\"ragMissed\":false}" "$doctor_token"
    assert_success "case archive readiness check" "/api/case-archives/check" || true
    local blocking_code
    blocking_code="$(json_value "$LAST_BODY_FILE" data.blocking.0.code)"
    require_empty_value "case archive readiness check" "blocking[0].code" "$blocking_code" || true
    request POST /api/case-archives/archive "{\"visitCaseId\":$visit_case_id,\"checklist\":{\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"notificationFailed\":false,\"aiDegraded\":true,\"ragMissed\":false}}" "$doctor_token"
    assert_success "case archive" "/api/case-archives/archive" || true
  fi

  request GET /api/notifications/pull "" "$patient_token"
  assert_success "notification pull fallback" "/api/notifications/pull" || true
  local notification_cursor
  notification_cursor="$(json_value "$LAST_BODY_FILE" data.nextCursor)"
  require_value "notification pull fallback" "nextCursor" "$notification_cursor" || true
  request POST /api/ai/stream-sessions "{\"scenario\":\"MEDICAL_RECORD_DRAFT\",\"businessType\":\"VISIT_CASE\",\"businessId\":\"${visit_case_id:-p0}\",\"patientId\":${patient_id:-null},\"operatorStaffId\":${doctor_staff_id:-null},\"input\":{\"chiefComplaint\":\"cough and fever\"}}" "$doctor_token"
  assert_success "AI stream session" "/api/ai/stream-sessions" || true
  local stream_no
  stream_no="$(json_value "$LAST_BODY_FILE" data.streamSessionNo)"
  if [[ -n "$stream_no" ]]; then
    request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"chief complaint: cough. \",\"finalChunk\":false}" "$doctor_token"
    assert_success "AI stream chunk" "/api/ai/stream-sessions/{sessionNo}/chunks" || true
    request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"final diagnosis draft.\",\"finalChunk\":true}" "$doctor_token"
    assert_success "AI stream final chunk" "/api/ai/stream-sessions/{sessionNo}/chunks" || true
    local ai_final
    ai_final="$(json_value "$LAST_BODY_FILE" data.finalResult)"
    require_value "AI stream final chunk" "finalResult" "$ai_final" || true
    request GET "/api/ai/stream-sessions/$stream_no/events" "" "$doctor_token"
    record "AI SSE events" "/api/ai/stream-sessions/{sessionNo}/events" "LIVE_PROBE HTTP_$LAST_STATUS"
  fi

  if [[ -n "${admin_token:-}" ]]; then
    request GET /api/ops/events/outbox "" "$admin_token"
    assert_success "ops outbox aggregate" "/api/ops/events/outbox" || true
    request GET /api/ops/events/inbox "" "$admin_token"
    assert_success "ops inbox aggregate" "/api/ops/events/inbox" || true
    request GET /api/ops/events/dead-letters "" "$admin_token"
    assert_success "ops dead-letter aggregate" "/api/ops/events/dead-letters" || true
  fi
}

init_log

if [[ "$MODE" == "mock" ]]; then
  run_mock
  exit 0
fi

if [[ "$MODE" == "auto" ]]; then
  append ""
  append "MODE=auto is deprecated for acceptance pass/fail. Running strict live; use MODE=mock explicitly for offline material."
fi

run_live

append ""
append "## Result"
append ""
if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append "LIVE_E2E_ASSERTION_PASS: all P0 steps returned successful business assertions."
  echo "P0_ACCEPTANCE_LOG=$LOG_FILE"
  exit 0
fi

append "LIVE_E2E_ASSERTION_FAIL: $STEP_FAILURES required live assertion(s) failed. This is not an acceptance pass."
echo "P0_ACCEPTANCE_LOG=$LOG_FILE"
if [[ "$STRICT_LIVE" == "1" ]]; then
  exit 1
fi
