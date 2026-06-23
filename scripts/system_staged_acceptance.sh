#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/lib/acceptance_env.sh"
acceptance_load_dotenv "$ROOT_DIR"
OUT_DIR="$(acceptance_default_out_dir)"
TS="$(date +%Y%m%d%H%M%S)"
REPORT_FILE="$OUT_DIR/system_staged_acceptance_$TS.md"

DOCKER_CONFIG_DIR="${DOCKER_CONFIG:-/tmp/cloudclinic-docker-config}"
MYSQL_PORT="${MYSQL_PORT:-3306}"
REDIS_PORT="${REDIS_PORT:-6379}"
API_GATEWAY_PORT="${API_GATEWAY_PORT:-8080}"
FRONTEND_PORT="${FRONTEND_PORT:-5173}"
VITE_API_BASE_URL="${VITE_API_BASE_URL:-http://localhost:$API_GATEWAY_PORT}"
JAVA_OPTS="${JAVA_OPTS:--Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError}"
COMPOSE_PARALLEL_LIMIT="${COMPOSE_PARALLEL_LIMIT:-1}"
CURL_TIMEOUT="${CURL_TIMEOUT:-20}"
STRICT_LIVE="${STRICT_LIVE:-1}"

mkdir -p "$OUT_DIR" "$DOCKER_CONFIG_DIR"
if [[ ! -f "$DOCKER_CONFIG_DIR/config.json" ]]; then
  printf '{}\n' > "$DOCKER_CONFIG_DIR/config.json"
fi

CURRENT_STAGE_SERVICES=()
FAILED=0

compose() {
  DOCKER_CONFIG="$DOCKER_CONFIG_DIR" \
  COMPOSE_PARALLEL_LIMIT="$COMPOSE_PARALLEL_LIMIT" \
  MYSQL_PORT="$MYSQL_PORT" \
  REDIS_PORT="$REDIS_PORT" \
  API_GATEWAY_PORT="$API_GATEWAY_PORT" \
  FRONTEND_PORT="$FRONTEND_PORT" \
  VITE_API_BASE_URL="$VITE_API_BASE_URL" \
  JAVA_OPTS="$JAVA_OPTS" \
  docker compose --project-directory "$ROOT_DIR" -f "$ROOT_DIR/docker-compose.yml" "$@"
}

append() {
  printf '%s\n' "${1:-}" >> "$REPORT_FILE"
}

record() {
  local stage="$1"
  local services="$2"
  local script="$3"
  local result="$4"
  local child_report="${5:-}"
  printf '| %s | `%s` | `%s` | %s | %s |\n' "$stage" "$services" "$script" "$result" "${child_report:-N/A}" >> "$REPORT_FILE"
}

stop_current_stage() {
  if [[ "${#CURRENT_STAGE_SERVICES[@]}" -gt 0 ]]; then
    compose stop "${CURRENT_STAGE_SERVICES[@]}" >/dev/null || true
    CURRENT_STAGE_SERVICES=()
  fi
}

on_exit() {
  stop_current_stage
}
trap on_exit EXIT

gateway_url() {
  local container ip
  container="$(DOCKER_CONFIG="$DOCKER_CONFIG_DIR" docker compose --project-directory "$ROOT_DIR" -f "$ROOT_DIR/docker-compose.yml" ps -q api-gateway 2>/dev/null || true)"
  ip="$(DOCKER_CONFIG="$DOCKER_CONFIG_DIR" docker inspect "$container" --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' 2>/dev/null || true)"
  if [[ -n "$ip" ]]; then
    printf 'http://%s:8080' "$ip"
  else
    printf 'http://127.0.0.1:%s' "$API_GATEWAY_PORT"
  fi
}

wait_gateway() {
  local url="$1"
  local i status
  for ((i = 1; i <= 60; i++)); do
    status="$(curl -s -o /dev/null -w '%{http_code}' --max-time 4 "$url/actuator/health" || true)"
    if [[ "$status" != "000" ]]; then
      append "- gateway ready: $url returned HTTP_$status on attempt $i"
      return 0
    fi
    sleep 2
  done
  append "- gateway not ready: $url did not respond after 60 attempts"
  return 1
}

service_port() {
  case "$1" in
    api-gateway) printf '%s' 8080 ;;
    auth-service) printf '%s' "${AUTH_SERVICE_PORT:-8101}" ;;
    catalog-service) printf '%s' "${CATALOG_SERVICE_PORT:-8102}" ;;
    patient-service) printf '%s' "${PATIENT_SERVICE_PORT:-8103}" ;;
    registration-service) printf '%s' "${REGISTRATION_SERVICE_PORT:-8104}" ;;
    outpatient-service) printf '%s' "${OUTPATIENT_SERVICE_PORT:-8105}" ;;
    medical-tech-service) printf '%s' "${MEDICAL_TECH_SERVICE_PORT:-8106}" ;;
    treatment-service) printf '%s' "${TREATMENT_SERVICE_PORT:-8107}" ;;
    prescription-service) printf '%s' "${PRESCRIPTION_SERVICE_PORT:-8108}" ;;
    billing-service) printf '%s' "${BILLING_SERVICE_PORT:-8109}" ;;
    pharmacy-service) printf '%s' "${PHARMACY_SERVICE_PORT:-8110}" ;;
    medical-record-service) printf '%s' "${MEDICAL_RECORD_SERVICE_PORT:-8111}" ;;
    ai-service) printf '%s' "${AI_SERVICE_PORT:-8112}" ;;
    notification-service) printf '%s' "${NOTIFICATION_SERVICE_PORT:-8113}" ;;
    ops-service) printf '%s' "${OPS_SERVICE_PORT:-8114}" ;;
    *) return 1 ;;
  esac
}

service_container_ip() {
  local container
  container="$(DOCKER_CONFIG="$DOCKER_CONFIG_DIR" docker compose --project-directory "$ROOT_DIR" -f "$ROOT_DIR/docker-compose.yml" ps -q "$1" 2>/dev/null || true)"
  DOCKER_CONFIG="$DOCKER_CONFIG_DIR" docker inspect "$container" --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' 2>/dev/null || true
}

service_url() {
  local service="$1"
  local ip port
  ip="$(service_container_ip "$service")"
  port="$(service_port "$service")"
  if [[ -n "$ip" ]]; then
    printf 'http://%s:%s' "$ip" "$port"
  else
    printf 'http://127.0.0.1:%s' "$port"
  fi
}

wait_service() {
  local service="$1"
  local ip port status i
  port="$(service_port "$service")"
  for ((i = 1; i <= 70; i++)); do
    ip="$(service_container_ip "$service")"
    if [[ -n "$ip" ]]; then
      status="$(curl -s -o /dev/null -w '%{http_code}' --max-time 4 "http://$ip:$port/actuator/health" || true)"
    else
      status="000"
    fi
    if [[ "$status" != "000" && "$status" != "503" ]]; then
      append "- service ready: $service returned HTTP_$status on $ip:$port attempt $i"
      return 0
    fi
    sleep 2
  done
  append "- service not ready: $service did not become reachable on container port $port"
  return 1
}

wait_stage_services() {
  local service
  for service in "${CURRENT_STAGE_SERVICES[@]}"; do
    wait_service "$service"
  done
}

ensure_infra() {
  compose up -d mysql redis
}

start_stage() {
  stop_current_stage
  CURRENT_STAGE_SERVICES=("$@")
  compose up -d "${CURRENT_STAGE_SERVICES[@]}"
  wait_stage_services
  local url
  url="$(gateway_url)"
  wait_gateway "$url"
  export GATEWAY_URL="$url"
  export MEDICAL_RECORD_INTERNAL_URL
  MEDICAL_RECORD_INTERNAL_URL="$(service_url medical-record-service)"
  export STRICT_LIVE CURL_TIMEOUT OUT_DIR
  append "- active gateway: $GATEWAY_URL"
}

extract_report_path() {
  local output_file="$1"
  local path
  path="$(grep -Eo '/[^ ]+\.md' "$output_file" | tail -n 1 || true)"
  if [[ -n "$path" ]]; then
    printf '%s' "$path"
    return
  fi
  tail -n 1 "$output_file" | tr -d '\r'
}

run_script() {
  local stage_name="$1"
  local services_text="$2"
  local script_display="$3"
  shift 3
  local tmp child_report
  tmp="$(mktemp)"
  append ""
  append "## $stage_name"
  append ""
  append "- services: \`$services_text\`"
  append "- command: \`$script_display\`"
  if "$@" >"$tmp" 2>&1; then
    child_report="$(extract_report_path "$tmp")"
    record "$stage_name" "$services_text" "$script_display" "PASS" "$child_report"
    append "- result: PASS"
    append "- childReport: ${child_report:-N/A}"
    stop_current_stage
    return 0
  fi

  child_report="$(extract_report_path "$tmp")"
  record "$stage_name" "$services_text" "$script_display" "FAIL" "$child_report"
  append "- result: FAIL"
  append "- childReport: ${child_report:-N/A}"
  append "- output:"
  sed 's/^/  /' "$tmp" >> "$REPORT_FILE"
  FAILED=1
  return 1
}

run_remaining_stage() {
  local stage="$1"
  STAGE="$stage" bash "$ROOT_DIR/scripts/remaining_api_acceptance.sh"
}

run_staged_stage() {
  local stage="$1"
  STAGE="$stage" bash "$ROOT_DIR/scripts/staged_acceptance.sh"
}

{
  echo "# System Staged Acceptance"
  echo
  echo "- generatedAt: $TS"
  echo "- dockerConfig: $DOCKER_CONFIG_DIR"
  echo "- gatewayPublicUrl: http://localhost:$API_GATEWAY_PORT"
  echo "- frontendPublicUrl: http://localhost:$FRONTEND_PORT"
  echo "- javaOpts: \`$JAVA_OPTS\`"
  echo "- strictLive: $STRICT_LIVE"
  echo
  echo "| Stage | Services | Script | Result | Report |"
  echo "|-------|----------|--------|--------|--------|"
} > "$REPORT_FILE"

ensure_infra

core_services=(api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service ai-service)
rx_services=(api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service ai-service)
clinical_services=(api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service ai-service)
record_ai_services=(api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-record-service ai-service)
ai_services=(api-gateway auth-service catalog-service ai-service)
schedule_ai_services=(api-gateway auth-service patient-service catalog-service ai-service)
notification_ops_services=(api-gateway auth-service patient-service notification-service ops-service)

start_stage "${core_services[@]}"
run_script "Foundation" "${core_services[*]}" "STAGE=foundation scripts/remaining_api_acceptance.sh" run_remaining_stage foundation || exit 1

start_stage "${rx_services[@]}"
run_script "Billing Pharmacy Finance" "${rx_services[*]}" "scripts/billing_pharmacy_finance_acceptance.sh" "$ROOT_DIR/scripts/billing_pharmacy_finance_acceptance.sh" || exit 1

start_stage "${clinical_services[@]}"
run_script "Medtech Treatment" "${clinical_services[*]}" "STAGE=medtech-treatment scripts/staged_acceptance.sh" run_staged_stage medtech-treatment || exit 1

start_stage "${clinical_services[@]}"
run_script "Record AI Clinical Prereq" "${clinical_services[*]}" "STAGE=record-ai-clinical-prereq scripts/staged_acceptance.sh" run_staged_stage record-ai-clinical-prereq || exit 1

start_stage "${rx_services[@]}"
run_script "Record AI Prescription Prereq" "${rx_services[*]}" "STAGE=record-ai-rx-prereq scripts/staged_acceptance.sh" run_staged_stage record-ai-rx-prereq || exit 1

start_stage "${record_ai_services[@]}"
run_script "Record AI Final Archive" "${record_ai_services[*]}" "STAGE=record-ai-final scripts/staged_acceptance.sh" run_staged_stage record-ai-final || exit 1

start_stage "${ai_services[@]}"
run_script "Prompt RAG" "${ai_services[*]}" "scripts/prompt_rag_acceptance.sh" "$ROOT_DIR/scripts/prompt_rag_acceptance.sh" || exit 1

start_stage "${ai_services[@]}"
run_script "AI Stream" "${ai_services[*]}" "scripts/ai_stream_acceptance.sh" "$ROOT_DIR/scripts/ai_stream_acceptance.sh" || exit 1

start_stage "${schedule_ai_services[@]}"
run_script "Schedule AI" "${schedule_ai_services[*]}" "scripts/schedule_ai_acceptance.sh" "$ROOT_DIR/scripts/schedule_ai_acceptance.sh" || exit 1

start_stage "${notification_ops_services[@]}"
run_script "Notification Ops" "${notification_ops_services[*]}" "STAGE=notification-ops scripts/staged_acceptance.sh" run_staged_stage notification-ops || exit 1

start_stage "${notification_ops_services[@]}"
NOTIFICATION_INTERNAL_URL="$(service_url notification-service)" \
run_script "Notification Ops Extra" "${notification_ops_services[*]}" "STAGE=notification-ops-extra scripts/remaining_api_acceptance.sh" run_remaining_stage notification-ops-extra || exit 1

append ""
append "## Result"
append ""
if [[ "$FAILED" -eq 0 ]]; then
  append "LIVE_SYSTEM_ASSERTION_PASS: all staged API Gateway acceptance scripts passed without starting all application services at once."
  printf '%s\n' "$REPORT_FILE"
  exit 0
fi

append "LIVE_SYSTEM_ASSERTION_FAIL: one or more staged API Gateway acceptance scripts failed."
printf '%s\n' "$REPORT_FILE"
exit 1
