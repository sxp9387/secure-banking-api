package dev.sumitpaudel.bank.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

import dev.sumitpaudel.bank.IntegrationTestSupport;
import dev.sumitpaudel.bank.auth.CurrentUser;
import dev.sumitpaudel.bank.transfer.TransferDtos.TransferRequest;
import dev.sumitpaudel.bank.web.ApiException;

class TransferIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private TransferService transferService;

    @Test
    void movesMoneyBetweenCustomers() throws Exception {
        Session alice = newCustomer();
        Session bob = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(bob);
        deposit(from.id(), "1000.00");

        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "250.75")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(250.75));

        assertThat(balanceOf(alice, from.id())).isEqualByComparingTo("749.25");
        assertThat(balanceOf(bob, to.id())).isEqualByComparingTo("250.75");

        mvc.perform(authed(get("/api/accounts/" + to.id() + "/transfers"), bob))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"));
    }

    @Test
    void statementListsDepositsAndTransfersNewestFirst() throws Exception {
        Session alice = newCustomer();
        Session bob = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(bob);
        deposit(from.id(), "1000.00");
        deposit(to.id(), "5.00");
        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "250.75").andExpect(status().isCreated());

        mvc.perform(authed(get("/api/accounts/" + from.id() + "/transfers"), alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].type").value("TRANSFER"))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].amount").value(250.75))
                .andExpect(jsonPath("$.content[0].memo").value("rent"))
                .andExpect(jsonPath("$.content[1].type").value("DEPOSIT"))
                .andExpect(jsonPath("$.content[1].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[1].amount").value(1000.00))
                .andExpect(jsonPath("$.content[1].currency").value("USD"));

        // Bob sees his own deposit and the incoming transfer, but none of Alice's deposits.
        mvc.perform(authed(get("/api/accounts/" + to.id() + "/transfers"), bob))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].type").value("TRANSFER"))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[1].type").value("DEPOSIT"))
                .andExpect(jsonPath("$.content[1].amount").value(5.00));
    }

    @Test
    void statementPagesAcrossDepositsAndTransfers() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());
        deposit(from.id(), "100.00");
        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "10.00").andExpect(status().isCreated());
        deposit(from.id(), "20.00");

        String path = "/api/accounts/" + from.id() + "/transfers?size=2";
        mvc.perform(authed(get(path + "&page=0"), alice))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].amount").value(20.00))
                .andExpect(jsonPath("$.content[1].amount").value(10.00));
        mvc.perform(authed(get(path + "&page=1"), alice))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].amount").value(100.00));
    }

    @Test
    void rejectsOverdraftsWithoutChangingBalancesAndAuditsTheAttempt() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());
        deposit(from.id(), "100.00");
        long rejectedBefore = auditCount("TRANSFER_REJECTED");

        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "100.01")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("insufficient_funds"));

        assertThat(balanceOf(alice, from.id())).isEqualByComparingTo("100.00");
        assertThat(auditCount("TRANSFER_REJECTED")).isEqualTo(rejectedBefore + 1);
    }

    @Test
    void retryingWithTheSameIdempotencyKeyDoesNotChargeTwice() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());
        deposit(from.id(), "100.00");
        String key = newIdempotencyKey();

        String first = transfer(alice, key, from.id(), to.number(), "40.00")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String retry = transfer(alice, key, from.id(), to.number(), "40.00")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(retry, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        assertThat(balanceOf(alice, from.id())).isEqualByComparingTo("60.00");
    }

    @Test
    void reusingAnIdempotencyKeyForADifferentTransferIsAConflict() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());
        deposit(from.id(), "100.00");
        String key = newIdempotencyKey();

        transfer(alice, key, from.id(), to.number(), "10.00").andExpect(status().isCreated());
        transfer(alice, key, from.id(), to.number(), "99.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_key_reused"));
    }

    @Test
    void validatesTransferInput() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());

        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "-5.00").andExpect(status().isBadRequest());
        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "0").andExpect(status().isBadRequest());
        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "10.001").andExpect(status().isBadRequest());
        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "25000.01").andExpect(status().isBadRequest());
        transfer(alice, newIdempotencyKey(), from.id(), "12345", "10.00").andExpect(status().isBadRequest());
        transfer(alice, "short", from.id(), to.number(), "10.00").andExpect(status().isBadRequest());

        mvc.perform(authed(post("/api/transfers"), alice).contentType(MediaType.APPLICATION_JSON).content("""
                {"fromAccountId":"%s","toAccountNumber":"%s","amount":10.00}
                """.formatted(from.id(), to.number())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsMemosWithMarkup() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());

        mvc.perform(authed(post("/api/transfers"), alice).header("Idempotency-Key", newIdempotencyKey())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"fromAccountId":"%s","toAccountNumber":"%s","amount":1.00,"memo":"<script>x</script>"}
                        """.formatted(from.id(), to.number())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void frozenAccountsCannotSendMoney() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());
        deposit(from.id(), "100.00");

        mvc.perform(authed(post("/api/admin/accounts/" + from.id() + "/freeze"), admin()))
                .andExpect(status().isOk());

        transfer(alice, newIdempotencyKey(), from.id(), to.number(), "10.00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("account_frozen"));
    }

    @Test
    void cannotTransferToTheSameAccount() throws Exception {
        Session alice = newCustomer();
        OpenedAccount account = openAccount(alice);
        deposit(account.id(), "10.00");

        transfer(alice, newIdempotencyKey(), account.id(), account.number(), "1.00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("same_account"));
    }

    /**
     * Twenty $10 transfers race against a $100 balance. Row locks must let exactly ten
     * through and never let the balance go negative.
     */
    @Test
    void concurrentTransfersNeverOverdraw() throws Exception {
        Session alice = newCustomer();
        OpenedAccount from = openAccount(alice);
        OpenedAccount to = openAccount(newCustomer());
        deposit(from.id(), "100.00");
        UUID aliceId = UUID.fromString(jdbc.queryForObject(
                "SELECT id FROM users WHERE email = ?", String.class, alice.email()));
        CurrentUser user = new CurrentUser(aliceId, alice.email());

        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            attempts.add(() -> {
                try {
                    transferService.transfer(user, newIdempotencyKey(),
                            new TransferRequest(from.id(), to.number(), new BigDecimal("10.00"), null));
                    return true;
                } catch (ApiException e) {
                    return false;
                }
            });
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);
        int succeeded = 0;
        try {
            for (Future<Boolean> result : pool.invokeAll(attempts)) {
                if (result.get()) {
                    succeeded++;
                }
            }
        } finally {
            pool.shutdown();
        }

        assertThat(succeeded).isEqualTo(10);
        assertThat(balanceOf(alice, from.id())).isEqualByComparingTo("0.00");
    }
}
