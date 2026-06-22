#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT_DIR/deliverables/demo}"
TS="$(date +%Y%m%d%H%M%S)"
FILE="$OUT_DIR/demo_story_$TS.md"

mkdir -p "$OUT_DIR"

cat > "$FILE" <<'STORY'
# Demo Storyboard

## Positioning

This storyboard demonstrates the current smart outpatient platform delivery: gateway, 14 backend services, Vue frontend, MySQL schemas, AI/RAG, notifications, and ops governance. It is a defense script, not a live assertion; run the acceptance scripts for pass/fail evidence.

## Roles

| Role | Account | Main workspace |
|------|---------|----------------|
| Patient | patient_demo | pre-consultation, registration, payment, notification |
| Doctor | doctor_demo | visit overview, diagnosis, order confirmation, AI suggestions |
| Medical tech | tech_demo | exam/lab execution and AI preliminary report |
| Treatment | treatment_demo | treatment execution and correction boundary |
| Pharmacy | pharmacy_demo | prepare, dispense, return boundary |
| Cashier | cashier_demo | charge bill, refund, invoice, settlement |
| Admin | admin_demo | catalog, staff, AI schedule, RAG, ops events |

## Eight-Minute Acceptance Demo

1. Open the frontend at `http://localhost:5173`, log in as `patient_demo`, and show patient profile, pre-consultation, message append, and triage recommendation.
2. Select an available doctor schedule, create registration, pay the registration bill, and show queue state plus notification pull fallback.
3. Switch to `doctor_demo`, call/accept the queue ticket, open visit overview, save initial consultation, and save diagnosis.
4. Generate AI suggestions and confirm examination/lab, treatment, and prescription orders.
5. Switch to `cashier_demo`, show charge bills, simulated payment, refund apply/approve/reject/manual-close boundary, invoice issue/reprint, and settlement generate/confirm/export.
6. Switch to medical-tech and treatment workspaces, show typed task lookup, sample collection, accept/start, AI preliminary report/image analysis, final result, execution records, correction, and manual review.
7. Switch to pharmacy, show paid-prescription dispense queue, prepare, dispense, and return boundary.
8. Return to doctor workspace, generate AI medical-record draft, save formal record, run archive readiness, and archive the case.
9. Show notification center, WebSocket connection state, AI streaming panel, RAG query/admin workspace, vector-index metadata, and ops outbox/inbox/dead-letter aggregation.

## Evidence To Capture

- Login and role switching.
- P0 flow status changes in each workspace.
- Registration bill, prescription bill, refund, invoice, and settlement records.
- Medical-tech final result and treatment execution/correction records.
- Prescription AI review version binding before confirmation.
- Pharmacy dispense completion and return boundary.
- WebSocket connection state plus `/api/notifications/pull` cursor fallback.
- AI streaming final text, RAG hit/miss metadata, and live model error visibility.
- Archive result or completeness-check blocking warnings.
- Ops event aggregation and replay/skip audit.

## Script Evidence

| Command | Meaning |
|---------|---------|
| `MODE=live STRICT_LIVE=1 ./scripts/p0_acceptance.sh` | Strict business assertion |
| `MODE=live ./scripts/full_flow_acceptance.sh` | Health plus strict P0 orchestration |
| `./scripts/exception_scenarios.sh` | Strict-live exception probes plus static deployment checks |
| `./scripts/p0_acceptance.sh` | Live service assertion only |

## Known Deployment Note

`notification-service` currently has two Flyway migration files with version `V1_3_0`. Resolve that version collision before presenting a clean strict database startup as live evidence.
STORY

echo "DEMO_STORY=$FILE"
