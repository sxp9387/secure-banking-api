-- Least privilege for the runtime role. The application can append to the audit log and
-- the ledger tables but never rewrite them. Skipped when the role does not exist, as in
-- tests where one superuser runs everything.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${appRole}')
       AND '${appRole}' <> current_user THEN
        EXECUTE format('GRANT SELECT, INSERT, UPDATE ON users, accounts, refresh_tokens TO %I', '${appRole}');
        EXECUTE format('GRANT SELECT, INSERT ON transfers, deposits, audit_log TO %I', '${appRole}');
        EXECUTE format('GRANT USAGE ON SEQUENCE audit_log_id_seq TO %I', '${appRole}');
    END IF;
END
$$;
