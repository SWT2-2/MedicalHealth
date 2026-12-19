#!/usr/bin/env bash
#
# Phase 5 end-to-end smoke test for the T4-1 / T4-2 / T4-3 AI agents.
#
# The script talks to a LIVE gateway (default http://127.0.0.1:8080) and verifies the real
# two-phase pendingAction flow, the audit `toolCalls[]` array and the cross-subsystem data
# chain:
#
#   T4-1  patient triage chat -> CREATE_REGISTRATION pending action -> confirmed registration
#   T4-2  doctor prescription assist -> SAVE_PRESCRIPTION -> confirmed prescription
#   T4-3  doctor medical-record assist -> SAVE_AND_ARCHIVE_RECORD -> archived record
#
# Every piece of test data is derived from a dynamic timestamp so parallel/repeated runs never
# collide. The script asserts the real business success code, the exact write/read IDs and at
# least one dirty-input response, and cleans up every artefact that the public API allows to be
# cleaned (registration cancel + unpaid prescription withdraw). Archived clinical documents are
# append-only audit evidence by design, therefore they cannot be deleted through the API.
#
# Usage:
#   bash scripts/smoke-swt3-agents.sh --dry-run        # print the plan, no network access
#   DRY_RUN=1 bash scripts/smoke-swt3-agents.sh        # same, via environment variable
#   bash scripts/smoke-swt3-agents.sh                  # run the full chain
#   SMOKE_PATIENT_TOKEN=... SMOKE_DOCTOR_TOKEN=... bash scripts/smoke-swt3-agents.sh
#
# Environment:
#   BASE_URL                 gateway base URL (default http://127.0.0.1:8080)
#   SMOKE_PATIENT_TOKEN      JWT of a PATIENT actor; skips interactive login
#   SMOKE_DOCTOR_TOKEN       JWT of a DOCTOR actor; skips interactive login
#   SMOKE_PATIENT_USERNAME   default patient_demo
#   SMOKE_PATIENT_PASSWORD   default password
#   SMOKE_DOCTOR_USERNAME    default doctor_resp_demo
#   SMOKE_DOCTOR_PASSWORD    default password
#   SMOKE_VISIT_CASE_ID      existing visit case owned by the doctor (auto-discovered if unset)
#   SMOKE_SCHEDULE_ID        existing available schedule (auto-discovered if unset)
#   SMOKE_DEPARTMENT_ID      department of that schedule (auto-discovered if unset)
#   SMOKE_DOCTOR_INTENT      doctor intent sent to T4-2 (default a timestamped review intent)
#   SMOKE_SKIP_CLEANUP=1     keep the created registration/prescription for manual inspection
#   HTTP_TIMEOUT             per-request timeout in seconds (default 30)

set -Eeuo pipefail

BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
BASE_URL="${BASE_URL%/}"
HTTP_TIMEOUT="${HTTP_TIMEOUT:-30}"

SMOKE_PATIENT_USERNAME="${SMOKE_PATIENT_USERNAME:-patient_demo}"
SMOKE_PATIENT_PASSWORD="${SMOKE_PATIENT_PASSWORD:-password}"
SMOKE_DOCTOR_USERNAME="${SMOKE_DOCTOR_USERNAME:-doctor_resp_demo}"
SMOKE_DOCTOR_PASSWORD="${SMOKE_DOCTOR_PASSWORD:-password}"
SMOKE_SKIP_CLEANUP="${SMOKE_SKIP_CLEANUP:-0}"

DRY_RUN="${DRY_RUN:-0}"
RUN_TRIAGE=1
RUN_PRESCRIPTION=1
RUN_RECORD=1

TS="$(date +%s)-${RANDOM}"
TRACE="smoke-${TS}"
MESSAGE="smoke_${TS} 最近三天活动后胸闷气短，想确认应该挂哪个科室。"
CHIEF_COMPLAINT="smoke_${TS} 活动后胸闷气短"
SYMPTOM_DESCRIPTION="smoke_${TS} 三天前开始，活动后加重，休息后缓解，无发热。"
DOCTOR_INTENT="${SMOKE_DOCTOR_INTENT:-smoke_${TS} 请结合本次就诊资料复核处方草案}"
OVERRIDE_REASON="smoke_${TS} 医生已阅读相互作用与过敏提示并人工复核"

PATIENT_TOKEN="${SMOKE_PATIENT_TOKEN:-}"
DOCTOR_TOKEN="${SMOKE_DOCTOR_TOKEN:-}"

SCHEDULE_ID="${SMOKE_SCHEDULE_ID:-}"
DEPARTMENT_ID="${SMOKE_DEPARTMENT_ID:-}"
VISIT_CASE_ID="${SMOKE_VISIT_CASE_ID:-}"
SESSION_ID=""
PENDING_ID=""
CONFIRM_TOKEN=""
REGISTRATION_ID=""
REGISTRATION_NO=""
PRESCRIPTION_ID=""
PRESCRIPTION_NO=""
RECORD_ID=""
RECORD_NO=""
ARCHIVE_NO=""
TRIAGE_RECORD_ID=""
TRIAGE_PENDING_ID=""
PRESCRIPTION_AI_RECORD_ID=""
RECORD_AI_RECORD_ID=""

WORK_DIR=""
HTTP_CODE=""
HTTP_BODY=""

usage() {
    cat <<'USAGE'
Usage: bash scripts/smoke-swt3-agents.sh [options]

Options:
  --dry-run             Print the planned calls and required environment, do not touch the network.
  --skip-triage         Skip the T4-1 flow.
  --skip-prescription   Skip the T4-2 flow.
  --skip-record         Skip the T4-3 flow.
  -h, --help            Show this help.

Required environment for a real run:
  A patient JWT and a doctor JWT, either via SMOKE_PATIENT_TOKEN / SMOKE_DOCTOR_TOKEN or by
  completing the captcha login interactively. T4-2/T4-3 additionally need a real visit case
  owned by the doctor; the script auto-discovers it from /api/outpatient/doctor/visit-overviews.
USAGE
}

log() { printf '[smoke] %s\n' "$*" >&2; }
section() { printf '\n===== %s =====\n' "$*"; }

fail() {
    printf '[smoke][FAIL] %s\n' "$*" >&2
    if [[ -n "${HTTP_BODY:-}" ]]; then
        printf '[smoke][FAIL] last HTTP %s body: %s\n' "${HTTP_CODE:-?}" "$HTTP_BODY" >&2
    fi
    exit 1
}

cleanup_work_dir() {
    if [[ -n "$WORK_DIR" && -d "$WORK_DIR" ]]; then
        rm -rf "$WORK_DIR"
    fi
}

while (($# > 0)); do
    case "$1" in
        --dry-run) DRY_RUN=1 ;;
        --skip-triage) RUN_TRIAGE=0 ;;
        --skip-prescription) RUN_PRESCRIPTION=0 ;;
        --skip-record) RUN_RECORD=0 ;;
        -h|--help) usage; exit 0 ;;
        *) fail "unknown option: $1" ;;
    esac
    shift
done

http_call() {
    # http_call METHOD PATH TOKEN [JSON_BODY] [IDEMPOTENCY_KEY]
    local method="$1"
    local path="$2"
    local token="$3"
    local body="${4:-}"
    local idem="${5:-}"
    local out
    out="$(mktemp)"
    local args=(
        -sS
        --max-time "$HTTP_TIMEOUT"
        -X "$method"
        -H "Accept: application/json"
        -H "X-Trace-Id: $TRACE"
        -o "$out"
        -w '%{http_code}'
    )
    if [[ -n "$token" ]]; then
        args+=(-H "Authorization: Bearer $token")
    fi
    if [[ -n "$body" ]]; then
        args+=(-H "Content-Type: application/json")
        args+=(--data "$body")
    fi
    if [[ -n "$idem" ]]; then
        args+=(-H "Idempotency-Key: $idem")
    fi
    if ! HTTP_CODE="$(curl "${args[@]}" "$BASE_URL$path")"; then
        rm -f "$out"
        HTTP_CODE="000"
        HTTP_BODY=""
        fail "curl transport error for $method $path"
    fi
    HTTP_BODY="$(cat "$out")"
    rm -f "$out"
}

jq_body() { jq -r "$@" <<<"$HTTP_BODY"; }

assert_http() {
    local expected="$1" label="$2"
    [[ "$HTTP_CODE" == "$expected" ]] || fail "$label expected HTTP $expected, got $HTTP_CODE: $(jq_body '.code + \" \" + .message' 2>/dev/null || printf '%s' "$HTTP_BODY")"
}

assert_business_success() {
    local label="$1"
    assert_http "200" "$label"
    [[ "$(jq_body '.code')" == "SUCCESS" ]] || fail "$label returned business code $(jq_body '.code'): $(jq_body '.message')"
}

assert_error() {
    # assert_error EXPECTED_HTTP EXPECTED_CODE LABEL
    local expected_http="$1" expected_code="$2" label="$3"
    assert_http "$expected_http" "$label"
    [[ "$(jq_body '.code')" == "$expected_code" ]] || fail "$label expected code $expected_code, got $(jq_body '.code'): $(jq_body '.message')"
    local msg
    msg="$(jq_body '.message')"
    [[ -n "$msg" && "$msg" != "null" ]] || fail "$label returned an empty business error message"
}

assert_tool_success() {
    local tool="$1" label="$2"
    if ! jq -e --arg n "$tool" \
        'any(.data.toolCalls[]?; (.toolName == $n) and (.success == true))' >/dev/null <<<"$HTTP_BODY"; then
        local actual
        actual="$(jq_body '[.data.toolCalls[]? | (.toolName + "=" + (.success | tostring))] | join(",")')"
        fail "$label did not record a successful tool call '$tool'; actual=$actual"
    fi
    log "tool call verified: $tool"
}

assert_field() {
    local field="$1" label="$2"
    local value
    value="$(jq_body "$field")"
    [[ -n "$value" && "$value" != "null" ]] || fail "$label is missing ($field)"
}

interactive_login() {
    # interactive_login USERNAME PASSWORD LOGIN_TYPE ACTIVE_ROLE LABEL -> prints accessToken
    local username="$1" password="$2" login_type="$3" active_role="$4" label="$5"
    local tty_device=/dev/tty
    [[ -r "$tty_device" ]] || fail "no SMOKE_${label}_TOKEN provided and no interactive TTY for captcha login"
    http_call GET "/api/auth/captcha" ""
    assert_business_success "$label captcha"
    local captcha_id image_uri image_file b64 code login_body token
    captcha_id="$(jq_body '.data.captchaId')"
    image_uri="$(jq_body '.data.imageDataUri')"
    [[ -n "$captcha_id" && "$captcha_id" != "null" ]] || fail "$label captcha id missing"
    [[ "$image_uri" == *"base64,"* ]] || fail "$label captcha image data URI is malformed"
    image_file="$WORK_DIR/captcha-${label}.png"
    b64="${image_uri#*base64,}"
    printf '%s' "$b64" | base64 -d >"$image_file" || fail "$label captcha decode failed"
    printf '[smoke] %s captcha saved to %s\n' "$label" "$image_file" >"$tty_device"
    read -r -p "[smoke] $label captcha code: " code <"$tty_device"
    [[ -n "${code//[[:space:]]/}" ]] || fail "$label captcha code is required"
    login_body="$(jq -n \
        --arg username "$username" \
        --arg password "$password" \
        --arg loginType "$login_type" \
        --arg activeRole "$active_role" \
        --arg captchaId "$captcha_id" \
        --arg captcha "$code" \
        '{username:$username,password:$password,loginType:$loginType,activeRole:$activeRole,captchaId:$captchaId,captcha:$captcha}')"
    http_call POST "/api/auth/login" "" "$login_body"
    assert_business_success "$label login"
    token="$(jq_body '.data.accessToken')"
    [[ -n "$token" && "$token" != "null" ]] || fail "$label login returned no accessToken"
    log "$label login ok, activeRole=$(jq_body '.data.activeRole')"
    printf '%s' "$token"
}

resolve_tokens() {
    if [[ -z "$PATIENT_TOKEN" ]]; then
        PATIENT_TOKEN="$(interactive_login "$SMOKE_PATIENT_USERNAME" "$SMOKE_PATIENT_PASSWORD" PATIENT PATIENT patient)"
    fi
    if [[ -z "$DOCTOR_TOKEN" ]]; then
        DOCTOR_TOKEN="$(interactive_login "$SMOKE_DOCTOR_USERNAME" "$SMOKE_DOCTOR_PASSWORD" STAFF DOCTOR doctor)"
    fi
}

discover_schedule_and_department() {
    if [[ -z "$SCHEDULE_ID" ]]; then
        SCHEDULE_ID="$(jq_body '[.data.structuredData.availableSchedules[]? | select((.remainingQuota // 0) > 0)][0].scheduleId // empty')"
        if [[ -z "$SCHEDULE_ID" ]]; then
            SCHEDULE_ID="$(jq_body '.data.structuredData.availableSchedules[0].scheduleId // empty')"
        fi
        if [[ -z "$SCHEDULE_ID" ]]; then
            log "AI response exposed no schedule (possible in DEGRADED mode); querying the catalog hot-read endpoint"
            http_call GET "/api/catalog/schedules/available" "$PATIENT_TOKEN"
            assert_business_success "catalog available schedules"
            SCHEDULE_ID="$(jq_body '[.data[]? | select((.remainingQuota // 0) > 0)][0].scheduleId // empty')"
            if [[ -z "$SCHEDULE_ID" && -n "$(jq_body '.data[0].scheduleId // empty')" ]]; then
                SCHEDULE_ID="$(jq_body '.data[0].scheduleId')"
            fi
            if [[ -z "$DEPARTMENT_ID" && -n "$SCHEDULE_ID" ]]; then
                DEPARTMENT_ID="$(jq_body --argjson id "$SCHEDULE_ID" '[.data[]? | select(.scheduleId == $id)][0].departmentId // empty')"
            fi
        fi
    fi
    if [[ -z "$DEPARTMENT_ID" && -n "$SCHEDULE_ID" ]]; then
        DEPARTMENT_ID="$(jq_body --argjson id "$SCHEDULE_ID" \
            '[.data.structuredData.availableSchedules[]? | select(.scheduleId == $id)][0].departmentId // empty')"
    fi
    if [[ -z "$DEPARTMENT_ID" ]]; then
        log "department unknown; querying /api/catalog/departments"
        http_call GET "/api/catalog/departments" "$PATIENT_TOKEN"
        assert_business_success "catalog departments"
        DEPARTMENT_ID="$(jq_body '.data[0].id // .data[0].departmentId // empty')"
    fi
    [[ -n "$SCHEDULE_ID" ]] || fail "no available scheduleId could be discovered; seed catalog schedules or set SMOKE_SCHEDULE_ID"
    [[ -n "$DEPARTMENT_ID" ]] || fail "no departmentId could be discovered; set SMOKE_DEPARTMENT_ID"
    log "using scheduleId=$SCHEDULE_ID departmentId=$DEPARTMENT_ID"
}

discover_visit_case() {
    if [[ -n "$VISIT_CASE_ID" ]]; then
        return 0
    fi
    http_call GET "/api/outpatient/doctor/visit-overviews" "$DOCTOR_TOKEN"
    assert_business_success "doctor visit overviews"
    VISIT_CASE_ID="$(jq_body '[.data[]? | select(.visitCaseId != null and (.status == "IN_CONSULTATION" or .status == "WAITING"))] | sort_by(.visitCaseId) | reverse | .[0].visitCaseId // empty')"
    if [[ -z "$VISIT_CASE_ID" ]]; then
        VISIT_CASE_ID="$(jq_body '[.data[]? | select(.visitCaseId != null)] | sort_by(.visitCaseId) | reverse | .[0].visitCaseId // empty')"
    fi
    [[ -n "$VISIT_CASE_ID" ]] || fail "no visit case found for $SMOKE_DOCTOR_USERNAME; complete one outpatient visit first or set SMOKE_VISIT_CASE_ID"
    log "using visitCaseId=$VISIT_CASE_ID"
}

print_plan() {
    cat <<PLAN
[smoke] DRY RUN — no HTTP request will be sent.
[smoke] gateway: $BASE_URL
[smoke] trace:   $TRACE
[smoke] data:    smoke_${TS} (dynamic timestamp, cleaned up at the end)

Planned calls:
  0. GET /actuator/health + GET /api/auth/captcha (CloudClinic gateway fingerprint)
  1. POST /api/auth/captcha + POST /api/auth/login (unless SMOKE_PATIENT_TOKEN / SMOKE_DOCTOR_TOKEN are set)
  2. POST /api/ai/agent/triage/chat
     body: {"message":"$MESSAGE","chiefComplaint":"$CHIEF_COMPLAINT","symptomDescription":"$SYMPTOM_DESCRIPTION"}
     assert SUCCESS, scenario=TRIAGE_AGENT, stage=TRIAGE_CHAT, toolCalls includes listDepartments
  3. POST /api/ai/agent/triage/chat (second turn)
     body: sessionId + selectedScheduleId=$SCHEDULE_ID + departmentId=$DEPARTMENT_ID
     assert pendingAction.actionType=CREATE_REGISTRATION, toolCalls includes listAvailableDoctorSchedules
  4. POST /api/ai/agent/triage/confirm  (Idempotency-Key: smoke-triage-$TS)
     assert stage=TRIAGE_CONFIRMED, structuredData.registrationId/registrationNo present,
            toolCalls includes createRegistration
  5. POST /api/registrations/{registrationId}/cancel  (cleanup, assert status=CANCELLED)
  6. POST /api/ai/agent/prescription/assist  (visitCaseId=$VISIT_CASE_ID or auto-discovered)
     assert stage=PRESCRIPTION_ASSIST, toolCalls includes getVisitClinicalBundle/searchMedicines/checkDrugInteractions
  7. POST /api/ai/agent/prescription/confirm (Idempotency-Key: smoke-rx-$TS)
     assert stage=PRESCRIPTION_CONFIRMED, prescriptionId/prescriptionNo present,
            toolCalls includes ai-save-draft/ai-save-review/ai-confirm
  8. POST /api/prescriptions/{prescriptionId}/withdraw (cleanup, assert status=WITHDRAWN)
  9. POST /api/ai/agent/medical-record/assist  (visitCaseId=$VISIT_CASE_ID)
     assert stage=MEDICAL_RECORD_ASSIST, toolCalls includes resolveClinicalRule/getVisitClinicalBundle/
            getVisitPrescriptions/previewArchiveReadiness
 10. T4-3 confirmation branches by the assist response:
     a. archivePreview.archiveStatus=ARCHIVED -> assert pendingAction is null, then verify
        archive-status (ARCHIVED + non-empty archiveNo) and the formal record readback
     b. pendingAction.actionType=ARCHIVE_EXISTING_RECORD -> confirm WITHOUT content,
        assert mode=DIRECT_TOOL and savedNow=false, stage=MEDICAL_RECORD_ARCHIVED then readbacks
     c. pendingAction.actionType=SAVE_AND_ARCHIVE_RECORD -> confirm with content; when the record is
        SAVED_PENDING_ARCHIVE, resume with {pendingActionId, confirmationToken} only, assert
        savedNow=false, stage=MEDICAL_RECORD_ARCHIVED, then verify record readback and archive-status
        (every write confirmation asserts toolCalls includes saveAndArchiveMedicalRecord)
 11. Negative checks (always executed):
     a. POST /api/ai/agent/triage/chat with blank message -> HTTP 400 / VALIDATION_FAILED
     b. POST /api/ai/agent/prescription/assist with a PATIENT token -> HTTP 403 / FORBIDDEN

Notes:
  - T4-3 archives an append-only clinical document; the API intentionally offers no delete. The
    run therefore leaves exactly one auditable archive behind (content is timestamped) and the
    T12/T4-3 demo can point at that record.
  - Set SMOKE_SKIP_CLEANUP=1 to keep the registration and prescription for screenshots.
PLAN
}

run_triage() {
    section "T4-1 AI triage: chat -> pending action -> Tool Calling registration"
    local chat_body
    chat_body="$(jq -n \
        --arg message "$MESSAGE" \
        --arg chief "$CHIEF_COMPLAINT" \
        --arg symptom "$SYMPTOM_DESCRIPTION" \
        '{message:$message,chiefComplaint:$chief,symptomDescription:$symptom}')"
    http_call POST "/api/ai/agent/triage/chat" "$PATIENT_TOKEN" "$chat_body"
    assert_business_success "triage chat #1"
    [[ "$(jq_body '.data.scenario')" == "TRIAGE_AGENT" ]] || fail "triage chat #1 scenario=$(jq_body '.data.scenario')"
    [[ "$(jq_body '.data.stage')" == "TRIAGE_CHAT" ]] || fail "triage chat #1 stage=$(jq_body '.data.stage')"
    assert_tool_success "listDepartments" "triage chat #1"
    local mode
    mode="$(jq_body '.data.mode')"
    [[ "$mode" == "SPRING_AI" || "$mode" == "DEGRADED" ]] || fail "triage chat #1 mode=$mode"
    TRIAGE_RECORD_ID="$(jq_body '.data.recordId')"
    [[ -n "$TRIAGE_RECORD_ID" && "$TRIAGE_RECORD_ID" != "null" ]] || fail "triage chat #1 recordId missing"
    SESSION_ID="$(jq_body '.data.structuredData.preConsultationSessionId // empty')"
    discover_schedule_and_department

    local second_body
    second_body="$(jq -n \
        --arg message "$MESSAGE" \
        --arg chief "$CHIEF_COMPLAINT" \
        --arg symptom "$SYMPTOM_DESCRIPTION" \
        --argjson sessionId "${SESSION_ID:-null}" \
        --argjson departmentId "$DEPARTMENT_ID" \
        --argjson selectedScheduleId "$SCHEDULE_ID" \
        '{message:$message,chiefComplaint:$chief,symptomDescription:$symptom,
          sessionId:$sessionId,departmentId:$departmentId,selectedScheduleId:$selectedScheduleId}')"
    http_call POST "/api/ai/agent/triage/chat" "$PATIENT_TOKEN" "$second_body"
    assert_business_success "triage chat #2"
    assert_tool_success "listDepartments" "triage chat #2"
    assert_tool_success "listAvailableDoctorSchedules" "triage chat #2"
    assert_field '.data.pendingAction.pendingActionId' "triage chat #2 pendingAction"
    [[ "$(jq_body '.data.pendingAction.actionType')" == "CREATE_REGISTRATION" ]] \
        || fail "triage chat #2 pendingAction actionType=$(jq_body '.data.pendingAction.actionType')"
    PENDING_ID="$(jq_body '.data.pendingAction.pendingActionId')"
    CONFIRM_TOKEN="$(jq_body '.data.pendingAction.confirmationToken')"
    TRIAGE_PENDING_ID="$PENDING_ID"
    [[ -n "$CONFIRM_TOKEN" && "$CONFIRM_TOKEN" != "null" ]] || fail "triage chat #2 confirmationToken missing"
    log "pendingActionId=$PENDING_ID scheduleId=$SCHEDULE_ID sessionId=${SESSION_ID:-<none>}"

    local confirm_body
    confirm_body="$(jq -n --arg id "$PENDING_ID" --arg token "$CONFIRM_TOKEN" \
        '{pendingActionId:$id,confirmationToken:$token}')"
    http_call POST "/api/ai/agent/triage/confirm" "$PATIENT_TOKEN" "$confirm_body" "smoke-triage-$TS"
    assert_business_success "triage confirm"
    [[ "$(jq_body '.data.stage')" == "TRIAGE_CONFIRMED" ]] || fail "triage confirm stage=$(jq_body '.data.stage')"
    assert_tool_success "createRegistration" "triage confirm"
    REGISTRATION_ID="$(jq_body '.data.structuredData.registrationId')"
    REGISTRATION_NO="$(jq_body '.data.structuredData.registrationNo')"
    assert_field '.data.structuredData.registrationId' "triage confirm registrationId"
    assert_field '.data.structuredData.registrationNo' "triage confirm registrationNo"
    log "registrationId=$REGISTRATION_ID registrationNo=$REGISTRATION_NO pendingActionId=$(jq_body '.data.structuredData.pendingActionId')"

    # A consumed token must never be replayable: assert the real state conflict.
    http_call POST "/api/ai/agent/triage/confirm" "$PATIENT_TOKEN" "$confirm_body" "smoke-triage-$TS"
    assert_error 409 "STATE_CONFLICT" "triage confirm replay"
    log "negative check: replayed triage token -> HTTP 409 $(jq_body '.message')"

    if [[ "$SMOKE_SKIP_CLEANUP" == "1" ]]; then
        log "SMOKE_SKIP_CLEANUP=1: registration $REGISTRATION_NO kept for screenshots"
    else
        local cancel_body
        cancel_body="$(jq -n --arg reason "smoke cleanup $TS" '{reason:$reason}')"
        http_call POST "/api/registrations/$REGISTRATION_ID/cancel" "$PATIENT_TOKEN" "$cancel_body" "smoke-cancel-$TS"
        assert_business_success "registration cancel cleanup"
        [[ "$(jq_body '.data.status')" == "CANCELLED" ]] \
            || fail "registration cleanup status=$(jq_body '.data.status') expected CANCELLED"
        log "cleanup: registration $REGISTRATION_NO cancelled"
    fi
}

run_prescription() {
    section "T4-2 prescription assistant: assist -> confirm -> Tool Calling save/review"
    discover_visit_case
    local assist_body
    assist_body="$(jq -n \
        --argjson visitCaseId "$VISIT_CASE_ID" \
        --arg intent "$DOCTOR_INTENT" \
        '{visitCaseId:$visitCaseId,doctorIntent:$intent}')"
    http_call POST "/api/ai/agent/prescription/assist" "$DOCTOR_TOKEN" "$assist_body"
    assert_business_success "prescription assist"
    [[ "$(jq_body '.data.stage')" == "PRESCRIPTION_ASSIST" ]] || fail "prescription assist stage=$(jq_body '.data.stage')"
    assert_tool_success "getVisitClinicalBundle" "prescription assist"
    assert_tool_success "searchMedicines" "prescription assist"
    assert_tool_success "checkDrugInteractions" "prescription assist"
    PRESCRIPTION_AI_RECORD_ID="$(jq_body '.data.recordId')"
    local item_count
    item_count="$(jq_body '.data.structuredData.draftItems | length')"
    if [[ "$item_count" == "0" ]]; then
        fail "prescription assist produced no draftItems (structuredData.draftUnavailableReason=$(jq_body '.data.structuredData.draftUnavailableReason // "n/a"')): seed a catalog medicine matching the visit diagnosis or set SMOKE_DOCTOR_INTENT to a catalog drug keyword"
    fi
    assert_field '.data.pendingAction.pendingActionId' "prescription assist pendingAction"
    [[ "$(jq_body '.data.pendingAction.actionType')" == "SAVE_PRESCRIPTION" ]] \
        || fail "prescription assist pendingAction actionType=$(jq_body '.data.pendingAction.actionType')"
    PENDING_ID="$(jq_body '.data.pendingAction.pendingActionId')"
    CONFIRM_TOKEN="$(jq_body '.data.pendingAction.confirmationToken')"
    local items high_risk confirm_body
    items="$(jq -c '[.data.structuredData.draftItems[]? | {drugId:(.drugId // null),drugName,dosage,usageMethod,frequency,durationDays,quantity,remarks}]' <<<"$HTTP_BODY")"
    high_risk="$(jq_body '.data.structuredData.highRisk // false')"
    if [[ "$high_risk" == "true" ]]; then
        confirm_body="$(jq -n --arg id "$PENDING_ID" --arg token "$CONFIRM_TOKEN" \
            --arg reason "$OVERRIDE_REASON" --argjson items "$items" \
            '{pendingActionId:$id,confirmationToken:$token,manualOverrideReason:$reason,items:$items}')"
    else
        confirm_body="$(jq -n --arg id "$PENDING_ID" --arg token "$CONFIRM_TOKEN" \
            --argjson items "$items" \
            '{pendingActionId:$id,confirmationToken:$token,items:$items}')"
    fi
    log "draftItems=$item_count riskLevel=$(jq_body '.data.structuredData.riskLevel') highRisk=$high_risk"
    http_call POST "/api/ai/agent/prescription/confirm" "$DOCTOR_TOKEN" "$confirm_body" "smoke-rx-confirm-$TS"
    assert_business_success "prescription confirm"
    local stage
    local override_flow=0
    stage="$(jq_body '.data.stage')"
    if [[ "$stage" == "PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE" ]]; then
        log "high-risk draft requires a follow-up override confirmation; resuming with reason"
        assert_tool_success "ai-save-draft" "prescription override first response"
        assert_tool_success "ai-save-review" "prescription override first response"
        override_flow=1
        PENDING_ID="$(jq_body '.data.pendingAction.pendingActionId')"
        CONFIRM_TOKEN="$(jq_body '.data.pendingAction.confirmationToken')"
        assert_field '.data.pendingAction.pendingActionId' "prescription override pendingAction"
        local override_body
        override_body="$(jq -n --arg id "$PENDING_ID" --arg token "$CONFIRM_TOKEN" --arg reason "$OVERRIDE_REASON" \
            '{pendingActionId:$id,confirmationToken:$token,manualOverrideReason:$reason}')"
        http_call POST "/api/ai/agent/prescription/confirm" "$DOCTOR_TOKEN" "$override_body" "smoke-rx-override-$TS"
        assert_business_success "prescription override confirm"
        stage="$(jq_body '.data.stage')"
    fi
    [[ "$stage" == "PRESCRIPTION_CONFIRMED" ]] || fail "prescription confirm stage=$stage"
    if [[ "$override_flow" == "1" ]]; then
        assert_tool_success "ai-confirm" "prescription override confirm"
    else
        assert_tool_success "ai-save-draft" "prescription confirm"
        assert_tool_success "ai-save-review" "prescription confirm"
        assert_tool_success "ai-confirm" "prescription confirm"
    fi
    PRESCRIPTION_ID="$(jq_body '.data.structuredData.prescriptionId')"
    PRESCRIPTION_NO="$(jq_body '.data.structuredData.prescriptionNo')"
    assert_field '.data.structuredData.prescriptionId' "prescription confirm prescriptionId"
    assert_field '.data.structuredData.prescriptionNo' "prescription confirm prescriptionNo"
    log "prescriptionId=$PRESCRIPTION_ID prescriptionNo=$PRESCRIPTION_NO riskLevel=$(jq_body '.data.structuredData.riskLevel')"

    if [[ "$SMOKE_SKIP_CLEANUP" == "1" ]]; then
        log "SMOKE_SKIP_CLEANUP=1: prescription $PRESCRIPTION_NO kept for screenshots"
    else
        local withdraw_body
        withdraw_body="$(jq -n --arg reason "smoke cleanup $TS" '{reason:$reason}')"
        http_call POST "/api/prescriptions/$PRESCRIPTION_ID/withdraw" "$DOCTOR_TOKEN" "$withdraw_body" "smoke-rx-withdraw-$TS"
        assert_business_success "prescription withdraw cleanup"
        [[ "$(jq_body '.data.status')" == "WITHDRAWN" ]] \
            || fail "prescription cleanup status=$(jq_body '.data.status') expected WITHDRAWN"
        log "cleanup: prescription $PRESCRIPTION_NO withdrawn"
    fi
}

run_record() {
    section "T4-3 medical-record assistant: assist -> confirm -> Tool Calling archive"
    discover_visit_case
    local assist_body
    assist_body="$(jq -n --argjson visitCaseId "$VISIT_CASE_ID" \
        '{visitCaseId:$visitCaseId,clinicalRuleCode:"OUTPATIENT_FIRST_VISIT"}')"
    http_call POST "/api/ai/agent/medical-record/assist" "$DOCTOR_TOKEN" "$assist_body"
    assert_business_success "medical-record assist"
    [[ "$(jq_body '.data.stage')" == "MEDICAL_RECORD_ASSIST" ]] || fail "medical-record assist stage=$(jq_body '.data.stage')"
    assert_tool_success "resolveClinicalRule" "medical-record assist"
    assert_tool_success "getVisitClinicalBundle" "medical-record assist"
    assert_tool_success "getVisitPrescriptions" "medical-record assist"
    assert_tool_success "previewArchiveReadiness" "medical-record assist"
    jq -e '.data.structuredData | (.medicalRecordContent | length) == 8 and (.fieldEvidence | length) == 8
        and (.workflowTrace | length) > 0 and .archivePreview.available' <<<"$HTTP_BODY" >/dev/null \
        || fail "medical-record draft, evidence or preview missing"
    RECORD_AI_RECORD_ID="$(jq_body '.data.recordId')"
    local preview_status pending_type
    preview_status="$(jq_body '.data.structuredData.archivePreview.archiveStatus // empty')"
    pending_type="$(jq_body '.data.pendingAction.actionType // empty')"

    # Branch 1: the visit is already archived. Assist is read-only and must not issue a write
    # pending action (the service skips the rule-conflict review and returns the archived preview).
    if [[ "$preview_status" == "ARCHIVED" ]]; then
        log "visit case is already archived; verifying read-only archive state"
        jq -e '.data.pendingAction == null' <<<"$HTTP_BODY" >/dev/null \
            || fail "archived visit case returned a pending action: $(jq_body '.data.pendingAction.actionType // "unknown"')"
        RECORD_ID="$(jq_body '.data.structuredData.archivePreview.recordId // empty')"
        RECORD_NO="$(jq_body '.data.structuredData.archivePreview.recordNo // empty')"
        ARCHIVE_NO="$(jq_body '.data.structuredData.archivePreview.archiveNo // empty')"
        [[ -n "$RECORD_ID" ]] || fail "archived preview returned no recordId"
        [[ -n "$ARCHIVE_NO" ]] || fail "archived preview returned no archiveNo"
        http_call GET "/api/medical-records/visit-cases/$VISIT_CASE_ID/archive-status" "$DOCTOR_TOKEN"
        assert_business_success "archive status readback"
        [[ "$(jq_body '.data.archiveStatus')" == "ARCHIVED" && -n "$(jq_body '.data.archiveNo // empty')" ]] \
            || fail "archived archive status does not match the assist preview"
        http_call GET "/api/medical-records/$RECORD_ID" "$DOCTOR_TOKEN"
        assert_business_success "medical-record readback"
        log "recordId=$RECORD_ID recordNo=$RECORD_NO archiveNo=$ARCHIVE_NO (already archived, no write)"
        return 0
    fi

    [[ -n "$pending_type" ]] || fail "medical-record assist returned neither an archived preview nor a pending action"
    assert_field '.data.pendingAction.pendingActionId' "medical-record assist pendingAction"
    PENDING_ID="$(jq_body '.data.pendingAction.pendingActionId')"
    CONFIRM_TOKEN="$(jq_body '.data.pendingAction.confirmationToken')"
    assert_field '.data.structuredData.medicalRecordContent.chiefComplaint' "use an independent demo visit with a chief complaint"
    assert_field '.data.structuredData.medicalRecordContent.diagnosis' "use a demo visit with a confirmed diagnosis"

    local content confirm_body first_record_id stage sent_content=0
    content="$(jq -c '.data.structuredData.medicalRecordContent
        + {diagnosis: (((.data.structuredData.medicalRecordContent.diagnosis // "") + "；smoke_'$TS' 复核诊断"))}' <<<"$HTTP_BODY")"

    if [[ "$pending_type" == "ARCHIVE_EXISTING_RECORD" ]]; then
        # Branch 2: an existing formal record only needs the archive step. Sending content here is
        # forbidden, so the confirmation carries nothing but the one-time id/token pair.
        log "existing formal record requires archive-only confirmation; sending no content"
        local archive_body
        archive_body="$(jq -n --arg id "$PENDING_ID" --arg token "$CONFIRM_TOKEN" \
            '{pendingActionId:$id,confirmationToken:$token}')"
        http_call POST "/api/ai/agent/medical-record/confirm" "$DOCTOR_TOKEN" "$archive_body" "smoke-emr-confirm-$TS"
        assert_business_success "medical-record archive confirm"
        jq -e '.data.mode == "DIRECT_TOOL" and .data.structuredData.savedNow == false' <<<"$HTTP_BODY" >/dev/null \
            || fail "archive-only confirmation called the model or saved a second record"
        stage="$(jq_body '.data.stage')"
        [[ "$stage" == "MEDICAL_RECORD_ARCHIVED" ]] || fail "medical-record archive confirm stage=$stage"
        first_record_id="$(jq_body '.data.structuredData.recordId')"
    elif [[ "$pending_type" == "SAVE_AND_ARCHIVE_RECORD" ]]; then
        # Branch 3: first confirmation carries the doctor-adjusted content; a blocked archive is
        # then resumed with the one-time id/token pair only.
        sent_content=1
        confirm_body="$(jq -n --arg id "$PENDING_ID" --arg token "$CONFIRM_TOKEN" --argjson content "$content" \
            '{pendingActionId:$id,confirmationToken:$token,content:$content}')"
        http_call POST "/api/ai/agent/medical-record/confirm" "$DOCTOR_TOKEN" "$confirm_body" "smoke-emr-confirm-$TS"
        assert_business_success "medical-record confirm"
        [[ "$(jq_body '.data.mode')" == "DIRECT_TOOL" ]] || fail "medical-record confirmation must bypass LLM"
        assert_tool_success "saveAndArchiveMedicalRecord" "medical-record first confirmation"
        first_record_id="$(jq_body '.data.structuredData.recordId')"
        stage="$(jq_body '.data.stage')"
        if [[ "$stage" == "MEDICAL_RECORD_SAVED_PENDING_ARCHIVE" ]]; then
            jq -e '.data.structuredData | (.recordVersion != null) and (.blocking | length > 0)' <<<"$HTTP_BODY" >/dev/null \
                || fail "blocked medical-record missing version or reasons"
            log "record saved but archive is blocked by downstream documents; resuming the archive step"
            PENDING_ID="$(jq_body '.data.pendingAction.pendingActionId')"
            CONFIRM_TOKEN="$(jq_body '.data.pendingAction.confirmationToken')"
            assert_field '.data.pendingAction.pendingActionId' "medical-record follow-up pendingAction"
            local follow_body
            follow_body="$(jq -n --arg id "$PENDING_ID" --arg token "$CONFIRM_TOKEN" \
                '{pendingActionId:$id,confirmationToken:$token}')"
            http_call POST "/api/ai/agent/medical-record/confirm" "$DOCTOR_TOKEN" "$follow_body" "smoke-emr-archive-$TS"
            assert_business_success "medical-record archive confirm"
            jq -e '.data.mode == "DIRECT_TOOL" and .data.structuredData.savedNow == false' <<<"$HTTP_BODY" >/dev/null \
                || fail "archive continuation saved a second record or called the model"
            stage="$(jq_body '.data.stage')"
        fi
        [[ "$stage" == "MEDICAL_RECORD_ARCHIVED" ]] || fail "medical-record confirm stage=$stage"
    else
        fail "medical-record assist returned an unsupported pendingAction actionType=$pending_type"
    fi

    assert_tool_success "saveAndArchiveMedicalRecord" "medical-record confirm"
    RECORD_ID="$(jq_body '.data.structuredData.recordId')"
    RECORD_NO="$(jq_body '.data.structuredData.recordNo')"
    ARCHIVE_NO="$(jq_body '.data.structuredData.archiveNo')"
    assert_field '.data.structuredData.recordId' "medical-record archived recordId"
    assert_field '.data.structuredData.recordNo' "medical-record archived recordNo"
    assert_field '.data.structuredData.archiveNo' "medical-record archived archiveNo"
    [[ "$RECORD_ID" == "$first_record_id" ]] || fail "record ID changed during archive"
    http_call GET "/api/medical-records/$RECORD_ID" "$DOCTOR_TOKEN"
    assert_business_success "medical-record readback"
    if [[ "$sent_content" == "1" ]]; then
        [[ "$(jq_body '.data.diagnosis')" == "$(jq -r '.diagnosis' <<<"$content")" ]] || fail "doctor adjustment lost"
    fi
    http_call GET "/api/medical-records/visit-cases/$VISIT_CASE_ID/archive-status" "$DOCTOR_TOKEN"
    assert_business_success "archive status readback"
    [[ "$(jq_body '.data.archiveStatus')" == "ARCHIVED" && "$(jq_body '.data.archiveNo')" == "$ARCHIVE_NO" ]] \
        || fail "archive state does not match confirmation"
    log "recordId=$RECORD_ID recordNo=$RECORD_NO archiveNo=$ARCHIVE_NO"
    log "note: archived clinical documents are append-only audit evidence and expose no delete API"
}

run_negative_checks() {
    section "Negative input checks (dirty payload / cross-role access)"
    local bad_body='{"message":""}'
    http_call POST "/api/ai/agent/triage/chat" "$PATIENT_TOKEN" "$bad_body"
    assert_error 400 "VALIDATION_FAILED" "triage blank message"
    log "negative check: blank triage message -> HTTP 400 $(jq_body '.message')"

    local cross_body
    cross_body="$(jq -n --argjson visitCaseId "${VISIT_CASE_ID:-1}" '{visitCaseId:$visitCaseId}')"
    http_call POST "/api/ai/agent/prescription/assist" "$PATIENT_TOKEN" "$cross_body"
    assert_error 403 "FORBIDDEN" "patient calling doctor-only prescription assist"
    log "negative check: patient token on prescription assist -> HTTP 403 $(jq_body '.message')"
}

print_summary() {
    section "SUMMARY"
    printf 'gateway=%s\n' "$BASE_URL"
    printf 'trace=%s\n' "$TRACE"
    printf 'T4-1 recordId=%s pendingActionId=%s registrationId=%s registrationNo=%s\n' \
        "${TRIAGE_RECORD_ID:-<skipped>}" "${TRIAGE_PENDING_ID:-<skipped>}" "${REGISTRATION_ID:-<cleaned>}" "${REGISTRATION_NO:-<cleaned>}"
    printf 'T4-2 aiRecordId=%s prescriptionId=%s prescriptionNo=%s\n' \
        "${PRESCRIPTION_AI_RECORD_ID:-<skipped>}" "${PRESCRIPTION_ID:-<cleaned>}" "${PRESCRIPTION_NO:-<cleaned>}"
    printf 'T4-3 aiRecordId=%s recordId=%s recordNo=%s archiveNo=%s\n' \
        "${RECORD_AI_RECORD_ID:-<skipped>}" "${RECORD_ID:-<skipped>}" "${RECORD_NO:-<skipped>}" "${ARCHIVE_NO:-<skipped>}"
    printf 'all assertions passed\n'
}

main() {
    if [[ "$DRY_RUN" == "1" ]]; then
        print_plan
        exit 0
    fi

    command -v curl >/dev/null || fail "curl is required"
    command -v jq >/dev/null || fail "jq is required"
    WORK_DIR="$(mktemp -d)"
    trap cleanup_work_dir EXIT

    section "Preflight"
    http_call GET "/actuator/health" ""
    assert_http "200" "gateway health"
    log "gateway health ok"
    # 8080 is commonly occupied by unrelated local apps; prove we are talking to CloudClinic.
    http_call GET "/api/auth/captcha" ""
    assert_business_success "gateway fingerprint /api/auth/captcha"
    [[ -n "$(jq_body '.data.captchaId')" && "$(jq_body '.data.captchaId')" != "null" ]] \
        || fail "$BASE_URL is not a CloudClinic gateway (no captchaId in /api/auth/captcha)"
    log "gateway fingerprint ok (CloudClinic auth captcha)"
    resolve_tokens

    if [[ "$RUN_TRIAGE" == "1" ]]; then
        run_triage
    fi
    if [[ "$RUN_PRESCRIPTION" == "1" ]]; then
        run_prescription
    fi
    if [[ "$RUN_RECORD" == "1" ]]; then
        run_record
    fi
    run_negative_checks
    print_summary
}

main "$@"
