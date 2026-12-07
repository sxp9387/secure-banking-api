package dev.sumitpaudel.bank.account;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.sumitpaudel.bank.audit.AuditAction;
import dev.sumitpaudel.bank.audit.AuditEntry;
import dev.sumitpaudel.bank.audit.AuditService;
import dev.sumitpaudel.bank.auth.CurrentUser;
import dev.sumitpaudel.bank.crypto.BlindIndex;
import dev.sumitpaudel.bank.web.ApiException;

@Service
public class AccountService {

    private static final int MAX_ACCOUNTS_PER_CUSTOMER = 5;

    private final AccountRepository accounts;
    private final DepositRepository deposits;
    private final BlindIndex blindIndex;
    private final AuditService audit;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    AccountService(AccountRepository accounts, DepositRepository deposits, BlindIndex blindIndex, AuditService audit,
            Clock clock) {
        this.accounts = accounts;
        this.deposits = deposits;
        this.blindIndex = blindIndex;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public Account open(CurrentUser user, AccountType type) {
        if (accounts.findByOwnerIdOrderByCreatedAt(user.id()).size() >= MAX_ACCOUNTS_PER_CUSTOMER) {
            throw ApiException.unprocessable("account_limit", "A customer can hold at most "
                    + MAX_ACCOUNTS_PER_CUSTOMER + " accounts");
        }
        String number = uniqueAccountNumber();
        Account account = accounts.save(new Account(user.id(), number, blindIndex.of(number), type,
                Instant.now(clock)));
        audit.record(AuditEntry.success(user.id(), user.email(), AuditAction.ACCOUNT_OPENED, "account",
                account.getId()));
        return account;
    }

    @Transactional(readOnly = true)
    public List<Account> listOwn(CurrentUser user) {
        return accounts.findByOwnerIdOrderByCreatedAt(user.id());
    }

    /**
     * Another customer's account returns 404, not 403, so callers cannot probe which
     * account ids exist (an IDOR defense).
     */
    @Transactional(readOnly = true)
    public Account getOwned(CurrentUser user, UUID accountId) {
        return accounts.findById(accountId)
                .filter(account -> account.isOwnedBy(user.id()))
                .orElseThrow(() -> ApiException.notFound("Account"));
    }

    @Transactional(readOnly = true)
    public Page<Account> listAll(Pageable pageable) {
        return accounts.findAll(pageable);
    }

    @Transactional
    public Account deposit(CurrentUser admin, UUID accountId, BigDecimal amount) {
        Account account = accounts.findByIdForUpdate(accountId).orElseThrow(() -> ApiException.notFound("Account"));
        account.credit(amount);
        deposits.save(new Deposit(accountId, amount, admin.id(), Instant.now(clock)));
        audit.record(AuditEntry.success(admin.id(), admin.email(), AuditAction.DEPOSIT_POSTED, "account", accountId)
                .withDetails("amount=" + amount.toPlainString()));
        return account;
    }

    @Transactional
    public Account setFrozen(CurrentUser admin, UUID accountId, boolean frozen) {
        Account account = accounts.findByIdForUpdate(accountId).orElseThrow(() -> ApiException.notFound("Account"));
        if (frozen) {
            account.freeze();
        } else {
            account.unfreeze();
        }
        AuditAction action = frozen ? AuditAction.ACCOUNT_FROZEN : AuditAction.ACCOUNT_UNFROZEN;
        audit.record(AuditEntry.success(admin.id(), admin.email(), action, "account", accountId));
        return account;
    }

    private String uniqueAccountNumber() {
        while (true) {
            String candidate = String.format("%012d", Math.floorMod(random.nextLong(), 1_000_000_000_000L));
            if (!accounts.existsByAccountNumberIndex(blindIndex.of(candidate))) {
                return candidate;
            }
        }
    }
}
