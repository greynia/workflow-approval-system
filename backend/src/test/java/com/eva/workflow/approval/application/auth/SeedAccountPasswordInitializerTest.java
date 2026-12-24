package com.eva.workflow.approval.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.EmployeeEntity;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.EmployeeRepository;

@ExtendWith(MockitoExtension.class)
class SeedAccountPasswordInitializerTest {

    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private RefreshTokenService refreshTokenService;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private EmployeeEntity account;

    @BeforeEach
    void setUp() throws Exception {
        var constructor = EmployeeEntity.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        account = BeanUtils.instantiateClass(constructor);
        ReflectionTestUtils.setField(account, "passwordHash", "!");
        when(employeeRepository.findAccountsFollowingSeedPassword()).thenReturn(List.of(account));
    }

    @Test
    void lockedAccountsGetTheConfiguredPassword() {
        startWithPassword("chosen-at-deployment");

        assertThat(passwordEncoder.matches("chosen-at-deployment", account.getPasswordHash())).isTrue();
    }

    @Test
    void accountsStayLockedWithoutAConfiguredPassword() {
        startWithPassword(" ");

        assertThat(account.getPasswordHash()).isEqualTo("!");
    }

    @Test
    void changingTheConfiguredPasswordReplacesTheOldOneAndEndsItsSessions() {
        account.applySeedPassword(passwordEncoder.encode("leaked"));

        startWithPassword("replacement");

        assertThat(passwordEncoder.matches("replacement", account.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches("leaked", account.getPasswordHash())).isFalse();
        verify(refreshTokenService).revokeAll(account);
    }

    @Test
    void restartingWithTheSamePasswordKeepsSessionsOpen() {
        String hash = passwordEncoder.encode("unchanged");
        account.applySeedPassword(hash);

        startWithPassword("unchanged");

        assertThat(account.getPasswordHash()).isEqualTo(hash);
        verify(refreshTokenService, never()).revokeAll(any());
    }

    private void startWithPassword(String password) {
        new SeedAccountPasswordInitializer(
                employeeRepository, refreshTokenService, passwordEncoder, new SeedAccountProperties(password)
        ).run(new DefaultApplicationArguments());
    }
}
