package com.neusoft.cloudclinic.ai.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

@Entity
@Table(name = "ai_pending_action",
        uniqueConstraints = @UniqueConstraint(name = "uk_ai_pending_action_id", columnNames = "pending_action_id"),
        indexes = {
                @Index(name = "idx_ai_pending_action_status", columnList = "status,expires_at"),
                @Index(name = "idx_ai_pending_action_lease", columnList = "status,lease_expires_at"),
                @Index(name = "idx_ai_pending_action_parent", columnList = "parent_pending_action_id")
        })
public class AiPendingAction extends BaseEntity {

    @Column(name = "pending_action_id", nullable = false, length = 64)
    private String pendingActionId;

    @Column(name = "parent_pending_action_id", length = 64)
    private String parentPendingActionId;

    @Column(name = "attempt_id", length = 64)
    private String attemptId;

    @Column(name = "token_salt", nullable = false, length = 64)
    private String tokenSalt;

    @Column(name = "confirmation_token_hash", nullable = false, length = 128)
    private String confirmationTokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 64)
    private AiPendingActionType actionType;

    @Column(name = "actor_account_id")
    private Long actorAccountId;

    @Column(name = "actor_role", length = 32)
    private String actorRole;

    @Column(name = "actor_staff_id")
    private Long actorStaffId;

    @Column(name = "actor_patient_id")
    private Long actorPatientId;

    @Column(name = "actor_target_doctor_staff_id")
    private Long actorTargetDoctorStaffId;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(name = "target_patient_id")
    private Long targetPatientId;

    @Column(name = "target_visit_case_id")
    private Long targetVisitCaseId;

    @Column(name = "normalized_payload_json", nullable = false, columnDefinition = "TEXT")
    private String normalizedPayloadJson;

    @Column(name = "payload_sha256", nullable = false, length = 64)
    private String payloadSha256;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AiPendingActionStatus status;

    @Column(name = "result_json", columnDefinition = "TEXT")
    private String resultJson;

    @Column(name = "executing_at")
    private LocalDateTime executingAt;

    @Column(name = "lease_expires_at")
    private LocalDateTime leaseExpiresAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    public String getPendingActionId() {
        return pendingActionId;
    }

    public void setPendingActionId(String pendingActionId) {
        this.pendingActionId = pendingActionId;
    }

    public String getParentPendingActionId() {
        return parentPendingActionId;
    }

    public void setParentPendingActionId(String parentPendingActionId) {
        this.parentPendingActionId = parentPendingActionId;
    }

    public String getAttemptId() {
        return attemptId;
    }

    public void setAttemptId(String attemptId) {
        this.attemptId = attemptId;
    }

    public String getTokenSalt() {
        return tokenSalt;
    }

    public void setTokenSalt(String tokenSalt) {
        this.tokenSalt = tokenSalt;
    }

    public String getConfirmationTokenHash() {
        return confirmationTokenHash;
    }

    public void setConfirmationTokenHash(String confirmationTokenHash) {
        this.confirmationTokenHash = confirmationTokenHash;
    }

    public AiPendingActionType getActionType() {
        return actionType;
    }

    public void setActionType(AiPendingActionType actionType) {
        this.actionType = actionType;
    }

    public Long getActorAccountId() {
        return actorAccountId;
    }

    public void setActorAccountId(Long actorAccountId) {
        this.actorAccountId = actorAccountId;
    }

    public String getActorRole() {
        return actorRole;
    }

    public void setActorRole(String actorRole) {
        this.actorRole = actorRole;
    }

    public Long getActorStaffId() {
        return actorStaffId;
    }

    public void setActorStaffId(Long actorStaffId) {
        this.actorStaffId = actorStaffId;
    }

    public Long getActorPatientId() {
        return actorPatientId;
    }

    public void setActorPatientId(Long actorPatientId) {
        this.actorPatientId = actorPatientId;
    }

    public Long getActorTargetDoctorStaffId() {
        return actorTargetDoctorStaffId;
    }

    public void setActorTargetDoctorStaffId(Long actorTargetDoctorStaffId) {
        this.actorTargetDoctorStaffId = actorTargetDoctorStaffId;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public Long getTargetPatientId() {
        return targetPatientId;
    }

    public void setTargetPatientId(Long targetPatientId) {
        this.targetPatientId = targetPatientId;
    }

    public Long getTargetVisitCaseId() {
        return targetVisitCaseId;
    }

    public void setTargetVisitCaseId(Long targetVisitCaseId) {
        this.targetVisitCaseId = targetVisitCaseId;
    }

    public String getNormalizedPayloadJson() {
        return normalizedPayloadJson;
    }

    public void setNormalizedPayloadJson(String normalizedPayloadJson) {
        this.normalizedPayloadJson = normalizedPayloadJson;
    }

    public String getPayloadSha256() {
        return payloadSha256;
    }

    public void setPayloadSha256(String payloadSha256) {
        this.payloadSha256 = payloadSha256;
    }

    public AiPendingActionStatus getStatus() {
        return status;
    }

    public void setStatus(AiPendingActionStatus status) {
        this.status = status;
    }

    public String getResultJson() {
        return resultJson;
    }

    public void setResultJson(String resultJson) {
        this.resultJson = resultJson;
    }

    public LocalDateTime getExecutingAt() {
        return executingAt;
    }

    public void setExecutingAt(LocalDateTime executingAt) {
        this.executingAt = executingAt;
    }

    public LocalDateTime getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public void setLeaseExpiresAt(LocalDateTime leaseExpiresAt) {
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getConsumedAt() {
        return consumedAt;
    }

    public void setConsumedAt(LocalDateTime consumedAt) {
        this.consumedAt = consumedAt;
    }
}
