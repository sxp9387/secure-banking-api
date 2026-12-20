# Secure Banking API

[![CI](https://github.com/sxp9387/secure-banking-api/actions/workflows/ci.yml/badge.svg)](https://github.com/sxp9387/secure-banking-api/actions/workflows/ci.yml)
[![CodeQL](https://github.com/sxp9387/secure-banking-api/actions/workflows/codeql.yml/badge.svg)](https://github.com/sxp9387/secure-banking-api/actions/workflows/codeql.yml)

A Spring Boot REST API for bank accounts and money transfers, built to practice the security controls a financial services backend needs. Customers register, open accounts and send money; administrators post deposits, freeze accounts and review an audit trail. The interesting part is the defense in depth around those simple features:

- JWT authentication with rotating refresh tokens
- Role-based access control
- Rate limiting and account lockout
- Field-level AES-GCM encryption of PII
- Idempotent, race-safe transfers
- An audit log that the database itself makes append-only and that a hash chain makes tamper-evident

Every control is covered by an automated test, and [`THREAT_MODEL.md`](THREAT_MODEL.md) maps each one to the STRIDE threat it addresses.

*Personal project for learning and demonstration, not a production banking system.*

## Features

**Authentication and access**
- Registration and login issue a 15-minute **JWT** (HS256, validated by Spring Security's OAuth2 resource server) and a 7-day opaque **refresh token**
- **Refresh-token rotation with reuse detection**: replaying an old refresh token revokes every session for that user
- **BCrypt** password hashing (cost 12), a 12-character minimum (following NIST SP 800-63B), and **lockout** after 5 failed logins
- **RBAC** with `CUSTOMER` and `ADMIN` roles, deny-by-default routing, and 404 (not 403) for other customers' resources to prevent IDOR probing
- **Token-bucket rate limiting** per IP on auth endpoints and per user on transfers, returning `429` with `Retry-After`

**Data protection**
- **AES-256-GCM** encryption of SSNs and account numbers through a JPA `AttributeConverter`, with a random IV per value and tamper detection
- **HMAC-SHA256 blind index** so encrypted account numbers can still be looked up
- Masked output (`***-**-6789`, `********1234`), RFC 9457 problem responses with no stack traces, and strict security headers

**Money movement**
- Transfers require an **`Idempotency-Key`**; retries return the original result instead of charging twice
- **Pessimistic row locks in a fixed order** prevent overdrafts under concurrency without deadlocks
- Bean Validation on all inputs (amount precision and limits, account number format, memo allowlist)

**Audit and least privilege**
- Every security event is recorded, including failures, which use their own transaction so they survive a rollback
- **Append-only audit log**: a Postgres trigger blocks `UPDATE`, `DELETE` and `TRUNCATE`
- **Hash chain** over audit rows, plus an admin endpoint that verifies it
- The app connects as a **restricted database role**; only migrations run as the schema owner

## Tech stack

| Area | Tools |
|---|---|
| Language / framework | Java 17, Spring Boot 4.2, Spring Security 7 (OAuth2 Resource Server), Spring Data JPA (Hibernate 7) |
| Database | PostgreSQL 17, Flyway migrations |
| Testing | JUnit 5, MockMvc, Testcontainers (real Postgres), AssertJ, JaCoCo |
| Packaging | Docker (multi-stage, non-root), Docker Compose |
| CI/CD | GitHub Actions (tests + coverage + image build), CodeQL `security-extended`, Dependabot |

## Architecture

```mermaid
flowchart TB
    Client([Client]) -->|HTTPS + Bearer JWT| Chain

    subgraph App["Spring Boot API"]
        Chain["Security filter chain<br/>JWT validation → RateLimitFilter → RBAC"]
        Chain --> AuthC[AuthController]
        Chain --> AccC[AccountController]
        Chain --> TrC[TransferController]
        Chain --> AdmC[AdminController]

        AuthC --> AuthS[AuthService<br/>BCrypt, lockout, token rotation]
        AccC --> AccS[AccountService]
        AdmC --> AccS
        TrC --> TrS[TransferService] --> TrX[TransferExecutor<br/>idempotency + row locks]

        AuthS & AccS & TrX --> Audit[AuditService<br/>hash chain]
        AccS & TrX --> Crypto[FieldEncryptor AES-GCM<br/>BlindIndex HMAC]
    end

    App -->|"JDBC as bank_app<br/>(INSERT/SELECT on ledger + audit)"| PG[(PostgreSQL)]
    Flyway[Flyway as bank_owner] --> PG
    PG -.->|trigger rejects UPDATE/DELETE| AL[(audit_log)]
```

### Transfer sequence

```mermaid
sequenceDiagram
    participant C as Client
    participant API
    participant DB as Postgres
    C->>API: POST /api/transfers (Idempotency-Key)
    API->>DB: Does the source account belong to the caller? Look up destination by HMAC index
    API->>DB: Existing transfer with this key?
    alt key already used
        API-->>C: 200 original transfer (or 409 if the request differs)
    else new
        API->>DB: SELECT ... FOR UPDATE both accounts (ordered by id)
        API->>DB: debit, credit, insert transfer, append audit row
        API-->>C: 201 Created
    end
```

## Getting started

Requires Docker. One command generates secrets and starts everything:

```bash
./scripts/generate-env.sh && docker compose up --build
```

The API listens on http://localhost:8080. `generate-env.sh` writes a `.env` with random keys and an admin password; it's gitignored, so check it for the admin login.

To check the running stack end to end:

```bash
./scripts/smoke-test.sh
```

It registers two customers, deposits, transfers, retries with the same idempotency key, tries an overdraft, an IDOR, a privilege escalation and a forged token, verifies the audit chain, and confirms the app's database role can't delete audit rows.

### Running the tests

Requires JDK 17 and Docker (Testcontainers starts Postgres automatically):

```bash
./mvnw verify          # tests + JaCoCo report in target/site/jacoco
```

### API overview

| Method | Path | Role | Description |
|---|---|---|---|
| POST | `/api/auth/register` | public | Create a customer |
| POST | `/api/auth/login` | public | Get access + refresh tokens |
| POST | `/api/auth/refresh` | public | Rotate the refresh token |
| POST | `/api/auth/logout` | public | Revoke a refresh token |
| GET | `/api/me` | customer | Profile (masked SSN) |
| GET/POST | `/api/accounts` | customer | List or open accounts |
| GET | `/api/accounts/{id}` | owner | Account details |
| GET | `/api/accounts/{id}/transfers` | owner | Statement of transfers and deposits (paged) |
| POST | `/api/transfers` | customer | Send money (`Idempotency-Key` required) |
| GET | `/api/admin/accounts` | admin | All accounts (masked) |
| POST | `/api/admin/accounts/{id}/deposits` | admin | Post a deposit |
| POST | `/api/admin/accounts/{id}/freeze` / `unfreeze` | admin | Freeze or unfreeze |
| GET | `/api/admin/audit` | admin | Audit log (paged) |
| GET | `/api/admin/audit/verify` | admin | Verify the hash chain |

Example:

```bash
curl -X POST localhost:8080/api/transfers \
  -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: 3f1c9a7e-rent-dec" \
  -H "Content-Type: application/json" \
  -d '{"fromAccountId":"<uuid>","toAccountNumber":"123456789012","amount":120.50,"memo":"rent"}'
```

## Testing

On the last local run there were **51 tests**: 14 unit tests and 37 integration tests against a real PostgreSQL container. JaCoCo measured **95% line coverage** and **79% branch coverage**. The security tests include:

- forged, tampered, expired, wrong-issuer and `alg:none` tokens
- IDOR attempts, privilege escalation, and deny-by-default routes
- lockout, rate limiting, and refresh-token reuse detection
- 20 concurrent transfers racing against one balance
- the database trigger blocking `UPDATE`/`DELETE`/`TRUNCATE` on the audit log
- the hash chain catching an edit made by someone who disabled the trigger

## Screenshots

*Placeholder: add a terminal recording of `scripts/smoke-test.sh` here.*

## What I learned

- **ORM caching can undermine row locks.** My first transfer version loaded the account with `findById` before calling `SELECT … FOR UPDATE`. Hibernate then returned the cached, unlocked copy, so the balance check could use stale data. Looking up ids first and loading state only through the locking query fixed it, and the concurrency test now guards against that regression.
- **Audit failures need their own transaction.** A rejected transfer rolls back, and an audit row written in the same transaction rolls back with it. Separating `record` (same transaction) from `recordIndependently` (`REQUIRES_NEW`) made both cases correct.
- **Defense in depth is concrete.** "Append-only" means three separate things here: the ORM never updates, the database role has no grant, and a trigger rejects the statement. The hash chain covers the remaining case of a privileged insider.
- **Small choices prevent information leaks.** Returning 404 instead of 403 for other people's accounts, sending identical login errors, and running a dummy BCrypt check all stop an attacker from learning what exists.
- **Writing the threat model first drove the tests.** Going through STRIDE gave me a checklist of attacks, and turning each one into an integration test made the security claims verifiable.

## License

[MIT](LICENSE)
