package dev.sumitpaudel.bank.security;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import dev.sumitpaudel.bank.IntegrationTestSupport;

@TestPropertySource(properties = {
        "bank.rate-limit.auth.capacity=3",
        "bank.rate-limit.auth.window=1m"
})
class RateLimitIntegrationTest extends IntegrationTestSupport {

    @Test
    void throttlesRepeatedLoginAttemptsFromOneAddress() throws Exception {
        for (int i = 0; i < 3; i++) {
            loginRaw("victim@bank.test", "guess-number-" + i).andExpect(status().isUnauthorized());
        }

        loginRaw("victim@bank.test", "guess-number-4")
                .andExpect(status().isTooManyRequests())
                // 3 per minute refills one token every 20 s; slow BCrypt logins may already have refilled a little.
                .andExpect(header().string("Retry-After", matchesPattern("^(1?[0-9]|20)$")))
                .andExpect(jsonPath("$.code").value("rate_limited"));
    }
}
