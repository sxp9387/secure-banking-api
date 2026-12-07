# Threat Model: Secure Banking API

This document uses the **STRIDE** method to list what could go wrong with this API, what the code does about it, and which test proves it. Risks that remain are called out at the end rather than hidden.

*Scope: this repository as deployed with `docker compose`. It is a personal learning project, not a production system.*

## 1. System overview

```mermaid
flowchart LR
    C[API client<br/>customer or admin] -- "HTTPS (TLS at the edge)<br/>Bearer JWT" --> API

    subgraph TB1["Trust boundary: API container"]
        API[Spring Boot API<br/>filters: JWT → rate limit → RBAC]
        K[(Keys from env:<br/>JWT, AES, HMAC)]
        API --- K
    end

    subgraph TB2["Trust boundary: database network"]
        DB[(PostgreSQL<br/>tables owned by bank_owner)]
    end

    API -- "JDBC as bank_app<br/>(no UPDATE/DELETE on ledger + audit)" --> DB
    M[Flyway migrations] -- "JDBC as bank_owner" --> DB
```

### Assets

| Asset | Why it matters |
|---|---|
| Account balances and transfers | Direct financial loss if they can be changed or forged |
| Customer PII (SSN, name, email) | Identity theft and regulatory exposure |
| Account numbers | Needed to receive money; enable targeted fraud if exposed in bulk |
| Credentials and tokens | Account takeover |
| Audit log | Evidence for investigations; attackers want to erase their tracks |
| Encryption, HMAC and JWT keys | Losing them defeats the controls above |

### Trust boundaries

1. **Client → API.** Everything from the internet is untrusted, including the body, headers and token claims until the signature has been verified.
2. **API → Database.** The API's database role is deliberately weaker than the schema owner's, so a compromised API process still cannot rewrite history.
3. **Operator → Configuration.** Secrets arrive as environment variables and never appear in the repository.

## 2. STRIDE analysis

### S: Spoofing identity

| Threat | Mitigation | Verified by |
|---|---|---|
| Password guessing or credential stuffing | BCrypt (cost 12); per-IP token-bucket limit on `/api/auth/**`; account lockout after 5 failures for 15 minutes | `locksTheAccountAfterFiveFailedAttempts`, `throttlesRepeatedLoginAttemptsFromOneAddress` |
| Discovering which emails are registered by login responses | Identical 401 body for unknown email, wrong password and locked account; a dummy BCrypt comparison keeps response timing similar | `loginFailuresGiveTheSameAnswerForUnknownEmailsAndWrongPasswords` |
| Forged or modified JWT | HS256 signature checked with a 256-bit key; issuer and expiry validated; the algorithm is pinned, so `alg: none` is rejected | `rejectsATokenWithATamperedPayload`, `rejectsATokenSignedWithAnotherKey`, `rejectsUnsignedAlgNoneTokens`, `rejectsExpiredTokensAndForeignIssuers` |
| Stolen refresh token | Opaque 256-bit tokens stored only as SHA-256 hashes; rotated on every use; reusing an old token revokes **all** of that user's sessions | `refreshTokensRotateAndReuseRevokesEverySession`, `refreshTokensAreStoredOnlyAsHashes` |
| Default admin credentials | No default admin exists; the first admin is created only from environment variables, with a minimum password length | `AdminBootstrap` |

### T: Tampering

| Threat | Mitigation | Verified by |
|---|---|---|
| Malformed or hostile input | Bean Validation on every DTO: amounts > 0 with ≤ 2 decimals and per-transfer caps, 12-digit account numbers, a memo character allowlist, SSN format; malformed JSON and type mismatches return 400 | `validatesTransferInput`, `rejectsMemosWithMarkup`, `rejectsWeakOrMalformedRegistrations` |
| SQL injection | JPA/JPQL with bound parameters only; no string-built SQL | Code review, CodeQL `security-extended` in CI |
| Race conditions that overdraw an account | `SELECT … FOR UPDATE` on both accounts, taken in a fixed id order to avoid deadlocks; a `CHECK (balance >= 0)` constraint as a backstop | `concurrentTransfersNeverOverdraw` (20 parallel $10 transfers against $100: exactly 10 succeed) |
| Duplicate submission (double charge) | `Idempotency-Key` header required and unique per user (DB constraint); a retry returns the original transfer; reusing a key for a different transfer is a 409 | `retryingWithTheSameIdempotencyKeyDoesNotChargeTwice`, `reusingAnIdempotencyKeyForADifferentTransferIsAConflict` |
| Changing ciphertext in the database | AES-GCM authentication tag; decrypting altered data fails loudly | `detectsTamperedCiphertext` |
| Editing ledger history through the app | `Transfer`, `Deposit` and `AuditEvent` are `@Immutable`; the app's DB role has no `UPDATE`/`DELETE` on those tables | Smoke test: `app DB role cannot delete audit rows` |

### R: Repudiation

| Threat | Mitigation | Verified by |
|---|---|---|
| A user or admin denies an action | Every security-relevant event is audited: registration, logins (success and failure), lockouts, token refresh and reuse, logout, access denied, account open/freeze/unfreeze, deposits, and transfers (completed and rejected), with actor, target, client IP and outcome | `securityEventsAreRecorded`, `customersCannotReachAdminEndpointsAndTheAttemptIsAudited` |
| Rejected actions disappear because their transaction rolled back | Failures are written with `REQUIRES_NEW`, in a transaction of their own | `rejectsOverdraftsWithoutChangingBalancesAndAuditsTheAttempt` |
| Someone erases or edits audit history | (1) A Postgres trigger rejects `UPDATE`, `DELETE` and `TRUNCATE`; (2) the app role lacks those grants; (3) each row stores the SHA-256 of the previous row, so even an owner who disables the trigger leaves a detectable break. `GET /api/admin/audit/verify` checks the whole chain. | `theDatabaseRejectsUpdatesAndDeletes`, `hashChainDetectsTamperingThatBypassesTheTrigger` |

### I: Information disclosure

| Threat | Mitigation | Verified by |
|---|---|---|
| Database dump exposes PII | SSNs and account numbers are encrypted with AES-256-GCM (random IV per value). Account lookup uses an HMAC-SHA256 "blind index" with a separate key. | `taxIdIsEncryptedAtRest`, `neverStoresPlaintextAndUsesAFreshIvEachTime` |
| API responses over-share | DTOs, never entities, for user data; SSN is always masked (`***-**-6789`); admins see masked account numbers; password hashes are never serialized | `registrationNeverReturnsThePasswordAndMasksTheTaxId`, `adminViewMasksAccountNumbers` |
| IDOR: reading another customer's data by guessing ids | Ownership is checked on every account and statement lookup; foreign ids return **404**, not 403, so existence isn't revealed | `customersCannotSeeOrSpendFromSomeoneElsesAccount` |
| Error messages leak internals | RFC 9457 problem responses with fixed messages; stack traces and exception messages are disabled; unexpected errors are logged server-side only | `errorResponsesDoNotLeakInternals` |
| Browser-side leaks | `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Content-Security-Policy: default-src 'none'`, `Referrer-Policy: no-referrer` | `sendsDefensiveSecurityHeaders` |
| Secrets in source control | Keys come only from environment variables; the app refuses to start without them; `.env` is gitignored; `scripts/generate-env.sh` creates random values | `failsFastWhenKeyIsMissingOrTooShort` |

### D: Denial of service

| Threat | Mitigation | Verified by |
|---|---|---|
| Request flooding | Token-bucket limits per IP (auth) and per user (transfers, general API), returning `429` with `Retry-After` | `RateLimiterTest`, `throttlesRepeatedLoginAttemptsFromOneAddress` |
| Memory growth from many limiter keys | Idle buckets are evicted periodically | `evictsIdleBucketsSoMemoryStaysBounded` |
| Expensive queries | Page sizes capped at 100 (200 for the audit log); indexed lookups for statements and account numbers | Code review |
| Lockout used to block a victim's account | Lockout is temporary (15 minutes), and the per-IP limit slows an attacker trying to trigger it | Accepted risk (see below) |

### E: Elevation of privilege

| Threat | Mitigation | Verified by |
|---|---|---|
| Customer reaches admin functions | `/api/admin/**` requires `ROLE_ADMIN`; roles come only from the signed token, which the server issues from the database role | `customersCannotReachAdminEndpointsAndTheAttemptIsAudited`, `rejectsATokenWithATamperedPayload` |
| Forgotten or new endpoints left open | Deny-by-default: any route not explicitly listed is rejected | `unknownRoutesAreDeniedByDefault` |
| Compromised API process takes over the database | The runtime DB role cannot alter or drop tables, disable triggers, or rewrite ledger and audit rows; the container runs as a non-root user; Postgres is not exposed to the host | Grants verified in the smoke test |

## 3. Residual risks and next steps

These are known limits of this project, listed openly:

1. **Shared-secret JWT (HS256).** Fine for one service, but every service that verifies tokens would also be able to mint them. With several services, move to RS256/ES256 with a key-management service and a JWKS endpoint, or a dedicated identity provider.
2. **Keys live in environment variables.** Production would use a KMS or Vault with envelope encryption and key rotation. The `v1:` ciphertext prefix exists so a `v2` key can be introduced later.
3. **In-memory rate limiting** only covers one instance. Several replicas would need a shared store (for example, Redis).
4. **Client IP comes from the socket.** Behind a load balancer, configure trusted-proxy handling for `X-Forwarded-For` so attackers can't spoof their IP.
5. **No MFA or step-up authentication** for high-value transfers or admin actions.
6. **Registration reveals whether an email is taken** (409). This is a common usability trade-off, and rate limiting slows enumeration. A stricter design would always return 202 and send an email.
7. **Access tokens can't be revoked before they expire** (15 minutes). Short lifetimes limit the window; a deny-list keyed on `jti` would close it.
8. **TLS ends outside the app.** Compose serves plain HTTP on `127.0.0.1` only; a real deployment puts TLS at the load balancer or ingress.
9. **The audit chain's head isn't anchored anywhere external.** Someone with owner rights could rebuild the entire chain. Periodically publishing the latest hash to write-once storage would close that gap.
