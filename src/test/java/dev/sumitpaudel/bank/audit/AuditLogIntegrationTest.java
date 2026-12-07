package dev.sumitpaudel.bank.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import dev.sumitpaudel.bank.IntegrationTestSupport;

class AuditLogIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private AuditService auditService;

    @Test
    void securityEventsAreRecorded() throws Exception {
        Session customer = newCustomer();
        Long events = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE actor_email = ? AND action IN ('USER_REGISTERED','LOGIN_SUCCEEDED')",
                Long.class, customer.email());
        assertThat(events).isEqualTo(2);
    }

    @Test
    void theDatabaseRejectsUpdatesAndDeletes() throws Exception {
        newCustomer();

        assertThatThrownBy(() -> jdbc.update("UPDATE audit_log SET outcome = 'SUCCESS'"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_log"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE audit_log"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("append-only");
    }

    @Test
    void adminCanVerifyTheHashChain() throws Exception {
        newCustomer();
        mvc.perform(authed(get("/api/admin/audit/verify"), admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
    }

    /**
     * Simulates a privileged insider who disables the trigger and edits history. The
     * trigger can be bypassed by the table owner, but the hash chain still exposes the edit.
     */
    @Test
    void hashChainDetectsTamperingThatBypassesTheTrigger() throws Exception {
        newCustomer();
        Long target = jdbc.queryForObject(
                "SELECT max(id) FROM audit_log WHERE action = 'LOGIN_SUCCEEDED'", Long.class);
        assertThat(auditService.verifyChain().valid()).isTrue();

        jdbc.execute("ALTER TABLE audit_log DISABLE TRIGGER audit_log_no_update_delete");
        String original = jdbc.queryForObject("SELECT actor_email FROM audit_log WHERE id = ?", String.class, target);
        try {
            jdbc.update("UPDATE audit_log SET actor_email = 'someone-else@bank.test' WHERE id = ?", target);

            AuditService.ChainVerification result = auditService.verifyChain();
            assertThat(result.valid()).isFalse();
            assertThat(result.firstBrokenEventId()).isEqualTo(target);
        } finally {
            // Restore the row so the shared test database stays consistent for other tests.
            jdbc.update("UPDATE audit_log SET actor_email = ? WHERE id = ?", original, target);
            jdbc.execute("ALTER TABLE audit_log ENABLE TRIGGER audit_log_no_update_delete");
        }
        assertThat(auditService.verifyChain().valid()).isTrue();
    }
}
