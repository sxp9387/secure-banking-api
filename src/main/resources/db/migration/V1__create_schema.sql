CREATE TABLE users (
    id                     UUID PRIMARY KEY,
    email                  VARCHAR(254) NOT NULL UNIQUE,
    password_hash          VARCHAR(100) NOT NULL,
    full_name              VARCHAR(100) NOT NULL,
    -- AES-256-GCM ciphertext; never stored in plaintext
    tax_id_encrypted       TEXT         NOT NULL,
    tax_id_last4           VARCHAR(4)      NOT NULL,
    role                   VARCHAR(20)  NOT NULL,
    failed_login_attempts  INT          NOT NULL DEFAULT 0,
    locked_until           TIMESTAMPTZ,
    created_at             TIMESTAMPTZ  NOT NULL
);

CREATE TABLE accounts (
    id                        UUID PRIMARY KEY,
    owner_id                  UUID           NOT NULL REFERENCES users (id),
    account_number_encrypted  TEXT           NOT NULL,
    -- HMAC-SHA256 of the account number so it can be looked up without decrypting every row
    account_number_index      VARCHAR(64)       NOT NULL UNIQUE,
    account_number_last4      VARCHAR(4)        NOT NULL,
    type                      VARCHAR(20)    NOT NULL,
    currency                  VARCHAR(3)        NOT NULL,
    balance                   NUMERIC(19, 2) NOT NULL CHECK (balance >= 0),
    status                    VARCHAR(20)    NOT NULL,
    version                   BIGINT         NOT NULL DEFAULT 0,
    created_at                TIMESTAMPTZ    NOT NULL
);

CREATE INDEX idx_accounts_owner ON accounts (owner_id);

CREATE TABLE transfers (
    id                UUID PRIMARY KEY,
    from_account_id   UUID           NOT NULL REFERENCES accounts (id),
    to_account_id     UUID           NOT NULL REFERENCES accounts (id),
    amount            NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency          VARCHAR(3)        NOT NULL,
    memo              VARCHAR(140),
    initiated_by      UUID           NOT NULL REFERENCES users (id),
    idempotency_key   VARCHAR(64)    NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uq_transfer_idempotency UNIQUE (initiated_by, idempotency_key),
    CONSTRAINT chk_distinct_accounts CHECK (from_account_id <> to_account_id)
);

CREATE INDEX idx_transfers_from ON transfers (from_account_id, created_at DESC);
CREATE INDEX idx_transfers_to ON transfers (to_account_id, created_at DESC);

CREATE TABLE deposits (
    id            UUID PRIMARY KEY,
    account_id    UUID           NOT NULL REFERENCES accounts (id),
    amount        NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    posted_by     UUID           NOT NULL REFERENCES users (id),
    created_at    TIMESTAMPTZ    NOT NULL
);

CREATE TABLE refresh_tokens (
    id           UUID PRIMARY KEY,
    user_id      UUID        NOT NULL REFERENCES users (id),
    -- SHA-256 of the opaque token; the token itself is only ever held by the client
    token_hash   VARCHAR(64)    NOT NULL UNIQUE,
    expires_at   TIMESTAMPTZ NOT NULL,
    revoked_at   TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

CREATE TABLE audit_log (
    id            BIGSERIAL PRIMARY KEY,
    occurred_at   TIMESTAMPTZ  NOT NULL,
    actor_id      UUID,
    actor_email   VARCHAR(254),
    action        VARCHAR(50)  NOT NULL,
    target_type   VARCHAR(30),
    target_id     VARCHAR(64),
    outcome       VARCHAR(10)  NOT NULL,
    client_ip     VARCHAR(45),
    details       VARCHAR(500),
    prev_hash     VARCHAR(64)     NOT NULL,
    hash          VARCHAR(64)     NOT NULL UNIQUE
);

-- The audit log is append-only: the database itself rejects edits and deletes,
-- so even a bug or a compromised application account cannot rewrite history.
CREATE FUNCTION reject_audit_log_changes() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only (% rejected)', TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_log_no_update_delete
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION reject_audit_log_changes();

CREATE TRIGGER audit_log_no_truncate
    BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION reject_audit_log_changes();
