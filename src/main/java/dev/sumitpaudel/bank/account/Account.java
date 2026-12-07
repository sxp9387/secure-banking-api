package dev.sumitpaudel.bank.account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import dev.sumitpaudel.bank.crypto.EncryptedStringConverter;
import dev.sumitpaudel.bank.web.ApiException;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID ownerId;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "account_number_encrypted", nullable = false)
    private String accountNumber;

    @Column(name = "account_number_index", nullable = false, unique = true)
    private String accountNumberIndex;

    @Column(name = "account_number_last4", nullable = false)
    private String accountNumberLast4;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountType type;

    @Column(nullable = false)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status;

    @Version
    private long version;

    @Column(nullable = false)
    private Instant createdAt;

    protected Account() {
    }

    Account(UUID ownerId, String accountNumber, String accountNumberIndex, AccountType type, Instant now) {
        this.id = UUID.randomUUID();
        this.ownerId = ownerId;
        this.accountNumber = accountNumber;
        this.accountNumberIndex = accountNumberIndex;
        this.accountNumberLast4 = accountNumber.substring(accountNumber.length() - 4);
        this.type = type;
        this.currency = "USD";
        this.balance = BigDecimal.ZERO.setScale(2);
        this.status = AccountStatus.ACTIVE;
        this.createdAt = now;
    }

    public void debit(BigDecimal amount) {
        requireActive();
        if (balance.compareTo(amount) < 0) {
            throw ApiException.unprocessable("insufficient_funds", "Insufficient funds");
        }
        balance = balance.subtract(amount);
    }

    public void credit(BigDecimal amount) {
        requireActive();
        balance = balance.add(amount);
    }

    void freeze() {
        status = AccountStatus.FROZEN;
    }

    void unfreeze() {
        status = AccountStatus.ACTIVE;
    }

    private void requireActive() {
        if (status != AccountStatus.ACTIVE) {
            throw ApiException.unprocessable("account_frozen", "Account is frozen");
        }
    }

    public boolean isOwnedBy(UUID userId) {
        return ownerId.equals(userId);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getMaskedAccountNumber() {
        return "********" + accountNumberLast4;
    }

    public AccountType getType() {
        return type;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
