#!/usr/bin/env bash

acceptance_load_dotenv() {
  local root_dir="${1:-$(pwd)}"
  local env_file="${ENV_FILE:-$root_dir/.env}"
  [[ -f "$env_file" ]] || return 0

  local line key value
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%$'\r'}"
    [[ -z "$line" || "$line" =~ ^[[:space:]]*# ]] && continue
    [[ "$line" =~ ^[[:space:]]*([A-Za-z_][A-Za-z0-9_]*)=(.*)$ ]] || continue
    key="${BASH_REMATCH[1]}"
    value="${BASH_REMATCH[2]}"
    value="${value%%#*}"
    value="${value%"${value##*[![:space:]]}"}"
    value="${value#"${value%%[![:space:]]*}"}"
    if [[ "$value" == \"*\" && "$value" == *\" ]]; then
      value="${value:1:${#value}-2}"
    elif [[ "$value" == \'*\' && "$value" == *\' ]]; then
      value="${value:1:${#value}-2}"
    fi
    if [[ -z "${!key+x}" ]]; then
      export "$key=$value"
    fi
  done < "$env_file"
}

acceptance_default_out_dir() {
  printf '%s' "${OUT_DIR:-/tmp/medicalhealth-acceptance}"
}

acceptance_http_ready() {
  local url="$1"
  local timeout="${ACCEPTANCE_PROBE_TIMEOUT:-2}"
  local status
  status="$(curl -s -o /dev/null -w '%{http_code}' --max-time "$timeout" "$url" || true)"
  [[ "$status" =~ ^(2|3) ]]
}

acceptance_gateway_url() {
  if [[ -n "${GATEWAY_URL:-}" ]]; then
    printf '%s' "$GATEWAY_URL"
    return 0
  fi

  local port="${API_GATEWAY_PORT:-8080}"
  local candidate
  local candidates=(
    "http://127.0.0.1:$port"
    "http://localhost:$port"
    "http://host.docker.internal:$port"
  )

  for candidate in "${candidates[@]}"; do
    if acceptance_http_ready "$candidate/actuator/health"; then
      printf '%s' "$candidate"
      return 0
    fi
  done

  printf 'http://127.0.0.1:%s' "$port"
}

acceptance_frontend_url() {
  if [[ -n "${FRONTEND_URL:-}" ]]; then
    printf '%s' "$FRONTEND_URL"
    return 0
  fi
  if [[ -n "${PLAYWRIGHT_BASE_URL:-}" ]]; then
    printf '%s' "$PLAYWRIGHT_BASE_URL"
    return 0
  fi

  local port="${FRONTEND_PORT:-5173}"
  local candidate
  local candidates=(
    "http://127.0.0.1:$port"
    "http://localhost:$port"
    "http://host.docker.internal:$port"
  )

  for candidate in "${candidates[@]}"; do
    if acceptance_http_ready "$candidate"; then
      printf '%s' "$candidate"
      return 0
    fi
  done

  printf 'http://127.0.0.1:%s' "$port"
}

acceptance_local_service_url() {
  local port="$1"
  local path="${2:-/actuator/health}"
  local candidate
  local candidates=(
    "http://127.0.0.1:$port"
    "http://localhost:$port"
    "http://host.docker.internal:$port"
  )

  for candidate in "${candidates[@]}"; do
    if acceptance_http_ready "$candidate$path"; then
      printf '%s' "$candidate"
      return 0
    fi
  done

  printf 'http://127.0.0.1:%s' "$port"
}
