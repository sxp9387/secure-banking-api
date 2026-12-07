package dev.sumitpaudel.bank.transfer;

import java.net.URI;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.sumitpaudel.bank.auth.CurrentUser;
import dev.sumitpaudel.bank.transfer.TransferDtos.StatementLine;
import dev.sumitpaudel.bank.transfer.TransferDtos.TransferRequest;
import dev.sumitpaudel.bank.transfer.TransferDtos.TransferResponse;
import dev.sumitpaudel.bank.transfer.TransferExecutor.TransferResult;

@RestController
class TransferController {

    private final TransferService transferService;

    TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    /**
     * Clients must send a unique Idempotency-Key per transfer. A network retry with the same
     * key returns the original result (200) instead of moving the money twice.
     */
    @PostMapping("/api/transfers")
    ResponseEntity<TransferResponse> create(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "^[A-Za-z0-9_-]{8,64}$",
                    message = "must be 8-64 letters, digits, '-' or '_'") String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        TransferResult result = transferService.transfer(CurrentUser.from(jwt), idempotencyKey, request);
        TransferResponse body = TransferResponse.of(result.transfer());
        if (result.replayed()) {
            return ResponseEntity.status(HttpStatus.OK).body(body);
        }
        return ResponseEntity.created(URI.create("/api/transfers/" + body.id())).body(body);
    }

    @GetMapping("/api/accounts/{accountId}/transfers")
    Page<StatementLine> statement(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return transferService.statement(CurrentUser.from(jwt), accountId, PageRequest.of(page, size));
    }
}
