package dev.sumitpaudel.bank.auth;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import dev.sumitpaudel.bank.config.BankProperties;
import dev.sumitpaudel.bank.user.Role;
import dev.sumitpaudel.bank.user.UserRepository;

/**
 * Creates the first administrator from environment variables. There is no default admin
 * password anywhere in the code; if the variables are unset, no admin is created.
 */
@Component
class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final String PLACEHOLDER_TAX_ID = "000000000";

    private final BankProperties properties;
    private final UserRepository users;
    private final AuthService authService;

    AdminBootstrap(BankProperties properties, UserRepository users, AuthService authService) {
        this.properties = properties;
        this.users = users;
        this.authService = authService;
    }

    @Override
    public void run(ApplicationArguments args) {
        BankProperties.Admin admin = properties.admin();
        if (admin == null || isBlank(admin.email()) || isBlank(admin.password())) {
            return;
        }
        if (admin.password().length() < 12) {
            throw new IllegalStateException("bank.admin.password must be at least 12 characters");
        }
        if (users.existsByEmail(admin.email().strip().toLowerCase(Locale.ROOT))) {
            return;
        }
        authService.createUser(admin.email(), admin.password(), "Administrator", PLACEHOLDER_TAX_ID, Role.ADMIN);
        log.info("Created initial administrator account");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
