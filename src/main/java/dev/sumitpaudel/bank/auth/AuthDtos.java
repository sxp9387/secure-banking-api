package dev.sumitpaudel.bank.auth;

import java.util.UUID;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    /**
     * Length is the password rule that matters most (NIST SP 800-63B); composition rules
     * mostly push people toward predictable patterns, so there are none here.
     */
    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12, max = 128) String password,
            @NotBlank @Size(max = 100) @Pattern(regexp = "^[\\p{L} .'-]+$",
                    message = "may only contain letters, spaces, periods, apostrophes and hyphens") String fullName,
            @NotBlank @Pattern(regexp = "^\\d{3}-?\\d{2}-?\\d{4}$", message = "must be a 9-digit SSN") String taxId) {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password) {
    }

    public record RefreshRequest(@NotBlank @Size(max = 64) String refreshToken) {
    }

    public record TokenResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) {
    }

    public record UserResponse(UUID id, String email, String fullName, String taxId, String role) {
    }
}
