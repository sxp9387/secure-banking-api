package dev.sumitpaudel.bank.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import dev.sumitpaudel.bank.IntegrationTestSupport;

class AccessControlTest extends IntegrationTestSupport {

    @Autowired
    private JwtEncoder realEncoder;

    @Test
    void protectedEndpointsRequireAToken() throws Exception {
        mvc.perform(get("/api/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
    }

    @Test
    void rejectsATokenWithATamperedPayload() throws Exception {
        Session customer = newCustomer();
        String[] parts = customer.accessToken().split("\\.");
        String forgedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                new String(Base64.getUrlDecoder().decode(parts[1])).replace("CUSTOMER", "ADMIN").getBytes());
        String tampered = parts[0] + "." + forgedPayload + "." + parts[2];

        mvc.perform(get("/api/admin/accounts").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsATokenSignedWithAnotherKey() throws Exception {
        byte[] attackerKey = new byte[32];
        JwtEncoder attacker = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(attackerKey, "HmacSHA256")));
        String forged = encode(attacker, Instant.now().plusSeconds(600), "secure-banking-api", "ADMIN");

        mvc.perform(get("/api/admin/accounts").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsExpiredTokensAndForeignIssuers() throws Exception {
        String expired = encode(realEncoder, Instant.now().minusSeconds(3600), "secure-banking-api", "CUSTOMER");
        String wrongIssuer = encode(realEncoder, Instant.now().plusSeconds(600), "someone-else", "CUSTOMER");

        mvc.perform(get("/api/accounts").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/accounts").header("Authorization", "Bearer " + wrongIssuer))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsUnsignedAlgNoneTokens() throws Exception {
        String header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes());
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(("{\"sub\":\"" + UUID.randomUUID()
                + "\",\"roles\":[\"ADMIN\"],\"iss\":\"secure-banking-api\",\"exp\":9999999999}").getBytes());

        mvc.perform(get("/api/admin/accounts").header("Authorization", "Bearer " + header + "." + payload + "."))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void customersCannotReachAdminEndpointsAndTheAttemptIsAudited() throws Exception {
        Session customer = newCustomer();
        long before = auditCount("ACCESS_DENIED");

        mvc.perform(authed(get("/api/admin/audit"), customer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));

        assertThat(auditCount("ACCESS_DENIED")).isEqualTo(before + 1);
    }

    @Test
    void customersCannotSeeOrSpendFromSomeoneElsesAccount() throws Exception {
        Session alice = newCustomer();
        Session mallory = newCustomer();
        OpenedAccount aliceAccount = openAccount(alice);
        OpenedAccount malloryAccount = openAccount(mallory);
        deposit(aliceAccount.id(), "500.00");

        // 404 rather than 403, so Mallory cannot even confirm the account exists.
        mvc.perform(authed(get("/api/accounts/" + aliceAccount.id()), mallory))
                .andExpect(status().isNotFound());
        mvc.perform(authed(get("/api/accounts/" + aliceAccount.id() + "/transfers"), mallory))
                .andExpect(status().isNotFound());
        transfer(mallory, newIdempotencyKey(), aliceAccount.id(), malloryAccount.number(), "100.00")
                .andExpect(status().isNotFound());

        assertThat(balanceOf(alice, aliceAccount.id())).isEqualByComparingTo("500.00");
    }

    @Test
    void adminsCanUseBackOfficeEndpoints() throws Exception {
        mvc.perform(authed(get("/api/admin/accounts"), admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void adminViewMasksAccountNumbers() throws Exception {
        Session customer = newCustomer();
        OpenedAccount account = openAccount(customer);

        String body = mvc.perform(authed(get("/api/admin/accounts?size=100"), admin()))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(account.number()).contains("********" + account.number().substring(8));
    }

    @Test
    void unknownRoutesAreDeniedByDefault() throws Exception {
        Session customer = newCustomer();
        mvc.perform(authed(get("/internal/debug"), customer)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void sendsDefensiveSecurityHeaders() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json").content("{}"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void errorResponsesDoNotLeakInternals() throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType("application/json").content("{not json"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Exception").doesNotContain("at dev.").doesNotContain("jackson");
    }

    private static String encode(JwtEncoder encoder, Instant expiresAt, String issuer, String role) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(UUID.randomUUID().toString())
                .issuedAt(expiresAt.minusSeconds(900))
                .expiresAt(expiresAt)
                .claim("email", "forged@bank.test")
                .claim("roles", List.of(role))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
