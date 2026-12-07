package dev.sumitpaudel.bank.account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/** A teller-style cash deposit posted by an administrator. */
@Entity
@Immutable
@Table(name = "deposits")
class Deposit {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID accountId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private UUID postedBy;

    @Column(nullable = false)
    private Instant createdAt;

    protected Deposit() {
    }

    Deposit(UUID accountId, BigDecimal amount, UUID postedBy, Instant now) {
        this.id = UUID.randomUUID();
        this.accountId = accountId;
        this.amount = amount;
        this.postedBy = postedBy;
        this.createdAt = now;
    }
}
