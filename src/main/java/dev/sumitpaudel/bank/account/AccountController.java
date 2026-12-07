package dev.sumitpaudel.bank.account;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.sumitpaudel.bank.account.AccountDtos.AccountResponse;
import dev.sumitpaudel.bank.account.AccountDtos.OpenAccountRequest;
import dev.sumitpaudel.bank.auth.CurrentUser;

@RestController
@RequestMapping("/api/accounts")
class AccountController {

    private final AccountService accountService;

    AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping
    List<AccountResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return accountService.listOwn(CurrentUser.from(jwt)).stream().map(AccountResponse::of).toList();
    }

    @PostMapping
    ResponseEntity<AccountResponse> open(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody OpenAccountRequest request) {
        Account account = accountService.open(CurrentUser.from(jwt), request.type());
        return ResponseEntity.created(URI.create("/api/accounts/" + account.getId()))
                .body(AccountResponse.of(account));
    }

    @GetMapping("/{accountId}")
    AccountResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
        return AccountResponse.of(accountService.getOwned(CurrentUser.from(jwt), accountId));
    }
}
