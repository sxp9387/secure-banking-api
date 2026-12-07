package dev.sumitpaudel.bank.transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/** A completed transfer. Rows are immutable; corrections would be new reversing transfers. */
@Entity
@Immutable
@Table(name = "transfers")
public class Transfer {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID fromAccountId;

    @Column(nullable = false)
    private UUID toAccountId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    private String memo;

    @Column(nullable = false)
    private UUID initiatedBy;

    @Column(nullable = false)
    private String idempotencyKey;

    @Column(nullable = false)
    private Instant createdAt;

    protected Transfer() {
    }

    Transfer(UUID fromAccountId, UUID toAccountId, BigDecimal amount, String currency, String memo,
            UUID initiatedBy, String idempotencyKey, Instant now) {
        this.id = UUID.randomUUID();
        this.fromAccountId = fromAccountId;
        this.toAccountId = toAccountId;
        this.amount = amount;
        this.currency = currency;
        this.memo = memo;
        this.initiatedBy = initiatedBy;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
    }

    /** True if a retry with this key describes the same transfer as the original request. */
    boolean matches(UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
        return this.fromAccountId.equals(fromAccountId)
                && this.toAccountId.equals(toAccountId)
                && this.amount.compareTo(amount) == 0;
    }

    public UUID getId() {
        return id;
    }

    public UUID getFromAccountId() {
        return fromAccountId;
    }

    public UUID getToAccountId() {
        return toAccountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getMemo() {
        return memo;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
