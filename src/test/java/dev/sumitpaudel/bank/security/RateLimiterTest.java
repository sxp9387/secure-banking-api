package dev.sumitpaudel.bank.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import dev.sumitpaudel.bank.config.BankProperties.Policy;

class RateLimiterTest {

    private static final Policy FIVE_PER_MINUTE = new Policy(5, Duration.ofMinutes(1));

    private final AtomicLong nanos = new AtomicLong();
    private final RateLimiter limiter = new RateLimiter(nanos::get);

    @Test
    void allowsABurstUpToCapacityThenRejects() {
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire("ip:1", FIVE_PER_MINUTE).allowed()).isTrue();
        }
        RateLimiter.Decision rejected = limiter.tryAcquire("ip:1", FIVE_PER_MINUTE);

        assertThat(rejected.allowed()).isFalse();
        // One token refills every 12 seconds at 5 per minute.
        assertThat(rejected.retryAfterSeconds()).isEqualTo(12);
    }

    @Test
    void refillsGraduallyOverTheWindow() {
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("ip:1", FIVE_PER_MINUTE);
        }
        nanos.addAndGet(Duration.ofSeconds(12).toNanos());

        assertThat(limiter.tryAcquire("ip:1", FIVE_PER_MINUTE).allowed()).isTrue();
        assertThat(limiter.tryAcquire("ip:1", FIVE_PER_MINUTE).allowed()).isFalse();
    }

    @Test
    void neverRefillsPastCapacity() {
        nanos.addAndGet(Duration.ofHours(1).toNanos());
        int allowed = 0;
        for (int i = 0; i < 10; i++) {
            if (limiter.tryAcquire("ip:1", FIVE_PER_MINUTE).allowed()) {
                allowed++;
            }
        }
        assertThat(allowed).isEqualTo(5);
    }

    @Test
    void keepsSeparateBucketsPerKey() {
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("ip:1", FIVE_PER_MINUTE);
        }
        assertThat(limiter.tryAcquire("ip:1", FIVE_PER_MINUTE).allowed()).isFalse();
        assertThat(limiter.tryAcquire("ip:2", FIVE_PER_MINUTE).allowed()).isTrue();
    }

    @Test
    void evictsIdleBucketsSoMemoryStaysBounded() {
        for (int i = 0; i < 1000; i++) {
            limiter.tryAcquire("ip:" + i, FIVE_PER_MINUTE);
        }
        nanos.addAndGet(Duration.ofMinutes(5).toNanos());
        for (int i = 0; i < 24; i++) {
            limiter.tryAcquire("fresh", FIVE_PER_MINUTE);
        }
        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }
}
