#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPORT_DIR="$ROOT_DIR/deliverables/acceptance"
TS="$(date -u +%Y%m%d%H%M%S)"
REPORT="$REPORT_DIR/gap10_deployment_docs_acceptance_${TS}.md"
DOC="$ROOT_DIR/docs/4_deployment.md"
PLAN="$ROOT_DIR/docs/9_gap_closure_plan.md"

mkdir -p "$REPORT_DIR"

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

{
  echo "# GAP-10 Deployment Docs Acceptance"
  echo
  echo "- generatedAt: $TS"
  echo "- document: docs/4_deployment.md"
  echo "- plan: docs/9_gap_closure_plan.md"
  echo "- mode: documentation acceptance"
  echo
  echo "| Check | Result |"
  echo "|-------|--------|"
} > "$REPORT"

require_text "mysql fixed port" "$DOC" "MYSQL_PORT=13306"
require_text "redis fixed port" "$DOC" "REDIS_PORT=16379"
require_text "gateway fixed port" "$DOC" "API_GATEWAY_PORT=18080"
require_text "frontend fixed port" "$DOC" "FRONTEND_PORT=15173"
require_text "vite api base" "$DOC" "VITE_API_BASE_URL=http://localhost:18080"
require_text "docker config path" "$DOC" "DOCKER_CONFIG=/tmp/cloudclinic-docker-config"
require_text "docker config warning" "$DOC" "Do not modify \`~/.docker/config.json\`"
require_text "low memory java opts" "$DOC" "-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m"
require_text "staged command" "$DOC" "STRICT_LIVE=1 ./scripts/system_staged_acceptance.sh"
require_text "latest passing report" "$DOC" "system_staged_acceptance_20260620102735.md"
require_text "gateway constrained url" "$DOC" "http://localhost:18080"
require_text "frontend constrained url" "$DOC" "http://localhost:15173"
require_text "exited 137 note" "$DOC" "Exited (137)"

if [[ "$failures" -eq 0 ]]; then
  {
    echo
    echo "LIVE_STAGE_ASSERTION_PASS: GAP-10 deployment documentation covers constrained ports, Docker config isolation, low-memory JVM options, staged acceptance, and latest passing evidence."
  } >> "$REPORT"
  echo "$REPORT"
else
  {
    echo
    echo "LIVE_STAGE_ASSERTION_FAIL: GAP-10 deployment documentation checks failed count=$failures."
  } >> "$REPORT"
  echo "$REPORT"
  exit 1
fi
