package dev.sumitpaudel.bank.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class UserTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");
    private static final Duration LOCK = Duration.ofMinutes(15);

    private final User user = new User("a@b.test", "hash", "Ada", "123456789", Role.CUSTOMER, NOW);

    @Test
    void locksAfterTheConfiguredNumberOfFailures() {
        assertThat(user.registerFailedLogin(3, LOCK, NOW)).isFalse();
        assertThat(user.registerFailedLogin(3, LOCK, NOW)).isFalse();
        assertThat(user.registerFailedLogin(3, LOCK, NOW)).isTrue();

        assertThat(user.isLockedAt(NOW.plus(Duration.ofMinutes(14)))).isTrue();
        assertThat(user.isLockedAt(NOW.plus(LOCK))).isFalse();
    }

    @Test
    void successfulLoginResetsTheCounter() {
        user.registerFailedLogin(3, LOCK, NOW);
        user.registerFailedLogin(3, LOCK, NOW);
        user.registerSuccessfulLogin();

        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.registerFailedLogin(3, LOCK, NOW)).isFalse();
    }

    @Test
    void masksTheTaxId() {
        assertThat(user.getMaskedTaxId()).isEqualTo("***-**-6789");
    }
}
