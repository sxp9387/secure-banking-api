package dev.sumitpaudel.bank.transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class TransferDtos {

    private TransferDtos() {
    }

    public record TransferRequest(
            @NotNull UUID fromAccountId,
            @NotBlank @Pattern(regexp = "^\\d{12}$", message = "must be a 12-digit account number") String toAccountNumber,
            @NotNull @DecimalMin("0.01") @DecimalMax("25000.00") @Digits(integer = 5, fraction = 2) BigDecimal amount,
            @Size(max = 140) @Pattern(regexp = "^[\\p{L}\\p{N} .,'#:/()-]*$",
                    message = "contains unsupported characters") String memo) {
    }

    public enum Direction {
        DEBIT,
        CREDIT
    }

    public enum EntryType {
        TRANSFER,
        DEPOSIT
    }

    public record TransferResponse(UUID id, UUID fromAccountId, UUID toAccountId, BigDecimal amount,
            String currency, String memo, Instant createdAt) {

        static TransferResponse of(Transfer transfer) {
            return new TransferResponse(transfer.getId(), transfer.getFromAccountId(), transfer.getToAccountId(),
                    transfer.getAmount(), transfer.getCurrency(), transfer.getMemo(), transfer.getCreatedAt());
        }
    }

    /** A transfer or deposit as it appears on one account's statement. */
    public record StatementLine(UUID id, EntryType type, Direction direction, BigDecimal amount, String currency, String memo,
            Instant createdAt) {
    }
}
