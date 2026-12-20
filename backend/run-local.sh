#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ ! -f .env ]]; then
  cp .env.example .env
  echo "Created backend/.env. Edit JWT_SECRET and SMTP settings, then rerun this script."
  exit 1
fi
set -a
# .env is intended to contain shell-compatible KEY=value assignments.
# shellcheck disable=SC1091
source .env
set +a
command -v mvn >/dev/null 2>&1 || { echo "Maven 3.9+ is required (mvn not found)." >&2; exit 1; }
mvn spring-boot:run
