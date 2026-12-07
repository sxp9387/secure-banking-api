#!/usr/bin/env bash
# End-to-end check against a running stack (docker compose up). Exercises the main flow
# plus a few attacks, and exits non-zero on the first unexpected response.
set -euo pipefail
cd "$(dirname "$0")/.."
BASE=${BASE_URL:-http://localhost:8080}
source .env

json_field() { sed -n "s/.*\"$1\":\"\{0,1\}\([^\",}]*\).*/\1/p"; }

expect() {
  local want=$1 got=$2 label=$3
  if [[ "$got" != "$want" ]]; then echo "FAIL: $label (expected $want, got $got)"; exit 1; fi
  echo "ok   $label ($got)"
}

BODY=$(mktemp); trap 'rm -f "$BODY"' EXIT
call() { curl -s -o "$BODY" -w '%{http_code}' "$@"; }

suffix=$RANDOM$RANDOM
for who in alice bob; do
  code=$(call -X POST "$BASE/api/auth/register" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$who$suffix@example.com\",\"password\":\"correct-horse-battery-staple\",\"fullName\":\"${who^}\",\"taxId\":\"123-45-6789\"}")
  expect 201 "$code" "register $who"
done

login() {
  call -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' -d "{\"email\":\"$1\",\"password\":\"$2\"}" >/dev/null
  json_field accessToken < "$BODY"
}
ALICE=$(login "alice$suffix@example.com" correct-horse-battery-staple)
BOB=$(login "bob$suffix@example.com" correct-horse-battery-staple)
ADMIN=$(login "$ADMIN_EMAIL" "$ADMIN_PASSWORD")

open_account() {
  call -X POST "$BASE/api/accounts" -H "Authorization: Bearer $1" -H 'Content-Type: application/json' -d '{"type":"CHECKING"}' >/dev/null
  cat "$BODY"
}
ALICE_ACCT=$(open_account "$ALICE"); ALICE_ID=$(echo "$ALICE_ACCT" | json_field id)
BOB_ACCT=$(open_account "$BOB"); BOB_NUMBER=$(echo "$BOB_ACCT" | json_field accountNumber); BOB_ID=$(echo "$BOB_ACCT" | json_field id)

code=$(call -X POST "$BASE/api/admin/accounts/$ALICE_ID/deposits" -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"amount":500.00}')
expect 200 "$code" "admin deposit"

KEY=smoke-$suffix
transfer() {
  call -X POST "$BASE/api/transfers" -H "Authorization: Bearer $ALICE" -H "Idempotency-Key: $1" \
    -H 'Content-Type: application/json' -d "{\"fromAccountId\":\"$ALICE_ID\",\"toAccountNumber\":\"$BOB_NUMBER\",\"amount\":$2,\"memo\":\"dinner\"}"
}
expect 201 "$(transfer "$KEY" 120.50)" "transfer"
expect 200 "$(transfer "$KEY" 120.50)" "retry with same Idempotency-Key is replayed"
expect 422 "$(transfer "$KEY-2" 9999.00)" "overdraft rejected"

call "$BASE/api/accounts/$ALICE_ID" -H "Authorization: Bearer $ALICE" >/dev/null
expect 379.50 "$(json_field balance < "$BODY")" "alice balance after one debit"

expect 404 "$(call "$BASE/api/accounts/$ALICE_ID" -H "Authorization: Bearer $BOB")" "bob cannot read alice's account"
expect 403 "$(call "$BASE/api/admin/audit" -H "Authorization: Bearer $BOB")" "customer blocked from admin API"
expect 401 "$(call "$BASE/api/accounts" -H "Authorization: Bearer ${ALICE}x")" "tampered token rejected"

call "$BASE/api/admin/audit/verify" -H "Authorization: Bearer $ADMIN" >/dev/null
expect true "$(json_field valid < "$BODY")" "audit hash chain verifies"

db_denied=$(docker compose exec -T -e PGPASSWORD="$APP_DB_PASSWORD" postgres \
  psql -h localhost -U bank_app -d bank -tAc "DELETE FROM audit_log" 2>&1 || true)
[[ "$db_denied" == *"permission denied"* ]] && echo "ok   app DB role cannot delete audit rows" \
  || { echo "FAIL: app role delete -> $db_denied"; exit 1; }

echo "All smoke checks passed."
