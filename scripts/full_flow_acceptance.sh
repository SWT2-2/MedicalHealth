#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT_DIR/deliverables/acceptance}"
GATEWAY_URL="${GATEWAY_URL:-http://127.0.0.1:8080}"
MODE="${MODE:-live}"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"
TS="$(date +%Y%m%d%H%M%S)"
LOG_FILE="$OUT_DIR/full_flow_acceptance_$TS.md"

mkdir -p "$OUT_DIR"

append() {
  printf '%s\n' "$1" >> "$LOG_FILE"
}

probe() {
  local name="$1"
  local url="$2"
  local status
  status="$(curl -s -o /dev/null -w "%{http_code}" --max-time "$CURL_TIMEOUT" "$url" || true)"
  append "| $name | \`$url\` | HTTP_$status |"
}

{
  echo "# Full Flow Acceptance Transcript"
  echo
  echo "- generatedAt: $TS"
  echo "- gateway: $GATEWAY_URL"
  echo "- mode: $MODE"
  echo "- curlTimeoutSeconds: $CURL_TIMEOUT"
  echo
  echo "## Service Health"
  echo
  echo "| Service | URL | Result |"
  echo "|---------|-----|--------|"
} > "$LOG_FILE"

for port in 8080 8101 8102 8103 8104 8105 8106 8107 8108 8109 8110 8111 8112 8113 8114; do
  probe "port-$port" "http://127.0.0.1:$port/actuator/health"
done

append ""
append "## End-to-End Scenario"
append ""
append "| Phase | Coverage | Evidence mode |"
append "|-------|----------|---------------|"
append "| 1 Patient | register/login, pre-consultation, triage | P0 script captures patient token/session/triage or fails live |"
append "| 2 Registration | create registration, charge bill, payment, waiting queue | P0 script captures registration/charge bill/queue ticket or fails live |"
append "| 3 Doctor | accept visit, initial consultation, diagnosis, AI suggestions, orders | P0 script captures visit case and order results or fails live |"
append "| 4 Medical Tech | typed task lookup, sample collect, accept/start, AI preliminary report, final result | P0 script executes generated task or fails with missing event prerequisite |"
append "| 5 Treatment | typed task lookup, accept/start, execution record, complete, manual-review boundary | P0 script executes generated task or fails with missing event prerequisite |"
append "| 6 Billing | registration/prescription payment plus refund/invoice/settlement boundary | P0 script pays bills; exception script documents refund/settlement replay path |"
append "| 7 Prescription/Pharmacy | prescription AI review, confirm, pay, prepare, dispense | P0 script executes order or fails with missing event prerequisite |"
append "| 8 Medical Record | AI draft, doctor save, completeness check, archive | P0 script saves record and archives case or fails live |"
append "| 9 Notification/AI/Ops | /ws/notifications, pull fallback, SSE AI stream, RAG query, event aggregation | P0 probes pull/SSE/ops; demo/exception scripts document fallback and governance |"

append ""
append "## Static Deployment Checks"
append ""
append "| Check | Command | Expected |"
append "|-------|---------|----------|"
tracked_generated="$(git -C "$ROOT_DIR" ls-files | grep -E '(^|/)(target|dist|build|node_modules)(/|$)|\\.(class|jar|war|log)$' || true)"
if [[ -z "$tracked_generated" ]]; then
  append "| Generated output tracking | \`git ls-files\` generated-output scan | PASS no generated output tracked |"
else
  append "| Generated output tracking | \`git ls-files\` generated-output scan | FAIL generated output is tracked |"
fi
duplicate_flyway="$(find "$ROOT_DIR/backend-services" -path '*/src/main/resources/db/migration/*.sql' -printf '%h/%f\n' | sed -E 's#(.*/)(V[0-9_]+)__.*#\1\2#' | sort | uniq -d || true)"
if [[ -z "$duplicate_flyway" ]]; then
  append "| Flyway version uniqueness | migration version scan | PASS versions are unique per service |"
else
  append "| Flyway version uniqueness | migration version scan | WARN duplicate version(s): $duplicate_flyway |"
fi

append ""
append "## Automation Runs"
append ""

if [[ "$MODE" == "mock" ]]; then
  append "Running P0 in mock mode to generate offline material. This is not a live E2E pass."
  P0_OUTPUT="$(MODE=mock OUT_DIR="$OUT_DIR" GATEWAY_URL="$GATEWAY_URL" "$ROOT_DIR/scripts/p0_acceptance.sh")"
  append "- $P0_OUTPUT"
  append "MOCK_MATERIAL_GENERATED: full-flow transcript generated for demonstration without running services."
  echo "FULL_FLOW_ACCEPTANCE_LOG=$LOG_FILE"
  exit 0
fi

if [[ "$MODE" == "auto" ]]; then
  append "MODE=auto is deprecated for acceptance pass/fail. Running strict live; use MODE=mock explicitly for offline material."
  gateway_status="$(curl -s -o /dev/null -w "%{http_code}" --max-time "$CURL_TIMEOUT" "$GATEWAY_URL/actuator/health" || true)"
  if [[ "$gateway_status" == "000" ]]; then
    append "LIVE_E2E_ASSERTION_FAIL: gateway unavailable. This script does not downgrade MODE=auto to mock."
    echo "FULL_FLOW_ACCEPTANCE_LOG=$LOG_FILE"
    exit 1
  fi
fi

append "Running P0 in strict live mode. Any missing token, ID, generated task, notification, or AI stream assertion fails this full-flow script."
set +e
P0_OUTPUT="$(MODE=live STRICT_LIVE=1 OUT_DIR="$OUT_DIR" GATEWAY_URL="$GATEWAY_URL" "$ROOT_DIR/scripts/p0_acceptance.sh" 2>&1)"
P0_STATUS=$?
set -e
append '```'
append "$P0_OUTPUT"
append '```'

if [[ "$P0_STATUS" -eq 0 ]]; then
  append ""
  append "LIVE_E2E_ASSERTION_PASS: P0 live business assertions passed; full-flow notification/AI boundaries were exercised by P0."
  echo "FULL_FLOW_ACCEPTANCE_LOG=$LOG_FILE"
  exit 0
fi

append ""
append "LIVE_E2E_ASSERTION_FAIL: P0 live business assertions failed. The full-flow script does not downgrade this to pass; inspect the P0 log path above for the failed prerequisite or API assertion."
echo "FULL_FLOW_ACCEPTANCE_LOG=$LOG_FILE"
exit "$P0_STATUS"
