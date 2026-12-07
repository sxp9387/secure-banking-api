package dev.sumitpaudel.bank.audit;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
public class AuditService {

    /** Arbitrary constant identifying the audit-chain advisory lock. */
    private static final long CHAIN_LOCK_KEY = 0x4155_4449_54L;
    private static final int VERIFY_BATCH_SIZE = 500;

    private final AuditEventRepository repository;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AuditService(AuditEventRepository repository, JdbcTemplate jdbc, Clock clock) {
        this.repository = repository;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Records an event in the caller's transaction, so the audit row commits or rolls
     * back together with the change it describes.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(AuditEntry entry) {
        append(entry);
    }

    /**
     * Records an event in its own transaction. Use this for failures, where the caller's
     * transaction rolls back but the attempt must still be on record.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependently(AuditEntry entry) {
        append(entry);
    }

    @Transactional(readOnly = true)
    public ChainVerification verifyChain() {
        String expectedPrev = AuditHashChain.GENESIS_HASH;
        long lastId = 0;
        long checked = 0;
        Slice<AuditEvent> batch;
        do {
            batch = repository.findByIdGreaterThanOrderByIdAsc(lastId, PageRequest.of(0, VERIFY_BATCH_SIZE));
            for (AuditEvent event : batch) {
                boolean linked = event.getPrevHash().equals(expectedPrev);
                boolean intact = event.getHash().equals(AuditHashChain.hashOf(event));
                if (!linked || !intact) {
                    return ChainVerification.broken(checked, event.getId());
                }
                expectedPrev = event.getHash();
                lastId = event.getId();
                checked++;
            }
        } while (batch.hasNext());
        return ChainVerification.valid(checked);
    }

    private void append(AuditEntry entry) {
        // Serialize appends so two concurrent writers cannot both link to the same previous row.
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {
        }, CHAIN_LOCK_KEY);

        String prevHash = repository.findTopByOrderByIdDesc()
                .map(AuditEvent::getHash)
                .orElse(AuditHashChain.GENESIS_HASH);

        // Postgres stores microseconds; truncate first so the hash survives a round trip.
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        repository.save(new AuditEvent(now, truncate(entry), currentClientIp(), prevHash));
    }

    private static AuditEntry truncate(AuditEntry entry) {
        String details = entry.details();
        return details != null && details.length() > 500 ? entry.withDetails(details.substring(0, 500)) : entry;
    }

    private static String currentClientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return request.getRemoteAddr();
        }
        return null;
    }

    public record ChainVerification(boolean valid, long eventsChecked, Long firstBrokenEventId) {

        static ChainVerification valid(long checked) {
            return new ChainVerification(true, checked, null);
        }

        static ChainVerification broken(long checkedBeforeBreak, long brokenId) {
            return new ChainVerification(false, checkedBeforeBreak, brokenId);
        }
    }
}
