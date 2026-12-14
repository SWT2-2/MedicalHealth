package com.neusoft.cloudclinic.auth.domain;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.BaseEntity;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "user_account", indexes = {
        @Index(name = "uk_user_account_account_id", columnList = "account_id", unique = true),
        @Index(name = "uk_user_account_username", columnList = "username", unique = true)
})
public class UserAccount extends BaseEntity {

    @Column(name = "account_id", nullable = false, unique = true)
    private Long accountId;

    @Column(name = "username", nullable = false, unique = true, length = 64)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 128)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_status", nullable = false, length = 32)
    private AccountStatus accountStatus;

    @Column(name = "default_role", length = 64)
    private String defaultRole;

    @Column(name = "patient_id")
    private Long patientId;

    @Column(name = "staff_id")
    private Long staffId;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "profile_id")
    private Long profileId;

    @Column(name = "tenant", length = 64)
    private String tenant;

    @Column(name = "token_version", nullable = false)
    private Long tokenVersion = 0L;

    @Column(name = "failed_login_attempts", nullable = false)
    private Integer failedLoginAttempts = 0;

    @Column(name = "permissions_version", nullable = false)
    private Long permissionsVersion = 0L;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_account_role", joinColumns = @JoinColumn(name = "user_account_id"), indexes = {
            @Index(name = "uk_user_account_role", columnList = "user_account_id, role_code", unique = true),
            @Index(name = "idx_user_account_role_role_code", columnList = "role_code")
    })
    @Column(name = "role_code", nullable = false, length = 64)
    private Set<String> roles = new HashSet<>();

    public boolean isActive() {
        return accountStatus == AccountStatus.ACTIVE;
    }

    public boolean hasRole(String roleCode) {
        return roles != null && roles.contains(roleCode);
    }

    public void switchDefaultRole(String roleCode) {
        if (!hasRole(roleCode)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        this.defaultRole = roleCode;
    }

    public long increaseTokenVersion() {
        tokenVersion = valueOrZero(tokenVersion) + 1;
        return tokenVersion;
    }

    public long increasePermissionsVersion() {
        permissionsVersion = valueOrZero(permissionsVersion) + 1;
        return permissionsVersion;
    }

    public void disable() {
        accountStatus = AccountStatus.DISABLED;
    }

    public void lock() {
        accountStatus = AccountStatus.LOCKED;
    }

    public int registerFailedLogin() {
        failedLoginAttempts = (int) valueOrZero(failedLoginAttempts == null ? 0L : failedLoginAttempts.longValue()) + 1;
        return failedLoginAttempts;
    }

    public void resetFailedLogin() {
        failedLoginAttempts = 0;
    }

    public Integer getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public void setFailedLoginAttempts(Integer failedLoginAttempts) {
        this.failedLoginAttempts = failedLoginAttempts;
    }

    public void activate() {
        accountStatus = AccountStatus.ACTIVE;
    }

    private long valueOrZero(Long value) {
        return value == null ? 0L : value;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public AccountStatus getAccountStatus() {
        return accountStatus;
    }

    public void setAccountStatus(AccountStatus accountStatus) {
        this.accountStatus = accountStatus;
    }

    public String getDefaultRole() {
        return defaultRole;
    }

    public void setDefaultRole(String defaultRole) {
        this.defaultRole = defaultRole;
    }

    public Long getPatientId() {
        return patientId;
    }

    public void setPatientId(Long patientId) {
        this.patientId = patientId;
    }

    public Long getStaffId() {
        return staffId;
    }

    public void setStaffId(Long staffId) {
        this.staffId = staffId;
    }

    public Long getDepartmentId() {
        return departmentId;
    }

    public void setDepartmentId(Long departmentId) {
        this.departmentId = departmentId;
    }

    public Long getProfileId() {
        return profileId;
    }

    public void setProfileId(Long profileId) {
        this.profileId = profileId;
    }

    public String getTenant() {
        return tenant;
    }

    public void setTenant(String tenant) {
        this.tenant = tenant;
    }

    public Long getTokenVersion() {
        return tokenVersion;
    }

    public void setTokenVersion(Long tokenVersion) {
        this.tokenVersion = tokenVersion;
    }

    public Long getPermissionsVersion() {
        return permissionsVersion;
    }

    public void setPermissionsVersion(Long permissionsVersion) {
        this.permissionsVersion = permissionsVersion;
    }

    public Set<String> getRoles() {
        return roles;
    }

    public void setRoles(Set<String> roles) {
        this.roles = roles == null ? new HashSet<>() : new HashSet<>(roles);
    }
}
