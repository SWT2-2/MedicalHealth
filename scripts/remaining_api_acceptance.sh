#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
NOTIFICATION_INTERNAL_URL="${NOTIFICATION_INTERNAL_URL:-$(acceptance_local_service_url "${NOTIFICATION_SERVICE_PORT:-8113}")}"
MEDICAL_RECORD_INTERNAL_URL="${MEDICAL_RECORD_INTERNAL_URL:-$(acceptance_local_service_url "${MEDICAL_RECORD_SERVICE_PORT:-8111}")}"
STAGE="${STAGE:-${1:-foundation}}"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/remaining_${STAGE//[^A-Za-z0-9_-]/_}_$TS.md"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"
STRICT_LIVE="${STRICT_LIVE:-1}"
STATE_FILE="${STATE_FILE:-$OUT_DIR/remaining_api_state.env}"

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

display_value() {
  local name="$1"
  local value="$2"
  case "$name" in
    *Token|*token|accessToken|refreshToken)
      printf '[REDACTED]'
      ;;
    *)
      printf '%s' "$value"
      ;;
  esac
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

json_first_id() {
  local file="$1"
  node - "$file" <<'NODE'
const fs = require('fs');
let out = '';
try {
  const body = JSON.parse(fs.readFileSync(process.argv[2], 'utf8') || '{}');
  const data = body.data;
  if (Array.isArray(data) && data[0] && data[0].id != null) out = String(data[0].id);
  if (!out && data && Array.isArray(data.items) && data.items[0] && data.items[0].id != null) out = String(data.items[0].id);
  if (!out && data && Array.isArray(data.content) && data.content[0] && data.content[0].id != null) out = String(data.content[0].id);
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
  local headers=(-H "Idempotency-Key: remaining-$STAGE-$TS-$RANDOM" -H "X-Trace-Id: remaining-$STAGE-$TS")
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
  local message body
  message="$(json_value "$LAST_BODY_FILE" message)"
  body="$(tr '\n' ' ' < "$LAST_BODY_FILE" | cut -c 1-380)"
  record "$step" "$endpoint" "LIVE_ASSERT_FAIL HTTP_$status code=${code:-N/A} message=${message:-N/A} body=${body:-N/A}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

allow_success_or_conflict() {
  local step="$1"
  local endpoint="$2"
  local code
  code="$(json_value "$LAST_BODY_FILE" code)"
  if [[ "$LAST_STATUS" =~ ^2 && "$code" == "SUCCESS" ]]; then
    record "$step" "$endpoint" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS code=SUCCESS"
    return 0
  fi
  if [[ "$LAST_STATUS" == "409" || "$code" == "STATE_CONFLICT" ]]; then
    record "$step" "$endpoint" "LIVE_ASSERT_PASS expected_state_conflict HTTP_$LAST_STATUS code=${code:-N/A}"
    return 0
  fi
  assert_success "$step" "$endpoint" || true
  return 1
}

require_value() {
  local step="$1"
  local name="$2"
  local value="$3"
  if [[ -n "$value" ]]; then
    append "- $step: captured $name=$(display_value "$name" "$value")"
    return 0
  fi
  append "- $step: missing required $name"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

require_or_stop() {
  local step="$1"
  local name="$2"
  local value="$3"
  require_value "$step" "$name" "$value" || finish
}

save_state() {
  {
    for name in patient_id session_id \
      department_id doctor_profile_id doctor_staff_id schedule_id appointment_date registration_id \
      registration_bill_id queue_ticket_id visit_case_id paid_bill_id refund_approve_id refund_reject_id \
      refund_failed_id invoice_id settlement_id medical_task_id medical_report_id treatment_task_id \
      treatment_record_id prescription_id draft_prescription_id ai_review_id prescription_bill_id \
      dispense_order_id pharmacy_return_id record_id stream_no ai_record_id knowledge_document_id \
      embedding_job_no index_version notification_id ops_outbox_event_id ops_inbox_event_id; do
      printf '%s=%q\n' "$name" "${!name:-}"
    done
  } > "$STATE_FILE"
  append "- state: saved $STATE_FILE"
}

load_state() {
  if [[ -f "$STATE_FILE" ]]; then
    # shellcheck disable=SC1090
    source "$STATE_FILE"
    append "- state: loaded $STATE_FILE"
  else
    append "- state: no previous state file"
  fi
}

init_log() {
  {
    echo "# Remaining Public API Acceptance Transcript"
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
  record "health" "/actuator/health" "LIVE_PROBE HTTP_$LAST_STATUS"

  request POST /api/patient/login "{\"username\":\"$PATIENT_PHONE\",\"password\":\"$PATIENT_PASSWORD\"}"
  assert_success "patient login" "/api/patient/login" || true
  patient_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  patient_id="$(json_value "$LAST_BODY_FILE" data.patientId)"
  require_or_stop "patient login" "accessToken" "$patient_token"
  require_or_stop "patient login" "patientId" "$patient_id"

  request POST /api/auth/login "{\"username\":\"$DOCTOR_USERNAME\",\"password\":\"$DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"DOCTOR\"}"
  assert_success "doctor login" "/api/auth/login" || true
  doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_or_stop "doctor login" "accessToken" "$doctor_token"

  request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
  assert_success "admin login" "/api/auth/login" || true
  admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  admin_refresh_token="$(json_value "$LAST_BODY_FILE" data.refreshToken)"
  require_or_stop "admin login" "accessToken" "$admin_token"
  require_or_stop "admin login" "refreshToken" "$admin_refresh_token"
  login_role_tokens
}

login_staff_only() {
  request GET /actuator/health
  record "health" "/actuator/health" "LIVE_PROBE HTTP_$LAST_STATUS"
  request POST /api/auth/login "{\"username\":\"$DOCTOR_USERNAME\",\"password\":\"$DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"DOCTOR\"}"
  assert_success "doctor login" "/api/auth/login" || true
  doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_or_stop "doctor login" "accessToken" "$doctor_token"
  request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
  assert_success "admin login" "/api/auth/login" || true
  admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_or_stop "admin login" "accessToken" "$admin_token"
  login_role_tokens
}

login_role_tokens() {
  request POST /api/auth/login "{\"username\":\"$EXAM_DOCTOR_USERNAME\",\"password\":\"$EXAM_DOCTOR_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"EXAM_DOCTOR\"}"
  assert_success "exam doctor login" "/api/auth/login" || true
  exam_doctor_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_or_stop "exam doctor login" "accessToken" "$exam_doctor_token"

  request POST /api/auth/login "{\"username\":\"$TREATMENT_USERNAME\",\"password\":\"$TREATMENT_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"TREATMENT\"}"
  assert_success "treatment login" "/api/auth/login" || true
  treatment_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_or_stop "treatment login" "accessToken" "$treatment_token"

  request POST /api/auth/login "{\"username\":\"$PHARMACY_USERNAME\",\"password\":\"$PHARMACY_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"PHARMACY\"}"
  assert_success "pharmacy login" "/api/auth/login" || true
  pharmacy_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
  require_or_stop "pharmacy login" "accessToken" "$pharmacy_token"
}

create_visit() {
  request POST /api/patient/pre-consultations "{\"chiefComplaint\":\"remaining acceptance cough\",\"symptomDescription\":\"cough and fever\",\"medicalHistory\":\"none\",\"visitPurpose\":\"remaining api coverage\"}" "$patient_token"
  assert_success "pre consultation create" "/api/patient/pre-consultations" || true
  session_id="$(json_value "$LAST_BODY_FILE" data.sessionId)"
  require_or_stop "pre consultation create" "sessionId" "$session_id"

  request POST "/api/patient/pre-consultations/$session_id/messages" "{\"content\":\"additional symptom note\"}" "$patient_token"
  assert_success "pre consultation message" "/api/patient/pre-consultations/{id}/messages" || true
  request GET "/api/patient/pre-consultations/$session_id" "" "$patient_token"
  assert_success "pre consultation detail" "/api/patient/pre-consultations/{id}" || true
  request POST "/api/patient/pre-consultations/$session_id/triage" "{}" "$patient_token"
  assert_success "pre consultation triage" "/api/patient/pre-consultations/{id}/triage" || true

  local demo_schedule_date
  demo_schedule_date="$(date -u -d "+$((10#${TS:12:2} + 10)) day" +%F)"
  request POST /api/catalog/schedules "{\"doctorProfileId\":1,\"departmentId\":1,\"scheduleDate\":\"$demo_schedule_date\",\"timeSlot\":\"MORNING\",\"totalQuota\":20,\"remainingQuota\":20,\"registrationFee\":25.00,\"status\":\"OPEN\"}" "$admin_token"
  allow_success_or_conflict "schedule create for visit" "/api/catalog/schedules" || true
  if [[ "$(json_value "$LAST_BODY_FILE" code)" == "SUCCESS" ]]; then
    schedule_id="$(json_value "$LAST_BODY_FILE" data.scheduleId)"
    department_id="$(json_value "$LAST_BODY_FILE" data.departmentId)"
    doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.doctorProfileId)"
    doctor_staff_id="$(json_value "$LAST_BODY_FILE" data.staffId)"
    appointment_date="$(json_value "$LAST_BODY_FILE" data.scheduleDate)"
    local department_name doctor_name time_slot registration_fee
    department_name="$(json_value "$LAST_BODY_FILE" data.departmentName)"
    doctor_name="$(json_value "$LAST_BODY_FILE" data.doctorName)"
    time_slot="$(json_value "$LAST_BODY_FILE" data.timeSlot)"
    registration_fee="$(json_value "$LAST_BODY_FILE" data.registrationFee)"
  else
    request GET "/api/catalog/schedules/available?doctorProfileId=1" "" "$patient_token"
    assert_success "schedule available" "/api/catalog/schedules/available" || true
    schedule_id="$(json_value "$LAST_BODY_FILE" data.0.scheduleId)"
    department_id="$(json_value "$LAST_BODY_FILE" data.0.departmentId)"
    doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.0.doctorProfileId)"
    doctor_staff_id="$(json_value "$LAST_BODY_FILE" data.0.staffId)"
    appointment_date="$(json_value "$LAST_BODY_FILE" data.0.scheduleDate)"
    local department_name doctor_name time_slot registration_fee
    department_name="$(json_value "$LAST_BODY_FILE" data.0.departmentName)"
    doctor_name="$(json_value "$LAST_BODY_FILE" data.0.doctorName)"
    time_slot="$(json_value "$LAST_BODY_FILE" data.0.timeSlot)"
    registration_fee="$(json_value "$LAST_BODY_FILE" data.0.registrationFee)"
  fi
  require_or_stop "schedule available" "scheduleId" "$schedule_id"
  require_or_stop "schedule available" "departmentId" "$department_id"
  require_or_stop "schedule available" "doctorProfileId" "$doctor_profile_id"

  request POST /api/registrations "{\"preConsultationSessionId\":$session_id,\"scheduleId\":$schedule_id,\"departmentId\":$department_id,\"departmentName\":\"$department_name\",\"doctorProfileId\":$doctor_profile_id,\"doctorStaffId\":${doctor_staff_id:-null},\"doctorName\":\"$doctor_name\",\"doctorTitle\":\"Remaining Doctor\",\"appointmentDate\":\"$appointment_date\",\"timeSlot\":\"$time_slot\",\"registrationFee\":${registration_fee:-0}}" "$patient_token"
  assert_success "registration create REST" "/api/registrations" || true
  registration_id="$(json_value "$LAST_BODY_FILE" data.id)"
  registration_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_or_stop "registration create REST" "registrationId" "$registration_id"
  require_or_stop "registration create REST" "chargeBillId" "$registration_bill_id"

  request POST "/api/billing/charge-bills/$registration_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"remaining\",\"traceId\":\"remaining-reg-$TS\"}" "$patient_token"
  assert_success "registration bill pay" "/api/billing/charge-bills/{id}/pay" || true
  paid_bill_id="$registration_bill_id"

  request GET /api/registrations "" "$patient_token"
  assert_success "registrations list REST" "/api/registrations" || true
  request GET "/api/registrations/queue?doctorProfileId=$doctor_profile_id&appointmentDate=$appointment_date" "" "$doctor_token"
  assert_success "queue list" "/api/registrations/queue" || true
  queue_ticket_id="$(json_find_id "$LAST_BODY_FILE" registrationId "$registration_id")"
  require_or_stop "queue list" "queueTicketId" "$queue_ticket_id"
}

create_paid_registration_bill() {
  local prefix="$1"
  request POST /api/patient/pre-consultations "{\"chiefComplaint\":\"$prefix cough\",\"symptomDescription\":\"billing branch\",\"medicalHistory\":\"none\",\"visitPurpose\":\"billing coverage\"}" "$patient_token"
  assert_success "$prefix pre consultation create" "/api/patient/pre-consultations" || true
  local local_session_id
  local_session_id="$(json_value "$LAST_BODY_FILE" data.sessionId)"
  require_or_stop "$prefix pre consultation create" "sessionId" "$local_session_id"

  request GET /api/catalog/schedules/available "" "$patient_token"
  assert_success "$prefix schedule available" "/api/catalog/schedules/available" || true
  local local_schedule_id local_department_id local_department_name local_doctor_profile_id local_doctor_staff_id local_doctor_name local_date local_time_slot local_fee
  local_schedule_id="$(json_value "$LAST_BODY_FILE" data.0.scheduleId)"
  local_department_id="$(json_value "$LAST_BODY_FILE" data.0.departmentId)"
  local_department_name="$(json_value "$LAST_BODY_FILE" data.0.departmentName)"
  local_doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.0.doctorProfileId)"
  local_doctor_staff_id="$(json_value "$LAST_BODY_FILE" data.0.staffId)"
  local_doctor_name="$(json_value "$LAST_BODY_FILE" data.0.doctorName)"
  local_date="$(json_value "$LAST_BODY_FILE" data.0.scheduleDate)"
  local_time_slot="$(json_value "$LAST_BODY_FILE" data.0.timeSlot)"
  local_fee="$(json_value "$LAST_BODY_FILE" data.0.registrationFee)"
  require_or_stop "$prefix schedule available" "scheduleId" "$local_schedule_id"

  request POST /api/registrations "{\"preConsultationSessionId\":$local_session_id,\"scheduleId\":$local_schedule_id,\"departmentId\":$local_department_id,\"departmentName\":\"$local_department_name\",\"doctorProfileId\":$local_doctor_profile_id,\"doctorStaffId\":${local_doctor_staff_id:-null},\"doctorName\":\"$local_doctor_name\",\"doctorTitle\":\"Remaining Doctor\",\"appointmentDate\":\"$local_date\",\"timeSlot\":\"$local_time_slot\",\"registrationFee\":${local_fee:-0}}" "$patient_token"
  assert_success "$prefix registration create" "/api/registrations" || true
  local local_bill_id
  local_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_or_stop "$prefix registration create" "chargeBillId" "$local_bill_id"

  request POST "/api/billing/charge-bills/$local_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"remaining\",\"traceId\":\"$prefix-pay-$TS\"}" "$patient_token"
  assert_success "$prefix bill pay" "/api/billing/charge-bills/{id}/pay" || true
  printf '%s' "$local_bill_id"
}

run_foundation() {
  login_all

  request POST /api/auth/refresh "{\"refreshToken\":\"$admin_refresh_token\"}"
  assert_success "auth refresh" "/api/auth/refresh" || true
  request GET /api/auth/me "" "$admin_token"
  assert_success "auth me" "/api/auth/me" || true
  request GET /api/auth/permissions "" "$admin_token"
  assert_success "auth permissions" "/api/auth/permissions" || true
  request POST /api/auth/switch-role "{\"targetRole\":\"ADMIN\"}" "$admin_token"
  assert_success "auth switch role" "/api/auth/switch-role" || true

  request GET /api/patient/profile "" "$patient_token"
  assert_success "patient profile get" "/api/patient/profile" || true
  request PUT /api/patient/profile "{\"realName\":\"Remaining Patient\",\"gender\":\"UNKNOWN\",\"birthDate\":\"1990-01-01\",\"phone\":\"$PATIENT_PHONE\",\"idDocumentType\":\"ID_CARD\",\"idDocumentNo\":\"110101199001010011\",\"address\":\"remaining acceptance\",\"emergencyContactName\":\"EC\",\"emergencyContactPhone\":\"13900000000\"}" "$patient_token"
  assert_success "patient profile update" "/api/patient/profile" || true
  request GET /api/patient/info "" "$patient_token"
  assert_success "patient compat info" "/api/patient/info" || true
  request POST /api/triage/consult "{\"chiefComplaint\":\"cough\",\"symptomDescription\":\"fever\",\"medicalHistory\":\"none\",\"visitPurpose\":\"triage\"}" "$patient_token"
  assert_success "triage compat consult" "/api/triage/consult" || true

  local code="REM$TS"
  request GET /api/catalog/departments "" "$admin_token"
  assert_success "catalog departments list" "/api/catalog/departments" || true
  request POST /api/catalog/departments "{\"code\":\"$code\",\"name\":\"Remaining Dept $TS\",\"departmentType\":\"CLINICAL\",\"location\":\"A1\",\"triageEnabled\":true,\"triageKeywords\":\"cough\",\"description\":\"remaining\",\"sortOrder\":9,\"status\":\"ENABLED\"}" "$admin_token"
  assert_success "catalog department create" "/api/catalog/departments" || true
  local new_department_id
  new_department_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request PUT "/api/catalog/departments/$new_department_id" "{\"code\":\"$code\",\"name\":\"Remaining Dept Updated $TS\",\"departmentType\":\"CLINICAL\",\"location\":\"A2\",\"triageEnabled\":true,\"triageKeywords\":\"fever\",\"description\":\"remaining updated\",\"sortOrder\":10,\"status\":\"ENABLED\"}" "$admin_token"
  assert_success "catalog department update" "/api/catalog/departments/{id}" || true

  request GET /api/catalog/staff "" "$admin_token"
  assert_success "catalog staff list" "/api/catalog/staff" || true
  request POST /api/catalog/staff "{\"staffNo\":\"RST$TS\",\"name\":\"Remaining Staff $TS\",\"staffRole\":\"NURSE\",\"departmentId\":$new_department_id,\"title\":\"Nurse\",\"phone\":\"139$TS\",\"status\":\"ACTIVE\",\"tenant\":\"default\"}" "$admin_token"
  assert_success "catalog staff create" "/api/catalog/staff" || true
  local staff_id
  staff_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request GET "/api/catalog/staff/$staff_id" "" "$admin_token"
  assert_success "catalog staff detail" "/api/catalog/staff/{id}" || true
  request PUT "/api/catalog/staff/$staff_id" "{\"staffNo\":\"RST$TS\",\"name\":\"Remaining Staff Updated $TS\",\"staffRole\":\"NURSE\",\"departmentId\":$new_department_id,\"title\":\"Senior Nurse\",\"phone\":\"138$TS\",\"status\":\"ACTIVE\",\"tenant\":\"default\"}" "$admin_token"
  assert_success "catalog staff update" "/api/catalog/staff/{id}" || true
  request POST "/api/catalog/staff/$staff_id/disable" "{\"reason\":\"remaining acceptance\"}" "$admin_token"
  assert_success "catalog staff disable" "/api/catalog/staff/{id}/disable" || true

  request POST /api/catalog/staff/doctors "{\"staffNo\":\"RDOC$TS\",\"name\":\"Remaining Doctor $TS\",\"staffRole\":\"DOCTOR\",\"departmentId\":$new_department_id,\"title\":\"Attending\",\"phone\":\"137$TS\",\"status\":\"ACTIVE\",\"tenant\":\"default\",\"specialty\":\"general\",\"introduction\":\"remaining\",\"registrationFee\":18.00,\"consultationCapacity\":8,\"canRegister\":true}" "$admin_token"
  assert_success "catalog doctor create" "/api/catalog/staff/doctors" || true
  local new_doctor_profile_id
  new_doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.doctorProfileId)"
  require_or_stop "catalog doctor create" "doctorProfileId" "$new_doctor_profile_id"
  request PUT "/api/catalog/staff/doctors/$new_doctor_profile_id" "{\"staffNo\":\"RDOC$TS\",\"name\":\"Remaining Doctor Updated $TS\",\"staffRole\":\"DOCTOR\",\"departmentId\":$new_department_id,\"title\":\"Chief\",\"phone\":\"136$TS\",\"status\":\"ACTIVE\",\"tenant\":\"default\",\"specialty\":\"general\",\"introduction\":\"remaining updated\",\"registrationFee\":19.00,\"consultationCapacity\":9,\"canRegister\":true}" "$admin_token"
  assert_success "catalog doctor update" "/api/catalog/staff/doctors/{doctorProfileId}" || true
  request GET "/api/catalog/doctors?departmentId=$new_department_id&canRegister=true" "" "$patient_token"
  assert_success "catalog doctors list" "/api/catalog/doctors" || true
  request GET "/api/catalog/doctors/$new_doctor_profile_id" "" "$patient_token"
  assert_success "catalog doctor detail" "/api/catalog/doctors/{id}" || true
  request GET "/api/doctor/list?departmentId=$new_department_id" "" "$patient_token"
  assert_success "doctor compat list" "/api/doctor/list" || true
  request GET "/api/doctor/detail?doctorId=$new_doctor_profile_id" "" "$patient_token"
  assert_success "doctor compat detail" "/api/doctor/detail" || true

  local tomorrow
  tomorrow="$(date -u -d '+2 day' +%F)"
  request POST /api/catalog/schedules "{\"doctorProfileId\":$new_doctor_profile_id,\"departmentId\":$new_department_id,\"scheduleDate\":\"$tomorrow\",\"timeSlot\":\"AFTERNOON\",\"totalQuota\":5,\"remainingQuota\":5,\"registrationFee\":19.00,\"status\":\"OPEN\"}" "$admin_token"
  assert_success "catalog schedule create" "/api/catalog/schedules" || true
  local new_schedule_id
  new_schedule_id="$(json_value "$LAST_BODY_FILE" data.scheduleId)"
  request PUT "/api/catalog/schedules/$new_schedule_id" "{\"doctorProfileId\":$new_doctor_profile_id,\"departmentId\":$new_department_id,\"scheduleDate\":\"$tomorrow\",\"timeSlot\":\"AFTERNOON\",\"totalQuota\":6,\"remainingQuota\":6,\"registrationFee\":20.00,\"status\":\"OPEN\"}" "$admin_token"
  assert_success "catalog schedule update" "/api/catalog/schedules/{id}" || true
  request GET "/api/catalog/schedules/available?departmentId=$new_department_id&doctorProfileId=$new_doctor_profile_id&startDate=$tomorrow&endDate=$tomorrow" "" "$patient_token"
  assert_success "catalog schedule available filtered" "/api/catalog/schedules/available" || true

  request POST /api/catalog/schedule-suggestions "{\"departmentId\":$new_department_id,\"startDate\":\"$tomorrow\",\"endDate\":\"$tomorrow\",\"doctorProfileIds\":[$new_doctor_profile_id],\"constraints\":{\"mode\":\"remaining\"},\"stream\":false}" "$admin_token"
  assert_success "schedule suggestion create" "/api/catalog/schedule-suggestions" || true
  local suggestion_id
  suggestion_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request GET "/api/catalog/schedule-suggestions?departmentId=$new_department_id" "" "$admin_token"
  assert_success "schedule suggestion list" "/api/catalog/schedule-suggestions" || true
  request GET "/api/catalog/schedule-suggestions/$suggestion_id" "" "$admin_token"
  assert_success "schedule suggestion detail" "/api/catalog/schedule-suggestions/{draftId}" || true
  request POST "/api/catalog/schedule-suggestions/$suggestion_id/apply" "{\"applyReason\":\"remaining acceptance\"}" "$admin_token"
  allow_success_or_conflict "schedule suggestion apply" "/api/catalog/schedule-suggestions/{draftId}/apply" || true

  request GET /api/catalog/medicines "" "$patient_token"
  assert_success "catalog medicines list" "/api/catalog/medicines" || true
  request GET /api/catalog/medical-items "" "$patient_token"
  assert_success "catalog medical items list" "/api/catalog/medical-items" || true
  request GET /api/catalog/prescription-templates "" "$doctor_token"
  assert_success "catalog prescription templates list" "/api/catalog/prescription-templates" || true
  local template_id
  template_id="$(json_first_id "$LAST_BODY_FILE")"
  if [[ -n "$template_id" ]]; then
    request GET "/api/catalog/prescription-templates/$template_id" "" "$doctor_token"
    assert_success "catalog prescription template detail" "/api/catalog/prescription-templates/{id}" || true
  else
    record "catalog prescription template detail" "/api/catalog/prescription-templates/{id}" "LIVE_SKIP no template data returned"
  fi

  create_visit
  request POST "/api/registrations/queue/$queue_ticket_id/call" "" "$doctor_token"
  assert_success "queue explicit call" "/api/registrations/queue/{ticketId}/call" || true
  request POST "/api/registrations/queue/$queue_ticket_id/skip" "" "$doctor_token"
  assert_success "queue skip" "/api/registrations/queue/{ticketId}/skip" || true
  request POST "/api/registrations/queue/$queue_ticket_id/recall" "" "$doctor_token"
  assert_success "queue recall" "/api/registrations/queue/{ticketId}/recall" || true
  request POST "/api/registrations/queue/$queue_ticket_id/accept" "" "$doctor_token"
  assert_success "queue accept" "/api/registrations/queue/{ticketId}/accept" || true
  request POST "/api/registrations/queue/$queue_ticket_id/complete" "" "$doctor_token"
  allow_success_or_conflict "queue complete" "/api/registrations/queue/{ticketId}/complete" || true

  request POST /api/registration/create "{\"preConsultationSessionId\":$session_id,\"scheduleId\":$schedule_id,\"departmentId\":$department_id,\"departmentName\":\"内科\",\"doctorProfileId\":$doctor_profile_id,\"doctorStaffId\":${doctor_staff_id:-null},\"doctorName\":\"王医生\",\"doctorTitle\":\"Acceptance Doctor\",\"appointmentDate\":\"$appointment_date\",\"timeSlot\":\"MORNING\",\"registrationFee\":25}" "$patient_token"
  assert_success "registration compat create" "/api/registration/create" || true
  local cancel_registration_id
  cancel_registration_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request POST "/api/registration/cancel?registrationId=$cancel_registration_id" "{\"reason\":\"remaining compat cancel\"}" "$patient_token"
  assert_success "registration compat cancel" "/api/registration/cancel" || true

  request POST /api/auth/logout "" "$admin_token"
  assert_success "auth logout" "/api/auth/logout" || true
  save_state
}

run_billing() {
  login_all
  load_state
  if [[ -z "${paid_bill_id:-}" ]]; then
    paid_bill_id="$(create_paid_registration_bill billing-invoice)"
  fi

  request GET /api/billing/charge-bills "" "$patient_token"
  assert_success "billing charge bills list" "/api/billing/charge-bills" || true
  request GET "/api/billing/charge-bills/$paid_bill_id" "" "$patient_token"
  assert_success "billing charge bill detail" "/api/billing/charge-bills/{id}" || true

  request POST "/api/billing/charge-bills/$paid_bill_id/invoices" "{\"operatorId\":\"remaining\"}" "$admin_token"
  assert_success "billing invoice issue" "/api/billing/charge-bills/{id}/invoices" || true
  invoice_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "billing invoice issue" "invoiceId" "$invoice_id" || true
  request GET "/api/billing/charge-bills/$paid_bill_id/invoices" "" "$admin_token"
  assert_success "billing invoice list" "/api/billing/charge-bills/{id}/invoices" || true
  if [[ -n "${invoice_id:-}" ]]; then
    request POST "/api/billing/invoices/$invoice_id/reprint" "" "$admin_token"
    assert_success "billing invoice reprint" "/api/billing/invoices/{id}/reprint" || true
  fi

  local approve_bill_id reject_bill_id failed_bill_id settlement_date
  approve_bill_id="$(create_paid_registration_bill billing-refund-approve)"
  request POST "/api/billing/charge-bills/$approve_bill_id/refunds" "{\"amount\":1.00,\"reason\":\"remaining approve\",\"operatorId\":\"patient\",\"businessType\":\"REGISTRATION\",\"businessId\":$approve_bill_id}" "$patient_token"
  assert_success "billing refund apply approve branch" "/api/billing/charge-bills/{id}/refunds" || true
  refund_approve_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request GET "/api/billing/charge-bills/$approve_bill_id/refunds" "" "$patient_token"
  assert_success "billing refund list approve branch" "/api/billing/charge-bills/{id}/refunds" || true
  request POST "/api/billing/refunds/$refund_approve_id/approve" "{\"operatorId\":\"admin\",\"note\":\"remaining approve\"}" "$admin_token"
  assert_success "billing refund approve" "/api/billing/refunds/{id}/approve" || true

  reject_bill_id="$(create_paid_registration_bill billing-refund-reject)"
  request POST "/api/billing/charge-bills/$reject_bill_id/refunds" "{\"amount\":1.00,\"reason\":\"remaining reject\",\"operatorId\":\"patient\",\"businessType\":\"REGISTRATION\",\"businessId\":$reject_bill_id}" "$patient_token"
  assert_success "billing refund apply reject branch" "/api/billing/charge-bills/{id}/refunds" || true
  refund_reject_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request POST "/api/billing/refunds/$refund_reject_id/reject" "{\"rejectReason\":\"remaining rejection\",\"operatorId\":\"admin\"}" "$admin_token"
  assert_success "billing refund reject" "/api/billing/refunds/{id}/reject" || true

  failed_bill_id="$(create_paid_registration_bill billing-refund-failed)"
  request POST "/api/billing/charge-bills/$failed_bill_id/refunds" "{\"amount\":1.00,\"reason\":\"remaining failed\",\"operatorId\":\"patient\",\"businessType\":\"REGISTRATION\",\"businessId\":$failed_bill_id}" "$patient_token"
  assert_success "billing refund apply failed branch" "/api/billing/charge-bills/{id}/refunds" || true
  refund_failed_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request POST "/api/billing/refunds/$refund_failed_id/approve" "{\"operatorId\":\"admin\",\"note\":\"simulate failed refund\",\"simulateFailure\":true}" "$admin_token"
  assert_success "billing refund approve simulated failure" "/api/billing/refunds/{id}/approve" || true
  request POST "/api/billing/refunds/$refund_failed_id/manual-close" "{\"reason\":\"remaining manual close\",\"operatorId\":\"admin\",\"allowArchive\":true}" "$admin_token"
  assert_success "billing refund manual close" "/api/billing/refunds/{id}/manual-close" || true

  settlement_date="$(date -u +%F)"
  request POST /api/billing/settlements "{\"settlementDate\":\"$settlement_date\"}" "$admin_token"
  assert_success "billing settlement create" "/api/billing/settlements" || true
  settlement_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "billing settlement create" "settlementId" "$settlement_id" || true
  request GET "/api/billing/settlements/$settlement_id" "" "$admin_token"
  assert_success "billing settlement detail" "/api/billing/settlements/{id}" || true
  request POST "/api/billing/settlements/$settlement_id/adjustments/confirm" "{\"adjustmentAmount\":0.00,\"reason\":\"remaining adjustment\",\"operatorId\":\"admin\"}" "$admin_token"
  assert_success "billing settlement adjustment confirm" "/api/billing/settlements/{id}/adjustments/confirm" || true
  request POST "/api/billing/settlements/$settlement_id/confirm" "{\"operatorId\":\"admin\"}" "$admin_token"
  allow_success_or_conflict "billing settlement confirm" "/api/billing/settlements/{id}/confirm" || true
  request POST "/api/billing/settlements/$settlement_id/export" "{\"exportFormat\":\"CSV\",\"operatorId\":\"admin\"}" "$admin_token"
  assert_success "billing settlement export" "/api/billing/settlements/{id}/export" || true
  save_state
}

run_clinical() {
  login_all
  create_visit

  request POST "/api/registrations/queue/$queue_ticket_id/call" "" "$doctor_token"
  assert_success "clinical queue call" "/api/registrations/queue/{ticketId}/call" || true
  request POST "/api/registrations/queue/$queue_ticket_id/accept" "" "$doctor_token"
  assert_success "clinical queue accept" "/api/registrations/queue/{ticketId}/accept" || true
  request GET "/api/outpatient/visit-cases/by-registration?registrationId=$registration_id" "" "$doctor_token"
  assert_success "outpatient visit case by registration" "/api/outpatient/visit-cases/by-registration" || true
  visit_case_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_or_stop "outpatient visit case by registration" "visitCaseId" "$visit_case_id"

  request GET "/api/outpatient/visit-cases/$visit_case_id" "" "$doctor_token"
  assert_success "outpatient visit case detail" "/api/outpatient/visit-cases/{id}" || true
  request GET /api/outpatient/visit-overviews/mine "" "$patient_token"
  assert_success "outpatient visit overviews mine" "/api/outpatient/visit-overviews/mine" || true
  request GET /api/outpatient/doctor/visit-overviews "" "$doctor_token"
  assert_success "outpatient doctor visit overviews" "/api/outpatient/doctor/visit-overviews" || true
  request PUT "/api/outpatient/visit-cases/$visit_case_id/initial-consultation" "{\"chiefComplaint\":\"remaining cough\",\"presentIllness\":\"remaining cough two days\",\"physicalExam\":\"throat congestion\"}" "$doctor_token"
  assert_success "outpatient initial consultation" "/api/outpatient/visit-cases/{id}/initial-consultation" || true
  request POST "/api/outpatient/visit-cases/$visit_case_id/diagnoses" "{\"diagnosisCode\":\"J06.900\",\"diagnosisName\":\"acute upper respiratory infection\",\"primaryDiagnosis\":true}" "$doctor_token"
  assert_success "outpatient diagnosis" "/api/outpatient/visit-cases/{id}/diagnoses" || true
  request POST "/api/outpatient/visit-cases/$visit_case_id/ai-suggestions" "{\"suggestionType\":\"DIAGNOSIS\",\"contentJson\":\"{\\\"diagnosis\\\":\\\"upper respiratory infection\\\"}\",\"source\":\"remaining\"}" "$doctor_token"
  assert_success "outpatient ai suggestion" "/api/outpatient/visit-cases/{id}/ai-suggestions" || true

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"EXAMINATION\",\"itemId\":1,\"itemName\":\"Chest CT\",\"quantity\":1,\"instructions\":\"remaining clinical examination\"}" "$doctor_token"
  assert_success "clinical examination order" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  local examination_bill_id
  examination_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_or_stop "clinical examination order" "chargeBillId" "$examination_bill_id"
  request POST "/api/billing/charge-bills/$examination_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"remaining\",\"traceId\":\"clinical-exam-$TS\"}" "$patient_token"
  assert_success "clinical examination bill pay" "/api/billing/charge-bills/{id}/pay" || true

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"TREATMENT\",\"itemId\":3,\"itemName\":\"Nebulization\",\"quantity\":1,\"instructions\":\"remaining clinical treatment\"}" "$doctor_token"
  assert_success "clinical treatment order" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  local treatment_bill_id
  treatment_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_or_stop "clinical treatment order" "chargeBillId" "$treatment_bill_id"
  request POST "/api/billing/charge-bills/$treatment_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"remaining\",\"traceId\":\"clinical-treatment-$TS\"}" "$patient_token"
  assert_success "clinical treatment bill pay" "/api/billing/charge-bills/{id}/pay" || true

  request GET "/api/medical-tech/tasks?taskType=EXAMINATION" "" "$exam_doctor_token"
  assert_success "medical tech tasks by type" "/api/medical-tech/tasks" || true
  medical_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$examination_bill_id")"
  require_or_stop "medical tech tasks by type" "medicalTaskId" "$medical_task_id"
  request GET "/api/medical-tech/tasks/$medical_task_id" "" "$exam_doctor_token"
  assert_success "medical tech task detail" "/api/medical-tech/tasks/{id}" || true
  request GET /api/medical-tech/tasks/mine "" "$patient_token"
  assert_success "medical tech tasks mine" "/api/medical-tech/tasks/mine" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/sample-collect" "" "$exam_doctor_token"
  allow_success_or_conflict "medical tech sample collect" "/api/medical-tech/tasks/{id}/sample-collect" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/accept" "" "$exam_doctor_token"
  assert_success "medical tech accept" "/api/medical-tech/tasks/{id}/accept" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/start" "" "$exam_doctor_token"
  assert_success "medical tech start" "/api/medical-tech/tasks/{id}/start" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/ai-preliminary-reports" "{\"reportContent\":\"manual preliminary report\",\"source\":\"remaining\"}" "$exam_doctor_token"
  assert_success "medical tech ai report create" "/api/medical-tech/tasks/{id}/ai-preliminary-reports" || true
  medical_report_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "medical tech ai report create" "reportId" "$medical_report_id" || true
  if [[ -n "${medical_report_id:-}" ]]; then
    request POST "/api/medical-tech/ai-preliminary-reports/$medical_report_id/review" "{\"approved\":true,\"reviewComment\":\"remaining approved\"}" "$exam_doctor_token"
    assert_success "medical tech ai report review" "/api/medical-tech/ai-preliminary-reports/{id}/review" || true
  fi
  request POST "/api/medical-tech/tasks/$medical_task_id/ai-preliminary-reports/generate" "{\"extraInput\":{\"remaining\":\"clinical\"}}" "$exam_doctor_token"
  assert_success "medical tech ai report generate" "/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/image-analysis" "{\"extraInput\":{\"remaining\":\"image\"}}" "$exam_doctor_token"
  assert_success "medical tech image analysis" "/api/medical-tech/tasks/{id}/image-analysis" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/complete" "{\"executionSummary\":\"remaining examination completed\"}" "$exam_doctor_token"
  assert_success "medical tech complete" "/api/medical-tech/tasks/{id}/complete" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/final-result" "{\"resultContent\":\"No obvious abnormality\",\"conclusion\":\"remaining normal\"}" "$exam_doctor_token"
  assert_success "medical tech final result" "/api/medical-tech/tasks/{id}/final-result" || true

  request GET "/api/treatment/tasks?taskType=TREATMENT" "" "$treatment_token"
  assert_success "treatment tasks by type" "/api/treatment/tasks" || true
  treatment_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$treatment_bill_id")"
  require_or_stop "treatment tasks by type" "treatmentTaskId" "$treatment_task_id"
  request GET "/api/treatment/tasks/$treatment_task_id" "" "$treatment_token"
  assert_success "treatment task detail" "/api/treatment/tasks/{id}" || true
  request GET /api/treatment/tasks/mine "" "$patient_token"
  assert_success "treatment tasks mine" "/api/treatment/tasks/mine" || true
  request POST "/api/treatment/tasks/$treatment_task_id/accept" "" "$treatment_token"
  assert_success "treatment accept" "/api/treatment/tasks/{id}/accept" || true
  request POST "/api/treatment/tasks/$treatment_task_id/start" "" "$treatment_token"
  assert_success "treatment start" "/api/treatment/tasks/{id}/start" || true
  request POST "/api/treatment/tasks/$treatment_task_id/execution-records" "{\"executionContent\":\"remaining treatment execution\",\"materialsUsed\":\"nebulizer\"}" "$treatment_token"
  assert_success "treatment execution record create" "/api/treatment/tasks/{id}/execution-records" || true
  treatment_record_id="$(json_value "$LAST_BODY_FILE" data.id)"
  request GET "/api/treatment/tasks/$treatment_task_id/execution-records" "" "$treatment_token"
  assert_success "treatment execution records list" "/api/treatment/tasks/{id}/execution-records" || true
  request POST "/api/treatment/tasks/$treatment_task_id/complete" "{\"executionSummary\":\"remaining treatment completed\",\"materialsUsed\":\"nebulizer\"}" "$treatment_token"
  assert_success "treatment complete" "/api/treatment/tasks/{id}/complete" || true
  if [[ -n "${treatment_record_id:-}" ]]; then
    request POST "/api/treatment/execution-records/$treatment_record_id/correct" "{\"executionContent\":\"remaining corrected execution\",\"materialsUsed\":\"nebulizer\",\"reason\":\"remaining correction\"}" "$treatment_token"
    assert_success "treatment execution record correct" "/api/treatment/execution-records/{id}/correct" || true
  fi

  request POST "/api/outpatient/visit-cases/$visit_case_id/medical-orders/confirm" "{\"orderType\":\"TREATMENT\",\"itemId\":3,\"itemName\":\"Nebulization Review\",\"quantity\":1,\"instructions\":\"remaining manual review treatment\"}" "$doctor_token"
  assert_success "clinical treatment review order" "/api/outpatient/visit-cases/{id}/medical-orders/confirm" || true
  local review_bill_id review_task_id
  review_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  request POST "/api/billing/charge-bills/$review_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"remaining\",\"traceId\":\"clinical-review-$TS\"}" "$patient_token"
  assert_success "clinical treatment review bill pay" "/api/billing/charge-bills/{id}/pay" || true
  request GET "/api/treatment/tasks?taskType=TREATMENT" "" "$treatment_token"
  assert_success "treatment review task lookup" "/api/treatment/tasks" || true
  review_task_id="$(json_find_id "$LAST_BODY_FILE" chargeBillId "$review_bill_id")"
  require_or_stop "treatment review task lookup" "reviewTaskId" "$review_task_id"
  request POST "/api/treatment/tasks/$review_task_id/accept" "" "$treatment_token"
  assert_success "treatment review accept" "/api/treatment/tasks/{id}/accept" || true
  request POST "/api/treatment/tasks/$review_task_id/start" "" "$treatment_token"
  assert_success "treatment review start" "/api/treatment/tasks/{id}/start" || true
  request POST "/api/treatment/tasks/$review_task_id/manual-reviews/resolve" "{\"resolution\":\"manual close\",\"reason\":\"remaining manual review\",\"financialReference\":\"N/A\",\"allowArchive\":true}" "$treatment_token"
  assert_success "treatment manual review resolve" "/api/treatment/tasks/{id}/manual-reviews/resolve" || true
  request GET "/api/treatment/tasks/$review_task_id/manual-reviews" "" "$treatment_token"
  assert_success "treatment manual reviews list" "/api/treatment/tasks/{id}/manual-reviews" || true
  save_state
}

run_clinical_ai_retry() {
  load_state
  login_staff_only
  require_or_stop "clinical ai retry state" "medicalTaskId" "${medical_task_id:-}"
  request POST "/api/medical-tech/tasks/$medical_task_id/ai-preliminary-reports/generate" "{\"extraInput\":{\"remaining\":\"clinical-retry\"}}" "$exam_doctor_token"
  assert_success "medical tech ai report generate retry" "/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate" || true
  request POST "/api/medical-tech/tasks/$medical_task_id/image-analysis" "{\"extraInput\":{\"remaining\":\"image-retry\"}}" "$exam_doctor_token"
  assert_success "medical tech image analysis retry" "/api/medical-tech/tasks/{id}/image-analysis" || true
  save_state
}

run_prescription_pharmacy() {
  login_all
  create_visit

  request POST "/api/registrations/queue/$queue_ticket_id/call" "" "$doctor_token"
  assert_success "rx queue call" "/api/registrations/queue/{ticketId}/call" || true
  request POST "/api/registrations/queue/$queue_ticket_id/accept" "" "$doctor_token"
  assert_success "rx queue accept" "/api/registrations/queue/{ticketId}/accept" || true
  request GET "/api/outpatient/visit-cases/by-registration?registrationId=$registration_id" "" "$doctor_token"
  assert_success "rx visit case by registration" "/api/outpatient/visit-cases/by-registration" || true
  visit_case_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_or_stop "rx visit case by registration" "visitCaseId" "$visit_case_id"

  local rx_body
  rx_body="{\"visitCaseId\":$visit_case_id,\"registrationId\":$registration_id,\"patientId\":$patient_id,\"departmentId\":$department_id,\"diagnosisSummary\":\"remaining upper respiratory infection\",\"items\":[{\"drugId\":1,\"drugName\":\"Amoxicillin Capsule\",\"dosage\":\"0.5g\",\"usageMethod\":\"口服\",\"frequency\":\"tid\",\"durationDays\":3,\"quantity\":1,\"unitPrice\":12.50,\"remarks\":\"remaining rx\"}]}"
  request POST /api/prescriptions "$rx_body" "$doctor_token"
  assert_success "prescription create REST" "/api/prescriptions" || true
  prescription_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_or_stop "prescription create REST" "prescriptionId" "$prescription_id"
  request GET "/api/prescriptions/$prescription_id" "" "$doctor_token"
  assert_success "prescription detail" "/api/prescriptions/{id}" || true
  request GET /api/prescriptions/mine "" "$patient_token"
  assert_success "prescriptions mine" "/api/prescriptions/mine" || true
  request GET /api/prescription/list "" "$patient_token"
  assert_success "prescription compat list" "/api/prescription/list" || true

  request POST "/api/prescriptions/$prescription_id/ai-review" "{\"riskLevel\":\"LOW\",\"medicationSuggestions\":\"remaining review ok\",\"interactionWarnings\":\"none\",\"rawResult\":\"remaining\"}" "$doctor_token"
  assert_success "prescription ai review REST" "/api/prescriptions/{id}/ai-review" || true
  ai_review_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_or_stop "prescription ai review REST" "aiReviewId" "$ai_review_id"
  request POST "/api/prescriptions/$prescription_id/confirm" "{\"aiReviewRecordId\":$ai_review_id,\"approvalReference\":\"remaining-rx-$TS\"}" "$doctor_token"
  assert_success "prescription confirm" "/api/prescriptions/{id}/confirm" || true
  prescription_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
  require_or_stop "prescription confirm" "chargeBillId" "$prescription_bill_id"
  request POST "/api/billing/charge-bills/$prescription_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"remaining\",\"traceId\":\"remaining-rx-pay-$TS\"}" "$patient_token"
  assert_success "prescription charge bill pay" "/api/billing/charge-bills/{id}/pay" || true

  local attempt
  dispense_order_id=""
  for attempt in 1 2 3 4 5; do
    request GET /api/pharmacy/dispense-orders "" "$pharmacy_token"
    assert_success "pharmacy dispense orders lookup attempt $attempt" "/api/pharmacy/dispense-orders" || true
    dispense_order_id="$(json_find_id "$LAST_BODY_FILE" prescriptionId "$prescription_id")"
    if [[ -n "$dispense_order_id" ]]; then
      break
    fi
    sleep 1
  done
  require_or_stop "pharmacy dispense orders lookup" "dispenseOrderId" "$dispense_order_id"
  request GET /api/pharmacy/queue "" "$pharmacy_token"
  assert_success "pharmacy queue alias" "/api/pharmacy/queue" || true
  request GET "/api/pharmacy/dispense-orders?status=WAITING" "" "$pharmacy_token"
  assert_success "pharmacy queue status filter" "/api/pharmacy/dispense-orders?status=WAITING" || true
  request GET "/api/pharmacy/dispense-orders/$dispense_order_id" "" "$pharmacy_token"
  assert_success "pharmacy dispense detail" "/api/pharmacy/dispense-orders/{id}" || true
  request GET /api/pharmacy/dispense-orders/mine "" "$patient_token"
  assert_success "pharmacy dispense mine" "/api/pharmacy/dispense-orders/mine" || true
  request POST "/api/pharmacy/dispense-orders/$dispense_order_id/prepare" "{\"remarks\":\"remaining prepared\"}" "$pharmacy_token"
  assert_success "pharmacy prepare" "/api/pharmacy/dispense-orders/{id}/prepare" || true
  request POST "/api/pharmacy/dispense-orders/$dispense_order_id/dispense" "{\"remarks\":\"remaining dispensed\"}" "$pharmacy_token"
  assert_success "pharmacy dispense complete" "/api/pharmacy/dispense-orders/{id}/dispense" || true
  request POST "/api/pharmacy/dispense-orders/$dispense_order_id/returns" "{\"reason\":\"remaining return request\"}" "$pharmacy_token"
  assert_success "pharmacy return request" "/api/pharmacy/dispense-orders/{id}/returns" || true
  pharmacy_return_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "pharmacy return request" "returnId" "$pharmacy_return_id" || true
  request GET "/api/pharmacy/dispense-orders/$dispense_order_id/returns" "" "$pharmacy_token"
  assert_success "pharmacy returns list" "/api/pharmacy/dispense-orders/{id}/returns" || true
  if [[ -n "${pharmacy_return_id:-}" ]]; then
    request POST "/api/pharmacy/returns/$pharmacy_return_id/complete" "{\"remarks\":\"public endpoint is terminal-event driven\"}" "$pharmacy_token"
    allow_success_or_conflict "pharmacy return complete endpoint" "/api/pharmacy/returns/{id}/complete" || true
  fi

  local withdraw_body withdraw_review_id
  withdraw_body="{\"visitCaseId\":$visit_case_id,\"registrationId\":$registration_id,\"patientId\":$patient_id,\"departmentId\":$department_id,\"diagnosisSummary\":\"remaining withdraw branch\",\"items\":[{\"drugId\":2,\"drugName\":\"Ibuprofen Tablet\",\"dosage\":\"0.2g\",\"usageMethod\":\"口服\",\"frequency\":\"bid\",\"durationDays\":1,\"quantity\":1,\"unitPrice\":5.00,\"remarks\":\"remaining withdraw\"}]}"
  request POST /api/prescription/create "$withdraw_body" "$doctor_token"
  assert_success "prescription compat create" "/api/prescription/create" || true
  draft_prescription_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "prescription compat create" "draftPrescriptionId" "$draft_prescription_id" || true
  if [[ -n "${draft_prescription_id:-}" ]]; then
    request POST /api/prescription/check "{\"prescriptionId\":$draft_prescription_id,\"riskLevel\":\"LOW\",\"medicationSuggestions\":\"compat ok\",\"interactionWarnings\":\"none\",\"rawResult\":\"remaining compat\"}" "$doctor_token"
    assert_success "prescription compat check" "/api/prescription/check" || true
    withdraw_review_id="$(json_value "$LAST_BODY_FILE" data.id)"
    request POST "/api/prescriptions/$draft_prescription_id/confirm" "{\"aiReviewRecordId\":$withdraw_review_id,\"approvalReference\":\"remaining-withdraw-$TS\"}" "$doctor_token"
    assert_success "prescription withdraw branch confirm" "/api/prescriptions/{id}/confirm" || true
    request POST "/api/prescriptions/$draft_prescription_id/withdraw" "{\"reason\":\"remaining unpaid withdraw\"}" "$doctor_token"
    assert_success "prescription withdraw" "/api/prescriptions/{id}/withdraw" || true
  fi
  save_state
}

run_record_ai_knowledge() {
  login_all
  if [[ -z "${visit_case_id:-}" ]]; then
    create_visit
    request POST "/api/registrations/queue/$queue_ticket_id/call" "" "$doctor_token"
    assert_success "record queue call" "/api/registrations/queue/{ticketId}/call" || true
    request POST "/api/registrations/queue/$queue_ticket_id/accept" "" "$doctor_token"
    assert_success "record queue accept" "/api/registrations/queue/{ticketId}/accept" || true
    request GET "/api/outpatient/visit-cases/by-registration?registrationId=$registration_id" "" "$doctor_token"
    assert_success "record visit case by registration" "/api/outpatient/visit-cases/by-registration" || true
    visit_case_id="$(json_value "$LAST_BODY_FILE" data.id)"
    require_or_stop "record visit case by registration" "visitCaseId" "$visit_case_id"
  fi
  require_or_stop "record state" "visitCaseId" "$visit_case_id"
  require_or_stop "record state" "patientId" "$patient_id"

  request POST /api/ai/scenes/invoke "{\"scenario\":\"MEDICAL_RECORD_DRAFT\",\"businessType\":\"VISIT_CASE\",\"businessId\":\"$visit_case_id\",\"patientId\":$patient_id,\"operatorStaffId\":1,\"input\":{\"chiefComplaint\":\"remaining cough\"}}" "$doctor_token"
  assert_success "ai scene invoke" "/api/ai/scenes/invoke" || true
  ai_record_id="$(json_value "$LAST_BODY_FILE" data.aiRecordId)"
  require_value "ai scene invoke" "aiRecordId" "$ai_record_id" || true
  if [[ -n "${ai_record_id:-}" ]]; then
    request GET "/api/ai/records/$ai_record_id" "" "$doctor_token"
    assert_success "ai record detail" "/api/ai/records/{id}" || true
  fi
  request GET /api/ai/prompt-templates "" "$doctor_token"
  assert_success "ai prompt templates" "/api/ai/prompt-templates" || true

  request POST /api/ai/stream-sessions "{\"scenario\":\"MEDICAL_RECORD_DRAFT\",\"businessType\":\"VISIT_CASE\",\"businessId\":\"$visit_case_id\",\"patientId\":$patient_id,\"operatorStaffId\":1,\"input\":{\"remaining\":\"stream\"}}" "$doctor_token"
  assert_success "ai stream create" "/api/ai/stream-sessions" || true
  stream_no="$(json_value "$LAST_BODY_FILE" data.streamSessionNo)"
  require_value "ai stream create" "streamNo" "$stream_no" || true
  if [[ -n "${stream_no:-}" ]]; then
    request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"remaining draft chunk \",\"finalChunk\":false}" "$doctor_token"
    assert_success "ai stream append chunk" "/api/ai/stream-sessions/{sessionNo}/chunks" || true
    request POST "/api/ai/stream-sessions/$stream_no/chunks" "{\"content\":\"final text\",\"finalChunk\":true}" "$doctor_token"
    assert_success "ai stream append final chunk" "/api/ai/stream-sessions/{sessionNo}/chunks" || true
    request GET "/api/ai/stream-sessions/$stream_no" "" "$doctor_token"
    assert_success "ai stream status" "/api/ai/stream-sessions/{sessionNo}" || true
    request GET "/api/ai/stream-sessions/$stream_no/events" "" "$doctor_token"
    if [[ "$LAST_STATUS" =~ ^2 ]]; then
      record "ai stream events" "/api/ai/stream-sessions/{sessionNo}/events" "LIVE_ASSERT_PASS HTTP_$LAST_STATUS sse"
    else
      record "ai stream events" "/api/ai/stream-sessions/{sessionNo}/events" "LIVE_ASSERT_FAIL HTTP_$LAST_STATUS"
      STEP_FAILURES=$((STEP_FAILURES + 1))
    fi
  fi

  local content_json
  content_json="{\"chiefComplaint\":\"remaining cough\",\"presentIllness\":\"cough two days\",\"pastHistory\":\"none\",\"physicalExam\":\"throat congestion\",\"auxiliaryExamSummary\":\"none\",\"treatmentSummary\":\"oral medicine\",\"diagnosis\":\"upper respiratory infection\",\"treatmentAdvice\":\"follow up\"}"
  request POST /api/medical-records/drafts/generate "{\"visitCaseId\":$visit_case_id,\"patientId\":$patient_id,\"doctorStaffId\":1,\"departmentId\":${department_id:-1},\"aiRecordId\":\"${ai_record_id:-}\",\"aiStreamSessionId\":\"${stream_no:-}\",\"sourceSnapshot\":\"remaining\",\"ragHit\":false,\"aiDegraded\":true,\"content\":$content_json}" "$doctor_token"
  assert_success "medical record draft generate REST" "/api/medical-records/drafts/generate" || true
  local draft_id
  draft_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "medical record draft generate REST" "draftId" "$draft_id" || true
  request POST /api/medical-record/generate "{\"visitCaseId\":$visit_case_id,\"patientId\":$patient_id,\"doctorStaffId\":1,\"departmentId\":${department_id:-1},\"sourceSnapshot\":\"remaining compat\",\"aiDegraded\":true,\"content\":$content_json}" "$doctor_token"
  assert_success "medical record draft generate compat" "/api/medical-record/generate" || true
  if [[ -z "${draft_id:-}" ]]; then
    draft_id="$(json_value "$LAST_BODY_FILE" data.id)"
  fi
  request POST /api/medical-records "{\"draftId\":${draft_id:-null},\"visitCaseId\":$visit_case_id,\"patientId\":$patient_id,\"doctorStaffId\":1,\"departmentId\":${department_id:-1},\"content\":$content_json}" "$doctor_token"
  assert_success "medical record save REST" "/api/medical-records" || true
  record_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "medical record save REST" "recordId" "$record_id" || true
  request GET "/api/medical-records?visitCaseId=$visit_case_id" "" "$doctor_token"
  assert_success "medical records list by visit" "/api/medical-records" || true
  request GET /api/medical-record/list "" "$patient_token"
  assert_success "medical record compat list" "/api/medical-record/list" || true
  if [[ -n "${record_id:-}" ]]; then
    request GET "/api/medical-records/$record_id" "" "$doctor_token"
    assert_success "medical record detail REST" "/api/medical-records/{id}" || true
    request GET "/api/medical-record/detail?recordId=$record_id" "" "$doctor_token"
    assert_success "medical record detail compat" "/api/medical-record/detail" || true
  fi
  local archive_checklist
  archive_checklist="{\"paymentCompleted\":true,\"refundInProgress\":false,\"medicalTechResultCompleted\":true,\"treatmentCompleted\":true,\"dispenseCompleted\":true,\"notificationFailed\":false,\"aiDegraded\":true,\"ragMissed\":true}"
  request POST "/api/case-archives/check?visitCaseId=$visit_case_id" "$archive_checklist" "$doctor_token"
  assert_success "case archive check" "/api/case-archives/check" || true
  request POST /api/case-archives/archive "{\"visitCaseId\":$visit_case_id,\"checklist\":$archive_checklist}" "$doctor_token"
  allow_success_or_conflict "case archive archive" "/api/case-archives/archive" || true

  local source_key="remaining-knowledge-$TS"
  request POST /api/ai/knowledge/documents "{\"title\":\"Remaining Knowledge $TS\",\"scenario\":\"MEDICAL_RECORD_DRAFT\",\"sourceType\":\"ACCEPTANCE\",\"sourceKey\":\"$source_key\",\"versionLabel\":\"v1\",\"keywords\":[\"cough\",\"remaining\"],\"content\":\"cough fever upper respiratory infection treatment advice remaining acceptance knowledge\"}" "$admin_token"
  assert_success "ai knowledge document create" "/api/ai/knowledge/documents" || true
  knowledge_document_id="$(json_value "$LAST_BODY_FILE" data.id)"
  require_value "ai knowledge document create" "knowledgeDocumentId" "$knowledge_document_id" || true
  request GET "/api/ai/knowledge/documents?scenario=MEDICAL_RECORD_DRAFT&sourceKey=$source_key" "" "$admin_token"
  assert_success "ai knowledge documents list" "/api/ai/knowledge/documents" || true
  if [[ -n "${knowledge_document_id:-}" ]]; then
    request GET "/api/ai/knowledge/documents/$knowledge_document_id" "" "$admin_token"
    assert_success "ai knowledge document detail" "/api/ai/knowledge/documents/{id}" || true
    request PUT "/api/ai/knowledge/documents/$knowledge_document_id/enabled?enabled=true" "" "$admin_token"
    assert_success "ai knowledge document enabled" "/api/ai/knowledge/documents/{id}/enabled" || true
    request GET "/api/ai/knowledge/documents/$knowledge_document_id/chunks" "" "$admin_token"
    assert_success "ai knowledge chunks" "/api/ai/knowledge/documents/{id}/chunks" || true
    request POST "/api/ai/knowledge/documents/$knowledge_document_id/embedding-jobs" "" "$admin_token"
    assert_success "ai embedding job create" "/api/ai/knowledge/documents/{id}/embedding-jobs" || true
    embedding_job_no="$(json_value "$LAST_BODY_FILE" data.jobNo)"
    require_value "ai embedding job create" "embeddingJobNo" "$embedding_job_no" || true
  fi
  if [[ -n "${embedding_job_no:-}" ]]; then
    request POST "/api/ai/knowledge/embedding-jobs/$embedding_job_no/execute" "" "$admin_token"
    assert_success "ai embedding job execute" "/api/ai/knowledge/embedding-jobs/{jobNo}/execute" || true
    index_version="$(json_value "$LAST_BODY_FILE" data.indexVersion)"
    request GET "/api/ai/knowledge/embedding-jobs/$embedding_job_no" "" "$admin_token"
    assert_success "ai embedding job detail" "/api/ai/knowledge/embedding-jobs/{jobNo}" || true
  fi
  request GET /api/ai/knowledge/vector-indexes "" "$admin_token"
  assert_success "ai vector indexes" "/api/ai/knowledge/vector-indexes" || true
  if [[ -n "${index_version:-}" ]]; then
    request PUT "/api/ai/knowledge/vector-indexes/$index_version/enabled?enabled=true" "" "$admin_token"
    assert_success "ai vector index enabled" "/api/ai/knowledge/vector-indexes/{indexVersion}/enabled" || true
    request POST "/api/ai/knowledge/vector-indexes/$index_version/activate" "" "$admin_token"
    assert_success "ai vector index activate" "/api/ai/knowledge/vector-indexes/{indexVersion}/activate" || true
  fi
  request POST /api/ai/knowledge/rag/query "{\"scenario\":\"MEDICAL_RECORD_DRAFT\",\"keyword\":\"cough remaining\",\"topK\":3}" "$doctor_token"
  assert_success "ai rag query" "/api/ai/knowledge/rag/query" || true
  save_state
}

json_first_nested_id() {
  local file="$1"
  node - "$file" <<'NODE'
const fs = require('fs');
let out = '';
try {
  const body = JSON.parse(fs.readFileSync(process.argv[2], 'utf8') || '{}');
  const services = body.data && Array.isArray(body.data.services) ? body.data.services : [];
  for (const svc of services) {
    const data = svc && svc.data;
    const candidates = [];
    if (Array.isArray(data)) candidates.push(...data);
    if (data && Array.isArray(data.items)) candidates.push(...data.items);
    if (data && Array.isArray(data.content)) candidates.push(...data.content);
    if (data && Array.isArray(data.events)) candidates.push(...data.events);
    const found = candidates.find(item => item && item.id != null);
    if (found) {
      out = `${svc.serviceName || ''}:${found.id}`;
      break;
    }
  }
} catch (_) {}
process.stdout.write(out);
NODE
}

publish_notification_fixture() {
  local account_id="$1"
  local trace_id="remaining-notification-fixture-$TS"
  local token
  token="$(node - "$trace_id" <<'NODE'
const crypto = require('crypto');
const traceId = process.argv[2];
const secret = 'cloudclinic-service-token-secret-must-be-at-least-32-bytes';
function b64(input) {
  return Buffer.from(JSON.stringify(input)).toString('base64url');
}
const now = Math.floor(Date.now() / 1000);
const header = { alg: 'HS256', typ: 'JWT' };
const payload = {
  iss: 'cloudclinic-service',
  sub: 'remaining-acceptance',
  aud: ['notification-service'],
  scope: 'notification.publish',
  traceId,
  tenant: 'default',
  iat: now,
  exp: now + 300
};
const unsigned = `${b64(header)}.${b64(payload)}`;
const sig = crypto.createHmac('sha256', secret).update(unsigned).digest('base64url');
process.stdout.write(`${unsigned}.${sig}`);
NODE
)"
  local body
  body="{\"sourceCommandId\":\"remaining-notification-$TS\",\"sourceService\":\"remaining-acceptance\",\"notificationType\":\"GENERAL\",\"recipientAccountId\":$account_id,\"recipientRole\":\"PATIENT\",\"title\":\"Remaining notification $TS\",\"content\":\"remaining notification acceptance\",\"severity\":\"INFO\",\"businessType\":\"ACCEPTANCE\",\"businessId\":\"$TS\",\"deduplicationKey\":\"remaining-notification-$TS\"}"
  local tmp status
  tmp="$(mktemp)"
  status="$(curl -s -o "$tmp" -w "%{http_code}" -X POST \
    "$NOTIFICATION_INTERNAL_URL/api/internal/notifications/events/notification-requested" \
    -H "Authorization: Bearer $token" \
    -H "X-Trace-Id: $trace_id" \
    -H "Idempotency-Key: remaining-notification-$TS" \
    -H "Content-Type: application/json" \
    --max-time "$CURL_TIMEOUT" \
    --data "$body" || true)"
  LAST_STATUS="$status"
  LAST_BODY_FILE="$tmp"
  assert_success "notification fixture publish" "internal notification-service fixture" || true
}

publish_medical_record_inbox_fixture() {
  if [[ -z "${visit_case_id:-}" || -z "${patient_id:-}" ]]; then
    record "medical record inbox fixture" "internal medical-record-service fixture" "LIVE_SKIP missing visitCaseId or patientId from prior state"
    return 0
  fi
  local trace_id="remaining-medical-record-inbox-$TS"
  local event_id="remaining-medical-record-inbox-$TS"
  local token
  token="$(node - "$trace_id" <<'NODE'
const crypto = require('crypto');
const traceId = process.argv[2];
const secret = 'cloudclinic-service-token-secret-must-be-at-least-32-bytes';
function b64(input) {
  return Buffer.from(JSON.stringify(input)).toString('base64url');
}
const now = Math.floor(Date.now() / 1000);
const header = { alg: 'HS256', typ: 'JWT' };
const payload = {
  iss: 'cloudclinic-service',
  sub: 'remaining-acceptance',
  aud: ['medical-record-service'],
  scope: 'medical-record.draft.ai-final.write',
  traceId,
  tenant: 'default',
  iat: now,
  exp: now + 300
};
const unsigned = `${b64(header)}.${b64(payload)}`;
const sig = crypto.createHmac('sha256', secret).update(unsigned).digest('base64url');
process.stdout.write(`${unsigned}.${sig}`);
NODE
)"
  local body
  body="{\"eventId\":\"$event_id\",\"eventType\":\"AiStreamCompletedEvent\",\"producer\":\"ai-service\",\"traceId\":\"$trace_id\",\"businessType\":\"VISIT\",\"businessId\":\"$visit_case_id\",\"aggregateVersion\":1,\"idempotencyKey\":\"$event_id\",\"scene\":\"MEDICAL_RECORD_DRAFT\",\"aiRecordNo\":\"remaining-ai-record-$TS\",\"streamSessionNo\":\"${stream_no:-remaining-stream-$TS}\",\"patientId\":$patient_id,\"operatorStaffId\":${doctor_staff_id:-1},\"finalText\":\"remaining medical record inbox fixture\",\"finalResult\":{\"chiefComplaint\":\"remaining cough\",\"presentIllness\":\"remaining fixture from ai stream\",\"diagnosis\":\"upper respiratory infection\",\"treatmentAdvice\":\"follow up\"},\"ragHit\":false,\"aiDegraded\":true,\"metadata\":{\"source\":\"remaining_api_acceptance\"}}"
  local tmp status
  tmp="$(mktemp)"
  status="$(curl -s -o "$tmp" -w "%{http_code}" -X POST \
    "$MEDICAL_RECORD_INTERNAL_URL/api/internal/medical-record/ai-stream-completed" \
    -H "Authorization: Bearer $token" \
    -H "X-Trace-Id: $trace_id" \
    -H "Idempotency-Key: $event_id" \
    -H "Content-Type: application/json" \
    --max-time "$CURL_TIMEOUT" \
    --data "$body" || true)"
  LAST_STATUS="$status"
  LAST_BODY_FILE="$tmp"
  assert_success "medical record inbox fixture" "internal medical-record-service fixture" || true
}

run_notification_ops_extra() {
  login_all
  local patient_account_id
  request GET /api/auth/me "" "$patient_token"
  assert_success "patient auth me for notification account" "/api/auth/me" || true
  patient_account_id="$(json_value "$LAST_BODY_FILE" data.accountId)"
  require_value "patient auth me for notification account" "accountId" "$patient_account_id" || true
  if [[ -n "${patient_account_id:-}" ]]; then
    publish_notification_fixture "$patient_account_id"
  fi
  request GET "/api/notifications?size=10" "" "$patient_token"
  assert_success "notifications latest" "/api/notifications" || true
  notification_id="$(json_value "$LAST_BODY_FILE" data.0.notificationId)"
  request GET "/api/notifications/pull?afterCursor=0&size=10" "" "$patient_token"
  assert_success "notifications pull" "/api/notifications/pull" || true
  if [[ -z "${notification_id:-}" ]]; then
    notification_id="$(json_value "$LAST_BODY_FILE" data.notifications.0.notificationId)"
  fi
  if [[ -n "${notification_id:-}" ]]; then
    request PATCH /api/notifications/read "{\"notificationIds\":[$notification_id]}" "$patient_token"
    assert_success "notifications mark read" "/api/notifications/read" || true
  else
    record "notifications mark read" "/api/notifications/read" "LIVE_SKIP no notification returned for current account"
  fi
  publish_medical_record_inbox_fixture

  request GET /api/ops/targets "" "$admin_token"
  assert_success "ops targets" "/api/ops/targets" || true
  request GET /api/ops/events/outbox "" "$admin_token"
  assert_success "ops events outbox" "/api/ops/events/outbox" || true
  local outbox_pair outbox_service outbox_event_id
  outbox_pair="$(json_first_nested_id "$LAST_BODY_FILE")"
  outbox_service="${outbox_pair%%:*}"
  outbox_event_id="${outbox_pair#*:}"
  request GET /api/ops/events/inbox "" "$admin_token"
  assert_success "ops events inbox" "/api/ops/events/inbox" || true
  local inbox_pair inbox_service inbox_event_id
  inbox_pair="$(json_first_nested_id "$LAST_BODY_FILE")"
  inbox_service="${inbox_pair%%:*}"
  inbox_event_id="${inbox_pair#*:}"
  request GET /api/ops/events/dead-letters "" "$admin_token"
  assert_success "ops events dead letters" "/api/ops/events/dead-letters" || true

  if [[ -n "${outbox_event_id:-}" && "$outbox_event_id" != "$outbox_service" && -n "${outbox_service:-}" ]]; then
    ops_outbox_event_id="$outbox_event_id"
    request POST "/api/ops/events/outbox/$ops_outbox_event_id/replay" "{\"serviceName\":\"$outbox_service\",\"reason\":\"remaining replay probe\",\"operator\":\"admin\",\"tenant\":\"default\"}" "$admin_token"
    allow_success_or_conflict "ops outbox replay" "/api/ops/events/outbox/{eventId}/replay" || true
  else
    record "ops outbox replay" "/api/ops/events/outbox/{eventId}/replay" "LIVE_SKIP no real outbox event returned by aggregate"
  fi
  if [[ -n "${inbox_event_id:-}" && "$inbox_event_id" != "$inbox_service" && -n "${inbox_service:-}" ]]; then
    ops_inbox_event_id="$inbox_event_id"
    request POST "/api/ops/events/inbox/$ops_inbox_event_id/skip" "{\"serviceName\":\"$inbox_service\",\"reason\":\"remaining skip probe\",\"operator\":\"admin\",\"tenant\":\"default\",\"skipReason\":\"remaining acceptance\"}" "$admin_token"
    allow_success_or_conflict "ops inbox skip" "/api/ops/events/inbox/{eventId}/skip" || true
  else
    record "ops inbox skip" "/api/ops/events/inbox/{eventId}/skip" "LIVE_SKIP no real inbox event returned by aggregate"
  fi
  save_state
}

finish() {
  append ""
  append "## Result"
  append ""
  if [[ "$STEP_FAILURES" -eq 0 ]]; then
    append "LIVE_REMAINING_ASSERTION_PASS: all $STAGE steps returned successful business assertions."
    echo "REMAINING_ACCEPTANCE_LOG=$LOG_FILE"
    exit 0
  fi
  append "LIVE_REMAINING_ASSERTION_FAIL: $STEP_FAILURES required live assertion(s) failed."
  echo "REMAINING_ACCEPTANCE_LOG=$LOG_FILE"
  if [[ "$STRICT_LIVE" == "1" ]]; then
    exit 1
  fi
}

init_log
load_state
case "$STAGE" in
  foundation)
    run_foundation
    ;;
  billing)
    run_billing
    ;;
  clinical)
    run_clinical
    ;;
  clinical-ai-retry)
    run_clinical_ai_retry
    ;;
  prescription-pharmacy)
    run_prescription_pharmacy
    ;;
  record-ai-knowledge)
    run_record_ai_knowledge
    ;;
  notification-ops-extra)
    run_notification_ops_extra
    ;;
  *)
    echo "Unknown STAGE: $STAGE" >&2
    exit 2
    ;;
esac
finish
