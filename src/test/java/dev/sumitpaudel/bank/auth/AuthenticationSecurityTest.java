package dev.sumitpaudel.bank.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import dev.sumitpaudel.bank.IntegrationTestSupport;

class AuthenticationSecurityTest extends IntegrationTestSupport {

    @Test
    void registrationNeverReturnsThePasswordAndMasksTheTaxId() throws Exception {
        registerRaw(uniqueEmail(), PASSWORD, "123-45-6789")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.taxId").value("***-**-6789"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void passwordsAreStoredAsBcryptHashes() throws Exception {
        String email = uniqueEmail();
        registerRaw(email, PASSWORD, "123-45-6789").andExpect(status().isCreated());

        String stored = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
        assertThat(stored).startsWith("$2a$12$").doesNotContain(PASSWORD);
    }

    @Test
    void taxIdIsEncryptedAtRest() throws Exception {
        String email = uniqueEmail();
        registerRaw(email, PASSWORD, "987-65-4321").andExpect(status().isCreated());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT tax_id_encrypted, tax_id_last4 FROM users WHERE email = ?", email);
        assertThat((String) row.get("tax_id_encrypted")).startsWith("v1:").doesNotContain("987654321");
        assertThat(row.get("tax_id_last4")).isEqualTo("4321");
    }

    @Test
    void rejectsWeakOrMalformedRegistrations() throws Exception {
        registerRaw(uniqueEmail(), "short", "123-45-6789")
                .andExpect(status().isBadRequest());
        registerRaw("not-an-email", PASSWORD, "123-45-6789")
                .andExpect(status().isBadRequest());
        registerRaw(uniqueEmail(), PASSWORD, "12-345-678")
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsDuplicateEmailsCaseInsensitively() throws Exception {
        String email = uniqueEmail();
        registerRaw(email, PASSWORD, "123-45-6789").andExpect(status().isCreated());
        registerRaw(email.toUpperCase(), PASSWORD, "123-45-6789")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("email_taken"));
    }

    @Test
    void loginFailuresGiveTheSameAnswerForUnknownEmailsAndWrongPasswords() throws Exception {
        String email = uniqueEmail();
        registerRaw(email, PASSWORD, "123-45-6789").andExpect(status().isCreated());

        String wrongPassword = loginRaw(email, "wrong-password-123").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknownUser = loginRaw(uniqueEmail(), "wrong-password-123").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(wrongPassword).isEqualTo(unknownUser);
    }

    @Test
    void locksTheAccountAfterFiveFailedAttempts() throws Exception {
        String email = uniqueEmail();
        registerRaw(email, PASSWORD, "123-45-6789").andExpect(status().isCreated());

        for (int i = 0; i < 5; i++) {
            loginRaw(email, "wrong-password-123").andExpect(status().isUnauthorized());
        }

        // Even the correct password is refused while locked.
        loginRaw(email, PASSWORD).andExpect(status().isUnauthorized());
        Long lockouts = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE action = 'ACCOUNT_LOCKED_OUT' AND actor_email = ?",
                Long.class, email);
        assertThat(lockouts).isEqualTo(1);
    }

    @Test
    void refreshTokensRotateAndReuseRevokesEverySession() throws Exception {
        Session session = newCustomer();

        String rotated = mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + session.refreshToken() + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String newRefreshToken = com.jayway.jsonpath.JsonPath.read(rotated, "$.refreshToken");
        assertThat(newRefreshToken).isNotEqualTo(session.refreshToken());

        // Replaying the old token looks like theft, so it fails...
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + session.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());

        // ...and the legitimate new token is revoked too, forcing a fresh login.
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + newRefreshToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        Session session = newCustomer();
        String body = "{\"refreshToken\":\"" + session.refreshToken() + "\"}";

        mvc.perform(post("/api/auth/logout").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokensAreStoredOnlyAsHashes() throws Exception {
        Session session = newCustomer();
        Long plaintextMatches = jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE token_hash = ?", Long.class, session.refreshToken());
        assertThat(plaintextMatches).isZero();
    }

    @Test
    void meReturnsTheCallersProfile() throws Exception {
        Session session = newCustomer();
        mvc.perform(authed(get("/api/me"), session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(session.email()));
    }
}
