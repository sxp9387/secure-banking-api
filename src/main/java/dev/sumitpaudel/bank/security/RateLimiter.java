package dev.sumitpaudel.bank.security;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import dev.sumitpaudel.bank.config.BankProperties.Policy;

/**
 * In-memory token-bucket limiter. Each key (an IP or user id plus a policy name) gets a
 * bucket of {@code capacity} tokens that refills continuously over {@code window}, which
 * allows short bursts while capping the sustained rate.
 * <p>
 * State is per instance; running several replicas would need a shared store such as
 * Redis, which is noted in the threat model.
 */
public class RateLimiter {

    private static final int CLEANUP_EVERY_N_CALLS = 1024;

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final LongSupplier nanoClock;
    private final AtomicLong calls = new AtomicLong();

    public RateLimiter() {
        this(System::nanoTime);
    }

    RateLimiter(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    public Decision tryAcquire(String key, Policy policy) {
        long now = nanoClock.getAsLong();
        if (calls.incrementAndGet() % CLEANUP_EVERY_N_CALLS == 0) {
            evictIdleBuckets(now, policy.window());
        }
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(policy.capacity(), now));
        return bucket.tryTake(policy, now);
    }

    int trackedKeys() {
        return buckets.size();
    }

    private void evictIdleBuckets(long now, Duration window) {
        long idleNanos = window.toNanos() * 2;
        buckets.entrySet().removeIf(entry -> now - entry.getValue().lastRefill > idleNanos);
    }

    public record Decision(boolean allowed, long retryAfterSeconds) {
    }

    private static final class Bucket {

        private double tokens;
        private long lastRefill;

        Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefill = now;
        }

        synchronized Decision tryTake(Policy policy, long now) {
            double refillPerNano = policy.capacity() / (double) policy.window().toNanos();
            tokens = Math.min(policy.capacity(), tokens + (now - lastRefill) * refillPerNano);
            lastRefill = now;

            if (tokens >= 1) {
                tokens -= 1;
                return new Decision(true, 0);
            }
            double nanosUntilNextToken = (1 - tokens) / refillPerNano;
            long retryAfter = Math.max(1, (long) Math.ceil(nanosUntilNextToken / 1_000_000_000d));
            return new Decision(false, retryAfter);
        }
    }
}
