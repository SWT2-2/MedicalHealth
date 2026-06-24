#!/usr/bin/env sh
set -eu

if [ "$#" -ne 1 ]; then
  echo "Usage: scripts/rebuild-service.sh <compose-service-name>" >&2
  echo "Example: scripts/rebuild-service.sh billing-service" >&2
  exit 1
fi

SERVICE="$1"

docker compose build "$SERVICE"
docker compose up -d "$SERVICE"
