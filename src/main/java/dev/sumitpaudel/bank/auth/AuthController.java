package dev.sumitpaudel.bank.auth;

import java.net.URI;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.sumitpaudel.bank.auth.AuthDtos.LoginRequest;
import dev.sumitpaudel.bank.auth.AuthDtos.RefreshRequest;
import dev.sumitpaudel.bank.auth.AuthDtos.RegisterRequest;
import dev.sumitpaudel.bank.auth.AuthDtos.TokenResponse;
import dev.sumitpaudel.bank.auth.AuthDtos.UserResponse;
import dev.sumitpaudel.bank.user.User;
import dev.sumitpaudel.bank.user.UserRepository;
import dev.sumitpaudel.bank.web.ApiException;

@RestController
@RequestMapping("/api")
class AuthController {

    private final AuthService authService;
    private final UserRepository users;

    AuthController(AuthService authService, UserRepository users) {
        this.authService = authService;
        this.users = users;
    }

    @PostMapping("/auth/register")
    ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        User user = authService.register(request);
        return ResponseEntity.created(URI.create("/api/me")).body(toResponse(user));
    }

    @PostMapping("/auth/login")
    TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/auth/refresh")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        User user = users.findById(CurrentUser.from(jwt).id()).orElseThrow(() -> ApiException.notFound("User"));
        return toResponse(user);
    }

    private static UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getMaskedTaxId(),
                user.getRole().name());
    }
}
