#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"

OUT_DIR="$(acceptance_default_out_dir)"
TS="$(date -u +%Y%m%d%H%M%S)"
REPORT="$OUT_DIR/gap10_deployment_docs_acceptance_${TS}.md"
DOC="$ROOT_DIR/docs/4_deployment.md"

mkdir -p "$OUT_DIR"

failures=0

record() {
  local item="$1"
  local result="$2"
  printf '| %s | %s |\n' "$item" "$result" >> "$REPORT"
}

require_text() {
  local item="$1"
  local file="$2"
  local pattern="$3"
  if grep -Fq -- "$pattern" "$file"; then
    record "$item" "LIVE_ASSERT_PASS found=\`$pattern\`"
  else
    record "$item" "LIVE_ASSERT_FAIL missing=\`$pattern\`"
    failures=$((failures + 1))
  fi
}

require_script_text() {
  require_text "$1" "$ROOT_DIR/$2" "$3"
}

{
  echo "# Deployment Docs Acceptance"
  echo
  echo "- generatedAt: $TS"
  echo "- document: docs/4_deployment.md"
  echo "- mode: current-runtime documentation acceptance"
  echo
  echo "| Check | Result |"
  echo "|-------|--------|"
} > "$REPORT"

require_text "default gateway port" "$DOC" "Default local ports \`8080\`, \`3306\`, \`6379\`, \`8101-8114\`, and \`5173\`"
require_text "full stack command" "$DOC" "docker compose up -d --build"
require_text "deepseek from environment" "$DOC" "DEEPSEEK_API_KEY"
require_text "env file boundary" "$DOC" "\`.env\`"
require_text "frontend dev proxy" "$DOC" "VITE_DEV_PROXY_TARGET"
require_text "playwright live base url" "$DOC" "PLAYWRIGHT_BASE_URL"
require_text "tmp evidence boundary" "$DOC" "/tmp/medicalhealth-acceptance"
require_text "no generated artifacts" "$DOC" "The repository should not track generated"
require_script_text "staged script reads dotenv" "scripts/system_staged_acceptance.sh" "acceptance_load_dotenv"
require_script_text "p0 script auto detects gateway" "scripts/p0_acceptance.sh" "acceptance_gateway_url"
require_script_text "remaining script auto detects internal urls" "scripts/remaining_api_acceptance.sh" "acceptance_local_service_url"

if [[ "$failures" -eq 0 ]]; then
  {
    echo
    echo "LIVE_STAGE_ASSERTION_PASS: deployment docs and active acceptance scripts match the current full-stack runtime contract."
  } >> "$REPORT"
  echo "$REPORT"
else
  {
    echo
    echo "LIVE_STAGE_ASSERTION_FAIL: deployment documentation checks failed count=$failures."
  } >> "$REPORT"
  echo "$REPORT"
  exit 1
fi
