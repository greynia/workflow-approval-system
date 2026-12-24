package com.eva.workflow.approval.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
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

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private EmployeeEntity lockedAccount;

    @BeforeEach
    void setUp() throws Exception {
        var constructor = EmployeeEntity.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        lockedAccount = BeanUtils.instantiateClass(constructor);
        ReflectionTestUtils.setField(lockedAccount, "passwordHash", "!");
        when(employeeRepository.findByPasswordHash("!")).thenReturn(List.of(lockedAccount));
    }

    @Test
    void lockedAccountsGetTheConfiguredPassword() {
        startWithPassword("chosen-at-deployment");

        assertThat(passwordEncoder.matches("chosen-at-deployment", lockedAccount.getPasswordHash())).isTrue();
    }

    @Test
    void accountsStayLockedWithoutAConfiguredPassword() {
        startWithPassword(" ");

        assertThat(lockedAccount.getPasswordHash()).isEqualTo("!");
    }

    private void startWithPassword(String password) {
        new SeedAccountPasswordInitializer(employeeRepository, passwordEncoder, new SeedAccountProperties(password))
                .run(new DefaultApplicationArguments());
    }
}
