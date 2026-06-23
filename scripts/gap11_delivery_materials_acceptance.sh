#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"

OUT_DIR="$(acceptance_default_out_dir)"
TS="$(date -u +%Y%m%d%H%M%S)"
REPORT="$OUT_DIR/gap11_delivery_materials_acceptance_${TS}.md"

mkdir -p "$OUT_DIR"

failures=0

record() {
  local item="$1"
  local result="$2"
  printf '| %s | %s |\n' "$item" "$result" >> "$REPORT"
}

require_path() {
  local item="$1"
  local path="$2"
  if [[ -s "$ROOT_DIR/$path" ]]; then
    record "$item" "LIVE_ASSERT_PASS exists=\`$path\`"
  else
    record "$item" "LIVE_ASSERT_FAIL missing_or_empty=\`$path\`"
    failures=$((failures + 1))
  fi
}

require_no_text() {
  local item="$1"
  local pattern="$2"
  shift 2
  if rg -n --glob '!gap11_delivery_materials_acceptance.sh' --glob '!scripts/gap11_delivery_materials_acceptance.sh' "$pattern" "$@" >/tmp/medicalhealth-gap11-rg.txt 2>/dev/null; then
    record "$item" "LIVE_ASSERT_FAIL pattern_found=\`$pattern\`"
    sed 's/^/  /' /tmp/medicalhealth-gap11-rg.txt >> "$REPORT"
    failures=$((failures + 1))
  else
    record "$item" "LIVE_ASSERT_PASS pattern_absent=\`$pattern\`"
  fi
}

{
  echo "# Delivery Materials Acceptance"
  echo
  echo "- generatedAt: $TS"
  echo "- mode: current-materials acceptance"
  echo
  echo "| Check | Result |"
  echo "|-------|--------|"
} > "$REPORT"

require_path "requirements" "docs/1_requirements.md"
require_path "deployment guide" "docs/4_deployment.md"
require_path "defense materials" "docs/7_defense_materials.md"
require_path "gap closure plan" "docs/9_gap_closure_plan.md"
require_path "live frontend e2e" "frontend/e2e/capture.spec.ts"
require_path "live visual e2e" "frontend/e2e/visual.spec.ts"
require_path "p0 acceptance" "scripts/p0_acceptance.sh"
require_path "remaining api acceptance" "scripts/remaining_api_acceptance.sh"
require_path "system staged acceptance" "scripts/system_staged_acceptance.sh"
require_path "demo storyboard generator" "scripts/demo_story.sh"

require_no_text "stale frontend api route mocks" "page\\.route\\('\\*\\*/api/\\*\\*|doctor01|SecurePass!2026|patient_demo|tech_demo" \
  "$ROOT_DIR/frontend/e2e" "$ROOT_DIR/scripts"
require_no_text "stale fixed delivery report names" "20260620122446|gap02_gap03_playwright_results|gap09_full_browser_e2e_acceptance" \
  "$ROOT_DIR/scripts"
require_no_text "committed secret patterns" "sk-[A-Za-z0-9]{20,}|DEEPSEEK_API_KEY=.*sk-" \
  "$ROOT_DIR/scripts" "$ROOT_DIR/frontend/e2e" "$ROOT_DIR/docs"

if [[ "$failures" -eq 0 ]]; then
  {
    echo
    echo "DELIVERY_MATERIALS_ASSERTION_PASS: active tests, scripts, and docs are aligned with the current live full-stack flow."
  } >> "$REPORT"
  echo "$REPORT"
else
  {
    echo
    echo "DELIVERY_MATERIALS_ASSERTION_FAIL: failures=$failures."
  } >> "$REPORT"
  echo "$REPORT"
  exit 1
fi
