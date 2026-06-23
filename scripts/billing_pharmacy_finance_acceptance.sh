#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
GATEWAY_URL="$(acceptance_gateway_url)"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/billing_pharmacy_finance_acceptance_$TS.md"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"

PATIENT_PHONE="${PATIENT_PHONE:-13800000000}"
PATIENT_PASSWORD="${PATIENT_PASSWORD:-password}"
DOCTOR_USERNAME="${DOCTOR_USERNAME:-doctor_demo}"
DOCTOR_PASSWORD="${DOCTOR_PASSWORD:-password}"
DOCTOR_PROFILE_ID="${DOCTOR_PROFILE_ID:-1}"
DOCTOR_DEPARTMENT_ID="${DOCTOR_DEPARTMENT_ID:-1}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin_demo}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-password}"
PHARMACY_USERNAME="${PHARMACY_USERNAME:-pharmacy_demo}"
PHARMACY_PASSWORD="${PHARMACY_PASSWORD:-password}"
CASHIER_USERNAME="${CASHIER_USERNAME:-cashier_demo}"
CASHIER_PASSWORD="${CASHIER_PASSWORD:-password}"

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
    if (key === 'length' && Array.isArray(acc)) return acc.length;
    return acc[key];
  }, data);
} catch (_) {
  value = undefined;
}
if (value !== undefined && value !== null) process.stdout.write(String(value));
NODE
}

json_dispense_order_id_by_prescription() {
  local file="$1"
  local prescription_id="$2"
  node - "$file" "$prescription_id" <<'NODE'
const fs = require('fs');
const [file, prescriptionId] = process.argv.slice(2);
let out = '';
try {
  const body = JSON.parse(fs.readFileSync(file, 'utf8') || '{}');
  const rows = Array.isArray(body.data) ? body.data : [];
  const row = rows.find((item) => String(item.prescriptionId) === String(prescriptionId));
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
  local idempotency_key="${5:-finance-$TS-$RANDOM}"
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

stop_if_missing() {
  local step="$1"
  local name="$2"
  local value="$3"
  require_value "$step" "$name" "$value" || true
  if [[ -z "$value" ]]; then
    append
    append "LIVE_STAGE_ASSERTION_STOP: missing $name after $step; remaining business chain cannot be executed with real linked IDs."
    printf '%s\n' "$LOG_FILE"
    exit 1
  fi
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

assert_min_int() {
  local step="$1"
  local name="$2"
  local value="$3"
  local minimum="$4"
  if [[ "$value" =~ ^[0-9]+$ && "$value" -ge "$minimum" ]]; then
    append "- $step: $name=$value >= $minimum"
    return 0
  fi
  append "- $step: $name expected >= $minimum but got ${value:-<empty>}"
  STEP_FAILURES=$((STEP_FAILURES + 1))
  return 1
}

poll_dispense_order() {
  local token="$1"
  local prescription_id="$2"
  local found=""
  for _ in 1 2 3 4 5 6 7 8; do
    request GET /api/pharmacy/dispense-orders "" "$token"
    assert_success "pharmacy order lookup" "/api/pharmacy/dispense-orders" || true
    found="$(json_dispense_order_id_by_prescription "$LAST_BODY_FILE" "$prescription_id")"
    if [[ -n "$found" ]]; then
      printf '%s' "$found"
      return 0
    fi
    sleep 1
  done
  return 1
}

today_utc() {
  date -u +%F
}

register_fresh_patient() {
  local unique_phone="136${TS:6:8}"
  local unique_id="finance-$TS-$RANDOM"
  request POST /api/patient/register "{\"realName\":\"Finance Acceptance Patient $TS\",\"phone\":\"$unique_phone\",\"gender\":\"UNKNOWN\",\"password\":\"$PATIENT_PASSWORD\",\"birthDate\":\"1990-01-01\",\"idDocumentType\":\"ID_CARD\",\"idDocumentNo\":\"$unique_id\",\"address\":\"finance acceptance\",\"emergencyContactName\":\"Acceptance Contact\",\"emergencyContactPhone\":\"13900000000\"}" "" "finance-patient-register-$TS"
  assert_success "patient registration" "/api/patient/register" || true
  registered_status="$(json_value "$LAST_BODY_FILE" data.accountBindingStatus)"
  require_value "patient registration" "accountBindingStatus" "$registered_status" || true
  PATIENT_PHONE="$unique_phone"
}

append "# Billing/Pharmacy Finance Acceptance Transcript"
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
doctor_staff_id="$(json_value "$LAST_BODY_FILE" data.staffId)"
require_value "doctor login" "doctorToken" "$doctor_token" || true

request POST /api/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"ADMIN\"}"
assert_success "admin login" "/api/auth/login" || true
admin_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
require_value "admin login" "adminToken" "$admin_token" || true

request POST /api/auth/login "{\"username\":\"$PHARMACY_USERNAME\",\"password\":\"$PHARMACY_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"PHARMACY\"}"
assert_success "pharmacy login" "/api/auth/login" || true
pharmacy_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
require_value "pharmacy login" "pharmacyToken" "$pharmacy_token" || true

request POST /api/auth/login "{\"username\":\"$CASHIER_USERNAME\",\"password\":\"$CASHIER_PASSWORD\",\"loginType\":\"STAFF\",\"activeRole\":\"CASHIER\"}"
assert_success "cashier login" "/api/auth/login" || true
cashier_token="$(json_value "$LAST_BODY_FILE" data.accessToken)"
require_value "cashier login" "cashierToken" "$cashier_token" || true

request POST /api/patient/pre-consultations "{\"chiefComplaint\":\"finance acceptance cough\",\"symptomDescription\":\"cough with fever for finance flow\",\"medicalHistory\":\"none\",\"visitPurpose\":\"billing pharmacy acceptance\"}" "$patient_token"
assert_success "pre consultation create" "/api/patient/pre-consultations" || true
session_id="$(json_value "$LAST_BODY_FILE" data.sessionId)"
require_value "pre consultation create" "sessionId" "$session_id" || true

request POST "/api/patient/pre-consultations/$session_id/triage" "{}" "$patient_token"
assert_success "pre consultation triage" "/api/patient/pre-consultations/{id}/triage" || true

request GET "/api/catalog/schedules/available?doctorProfileId=$DOCTOR_PROFILE_ID&departmentId=$DOCTOR_DEPARTMENT_ID" "" "$patient_token"
assert_success "schedule lookup" "/api/catalog/schedules/available" || true
schedule_id="$(json_value "$LAST_BODY_FILE" data.0.scheduleId)"
department_id="$(json_value "$LAST_BODY_FILE" data.0.departmentId)"
department_name="$(json_value "$LAST_BODY_FILE" data.0.departmentName)"
doctor_profile_id="$(json_value "$LAST_BODY_FILE" data.0.doctorProfileId)"
doctor_staff_id="${doctor_staff_id:-$(json_value "$LAST_BODY_FILE" data.0.staffId)}"
doctor_name="$(json_value "$LAST_BODY_FILE" data.0.doctorName)"
appointment_date="$(json_value "$LAST_BODY_FILE" data.0.scheduleDate)"
time_slot="$(json_value "$LAST_BODY_FILE" data.0.timeSlot)"
registration_fee="$(json_value "$LAST_BODY_FILE" data.0.registrationFee)"
stop_if_missing "schedule lookup" "scheduleId" "$schedule_id"

request POST /api/registration/create "{\"preConsultationSessionId\":$session_id,\"scheduleId\":$schedule_id,\"departmentId\":$department_id,\"departmentName\":\"$department_name\",\"doctorProfileId\":$doctor_profile_id,\"doctorStaffId\":${doctor_staff_id:-null},\"doctorName\":\"$doctor_name\",\"doctorTitle\":\"Acceptance Doctor\",\"appointmentDate\":\"$appointment_date\",\"timeSlot\":\"$time_slot\",\"registrationFee\":${registration_fee:-0}}" "$patient_token"
assert_success "registration create" "/api/registration/create" || true
registration_id="$(json_value "$LAST_BODY_FILE" data.id)"
registration_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
stop_if_missing "registration create" "registrationId" "$registration_id"
stop_if_missing "registration create" "registrationChargeBillId" "$registration_bill_id"

request POST "/api/billing/charge-bills/$registration_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"finance-acceptance\",\"traceId\":\"finance-registration-$TS\"}" "$patient_token" "finance-registration-pay-$TS"
assert_success "registration payment" "/api/billing/charge-bills/{id}/pay" || true

request POST "/api/registrations/queue/call-next?doctorProfileId=$doctor_profile_id&appointmentDate=$appointment_date" "" "$doctor_token"
assert_success "queue call next" "/api/registrations/queue/call-next" || true
queue_ticket_id="$(json_value "$LAST_BODY_FILE" data.id)"
stop_if_missing "queue call next" "queueTicketId" "$queue_ticket_id"

request POST "/api/registrations/queue/$queue_ticket_id/accept" "" "$doctor_token"
assert_success "queue accept" "/api/registrations/queue/{ticketId}/accept" || true

request GET "/api/outpatient/visit-cases/by-registration?registrationId=$registration_id" "" "$doctor_token"
assert_success "visit case lookup" "/api/outpatient/visit-cases/by-registration" || true
visit_case_id="$(json_value "$LAST_BODY_FILE" data.id)"
stop_if_missing "visit case lookup" "visitCaseId" "$visit_case_id"

request PUT "/api/outpatient/visit-cases/$visit_case_id/initial-consultation" "{\"chiefComplaint\":\"finance acceptance cough\",\"presentIllness\":\"cough and fever\",\"physicalExam\":\"pharyngeal congestion\"}" "$doctor_token"
assert_success "doctor initial consultation" "/api/outpatient/visit-cases/{id}/initial-consultation" || true

request POST "/api/outpatient/visit-cases/$visit_case_id/diagnoses" "{\"diagnosisCode\":\"J06.900\",\"diagnosisName\":\"acute upper respiratory infection\",\"primaryDiagnosis\":true}" "$doctor_token"
assert_success "doctor diagnosis" "/api/outpatient/visit-cases/{id}/diagnoses" || true

request POST /api/prescriptions "{\"visitCaseId\":$visit_case_id,\"registrationId\":$registration_id,\"patientId\":$patient_id,\"departmentId\":$department_id,\"diagnosisSummary\":\"acute upper respiratory infection\",\"items\":[{\"drugId\":2,\"drugName\":\"Ibuprofen Tablet\",\"dosage\":\"0.2g\",\"usageMethod\":\"oral\",\"frequency\":\"three times daily\",\"durationDays\":3,\"quantity\":1,\"unitPrice\":12.00,\"remarks\":\"finance acceptance prescription\"}]}" "$doctor_token" "finance-rx-create-$TS"
assert_success "prescription create" "/api/prescriptions" || true
prescription_id="$(json_value "$LAST_BODY_FILE" data.id)"
stop_if_missing "prescription create" "prescriptionId" "$prescription_id"

request POST "/api/prescriptions/$prescription_id/ai-review" "{\"riskLevel\":\"LOW\",\"medicationSuggestions\":\"take as instructed\",\"interactionWarnings\":\"no obvious interaction\",\"rawResult\":\"finance acceptance review\"}" "$doctor_token" "finance-rx-ai-review-$TS"
assert_success "prescription AI review" "/api/prescriptions/{id}/ai-review" || true
ai_review_id="$(json_value "$LAST_BODY_FILE" data.id)"
review_status="$(json_value "$LAST_BODY_FILE" data.reviewStatus)"
stop_if_missing "prescription AI review" "aiReviewId" "$ai_review_id"
assert_equals "prescription AI review" "reviewStatus" "$review_status" "READY_FOR_CONFIRM" || true

request POST "/api/prescriptions/$prescription_id/confirm" "{\"aiReviewRecordId\":$ai_review_id}" "$doctor_token" "finance-rx-confirm-$TS"
assert_success "prescription confirm" "/api/prescriptions/{id}/confirm" || true
prescription_bill_id="$(json_value "$LAST_BODY_FILE" data.chargeBillId)"
stop_if_missing "prescription confirm" "prescriptionChargeBillId" "$prescription_bill_id"

request POST "/api/billing/charge-bills/$prescription_bill_id/pay" "{\"paymentMethod\":\"MOCK\",\"operatorSource\":\"finance-acceptance\",\"traceId\":\"finance-rx-pay-$TS\"}" "$patient_token" "finance-rx-pay-$TS"
assert_success "prescription payment" "/api/billing/charge-bills/{id}/pay" || true
prescription_payment_record_id="$(json_value "$LAST_BODY_FILE" data.paymentRecordId)"
stop_if_missing "prescription payment" "paymentRecordId" "$prescription_payment_record_id"

dispense_order_id="$(poll_dispense_order "$pharmacy_token" "$prescription_id" || true)"
stop_if_missing "pharmacy order lookup" "dispenseOrderId" "$dispense_order_id"

request POST "/api/pharmacy/dispense-orders/$dispense_order_id/prepare" "{\"remarks\":\"finance acceptance prepare\"}" "$pharmacy_token" "finance-dispense-prepare-$TS"
assert_success "pharmacy prepare" "/api/pharmacy/dispense-orders/{id}/prepare" || true
prepare_status="$(json_value "$LAST_BODY_FILE" data.status)"
assert_equals "pharmacy prepare" "status" "$prepare_status" "PREPARED" || true

request POST "/api/pharmacy/dispense-orders/$dispense_order_id/dispense" "{\"remarks\":\"finance acceptance dispense\"}" "$pharmacy_token" "finance-dispense-complete-$TS"
assert_success "pharmacy dispense" "/api/pharmacy/dispense-orders/{id}/dispense" || true
dispense_status="$(json_value "$LAST_BODY_FILE" data.status)"
assert_equals "pharmacy dispense" "status" "$dispense_status" "DISPENSED" || true

request POST "/api/billing/charge-bills/$prescription_bill_id/invoices" "{\"operatorId\":\"finance-acceptance\"}" "$cashier_token" "finance-invoice-issue-$TS"
assert_success "invoice issue" "/api/billing/charge-bills/{id}/invoices" || true
invoice_id="$(json_value "$LAST_BODY_FILE" data.id)"
invoice_status="$(json_value "$LAST_BODY_FILE" data.status)"
stop_if_missing "invoice issue" "invoiceId" "$invoice_id"
assert_equals "invoice issue" "status" "$invoice_status" "ISSUED" || true

request POST "/api/billing/invoices/$invoice_id/reprint" "" "$cashier_token" "finance-invoice-reprint-$TS"
assert_success "invoice reprint" "/api/billing/invoices/{id}/reprint" || true
printed_count="$(json_value "$LAST_BODY_FILE" data.printedCount)"
assert_min_int "invoice reprint" "printedCount" "$printed_count" 1 || true

request POST "/api/pharmacy/dispense-orders/$dispense_order_id/returns" "{\"reason\":\"finance acceptance return after dispense\"}" "$pharmacy_token" "finance-pharmacy-return-$TS"
assert_success "pharmacy return request" "/api/pharmacy/dispense-orders/{id}/returns" || true
return_record_id="$(json_value "$LAST_BODY_FILE" data.id)"
refund_record_id="$(json_value "$LAST_BODY_FILE" data.refundRecordId)"
return_status="$(json_value "$LAST_BODY_FILE" data.status)"
stop_if_missing "pharmacy return request" "returnRecordId" "$return_record_id"
stop_if_missing "pharmacy return request" "refundRecordId" "$refund_record_id"
assert_equals "pharmacy return request" "status" "$return_status" "RETURN_REQUESTED" || true

request POST "/api/billing/refunds/$refund_record_id/approve" "{\"operatorId\":\"finance-acceptance\"}" "$cashier_token" "finance-refund-approve-$TS"
assert_success "refund approve" "/api/billing/refunds/{id}/approve" || true
refund_status="$(json_value "$LAST_BODY_FILE" data.status)"
assert_equals "refund approve" "status" "$refund_status" "SUCCEEDED" || true

request GET "/api/pharmacy/dispense-orders/$dispense_order_id/returns" "" "$pharmacy_token"
assert_success "pharmacy return list" "/api/pharmacy/dispense-orders/{id}/returns" || true
return_status_after_refund="$(json_value "$LAST_BODY_FILE" data.0.status)"
assert_equals "pharmacy return list" "status" "$return_status_after_refund" "RETURNED" || true

settlement_date="$(today_utc)"
request POST /api/billing/settlements "{\"settlementDate\":\"$settlement_date\"}" "$cashier_token" "finance-settlement-create-$TS"
assert_success "settlement create" "/api/billing/settlements" || true
settlement_id="$(json_value "$LAST_BODY_FILE" data.id)"
settlement_status_on_create="$(json_value "$LAST_BODY_FILE" data.status)"
payment_count="$(json_value "$LAST_BODY_FILE" data.paymentCount)"
refund_count="$(json_value "$LAST_BODY_FILE" data.refundCount)"
invoice_count="$(json_value "$LAST_BODY_FILE" data.invoiceCount)"
stop_if_missing "settlement create" "settlementId" "$settlement_id"
assert_min_int "settlement create" "paymentCount" "$payment_count" 1 || true
assert_min_int "settlement create" "invoiceCount" "$invoice_count" 1 || true
if [[ "$settlement_status_on_create" == "GENERATED" ]]; then
  assert_min_int "settlement create" "refundCount" "$refund_count" 1 || true
else
  append "- settlement create: existing settlement status=$settlement_status_on_create, refundCount=$refund_count treated as locked historical settlement"
fi

request POST "/api/billing/settlements/$settlement_id/adjustments/confirm" "{\"adjustmentAmount\":0.00,\"reason\":\"finance acceptance balanced\"}" "$cashier_token" "finance-settlement-adjustment-$TS"
assert_success "settlement adjustment confirm" "/api/billing/settlements/{id}/adjustments/confirm" || true
adjustment_reason="$(json_value "$LAST_BODY_FILE" data.adjustmentReason)"
assert_equals "settlement adjustment confirm" "adjustmentReason" "$adjustment_reason" "finance acceptance balanced" || true

request POST "/api/billing/settlements/$settlement_id/confirm" "{\"operatorId\":\"finance-acceptance\"}" "$cashier_token" "finance-settlement-confirm-$TS"
confirm_result=0
assert_success_or_state_conflict "settlement confirm" "/api/billing/settlements/{id}/confirm" || confirm_result=$?
if [[ "$confirm_result" -eq 0 ]]; then
  settlement_status="$(json_value "$LAST_BODY_FILE" data.status)"
  assert_equals "settlement confirm" "status" "$settlement_status" "CONFIRMED" || true
elif [[ "$confirm_result" -eq 2 ]]; then
  request GET "/api/billing/settlements/$settlement_id" "" "$cashier_token"
  assert_success "settlement confirm already terminal detail" "/api/billing/settlements/{id}" || true
  settlement_status="$(json_value "$LAST_BODY_FILE" data.status)"
  assert_equals "settlement confirm already terminal detail" "status" "$settlement_status" "CONFIRMED" || true
fi

request POST "/api/billing/settlements/$settlement_id/export" "{\"exportFormat\":\"CSV\"}" "$cashier_token" "finance-settlement-export-$TS"
assert_success "settlement export" "/api/billing/settlements/{id}/export" || true
export_count="$(json_value "$LAST_BODY_FILE" data.exportCount)"
export_format="$(json_value "$LAST_BODY_FILE" data.exportFormat)"
assert_min_int "settlement export" "exportCount" "$export_count" 1 || true
assert_equals "settlement export" "exportFormat" "$export_format" "CSV" || true

append
append "## Captured Business Chain"
append
append "- patientId: $patient_id"
append "- registrationId: $registration_id"
append "- registrationChargeBillId: $registration_bill_id"
append "- queueTicketId: $queue_ticket_id"
append "- visitCaseId: $visit_case_id"
append "- prescriptionId: $prescription_id"
append "- aiReviewId: $ai_review_id"
append "- prescriptionChargeBillId: $prescription_bill_id"
append "- paymentRecordId: $prescription_payment_record_id"
append "- dispenseOrderId: $dispense_order_id"
append "- invoiceId: $invoice_id"
append "- returnRecordId: $return_record_id"
append "- refundRecordId: $refund_record_id"
append "- settlementId: $settlement_id"

append
append "## Result"
append
if [[ "$STEP_FAILURES" -eq 0 ]]; then
  append "LIVE_STAGE_ASSERTION_PASS: prescription payment, invoice, pharmacy return, billing refund event, returned status, settlement adjustment/confirm/export all passed through API Gateway with fresh linked IDs."
  printf '%s\n' "$LOG_FILE"
  exit 0
fi

append "LIVE_STAGE_ASSERTION_FAIL: $STEP_FAILURES required live assertion(s) failed."
printf '%s\n' "$LOG_FILE"
exit 1
