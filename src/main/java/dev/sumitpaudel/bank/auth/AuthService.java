package dev.sumitpaudel.bank.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.sumitpaudel.bank.audit.AuditAction;
import dev.sumitpaudel.bank.audit.AuditEntry;
import dev.sumitpaudel.bank.audit.AuditService;
import dev.sumitpaudel.bank.auth.AuthDtos.LoginRequest;
import dev.sumitpaudel.bank.auth.AuthDtos.RegisterRequest;
import dev.sumitpaudel.bank.auth.AuthDtos.TokenResponse;
import dev.sumitpaudel.bank.config.BankProperties;
import dev.sumitpaudel.bank.crypto.Hashing;
import dev.sumitpaudel.bank.user.Role;
import dev.sumitpaudel.bank.user.User;
import dev.sumitpaudel.bank.user.UserRepository;
import dev.sumitpaudel.bank.web.ApiException;

@Service
public class AuthService {

    /** One message for every login failure, so responses never reveal which emails exist. */
    static final String INVALID_CREDENTIALS = "Invalid email or password";

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final AuditService audit;
    private final BankProperties properties;
    private final Clock clock;
    /** Compared against when the email is unknown, so both paths take the same time. */
    private final String dummyHash;

    AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
            TokenService tokens, AuditService audit, BankProperties properties, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("timing-equalization-placeholder");
    }

    @Transactional
    public User register(RegisterRequest request) {
        return createUser(request.email(), request.password(), request.fullName(), request.taxId(), Role.CUSTOMER);
    }

    @Transactional
    public User createUser(String email, String password, String fullName, String taxId, Role role) {
        String normalizedEmail = normalizeEmail(email);
        if (users.existsByEmail(normalizedEmail)) {
            throw ApiException.conflict("email_taken", "An account with this email already exists");
        }
        String digitsOnlyTaxId = taxId.replace("-", "");
        User user = users.save(new User(normalizedEmail, passwordEncoder.encode(password), fullName.strip(),
                digitsOnlyTaxId, role, Instant.now(clock)));
        audit.record(AuditEntry.success(user.getId(), user.getEmail(), AuditAction.USER_REGISTERED, "user",
                user.getId()));
        return user;
    }

    /**
     * Failed attempts are counted and audited before the 401 is thrown, so the transaction
     * must still commit when that exception propagates.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse login(LoginRequest request) {
        String email = normalizeEmail(request.email());
        Instant now = Instant.now(clock);
        Optional<User> found = users.findByEmail(email);

        if (found.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyHash);
            audit.record(AuditEntry.failure(null, email, AuditAction.LOGIN_FAILED, "user", null, "unknown email"));
            throw ApiException.unauthorized(INVALID_CREDENTIALS);
        }

        User user = found.get();
        if (user.isLockedAt(now)) {
            passwordEncoder.matches(request.password(), dummyHash);
            audit.record(AuditEntry.failure(user.getId(), email, AuditAction.LOGIN_FAILED, "user", user.getId(),
                    "account locked"));
            throw ApiException.unauthorized(INVALID_CREDENTIALS);
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            BankProperties.Lockout lockout = properties.security().lockout();
            boolean lockedNow = user.registerFailedLogin(lockout.maxAttempts(), lockout.duration(), now);
            audit.record(AuditEntry.failure(user.getId(), email, AuditAction.LOGIN_FAILED, "user", user.getId(),
                    "bad password"));
            if (lockedNow) {
                audit.record(AuditEntry.failure(user.getId(), email, AuditAction.ACCOUNT_LOCKED_OUT, "user",
                        user.getId(), "locked for " + lockout.duration()));
            }
            throw ApiException.unauthorized(INVALID_CREDENTIALS);
        }

        user.registerSuccessfulLogin();
        audit.record(AuditEntry.success(user.getId(), email, AuditAction.LOGIN_SUCCEEDED, "user", user.getId()));
        return issueTokens(user, now);
    }

    /**
     * Rotates the refresh token: each one works exactly once. If a token that was already
     * used shows up again, it was probably stolen, so every session for that user is revoked.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse refresh(String presentedToken) {
        Instant now = Instant.now(clock);
        RefreshToken stored = refreshTokens.findByTokenHash(Hashing.sha256Hex(presentedToken))
                .orElseThrow(() -> ApiException.unauthorized("Invalid refresh token"));

        if (stored.isRevoked()) {
            refreshTokens.revokeAllForUser(stored.getUserId(), now);
            audit.record(AuditEntry.failure(stored.getUserId(), null, AuditAction.REFRESH_TOKEN_REUSE_DETECTED,
                    "user", stored.getUserId(), "all sessions revoked"));
            throw ApiException.unauthorized("Invalid refresh token");
        }
        if (stored.isExpiredAt(now)) {
            throw ApiException.unauthorized("Invalid refresh token");
        }

        stored.revoke(now);
        User user = users.findById(stored.getUserId())
                .orElseThrow(() -> ApiException.unauthorized("Invalid refresh token"));
        audit.record(AuditEntry.success(user.getId(), user.getEmail(), AuditAction.TOKEN_REFRESHED, "user",
                user.getId()));
        return issueTokens(user, now);
    }

    @Transactional
    public void logout(String presentedToken) {
        refreshTokens.findByTokenHash(Hashing.sha256Hex(presentedToken)).ifPresent(token -> {
            token.revoke(Instant.now(clock));
            audit.record(AuditEntry.success(token.getUserId(), null, AuditAction.LOGGED_OUT, "user",
                    token.getUserId()));
        });
    }

    private TokenResponse issueTokens(User user, Instant now) {
        String refreshToken = tokens.newOpaqueRefreshToken();
        refreshTokens.save(new RefreshToken(user.getId(), Hashing.sha256Hex(refreshToken),
                now.plus(properties.security().jwt().refreshTokenTtl()), now));
        return new TokenResponse(tokens.issueAccessToken(user), refreshToken, "Bearer",
                tokens.accessTokenTtlSeconds());
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
