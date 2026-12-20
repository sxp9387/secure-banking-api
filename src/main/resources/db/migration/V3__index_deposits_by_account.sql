-- The account statement now lists deposits too, filtered by account and sorted by time.
-- Without this index Postgres would scan every deposit in the bank for each statement page.
CREATE INDEX idx_deposits_account ON deposits (account_id, created_at DESC);
