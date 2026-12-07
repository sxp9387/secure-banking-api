package dev.sumitpaudel.bank.account;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.sumitpaudel.bank.account.AccountDtos.AdminAccountResponse;
import dev.sumitpaudel.bank.account.AccountDtos.DepositRequest;
import dev.sumitpaudel.bank.audit.AuditEvent;
import dev.sumitpaudel.bank.audit.AuditEventRepository;
import dev.sumitpaudel.bank.audit.AuditService;
import dev.sumitpaudel.bank.audit.AuditService.ChainVerification;
import dev.sumitpaudel.bank.auth.CurrentUser;

/** Back-office endpoints. SecurityConfig restricts /api/admin/** to the ADMIN role. */
@RestController
@RequestMapping("/api/admin")
class AdminController {

    private final AccountService accountService;
    private final AuditEventRepository auditEvents;
    private final AuditService auditService;

    AdminController(AccountService accountService, AuditEventRepository auditEvents, AuditService auditService) {
        this.accountService = accountService;
        this.auditEvents = auditEvents;
        this.auditService = auditService;
    }

    @GetMapping("/accounts")
    Page<AdminAccountResponse> accounts(@RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return accountService.listAll(PageRequest.of(page, size, Sort.by("createdAt")))
                .map(AdminAccountResponse::of);
    }

    @PostMapping("/accounts/{accountId}/deposits")
    AdminAccountResponse deposit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId,
            @Valid @RequestBody DepositRequest request) {
        return AdminAccountResponse.of(accountService.deposit(CurrentUser.from(jwt), accountId, request.amount()));
    }

    @PostMapping("/accounts/{accountId}/freeze")
    AdminAccountResponse freeze(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
        return AdminAccountResponse.of(accountService.setFrozen(CurrentUser.from(jwt), accountId, true));
    }

    @PostMapping("/accounts/{accountId}/unfreeze")
    AdminAccountResponse unfreeze(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
        return AdminAccountResponse.of(accountService.setFrozen(CurrentUser.from(jwt), accountId, false));
    }

    @GetMapping("/audit")
    Page<AuditEvent> audit(@RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return auditEvents.findAllByOrderByIdDesc(PageRequest.of(page, size));
    }

    @GetMapping("/audit/verify")
    ChainVerification verifyAudit() {
        return auditService.verifyChain();
    }
}
