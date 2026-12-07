package dev.sumitpaudel.bank.transfer;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import dev.sumitpaudel.bank.account.Account;
import dev.sumitpaudel.bank.account.AccountRepository;
import dev.sumitpaudel.bank.audit.AuditAction;
import dev.sumitpaudel.bank.audit.AuditEntry;
import dev.sumitpaudel.bank.audit.AuditService;
import dev.sumitpaudel.bank.auth.CurrentUser;
import dev.sumitpaudel.bank.crypto.BlindIndex;
import dev.sumitpaudel.bank.transfer.TransferDtos.TransferRequest;
import dev.sumitpaudel.bank.web.ApiException;

/** The transactional core of a transfer. {@link TransferService} wraps it to audit rejections. */
@Component
class TransferExecutor {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final BlindIndex blindIndex;
    private final AuditService audit;
    private final Clock clock;

    TransferExecutor(AccountRepository accounts, TransferRepository transfers, BlindIndex blindIndex,
            AuditService audit, Clock clock) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.blindIndex = blindIndex;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public TransferResult execute(CurrentUser user, String idempotencyKey, TransferRequest request) {
        // Resolve ids only. Loading the entities now would cache their state in the
        // persistence context, and the later SELECT ... FOR UPDATE would return that stale copy.
        UUID sourceId = request.fromAccountId();
        if (!accounts.existsByIdAndOwnerId(sourceId, user.id())) {
            throw ApiException.notFound("Source account");
        }
        UUID destinationId = accounts.findIdByAccountNumberIndex(blindIndex.of(request.toAccountNumber()))
                .orElseThrow(() -> ApiException.notFound("Destination account"));

        Optional<Transfer> previous = transfers.findByInitiatedByAndIdempotencyKey(user.id(), idempotencyKey);
        if (previous.isPresent()) {
            return replay(previous.get(), sourceId, destinationId, request);
        }
        if (sourceId.equals(destinationId)) {
            throw ApiException.unprocessable("same_account", "Cannot transfer to the same account");
        }

        // Lock both rows in a fixed (id) order so two opposite transfers cannot deadlock.
        boolean sourceFirst = sourceId.compareTo(destinationId) < 0;
        Account first = lock(sourceFirst ? sourceId : destinationId);
        Account second = lock(sourceFirst ? destinationId : sourceId);
        Account source = sourceFirst ? first : second;
        Account destination = sourceFirst ? second : first;

        if (!source.getCurrency().equals(destination.getCurrency())) {
            throw ApiException.unprocessable("currency_mismatch", "Accounts use different currencies");
        }
        source.debit(request.amount());
        destination.credit(request.amount());

        Transfer transfer = transfers.saveAndFlush(new Transfer(sourceId, destinationId, request.amount(),
                source.getCurrency(), blankToNull(request.memo()), user.id(), idempotencyKey, Instant.now(clock)));

        audit.record(AuditEntry.success(user.id(), user.email(), AuditAction.TRANSFER_COMPLETED, "transfer",
                transfer.getId()).withDetails("amount=" + request.amount().toPlainString()));
        return new TransferResult(transfer, false);
    }

    private TransferResult replay(Transfer previous, UUID sourceId, UUID destinationId, TransferRequest request) {
        if (!previous.matches(sourceId, destinationId, request.amount())) {
            throw ApiException.conflict("idempotency_key_reused",
                    "This Idempotency-Key was already used for a different transfer");
        }
        return new TransferResult(previous, true);
    }

    private Account lock(UUID id) {
        return accounts.findByIdForUpdate(id).orElseThrow(() -> ApiException.notFound("Account"));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    record TransferResult(Transfer transfer, boolean replayed) {
    }
}
