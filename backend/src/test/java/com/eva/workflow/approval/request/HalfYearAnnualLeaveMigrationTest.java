package com.eva.workflow.approval.request;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** V30 corrects the balances that were created before the half-year days were counted. */
class HalfYearAnnualLeaveMigrationTest {

    @Test
    void addsTheHalfYearDaysOnlyWhereTheyWereMissing() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            migrateTo(dataSource, "29");
            jdbc.update("UPDATE employees SET hire_date = '2026-09-01' WHERE id IN (2, 3)");
            jdbc.update("UPDATE employees SET hire_date = '2026-07-01' WHERE id = 4");
            balance(jdbc, 2, 2027, "ANNUAL", 3360);
            balance(jdbc, 2, 2028, "ANNUAL", 3360);
            balance(jdbc, 2, 2027, "SICK", 3360);
            balance(jdbc, 3, 2027, "ANNUAL", 3840);
            balance(jdbc, 4, 2027, "ANNUAL", 3360);

            migrateTo(dataSource, "30");

            assertThat(quota(jdbc, 2, 2027, "ANNUAL")).isEqualTo(4800);
            assertThat(quota(jdbc, 2, 2028, "ANNUAL")).as("another year").isEqualTo(3360);
            assertThat(quota(jdbc, 2, 2027, "SICK")).as("another leave type").isEqualTo(3360);
            assertThat(quota(jdbc, 3, 2027, "ANNUAL")).as("adjusted by an admin").isEqualTo(3840);
            assertThat(quota(jdbc, 4, 2027, "ANNUAL")).as("half a year completed in the hire year").isEqualTo(3360);
        }
    }

    private void balance(JdbcTemplate jdbc, long employeeId, int year, String leaveType, int quotaMinutes) {
        jdbc.update("INSERT INTO employee_leave_balances (employee_id, year, leave_type, quota_minutes) VALUES (?, ?, ?, ?)",
                employeeId, year, leaveType, quotaMinutes);
    }

    private Integer quota(JdbcTemplate jdbc, long employeeId, int year, String leaveType) {
        return jdbc.queryForObject(
                "SELECT quota_minutes FROM employee_leave_balances WHERE employee_id = ? AND year = ? AND leave_type = ?",
                Integer.class, employeeId, year, leaveType);
    }

    private void migrateTo(DriverManagerDataSource dataSource, String version) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(version).load().migrate();
    }
}
