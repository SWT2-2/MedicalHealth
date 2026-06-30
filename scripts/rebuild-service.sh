#!/usr/bin/env sh
set -eu

if [ "$#" -ne 1 ]; then
  echo "Usage: scripts/rebuild-service.sh <compose-service>" >&2
  exit 2
fi

SERVICE="$1"
ROOT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"

cd "$ROOT_DIR"

if ! docker compose config --services | grep -qx "$SERVICE"; then
  echo "Unknown compose service: $SERVICE" >&2
  echo "Available services:" >&2
  docker compose config --services >&2
  exit 2
fi

docker compose build "$SERVICE"
docker compose up -d "$SERVICE"
