#!/usr/bin/env bash
# Writes a .env file with freshly generated secrets for local use.
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ -f .env ]]; then
  echo ".env already exists; delete it first if you want new secrets." >&2
  exit 1
fi

key() { openssl rand -base64 32; }
password() { openssl rand -base64 24 | tr -d '/+=' ; }

cat > .env <<ENV
OWNER_DB_PASSWORD=$(password)
APP_DB_PASSWORD=$(password)
JWT_SECRET=$(key)
FIELD_ENCRYPTION_KEY=$(key)
BLIND_INDEX_KEY=$(key)
ADMIN_EMAIL=admin@bank.local
ADMIN_PASSWORD=$(password)
ENV
chmod 600 .env
echo "Wrote .env. Admin login: admin@bank.local / see ADMIN_PASSWORD in .env"
