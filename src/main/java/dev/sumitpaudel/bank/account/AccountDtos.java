package dev.sumitpaudel.bank.account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

public final class AccountDtos {

    private AccountDtos() {
    }

    public record OpenAccountRequest(@NotNull AccountType type) {
    }

    public record DepositRequest(
            @NotNull @DecimalMin("0.01") @DecimalMax("50000.00") @Digits(integer = 5, fraction = 2) BigDecimal amount) {
    }

    /** What an owner sees: the full account number, since they need it to receive transfers. */
    public record AccountResponse(UUID id, String accountNumber, AccountType type, String currency, BigDecimal balance,
            AccountStatus status, Instant createdAt) {

        static AccountResponse of(Account account) {
            return new AccountResponse(account.getId(), account.getAccountNumber(), account.getType(),
                    account.getCurrency(), account.getBalance(), account.getStatus(), account.getCreatedAt());
        }
    }

    /** What an administrator sees: masked number, plus the owner for support work. */
    public record AdminAccountResponse(UUID id, UUID ownerId, String accountNumber, AccountType type,
            BigDecimal balance, AccountStatus status) {

        static AdminAccountResponse of(Account account) {
            return new AdminAccountResponse(account.getId(), account.getOwnerId(), account.getMaskedAccountNumber(),
                    account.getType(), account.getBalance(), account.getStatus());
        }
    }
}
