package dev.sumitpaudel.bank.audit;

import java.util.Objects;

import dev.sumitpaudel.bank.crypto.Hashing;

/**
 * Each audit row stores the hash of the row before it. Changing, deleting or reordering
 * any row breaks every hash after it, so tampering is detectable even by someone who
 * bypasses the database trigger (for example, a DBA with owner rights).
 */
public final class AuditHashChain {

    public static final String GENESIS_HASH = "0".repeat(64);

    private AuditHashChain() {
    }

    public static String hashOf(AuditEvent event) {
        String canonical = String.join("|",
                event.getPrevHash(),
                event.getOccurredAt().toString(),
                Objects.toString(event.getActorId(), ""),
                Objects.toString(event.getActorEmail(), ""),
                event.getAction().name(),
                Objects.toString(event.getTargetType(), ""),
                Objects.toString(event.getTargetId(), ""),
                event.getOutcome().name(),
                Objects.toString(event.getClientIp(), ""),
                Objects.toString(event.getDetails(), ""));
        return Hashing.sha256Hex(canonical);
    }
}
