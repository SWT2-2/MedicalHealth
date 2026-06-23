#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"

OUT_DIR="${OUT_DIR:-/tmp/medicalhealth-demo}"
TS="$(date +%Y%m%d%H%M%S)"
FILE="$OUT_DIR/demo_story_$TS.md"
FRONTEND_URL="$(acceptance_frontend_url)"
GATEWAY_URL="$(acceptance_gateway_url)"

mkdir -p "$OUT_DIR"

cat > "$FILE" <<STORY
# MedicalHealth Live Demo Storyboard

## Runtime

- Frontend: \`$FRONTEND_URL\`
- Gateway: \`$GATEWAY_URL\`
- Health: \`$GATEWAY_URL/actuator/health\`
- Evidence directory: \`$OUT_DIR\`

## Seeded Login Accounts

| Role | Account | Password | Workspace |
|------|---------|----------|-----------|
| Patient | 13800000000 | password | /patient |
| Doctor | doctor_demo | password | /doctor |
| Exam doctor | exam_doctor_demo | password | /medical-tech |
| Lab doctor | lab_doctor_demo | password | /medical-tech |
| Treatment | treatment_demo | password | /treatment |
| Pharmacy | pharmacy_demo | password | /pharmacy |
| Cashier | cashier_demo | password | /cashier |
| Admin | admin_demo | password | /workspace and /admin |

Captcha for all logins: \`7K4D\`.

## Requirement Flow To Demonstrate

1. Patient logs in, submits pre-consultation, receives AI triage, queries schedules, creates registration, and pays the registration bill.
2. Doctor logs in, calls or accepts the queue ticket, reviews patient data and triage summary, saves initial consultation, asks AI for diagnosis/order suggestions, confirms medical orders, creates prescription from a template, runs AI prescription review, confirms prescription, generates an AI medical-record draft, saves the formal record, and archives the visit case.
3. Cashier logs in, reviews charge bills, executes simulated payment, issues or reprints invoices, manages refund boundaries, and runs daily settlement.
4. Exam or lab doctor logs in, receives paid medical-tech tasks, accepts/collects/starts work, generates AI preliminary report or image analysis, and saves the final result.
5. Treatment role logs in, receives paid treatment tasks, accepts/starts treatment, saves execution record, completes treatment, and handles manual-review/correction boundaries.
6. Pharmacy role logs in, reviews paid prescription queue, prepares medicine, dispenses medicine, and validates return boundaries.
7. Admin logs in, checks Prompt templates, knowledge/RAG operations, AI schedule suggestions, catalog maintenance, and ops event aggregation.
8. Notification center shows pull fallback and WebSocket state; AI stream pages show generated session/fragments from real backend APIs.

## Live Acceptance Commands

\`\`\`bash
MODE=live STRICT_LIVE=1 OUT_DIR=/tmp/medicalhealth-acceptance ./scripts/p0_acceptance.sh
OUT_DIR=/tmp/medicalhealth-acceptance ./scripts/full_flow_acceptance.sh
OUT_DIR=/tmp/medicalhealth-acceptance ./scripts/exception_scenarios.sh
PLAYWRIGHT_BASE_URL=$FRONTEND_URL npm --prefix frontend run e2e
\`\`\`

Generated reports and screenshots should stay under \`/tmp\` unless a release package explicitly asks for copied evidence.
STORY

echo "DEMO_STORY=$FILE"
