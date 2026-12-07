package dev.sumitpaudel.bank;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

/**
 * Boots the full application against a real Postgres in Docker (Testcontainers) and
 * drives it over HTTP with MockMvc, so tests exercise the real security filter chain,
 * Flyway migrations, database triggers and constraints.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTestSupport {

    protected static final String PASSWORD = "correct-horse-battery-staple";
    protected static final String ADMIN_EMAIL = "admin@bank.test";
    protected static final String ADMIN_PASSWORD = "admin-password-for-tests-only";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    protected static String uniqueEmail() {
        return "user" + SEQUENCE.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 8) + "@bank.test";
    }

    protected ResultActions registerRaw(String email, String password, String taxId) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s","fullName":"Test User","taxId":"%s"}
                """.formatted(email, password, taxId)));
    }

    protected ResultActions loginRaw(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s"}
                """.formatted(email, password)));
    }

    /** Registers a new customer and returns their access token. */
    protected Session newCustomer() throws Exception {
        String email = uniqueEmail();
        registerRaw(email, PASSWORD, "123-45-6789").andExpect(status().isCreated());
        return login(email, PASSWORD);
    }

    protected Session login(String email, String password) throws Exception {
        MvcResult result = loginRaw(email, password).andExpect(status().isOk()).andReturn();
        String body = result.getResponse().getContentAsString();
        return new Session(email, JsonPath.read(body, "$.accessToken"), JsonPath.read(body, "$.refreshToken"));
    }

    protected Session admin() throws Exception {
        return login(ADMIN_EMAIL, ADMIN_PASSWORD);
    }

    protected OpenedAccount openAccount(Session session) throws Exception {
        MvcResult result = mvc.perform(authed(post("/api/accounts"), session)
                .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"CHECKING\"}"))
                .andExpect(status().isCreated()).andReturn();
        String body = result.getResponse().getContentAsString();
        return new OpenedAccount(UUID.fromString(JsonPath.read(body, "$.id")), JsonPath.read(body, "$.accountNumber"));
    }

    protected void deposit(UUID accountId, String amount) throws Exception {
        mvc.perform(authed(post("/api/admin/accounts/" + accountId + "/deposits"), admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + "}"))
                .andExpect(status().isOk());
    }

    protected BigDecimal balanceOf(Session owner, UUID accountId) throws Exception {
        String body = mvc.perform(authed(get("/api/accounts/" + accountId), owner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new BigDecimal(JsonPath.read(body, "$.balance").toString());
    }

    protected ResultActions transfer(Session session, String idempotencyKey, UUID from, String toNumber,
            String amount) throws Exception {
        return mvc.perform(authed(post("/api/transfers"), session)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"fromAccountId":"%s","toAccountNumber":"%s","amount":%s,"memo":"rent"}
                        """.formatted(from, toNumber, amount)));
    }

    protected long auditCount(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = ?", Long.class, action);
    }

    protected static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder request, Session session) {
        return request.header("Authorization", "Bearer " + session.accessToken());
    }

    protected static String newIdempotencyKey() {
        return "key-" + UUID.randomUUID();
    }

    protected record Session(String email, String accessToken, String refreshToken) {
    }

    protected record OpenedAccount(UUID id, String number) {
    }
}
