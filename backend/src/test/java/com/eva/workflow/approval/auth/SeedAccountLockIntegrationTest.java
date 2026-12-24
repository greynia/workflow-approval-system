package com.eva.workflow.approval.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The seed passwords are published in the repository, so the migrations must not leave any account
 * that accepts one. The other integration tests can sign in because app.seed-accounts.password is
 * set for them (see the surefire configuration).
 */
class SeedAccountLockIntegrationTest {

    @Test
    void upgradeLocksAccountsWithAPublishedPasswordAndEndsTheirSessions() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);

            migrateTo(dataSource, "25");
            jdbc.update("UPDATE employees SET password_hash = 'chosen by the owner' WHERE id = 2");
            jdbc.update("""
                    INSERT INTO refresh_tokens (id, employee_id, token_hash, family_id, expires_at)
                    SELECT gen_random_uuid(), id, 'token-' || id, gen_random_uuid(), NOW() + INTERVAL '7 days'
                    FROM employees WHERE id IN (1, 2)
                    """);

            migrateTo(dataSource, "latest");

            assertThat(jdbc.queryForList("SELECT password_hash FROM employees WHERE id <> 2", String.class))
                    .hasSize(9).containsOnly("!");
            assertThat(jdbc.queryForObject("SELECT password_hash FROM employees WHERE id = 2", String.class))
                    .isEqualTo("chosen by the owner");
            assertThat(jdbc.queryForList("SELECT employee_id FROM refresh_tokens WHERE revoked_at IS NULL", Long.class))
                    .containsExactly(2L);
        }
    }

    private void migrateTo(DriverManagerDataSource dataSource, String version) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(version).load().migrate();
    }
}
