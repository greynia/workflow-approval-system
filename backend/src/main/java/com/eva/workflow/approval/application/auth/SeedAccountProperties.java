package com.eva.workflow.approval.application.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param password password given to the seeded accounts that are still locked; blank keeps them locked
 */
@ConfigurationProperties(prefix = "app.seed-accounts")
public record SeedAccountProperties(String password) {
}
