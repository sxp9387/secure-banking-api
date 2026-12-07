#!/bin/sh
# Runs once when the Postgres volume is first created. Creates the login role the API
# uses at runtime. Tables are owned by POSTGRES_USER, so this role cannot alter or
# drop them, or disable the audit-log trigger.
set -eu

psql -v ON_ERROR_STOP=1 -v app_password="$APP_DB_PASSWORD" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'EOSQL'
CREATE ROLE bank_app LOGIN PASSWORD :'app_password';
GRANT CONNECT ON DATABASE bank TO bank_app;
GRANT USAGE ON SCHEMA public TO bank_app;
EOSQL
