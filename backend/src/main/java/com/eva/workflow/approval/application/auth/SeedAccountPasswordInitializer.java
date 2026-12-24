package com.eva.workflow.approval.application.auth;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.EmployeeEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.EmployeeRepository;

import lombok.RequiredArgsConstructor;

/**
 * Gives the seeded accounts a password chosen by whoever runs the application. The migrations leave
 * them locked, because the passwords they were seeded with are published in the repository.
 *
 * <p>Changing the setting changes the password at the next start and ends the sessions opened with
 * the old one. Accounts that have since been given a password of their own are left alone.
 */
@Component
@Order(0)
@RequiredArgsConstructor
public class SeedAccountPasswordInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedAccountPasswordInitializer.class);

    private final EmployeeRepository employeeRepository;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final SeedAccountProperties properties;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<EmployeeEntity> accounts = employeeRepository.findAccountsFollowingSeedPassword();
        if (properties.password() == null || properties.password().isBlank()) {
            long locked = accounts.stream().filter(EmployeeEntity::isLocked).count();
            if (locked > 0) {
                log.warn("{} seeded account(s) are locked and cannot sign in. Set APP_SEED_ACCOUNTS_PASSWORD to unlock them.",
                        locked);
            }
            return;
        }

        List<EmployeeEntity> outdated = accounts.stream()
                .filter(account -> account.isLocked()
                        || !passwordEncoder.matches(properties.password(), account.getPasswordHash()))
                .toList();
        if (outdated.isEmpty()) {
            return;
        }
        outdated.forEach(account -> {
            account.applySeedPassword(passwordEncoder.encode(properties.password()));
            refreshTokenService.revokeAll(account);
        });
        log.info("Set the configured password on {} seeded account(s)", outdated.size());
    }
}
