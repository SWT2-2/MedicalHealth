#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
MEDICAL_RECORD_INTERNAL_URL="${MEDICAL_RECORD_INTERNAL_URL:-$(acceptance_local_service_url "${MEDICAL_RECORD_SERVICE_PORT:-8111}")}"
STAGE="${STAGE:-${1:-core-rx-pharmacy}}"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/staged_${STAGE//[^A-Za-z0-9_-]/_}_$TS.md"
STRICT_LIVE="${STRICT_LIVE:-1}"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"
STATE_FILE="${STATE_FILE:-/tmp/cloudclinic-staged-record-ai-state.env}"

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
  const row = data.find(item => item && String(item[field]) === expected);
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
  local tmp
  tmp="$(mktemp)"
  local status
  local headers=(-H "Idempotency-Key: staged-$STAGE-$TS-$RANDOM")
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
  local body
  body="$(tr '\n' ' ' < "$LAST_BODY_FILE" | cut -c 1-320)"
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

save_record_ai_state() {
  {
    for name in patient_id session_id schedule_id department_id \
      department_name doctor_profile_id doctor_staff_id doctor_name appointment_date time_slot registration_fee \
      registration_id registration_bill_id queue_ticket_id visit_case_id archive_examination_bill_id \
      archive_medical_task_id archive_treatment_bill_id archive_treatment_task_id archive_prescription_id \
      archive_ai_review_id archive_prescription_bill_id archive_dispense_order_id; do
      printf '%s=%q\n' "$name" "${!name:-}"
    done
  } > "$STATE_FILE"
  append "- record-ai state: saved $STATE_FILE"
}

load_record_ai_state() {
  if [[ ! -f "$STATE_FILE" ]]; then
    append "- record-ai state: missing $STATE_FILE"
    return 1
  fi
  # shellcheck disable=SC1090
  source "$STATE_FILE"
  append "- record-ai state: loaded $STATE_FILE"
  require_value "record-ai state" "visitCaseId" "${visit_case_id:-}" || true
  require_value "record-ai state" "patientId" "${patient_id:-}" || true
  login_existing_accounts
  return 0
}

wait_for_success() {
  local step="$1"
  local endpoint="$2"
  local attempts="${3:-12}"
  shift 3
  local i
  for ((i = 1; i <= attempts; i++)); do
    request "$@"
    if [[ "$LAST_STATUS" =~ ^2 && "$(json_value "$LAST_BODY_FILE" code)" == "SUCCESS" ]]; then
      record "$step" "$endpoint" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS code=SUCCESS attempt=$i"
      return 0
    fi
    sleep 2
  done
  assert_success "$step" "$endpoint" || true
  return 1
}

wait_for_endpoint() {
  local step="$1"
  local endpoint="$2"
  local attempts="${3:-20}"
  local token="${4:-}"
  local i
  for ((i = 1; i <= attempts; i++)); do
    request GET "$endpoint" "" "$token"
    if [[ "$LAST_STATUS" =~ ^2 ]]; then
      record "$step" "$endpoint" "LIVE_PROBE HTTP_$LAST_STATUS attempt=$i"
      return 0
    fi
    sleep 2
  done
  record "$step" "$endpoint" "LIVE_ASSERT_FAIL HTTP_$LAST_STATUS service not ready"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

service_token() {
  local caller="$1"
  local audience="$2"
  local scope="$3"
  local trace_id="$4"
  node - "$caller" "$audience" "$scope" "$trace_id" <<'NODE'
const crypto = require('crypto');
const [caller, audience, scope, traceId] = process.argv.slice(2);
const secret = process.env.SERVICE_TOKEN_SECRET || process.env.CLOUDCLINIC_SERVICE_TOKEN_SECRET || 'cloudclinic-service-token-secret-must-be-at-least-32-bytes';
function b64(value) {
  return Buffer.from(JSON.stringify(value)).toString('base64url');
}
const now = Math.floor(Date.now() / 1000);
const unsigned = `${b64({ alg: 'HS256', typ: 'JWT' })}.${b64({
  iss: 'cloudclinic-service',
  sub: caller,
  aud: [audience],
  scope,
  traceId,
  tenant: 'default',
  iat: now,
  exp: now + 300
})}`;
const signature = crypto.createHmac('sha256', secret).update(unsigned).digest('base64url');
process.stdout.write(`${unsigned}.${signature}`);
NODE
}

sync_archive_readiness_for_record_ai() {
  if [[ -z "${visit_case_id:-}" ]]; then
    record "archive readiness replay" "internal medical-record archive-readiness" "LIVE_SKIP missing visitCaseId"
    return 0
  fi
  local trace_id="staged-archive-readiness-$STAGE-$TS"
  local token body tmp status
  token="$(service_token "staged-acceptance" "medical-record-service" "medical-record.archive-readiness.write" "$trace_id")"
  body="{\"visitCaseId\":$visit_case_id,\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"sourceSnapshot\":{\"source\":\"staged_acceptance_replay\",\"reason\":\"medical-record service started after prerequisite services completed\",\"stage\":\"$STAGE\",\"generatedAt\":\"$TS\"}}"
  tmp="$(mktemp)"
  status="$(curl -s -o "$tmp" -w "%{http_code}" -X POST \
    "$MEDICAL_RECORD_INTERNAL_URL/api/internal/medical-record/archive-readiness" \
    -H "Authorization: Bearer $token" \
    -H "X-Trace-Id: $trace_id" \
    -H "Content-Type: application/json" \
    --max-time "$CURL_TIMEOUT" \
    --data "$body" || true)"
  LAST_STATUS="$status"
  LAST_BODY_FILE="$tmp"
  assert_success "archive readiness replay" "internal medical-record archive-readiness" || true
}

init_log() {
  {
    echo "# Staged Acceptance Transcript"
    echo
    echo "- generatedAt: $TS"
    echo "- stage: $STAGE"
    echo "- gateway: $GATEWAY_URL"
    echo "- strictLive: $STRICT_LIVE"
    echo "- curlTimeoutSeconds: $CURL_TIMEOUT"
    echo
    echo "| Step | Endpoint | Result |"
    echo "|------|----------|--------|"
  } > "$LOG_FILE"
}

login_all() {
  request GET /actuator/health
  if [[ "$LAST_STATUS" == "000" ]]; then
    record "health" "/actuator/health" "LIVE_ASSERT_FAIL HTTP_000 gateway unavailable"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  else
    record "health" "/actuator/health" "LIVE_PROBE HTTP_$LAST_STATUS"
  fi

  local unique_phone="137${TS:4:10}"
  local unique_id="staged-$TS-$RANDOM"
  request POST /api/patient/register "{\"realName\":\"Staged Patient $TS\",\"phone\":\"$unique_phone\",\"gender\":\"UNKNOWN\",\"password\":\"$PATIENT_PASSWORD\",\"birthDate\":\"1990-01-01\",\"idDocumentType\":\"ID_CARD\",\"idDocumentNo\":\"$unique_id\",\"address\":\"acceptance\",\"emergencyContactName\":\"Acceptance Contact\",\"emergencyContactPhone\":\"13900000000\"}"
  assert_success "patient registration" "/api/patient/register" || true
  require_value "patient registration" "accountBindingStatus" "$(json_value "$LAST_BODY_FILE" data.accountBindingStatus)" || true

  request POST /api/patient/login "{\"username\":\"$unique_phone\",\"password\":\"$PATIENT_PASSWORD\"}"
  assert_success "patient login" "/api/patient/login" || true
  patient_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  patient_id="$(json_value "$LAST_BODY_FILE" data.patientId)"
  require_value "patient login" "accessToken" "$patient_token" || true
  require_value "patient login" "patientId" "$patient_id" || true

  request POST /api/auth/login "{\"username\":\"$DOCTOR_USERNAME\",\"password\":\"$DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"DOCTOR\"}"
  assert_success "doctor login" "/api/auth/login" || true
  doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "doctor login" "accessToken" "$doctor_token" || true

  request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
  assert_success "admin login" "/api/auth/login" || true
  admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "admin login" "accessToken" "$admin_token" || true

  request POST /api/auth/login "{\"username\":\"$EXAM_DOCTOR_USERNAME\",\"password\":\"$EXAM_DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"EXAM_DOCTOR\"}"
  assert_success "exam doctor login" "/api/auth/login" || true
  exam_doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "exam doctor login" "accessToken" "$exam_doctor_token" || true

  request POST /api/auth/login "{\"username\":\"$TREATMENT_USERNAME\",\"password\":\"$TREATMENT_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"TREATMENT\"}"
  assert_success "treatment login" "/api/auth/login" || true
  treatment_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "treatment login" "accessToken" "$treatment_token" || true

  request POST /api/auth/login "{\"username\":\"$PHARMACY_USERNAME\",\"password\":\"$PHARMACY_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"PHARMACY\"}"
  assert_success "pharmacy login" "/api/auth/login" || true
  pharmacy_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "pharmacy login" "accessToken" "$pharmacy_token" || true
}

login_existing_accounts() {
  request POST /api/patient/login "{\"username\":\"$PATIENT_PHONE\",\"password\":\"$PATIENT_PASSWORD\"}"
  assert_success "patient login refresh" "/api/patient/login" || true
  patient_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  local refreshed_patient_id
  refreshed_patient_id="$(json_value "$LAST_BODY_FILE" data.patientId)"
  if [[ -n "$refreshed_patient_id" ]]; then
    patient_id="$refreshed_patient_id"
  fi
  require_value "patient login refresh" "accessToken" "$patient_token" || true

  request POST /api/auth/login "{\"username\":\"$DOCTOR_USERNAME\",\"password\":\"$DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"DOCTOR\"}"
  assert_success "doctor login refresh" "/api/auth/login" || true
  doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "doctor login refresh" "accessToken" "$doctor_token" || true

  request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
  assert_success "admin login refresh" "/api/auth/login" || true
  admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "admin login refresh" "accessToken" "$admin_token" || true

  request POST /api/auth/login "{\"username\":\"$EXAM_DOCTOR_USERNAME\",\"password\":\"$EXAM_DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"EXAM_DOCTOR\"}"
  assert_success "exam doctor login refresh" "/api/auth/login" || true
  exam_doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "exam doctor login refresh" "accessToken" "$exam_doctor_token" || true

  request POST /api/auth/login "{\"username\":\"$TREATMENT_USERNAME\",\"password\":\"$TREATMENT_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"TREATMENT\"}"
  assert_success "treatment login refresh" "/api/auth/login" || true
  treatment_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "treatment login refresh" "accessToken" "$treatment_token" || true

  request POST /api/auth/login "{\"username\":\"$PHARMACY_USERNAME\",\"password\":\"$PHARMACY_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"PHARMACY\"}"
  assert_success "pharmacy login refresh" "/api/auth/login" || true
  pharmacy_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_value "pharmacy login refresh" "accessToken" "$pharmacy_token" || true
}

create_visit_context() {
  request POST /api/patient/pre-consultations "{\"chiefComplaint\":\"cough and fever\",\"symptomDescription\":\"cough for two days with low fever\",\"medicalHistory\":\"none\",\"visitPurpose\":\"outpatient assessment\"}" "$patient_token"
  assert_success "pre consultation create" "/api/patient/pre-consultations" || true
  session_id="$(json_value "$LAST_BODY_FILE" data.sessionId)"
  require_value "pre consultation create" "sessionId" "$session_id" || true

  request POST "/api/patient/pre-consultations/$session_id/messages" "{\"content\":\"Temperature 37.8C, sore throat, no chest pain\"}" "$patient_token"
  assert_success "pre consultation message" "/api/patient/pre-consultations/{id}/messages" || true
  request POST "/api/patient/pre-consultations/$session_id/triage" "{}" "$patient_token"
  assert_success "pre consultation triage" "/api/patient/pre-consultations/{id}/triage" || true

  local demo_schedule_date
  demo_schedule_date="$(date -u -d "+$((10#${TS:12:2} + 20)) day" +%F)"
  request POST /api/catalog/schedules "{\"doctorProfileId\":1,\"departmentId\":1,\"scheduleDate\":\"$demo_schedule_date\",\"timeSlot\":\"MORNING\",\"totalQuota\":20,\"remainingQuota\":20,\"registrationFee\":25.00,\"status\":\"OPEN\"}" "$admin_token"
  if [[ "$(json_value "$LAST_BODY_FILE" code)" == "SUCCESS" ]]; then
    record "schedule create for doctor" "/api/catalog/schedules" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS code=SUCCESS"
  else
    record "schedule create for doctor" "/api/catalog/schedules" "LIVE_SKIP create unavailable; fallback to filtered available schedule"
  fi

  if [[ "$(json_value "$LAST_BODY_FILE" code)" == "SUCCESS" ]]; then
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
    request GET "/api/catalog/schedules/available?doctorProfileId=1" "" "$patient_token"
    assert_success "schedule lookup" "/api/catalog/schedules/available?doctorProfileId=1" || true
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
  require_value "schedule lookup" "scheduleId" "$schedule_id" || true

  request POST /api/registration/create "{\"preConsultationSessionId\":$session_id,\"scheduleId\":$schedule_id,\"departmentId\":$department_id,\"departmentName\":\"$department_name\",\"doctorProfileId\":$doctor_profile_id,\"doctorStaffId\":${doctor_staff_id:-null},\"doctorName\":\"$doctor_name\",\"doctorTitle\":\"Acceptance Doctor\",\"appointmentDate\":\"$appointment_date\",\"timeSlot\":\"$time_slot\",\"registrationFee\":${registration_fee:-0}}" "$patient_token"
  assert_success "registration create" "/api/registration/create" || true
  registration_id="$(json_value "$LAST_BODY_FILE" data.id)"
  registration_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "registration create" "registrationId" "$registration_id" || true
  require_value "registration create" "chargeBillId" "$registration_bill_id" || true

  request POST "/api/billing/charge-bills/$registration_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"reg-$STAGE-$TS\"}" "$patient_token"
  assert_success "registration payment" "/api/billing/charge-bills/{id}/pay" || true

  request GET /api/registration/list "" "$patient_token"
  assert_success "registration paid status" "/api/registration/list" || true
  queue_ticket_id="$(json_value "$LAST_BODY_FILE" data.0.queueTicketId)"
  require_value "registration paid status" "queueTicketId" "$queue_ticket_id" || true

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

run_core_rx_pharmacy() {
  login_all
  create_visit_context

  request POST /api/prescriptions "{\"visitCaseId\":$visit_case_id,\"registrationId\":$registration_id,\"patientId\":$patient_id,\"departmentId\":$department_id,\"diagnosisSummary\":\"acute upper respiratory infection\",\"items\":[{\"drugId\":2,\"drugName\":\"Ibuprofen Tablet\",\"dosage\":\"0.2g\",\"usageMethod\":\"oral\",\"frequency\":\"three times daily\",\"durationDays\":3,\"quantity\":1,\"unitPrice\":12.00,\"remarks\":\"use when fever occurs\"}]}" "$doctor_token"
  assert_success "prescription create" "/api/prescriptions" || true
  prescription_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "prescription create" "prescriptionId" "$prescription_id" || true

  request POST "/api/prescriptions/$prescription_id/ai-review" "{\"riskLevel\":\"LOW\",\"medicationSuggestions\":\"take as instructed\",\"interactionWarnings\":\"no obvious interaction\",\"rawResult\":\"acceptance review context\"}" "$doctor_token"
  assert_success "prescription AI review" "/api/prescriptions/{id}/ai-review" || true
  ai_review_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "prescription AI review" "aiReviewId" "$ai_review_id" || true

  request POST "/api/prescriptions/$prescription_id/confirm" "{\"aiReviewRecordId\":$ai_review_id}" "$doctor_token"
  assert_success "prescription confirm" "/api/prescriptions/{id}/confirm" || true
  prescription_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "prescription confirm" "chargeBillId" "$prescription_bill_id" || true

  request POST "/api/billing/charge-bills/$prescription_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"rx-$TS\"}" "$patient_token"
  assert_success "prescription payment" "/api/billing/charge-bills/{id}/pay" || true

  wait_for_success "pharmacy order lookup" "/api/pharmacy/dispense-orders" 10 GET /api/pharmacy/dispense-orders "" "$pharmacy_token" || true
  dispense_order_id="$(json_find_id "$LAST_BODY_FILE" prescriptionId "$prescription_id")"
  require_value "pharmacy order lookup" "dispenseOrderIdForPrescription" "$dispense_order_id" || true
  if [[ -n "${dispense_order_id:-}" ]]; then
    request POST "/api/pharmacy/dispense-orders/$dispense_order_id/prepare" "{\"remarks\":\"acceptance prepare\"}" "$pharmacy_token"
    assert_success "pharmacy prepare" "/api/pharmacy/dispense-orders/{id}/prepare" || true
    request POST "/api/pharmacy/dispense-orders/$dispense_order_id/dispense" "{\"remarks\":\"acceptance dispense\"}" "$pharmacy_token"
    assert_success "pharmacy dispense" "/api/pharmacy/dispense-orders/{id}/dispense" || true
  fi
}

run_medtech_treatment() {
  login_all
  create_visit_context

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"EXAMINATION\",\"itemId\":1,\"itemName\":\"Chest CT\",\"quantity\":1,\"instructions\":\"rule out lung infection\"}" "$doctor_token"
  assert_success "medical order examination" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  examination_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "medical order examination" "chargeBillId" "$examination_bill_id" || true
  request POST "/api/billing/charge-bills/$examination_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"exam-$TS\"}" "$patient_token"
  assert_success "medical order examination payment" "/api/billing/charge-bills/{id}/pay" || true

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"TREATMENT\",\"itemId\":3,\"itemName\":\"Nebulization\",\"quantity\":1,\"instructions\":\"execute as ordered\"}" "$doctor_token"
  assert_success "medical order treatment" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  treatment_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "medical order treatment" "chargeBillId" "$treatment_bill_id" || true
  request POST "/api/billing/charge-bills/$treatment_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"treat-$TS\"}" "$patient_token"
  assert_success "medical order treatment payment" "/api/billing/charge-bills/{id}/pay" || true

  wait_for_success "medical tech task lookup" "/api/medical-tech/tasks?taskType=EXAMINATION" 10 GET "/api/medical-tech/tasks?taskType=EXAMINATION" "" "$exam_doctor_token" || true
  medical_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$examination_bill_id")"
  require_value "medical tech task lookup" "medicalTaskIdForChargeBill" "$medical_task_id" || true
  if [[ -n "${medical_task_id:-}" ]]; then
    request POST "/api/medical-tech/tasks/$medical_task_id/accept" "" "$exam_doctor_token"
    assert_success "medical tech accept" "/api/medical-tech/tasks/{id}/accept" || true
    request POST "/api/medical-tech/tasks/$medical_task_id/start" "" "$exam_doctor_token"
    assert_success "medical tech start" "/api/medical-tech/tasks/{id}/start" || true
    request POST "/api/medical-tech/tasks/$medical_task_id/complete" "{\"executionSummary\":\"Acceptance examination completed\"}" "$exam_doctor_token"
    assert_success "medical tech complete" "/api/medical-tech/tasks/{id}/complete" || true
    request POST "/api/medical-tech/tasks/$medical_task_id/final-result" "{\"resultContent\":\"No obvious abnormality\",\"conclusion\":\"follow clinical assessment\"}" "$exam_doctor_token"
    assert_success "medical tech final result" "/api/medical-tech/tasks/{id}/final-result" || true
  fi

  wait_for_success "treatment task lookup" "/api/treatment/tasks?taskType=TREATMENT" 10 GET "/api/treatment/tasks?taskType=TREATMENT" "" "$treatment_token" || true
  treatment_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$treatment_bill_id")"
  require_value "treatment task lookup" "treatmentTaskIdForChargeBill" "$treatment_task_id" || true
  if [[ -n "${treatment_task_id:-}" ]]; then
    request POST "/api/treatment/tasks/$treatment_task_id/accept" "" "$treatment_token"
    assert_success "treatment accept" "/api/treatment/tasks/{id}/accept" || true
    request POST "/api/treatment/tasks/$treatment_task_id/start" "" "$treatment_token"
    assert_success "treatment start" "/api/treatment/tasks/{id}/start" || true
    request POST "/api/treatment/tasks/$treatment_task_id/execution-records" "{\"executionContent\":\"Nebulization executed\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "treatment execution record" "/api/treatment/tasks/{id}/execution-records" || true
    request POST "/api/treatment/tasks/$treatment_task_id/complete" "{\"executionSummary\":\"Nebulization completed\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "treatment complete" "/api/treatment/tasks/{id}/complete" || true
  fi
}

record_content_json() {
  printf '"content":{"chiefComplaint":"cough and fever","presentIllness":"cough for two days with low fever","pastHistory":"denied","physicalExam":"throat congestion","auxiliaryExamSummary":"Chest CT shows no obvious abnormality","treatmentSummary":"treatment and dispensing completed","diagnosis":"acute upper respiratory infection","treatmentAdvice":"drink water and return if symptoms worsen"}'
}

run_record_ai_clinical_prereq() {
  login_all
  create_visit_context

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"EXAMINATION\",\"itemId\":1,\"itemName\":\"Chest CT\",\"quantity\":1,\"instructions\":\"archive prerequisite examination\"}" "$doctor_token"
  assert_success "archive prerequisite examination order" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  archive_examination_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "archive prerequisite examination order" "chargeBillId" "$archive_examination_bill_id" || true
  request POST "/api/billing/charge-bills/$archive_examination_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"archive-exam-$TS\"}" "$patient_token"
  assert_success "archive prerequisite examination payment" "/api/billing/charge-bills/{id}/pay" || true

  wait_for_success "archive prerequisite medical tech task lookup" "/api/medical-tech/tasks?taskType=EXAMINATION" 10 GET "/api/medical-tech/tasks?taskType=EXAMINATION" "" "$exam_doctor_token" || true
  archive_medical_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$archive_examination_bill_id")"
  require_value "archive prerequisite medical tech task lookup" "medicalTaskIdForChargeBill" "$archive_medical_task_id" || true
  if [[ -n "${archive_medical_task_id:-}" ]]; then
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/accept" "" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech accept" "/api/medical-tech/tasks/{id}/accept" || true
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/start" "" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech start" "/api/medical-tech/tasks/{id}/start" || true
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/complete" "{\"executionSummary\":\"Archive prerequisite examination completed\"}" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech complete" "/api/medical-tech/tasks/{id}/complete" || true
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/final-result" "{\"resultContent\":\"No obvious abnormality\",\"conclusion\":\"archive prerequisite result confirmed\"}" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech final result" "/api/medical-tech/tasks/{id}/final-result" || true
  fi

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"TREATMENT\",\"itemId\":3,\"itemName\":\"Nebulization\",\"quantity\":1,\"instructions\":\"archive prerequisite treatment\"}" "$doctor_token"
  assert_success "archive prerequisite treatment order" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  archive_treatment_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "archive prerequisite treatment order" "chargeBillId" "$archive_treatment_bill_id" || true
  request POST "/api/billing/charge-bills/$archive_treatment_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"archive-treat-$TS\"}" "$patient_token"
  assert_success "archive prerequisite treatment payment" "/api/billing/charge-bills/{id}/pay" || true

  wait_for_success "archive prerequisite treatment task lookup" "/api/treatment/tasks?taskType=TREATMENT" 10 GET "/api/treatment/tasks?taskType=TREATMENT" "" "$treatment_token" || true
  archive_treatment_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$archive_treatment_bill_id")"
  require_value "archive prerequisite treatment task lookup" "treatmentTaskIdForChargeBill" "$archive_treatment_task_id" || true
  if [[ -n "${archive_treatment_task_id:-}" ]]; then
    request POST "/api/treatment/tasks/$archive_treatment_task_id/accept" "" "$treatment_token"
    assert_success "archive prerequisite treatment accept" "/api/treatment/tasks/{id}/accept" || true
    request POST "/api/treatment/tasks/$archive_treatment_task_id/start" "" "$treatment_token"
    assert_success "archive prerequisite treatment start" "/api/treatment/tasks/{id}/start" || true
    request POST "/api/treatment/tasks/$archive_treatment_task_id/execution-records" "{\"executionContent\":\"Nebulization executed for archive prerequisite\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "archive prerequisite treatment execution record" "/api/treatment/tasks/{id}/execution-records" || true
    request POST "/api/treatment/tasks/$archive_treatment_task_id/complete" "{\"executionSummary\":\"Nebulization completed for archive prerequisite\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "archive prerequisite treatment complete" "/api/treatment/tasks/{id}/complete" || true
  fi
  save_record_ai_state
}

run_record_ai_clinical_finish() {
  wait_for_success "archive prerequisite medical tech task lookup" "/api/medical-tech/tasks?taskType=EXAMINATION" 10 GET "/api/medical-tech/tasks?taskType=EXAMINATION" "" "$exam_doctor_token" || true
  archive_medical_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$archive_examination_bill_id")"
  require_value "archive prerequisite medical tech task lookup" "medicalTaskIdForChargeBill" "$archive_medical_task_id" || true
  if [[ -n "${archive_medical_task_id:-}" ]]; then
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/accept" "" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech accept" "/api/medical-tech/tasks/{id}/accept" || true
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/start" "" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech start" "/api/medical-tech/tasks/{id}/start" || true
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/complete" "{\"executionSummary\":\"Archive prerequisite examination completed\"}" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech complete" "/api/medical-tech/tasks/{id}/complete" || true
    request POST "/api/medical-tech/tasks/$archive_medical_task_id/final-result" "{\"resultContent\":\"No obvious abnormality\",\"conclusion\":\"archive prerequisite result confirmed\"}" "$exam_doctor_token"
    assert_success "archive prerequisite medical tech final result" "/api/medical-tech/tasks/{id}/final-result" || true
  fi

  wait_for_success "archive prerequisite treatment task lookup" "/api/treatment/tasks?taskType=TREATMENT" 10 GET "/api/treatment/tasks?taskType=TREATMENT" "" "$treatment_token" || true
  archive_treatment_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$archive_treatment_bill_id")"
  require_value "archive prerequisite treatment task lookup" "treatmentTaskIdForChargeBill" "$archive_treatment_task_id" || true
  if [[ -n "${archive_treatment_task_id:-}" ]]; then
    request POST "/api/treatment/tasks/$archive_treatment_task_id/accept" "" "$treatment_token"
    assert_success "archive prerequisite treatment accept" "/api/treatment/tasks/{id}/accept" || true
    request POST "/api/treatment/tasks/$archive_treatment_task_id/start" "" "$treatment_token"
    assert_success "archive prerequisite treatment start" "/api/treatment/tasks/{id}/start" || true
    request POST "/api/treatment/tasks/$archive_treatment_task_id/execution-records" "{\"executionContent\":\"Nebulization executed for archive prerequisite\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "archive prerequisite treatment execution record" "/api/treatment/tasks/{id}/execution-records" || true
    request POST "/api/treatment/tasks/$archive_treatment_task_id/complete" "{\"executionSummary\":\"Nebulization completed for archive prerequisite\",\"materialsUsed\":\"single-use nebulizer\"}" "$treatment_token"
    assert_success "archive prerequisite treatment complete" "/api/treatment/tasks/{id}/complete" || true
  fi
  save_record_ai_state
}

run_record_ai_rx_prereq() {
  wait_for_endpoint "prescription service readiness" "/api/prescriptions/mine" 20 "$patient_token" || true
  wait_for_endpoint "pharmacy service readiness" "/api/pharmacy/dispense-orders" 20 "$pharmacy_token" || true

  request POST /api/prescriptions "{\"visitCaseId\":$visit_case_id,\"registrationId\":$registration_id,\"patientId\":$patient_id,\"departmentId\":$department_id,\"diagnosisSummary\":\"acute upper respiratory infection\",\"items\":[{\"drugId\":2,\"drugName\":\"Ibuprofen Tablet\",\"dosage\":\"0.2g\",\"usageMethod\":\"oral\",\"frequency\":\"three times daily\",\"durationDays\":3,\"quantity\":1,\"unitPrice\":12.00,\"remarks\":\"archive prerequisite dispensing\"}]}" "$doctor_token"
  assert_success "archive prerequisite prescription create" "/api/prescriptions" || true
  archive_prescription_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "archive prerequisite prescription create" "prescriptionId" "$archive_prescription_id" || true

  request POST "/api/prescriptions/$archive_prescription_id/ai-review" "{\"riskLevel\":\"LOW\",\"medicationSuggestions\":\"take as instructed\",\"interactionWarnings\":\"no obvious interaction\",\"rawResult\":\"archive prerequisite review\"}" "$doctor_token"
  assert_success "archive prerequisite prescription AI review" "/api/prescriptions/{id}/ai-review" || true
  archive_ai_review_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "archive prerequisite prescription AI review" "aiReviewId" "$archive_ai_review_id" || true

  request POST "/api/prescriptions/$archive_prescription_id/confirm" "{\"aiReviewRecordId\":$archive_ai_review_id}" "$doctor_token"
  assert_success "archive prerequisite prescription confirm" "/api/prescriptions/{id}/confirm" || true
  archive_prescription_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_value "archive prerequisite prescription confirm" "chargeBillId" "$archive_prescription_bill_id" || true

  request POST "/api/billing/charge-bills/$archive_prescription_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"acceptance\",\"traceId\":\"archive-rx-$TS\"}" "$patient_token"
  assert_success "archive prerequisite prescription payment" "/api/billing/charge-bills/{id}/pay" || true

  wait_for_success "archive prerequisite pharmacy order lookup" "/api/pharmacy/dispense-orders" 10 GET /api/pharmacy/dispense-orders "" "$pharmacy_token" || true
  archive_dispense_order_id="$(json_find_id "$LAST_BODY_FILE" prescriptionId "$archive_prescription_id")"
  require_value "archive prerequisite pharmacy order lookup" "dispenseOrderIdForPrescription" "$archive_dispense_order_id" || true
  if [[ -n "${archive_dispense_order_id:-}" ]]; then
    request POST "/api/pharmacy/dispense-orders/$archive_dispense_order_id/prepare" "{\"remarks\":\"archive prerequisite prepare\"}" "$pharmacy_token"
    assert_success "archive prerequisite pharmacy prepare" "/api/pharmacy/dispense-orders/{id}/prepare" || true
    request POST "/api/pharmacy/dispense-orders/$archive_dispense_order_id/dispense" "{\"remarks\":\"archive prerequisite dispense\"}" "$pharmacy_token"
    assert_success "archive prerequisite pharmacy dispense" "/api/pharmacy/dispense-orders/{id}/dispense" || true
  fi
  save_record_ai_state
}

run_record_ai_prereq() {
  run_record_ai_clinical_prereq
  run_record_ai_rx_prereq
}

run_record_ai_final() {
  sync_archive_readiness_for_record_ai

  request POST /api/ai/stream-sessions "{\"scenario\":\"MEDICAL_RECORD_DRAFT\",\"businessType\":\"VISIT_CASE\",\"businessId\":\"$visit_case_id\",\"patientId\":$patient_id,\"operatorStaffId\":${doctor_staff_id:-null},\"input\":{\"chiefComplaint\":\"cough and fever\"}}" "$doctor_token"
  assert_success "AI stream session" "/api/ai/stream-sessions" || true
  stream_no="$(json_value "$LAST_BODY_FILE" data.streamSessionNo)"
  stream_session_id="$(json_value "$LAST_BODY_FILE" data.streamSessionId)"
  ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
  require_value "AI stream session" "streamSessionNo" "$stream_no" || true
  if [[ -n "${stream_no:-}" ]]; then
    request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"chief complaint: cough. \",\"finalChunk\":false}" "$doctor_token"
    assert_success "AI stream chunk" "/api/ai/stream-sessions/{sessionNo}/chunks" || true
    request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"final diagnosis draft.\",\"finalChunk\":true}" "$doctor_token"
    assert_success "AI stream final chunk" "/api/ai/stream-sessions/{sessionNo}/chunks" || true
    require_value "AI stream final chunk" "finalResult" "$(json_value "$LAST_BODY_FILE" data.finalResult)" || true
  fi

  local content
  content="$(record_content_json)"
  request POST /api/medical-records/drafts/generate "{\"visitCaseId\":$visit_case_id,\"patientId\":$patient_id,\"doctorStaffId\":${doctor_staff_id:-null},\"departmentId\":${department_id:-null},\"aiRecordId\":\"${ai_record_id:-}\",\"aiStreamSessionId\":\"${stream_session_id:-}\",\"ragHit\":true,\"aiDegraded\":true,$content}" "$doctor_token"
  assert_success "medical record AI draft" "/api/medical-records/drafts/generate" || true
  draft_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "medical record AI draft" "draftId" "$draft_id" || true

  request POST /api/medical-records "{\"draftId\":${draft_id:-null},\"visitCaseId\":$visit_case_id,\"patientId\":$patient_id,\"doctorStaffId\":${doctor_staff_id:-null},\"departmentId\":${department_id:-null},$content}" "$doctor_token"
  assert_success "medical record save" "/api/medical-records" || true
  record_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "medical record save" "recordId" "$record_id" || true

  request POST "/api/case-archives/check?visitCaseId=$visit_case_id" "{\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"notificationFailed\":false,\"aiDegraded\":true,\"ragMissed\":false}" "$doctor_token"
  assert_success "case archive readiness check" "/api/case-archives/check" || true
  blocking_code="$(json_value "$LAST_BODY_FILE" data.blocking.0.code)"
  if [[ -z "$blocking_code" ]]; then
    append "- case archive readiness check: blocking[0].code is empty"
  else
    record "case archive readiness check" "/api/case-archives/check" "LIVE_ASSERT_FAIL blocking_code=$blocking_code"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi

  request POST /api/case-archives/archive "{\"visitCaseId\":$visit_case_id,\"checklist\":{\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"notificationFailed\":false,\"aiDegraded\":true,\"ragMissed\":false}}" "$doctor_token"
  assert_success "case archive" "/api/case-archives/archive" || true
}

run_record_ai_archive_only() {
  sync_archive_readiness_for_record_ai

  request POST "/api/case-archives/check?visitCaseId=$visit_case_id" "{\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"notificationFailed\":false,\"aiDegraded\":true,\"ragMissed\":false}" "$doctor_token"
  assert_success "case archive readiness check" "/api/case-archives/check" || true
  blocking_code="$(json_value "$LAST_BODY_FILE" data.blocking.0.code)"
  if [[ -z "$blocking_code" ]]; then
    append "- case archive readiness check: blocking[0].code is empty"
  else
    record "case archive readiness check" "/api/case-archives/check" "LIVE_ASSERT_FAIL blocking_code=$blocking_code"
    STEP_FAILURES=$((STEP_FAILURES + 1))
  fi

  request POST /api/case-archives/archive "{\"visitCaseId\":$visit_case_id,\"checklist\":{\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"notificationFailed\":false,\"aiDegraded\":true,\"ragMissed\":false}}" "$doctor_token"
  assert_success "case archive" "/api/case-archives/archive" || true
}

run_record_ai() {
  run_record_ai_prereq
  run_record_ai_final
}

run_notification_ops() {
  login_all

  request GET /api/notifications/pull "" "$patient_token"
  assert_success "notification pull fallback" "/api/notifications/pull" || true
  require_value "notification pull fallback" "nextCursor" "$(json_value "$LAST_BODY_FILE" data.nextCursor)" || true

  request GET /api/ops/targets "" "$admin_token"
  assert_success "ops targets" "/api/ops/targets" || true
  request GET /api/ops/events/outbox "" "$admin_token"
  assert_success "ops outbox aggregate" "/api/ops/events/outbox" || true
  request GET /api/ops/events/inbox "" "$admin_token"
  assert_success "ops inbox aggregate" "/api/ops/events/inbox" || true
  request GET /api/ops/events/dead-letters "" "$admin_token"
  assert_success "ops dead-letter aggregate" "/api/ops/events/dead-letters" || true
}

init_log

patient_token=""
doctor_token=""
admin_token=""
exam_doctor_token=""
treatment_token=""
pharmacy_token=""
patient_id=""
session_id=""
schedule_id=""
department_id=""
department_name=""
doctor_profile_id=""
doctor_staff_id=""
doctor_name=""
appointment_date=""
time_slot=""
registration_fee=""
registration_id=""
registration_bill_id=""
queue_ticket_id=""
visit_case_id=""

case "$STAGE" in
  core-rx-pharmacy)
    run_core_rx_pharmacy
    ;;
  medtech-treatment)
    run_medtech_treatment
    ;;
  record-ai)
    run_record_ai
    ;;
  record-ai-prereq)
    run_record_ai_prereq
    ;;
  record-ai-clinical-prereq)
    run_record_ai_clinical_prereq
    ;;
  record-ai-clinical-finish)
    load_record_ai_state || true
    run_record_ai_clinical_finish
    ;;
  record-ai-rx-prereq)
    load_record_ai_state || true
    run_record_ai_rx_prereq
    ;;
  record-ai-final)
    load_record_ai_state || true
    run_record_ai_final
    ;;
  record-ai-archive-only)
    load_record_ai_state || true
    run_record_ai_archive_only
    ;;
  notification-ops)
    run_notification_ops
    ;;
  *)
    echo "Unknown STAGE: $STAGE" >&2
    exit 2
    ;;
esac

append ""
append "## Result"
append ""
if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append "LIVE_STAGE_ASSERTION_PASS: all $STAGE steps returned successful business assertions."
  echo "STAGED_ACCEPTANCE_LOG=$LOG_FILE"
  exit 0
fi

append "LIVE_STAGE_ASSERTION_FAIL: $STEP_FAILURES required live assertion(s) failed."
echo "STAGED_ACCEPTANCE_LOG=$LOG_FILE"
if [[ "$STRICT_LIVE" == "1" ]]; then
  exit 1
fi
