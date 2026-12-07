package dev.sumitpaudel.bank.audit;

import java.util.UUID;

/** What happened, before the service stamps it with time, client IP and chain hashes. */
public record AuditEntry(
        UUID actorId,
        String actorEmail,
        AuditAction action,
        String targetType,
        String targetId,
        AuditOutcome outcome,
        String details) {

    public static AuditEntry success(UUID actorId, String actorEmail, AuditAction action, String targetType,
            Object targetId) {
        return new AuditEntry(actorId, actorEmail, action, targetType, stringOrNull(targetId), AuditOutcome.SUCCESS,
                null);
    }

    public static AuditEntry failure(UUID actorId, String actorEmail, AuditAction action, String targetType,
            Object targetId, String details) {
        return new AuditEntry(actorId, actorEmail, action, targetType, stringOrNull(targetId), AuditOutcome.FAILURE,
                details);
    }

    public AuditEntry withDetails(String newDetails) {
        return new AuditEntry(actorId, actorEmail, action, targetType, targetId, outcome, newDetails);
    }

    private static String stringOrNull(Object value) {
        return value == null ? null : value.toString();
    }
}
