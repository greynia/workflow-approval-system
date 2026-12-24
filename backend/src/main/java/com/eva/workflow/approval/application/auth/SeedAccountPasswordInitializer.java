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
 */
@Component
@Order(0)
@RequiredArgsConstructor
public class SeedAccountPasswordInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedAccountPasswordInitializer.class);

    private final EmployeeRepository employeeRepository;
    private final PasswordEncoder passwordEncoder;
    private final SeedAccountProperties properties;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<EmployeeEntity> lockedAccounts = employeeRepository.findByPasswordHash(EmployeeEntity.LOCKED_PASSWORD_HASH);
        if (lockedAccounts.isEmpty()) {
            return;
        }
        if (properties.password() == null || properties.password().isBlank()) {
            log.warn("{} seeded account(s) are locked and cannot sign in. Set APP_SEED_ACCOUNTS_PASSWORD to unlock them.",
                    lockedAccounts.size());
            return;
        }
        lockedAccounts.forEach(account -> account.unlock(passwordEncoder.encode(properties.password())));
        log.info("Set the configured password on {} locked seeded account(s)", lockedAccounts.size());
    }
}
