package dev.sumitpaudel.bank;

import org.springframework.boot.SpringApplication;

/**
 * Runs the API against a throwaway Postgres container with the test keys:
 * {@code ./mvnw spring-boot:test-run}. Handy for poking at endpoints without Docker Compose.
 */
public class TestSecureBankingApiApplication {

    public static void main(String[] args) {
        SpringApplication.from(SecureBankingApiApplication::main)
                .with(TestcontainersConfiguration.class)
                .withAdditionalProfiles("test")
                .run(args);
    }
}
