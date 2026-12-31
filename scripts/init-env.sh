#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -e .env ]]; then
  echo 'Using the existing .env'
  exit 0
fi
umask 077
{
  echo 'UI_BIND=127.0.0.1'
  echo 'OIDC_ISSUER=http://localhost:3000/auth/realms/forgewatch'
  for name in DB_PASSWORD DIRECTORY_CLIENT_SECRET KEYCLOAK_ADMIN_PASSWORD DEMO_ADMIN_PASSWORD \
      DEMO_TECH_PASSWORD DEMO_SUPPORT_PASSWORD DEMO_OPERATOR_PASSWORD GRAFANA_PASSWORD; do
    printf '%s=%s\n' "$name" "$(openssl rand -hex 18)"
  done
  echo 'SIMULATOR_PERIOD_MS=1800'
} > .env
echo 'Created local development credentials in .env'
