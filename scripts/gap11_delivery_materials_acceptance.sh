#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPORT="$ROOT_DIR/deliverables/demo/gap11_delivery_materials_acceptance_20260620122446.md"
PLAYWRIGHT_JSON="$ROOT_DIR/deliverables/frontend/gap02_gap03_playwright_results.json"

required_paths=(
  "docs/7_defense_materials.md"
  "docs/9_gap_closure_plan.md"
  "deliverables/demo/final_delivery_index_20260620122446.md"
  "deliverables/demo/final_demo_script_20260620122446.md"
  "deliverables/demo/final_ppt_outline_20260620122446.md"
  "deliverables/demo/gap11_delivery_materials_acceptance_20260620122446.md"
  "deliverables/acceptance/system_staged_acceptance_20260620130714.md"
  "deliverables/acceptance/spring_ai_acceptance_20260620113132.md"
  "deliverables/acceptance/gap10_deployment_docs_acceptance_20260620132053.md"
  "deliverables/frontend/gap09_full_browser_e2e_acceptance_20260620122249.md"
  "deliverables/frontend/gap02_gap03_playwright_results.json"
  "deliverables/frontend/playwright-report/index.html"
  "deliverables/frontend/screenshots/gap02_patient_portal.png"
  "deliverables/frontend/screenshots/gap02_patient_follow_up.png"
  "deliverables/frontend/screenshots/gap03_doctor_clinic.png"
  "deliverables/frontend/screenshots/gap04_medical_tech.png"
  "deliverables/frontend/screenshots/gap05_pharmacy.png"
  "deliverables/frontend/screenshots/gap06_cashier.png"
  "deliverables/frontend/screenshots/gap07_admin.png"
  "deliverables/frontend/screenshots/gap09_clinical_journey.png"
  "deliverables/frontend/screenshots/gap09_medtech_result.png"
  "deliverables/frontend/screenshots/gap09_finance_pharmacy.png"
  "deliverables/frontend/screenshots/gap09_admin_ai_ops.png"
  "deliverables/frontend/screenshots/gap09_ai_stream.png"
  "deliverables/frontend/screenshots/gap09_notification_center.png"
)

for path in "${required_paths[@]}"; do
  if [[ ! -s "$ROOT_DIR/$path" ]]; then
    echo "DELIVERY_MATERIALS_ASSERTION_FAIL missing_or_empty=$path" >&2
    exit 1
  fi
done

if rg -n 'LIVE_ASSERT_FAIL|LIVE_STAGE_ASSERTION_FAIL|STAGE_FAIL|HTTP_5|ASSERTION_FAIL|unexpected": [1-9]' \
  "$ROOT_DIR/docs/7_defense_materials.md" \
  "$ROOT_DIR/deliverables/demo/final_delivery_index_20260620122446.md" \
  "$ROOT_DIR/deliverables/demo/final_demo_script_20260620122446.md" \
  "$ROOT_DIR/deliverables/demo/final_ppt_outline_20260620122446.md" \
  "$ROOT_DIR/deliverables/demo/gap11_delivery_materials_acceptance_20260620122446.md" \
  "$ROOT_DIR/deliverables/frontend/gap09_full_browser_e2e_acceptance_20260620122249.md" \
  "$PLAYWRIGHT_JSON"; then
  echo "DELIVERY_MATERIALS_ASSERTION_FAIL failure_keyword_found" >&2
  exit 1
fi

node - "$PLAYWRIGHT_JSON" <<'NODE'
const fs = require('node:fs')
const file = process.argv[2]
const parsed = JSON.parse(fs.readFileSync(file, 'utf8'))
if (parsed.stats?.expected !== 6 || parsed.stats?.unexpected !== 0 || parsed.stats?.flaky !== 0) {
  console.error(`DELIVERY_MATERIALS_ASSERTION_FAIL playwright_stats=${JSON.stringify(parsed.stats)}`)
  process.exit(1)
}
NODE

if rg -n '\| GAP-[0-9]+ \|.*未完成|^- \[ \]' "$ROOT_DIR/docs/9_gap_closure_plan.md"; then
  echo "DELIVERY_MATERIALS_ASSERTION_FAIL incomplete_gap_found" >&2
  exit 1
fi

echo "DELIVERY_MATERIALS_ASSERTION_PASS"
