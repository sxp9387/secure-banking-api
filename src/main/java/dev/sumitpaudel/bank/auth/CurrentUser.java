package dev.sumitpaudel.bank.auth;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;

/** The authenticated caller, taken from a validated access token. */
public record CurrentUser(UUID id, String email) {

    public static CurrentUser from(Jwt jwt) {
        return new CurrentUser(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("email"));
    }
}
