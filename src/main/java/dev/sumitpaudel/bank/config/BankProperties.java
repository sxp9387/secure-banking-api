package dev.sumitpaudel.bank.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("bank")
public record BankProperties(Security security, RateLimit rateLimit, Admin admin) {

    public record Security(Jwt jwt, String encryptionKey, String blindIndexKey, Lockout lockout) {
    }

    /**
     * @param secret base64-encoded HMAC key, at least 256 bits
     */
    public record Jwt(String secret, String issuer, Duration accessTokenTtl, Duration refreshTokenTtl) {
    }

    public record Lockout(int maxAttempts, Duration duration) {
    }

    public record RateLimit(Policy auth, Policy transfers, Policy general) {
    }

    /** Allows {@code capacity} requests per {@code window}, refilling continuously. */
    public record Policy(int capacity, Duration window) {
    }

    /** Optional first administrator, created at startup if the email is not registered yet. */
    public record Admin(String email, String password) {
    }
}
