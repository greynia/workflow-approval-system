package com.eva.workflow.approval.infrastructure.persistence.jpa.entity;

import java.time.Instant;
import java.time.LocalDate;

import com.eva.workflow.approval.common.enums.UserRole;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "employees")
@EntityListeners(AuditingEntityListener.class)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeEntity {

    /** Not a valid hash, so no password matches it. */
    public static final String LOCKED_PASSWORD_HASH = "!";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_no", nullable = false, unique = true, length = 20)
    private String employeeNo;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    /** The hash the seed password setting gave this account; null if it never did. */
    @Column(name = "seed_password_hash")
    private String seedPasswordHash;

    /** Access tokens issued with another version are no longer accepted. */
    @Column(name = "session_version", nullable = false)
    private int sessionVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id", nullable = false)
    private DepartmentEntity department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "manager_id")
    private EmployeeEntity manager;

    @Column(nullable = false)
    private Boolean active;

    @Column(name = "hire_date", nullable = false)
    private LocalDate hireDate;

    @Column(name = "preferred_locale", nullable = false, length = 10)
    private String preferredLocale = "zh-TW";

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public boolean isLocked() {
        return LOCKED_PASSWORD_HASH.equals(passwordHash);
    }

    /** An account a program signs in with. It takes no leave and covers for nobody. */
    public boolean isServiceAccount() {
        return role == UserRole.AI_AGENT;
    }

    public void applySeedPassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
        this.seedPasswordHash = newPasswordHash;
    }

    public void invalidateAccessTokens() {
        sessionVersion++;
    }

    public void setPreferredLocale(String preferredLocale) {
        this.preferredLocale = preferredLocale;
    }
}
