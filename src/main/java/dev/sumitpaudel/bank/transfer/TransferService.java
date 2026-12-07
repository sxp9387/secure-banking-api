package dev.sumitpaudel.bank.transfer;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.sumitpaudel.bank.account.Account;
import dev.sumitpaudel.bank.account.AccountService;
import dev.sumitpaudel.bank.audit.AuditAction;
import dev.sumitpaudel.bank.audit.AuditEntry;
import dev.sumitpaudel.bank.audit.AuditService;
import dev.sumitpaudel.bank.auth.CurrentUser;
import dev.sumitpaudel.bank.transfer.TransferDtos.Direction;
import dev.sumitpaudel.bank.transfer.TransferDtos.StatementLine;
import dev.sumitpaudel.bank.transfer.TransferDtos.TransferRequest;
import dev.sumitpaudel.bank.transfer.TransferExecutor.TransferResult;
import dev.sumitpaudel.bank.web.ApiException;

@Service
public class TransferService {

    private final TransferExecutor executor;
    private final TransferRepository transfers;
    private final AccountService accountService;
    private final AuditService audit;

    TransferService(TransferExecutor executor, TransferRepository transfers, AccountService accountService,
            AuditService audit) {
        this.executor = executor;
        this.transfers = transfers;
        this.accountService = accountService;
        this.audit = audit;
    }

    /**
     * Not transactional itself: if the transfer is rejected, its transaction has already
     * rolled back by the time we record the rejection in a separate one.
     */
    TransferResult transfer(CurrentUser user, String idempotencyKey, TransferRequest request) {
        try {
            return executor.execute(user, idempotencyKey, request);
        } catch (ApiException rejection) {
            audit.recordIndependently(AuditEntry.failure(user.id(), user.email(), AuditAction.TRANSFER_REJECTED,
                    "account", request.fromAccountId(), rejection.getCode()));
            throw rejection;
        }
    }

    @Transactional(readOnly = true)
    public Page<StatementLine> statement(CurrentUser user, UUID accountId, Pageable pageable) {
        Account account = accountService.getOwned(user, accountId);
        return transfers.findByAccount(account.getId(), pageable).map(transfer -> new StatementLine(
                transfer.getId(),
                transfer.getFromAccountId().equals(account.getId()) ? Direction.DEBIT : Direction.CREDIT,
                transfer.getAmount(),
                transfer.getCurrency(),
                transfer.getMemo(),
                transfer.getCreatedAt()));
    }
}
