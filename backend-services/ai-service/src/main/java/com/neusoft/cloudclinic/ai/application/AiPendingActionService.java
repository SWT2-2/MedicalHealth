package com.neusoft.cloudclinic.ai.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Server-side two-phase pending action state machine with confirmation tokens and fencing leases.
 */
@Service
public class AiPendingActionService {

    public static final Duration CONFIRMATION_TTL = Duration.ofMinutes(15);
    public static final Duration EXECUTION_LEASE = Duration.ofSeconds(60);
    private static final int TOKEN_BYTES = 32;
    private static final int SALT_BYTES = 16;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AiPendingActionRepository pendingActionRepository;
    private final ObjectMapper objectMapper;

    public AiPendingActionService(AiPendingActionRepository pendingActionRepository, ObjectMapper objectMapper) {
        this.pendingActionRepository = pendingActionRepository;
        this.objectMapper = objectMapper;
    }

    public record IssuedPendingAction(String pendingActionId, String confirmationToken, LocalDateTime expiresAt) {
    }

    public record ClaimedPendingAction(
            String pendingActionId,
            String attemptId,
            AiPendingActionType actionType,
            String parentPendingActionId,
            Long actorAccountId,
            String actorRole,
            Long actorStaffId,
            Long actorPatientId,
            Long actorTargetDoctorStaffId,
            String tenantId,
            Long targetPatientId,
            Long targetVisitCaseId,
            String normalizedPayloadJson,
            String payloadSha256,
            LocalDateTime expiresAt,
            LocalDateTime leaseExpiresAt
    ) {
    }

    @Transactional
    public IssuedPendingAction createPendingAction(CurrentUserInfo actor, AiPendingActionType actionType,
            String parentPendingActionId, Long targetPatientId, Long targetVisitCaseId, Long targetDoctorStaffId,
            Map<String, Object> payload) {
        if (actor == null || actor.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED, "actor is required to create a pending action");
        }
        if (actionType == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "actionType is required");
        }
        LocalDateTime now = LocalDateTime.now();
        String pendingActionId = UUID.randomUUID().toString();
        String confirmationToken = randomToken(TOKEN_BYTES);
        String tokenSalt = randomToken(SALT_BYTES);
        String normalizedPayloadJson = normalizePayload(payload);

        AiPendingAction pendingAction = new AiPendingAction();
        pendingAction.setPendingActionId(pendingActionId);
        pendingAction.setParentPendingActionId(blankToNull(parentPendingActionId));
        pendingAction.setTokenSalt(tokenSalt);
        pendingAction.setConfirmationTokenHash(sha256Hex(tokenSalt + confirmationToken));
        pendingAction.setActionType(actionType);
        pendingAction.setActorAccountId(actor.getAccountId());
        pendingAction.setActorRole(actor.getActiveRole());
        pendingAction.setActorStaffId(actor.getStaffId());
        pendingAction.setActorPatientId(actor.getPatientId());
        pendingAction.setActorTargetDoctorStaffId(targetDoctorStaffId);
        pendingAction.setTenantId(actor.getTenant());
        pendingAction.setTargetPatientId(targetPatientId);
        pendingAction.setTargetVisitCaseId(targetVisitCaseId);
        pendingAction.setNormalizedPayloadJson(normalizedPayloadJson);
        pendingAction.setPayloadSha256(sha256Hex(normalizedPayloadJson));
        pendingAction.setStatus(AiPendingActionStatus.PENDING);
        pendingAction.setExpiresAt(now.plus(CONFIRMATION_TTL));
        pendingActionRepository.save(pendingAction);
        return new IssuedPendingAction(pendingActionId, confirmationToken, pendingAction.getExpiresAt());
    }

    @Transactional
    public ClaimedPendingAction claimForExecution(String pendingActionId, String confirmationToken) {
        AiPendingAction pendingAction = requireAction(pendingActionId);
        verifyConfirmationToken(pendingAction, confirmationToken);
        LocalDateTime now = LocalDateTime.now();
        AiPendingActionStatus status = pendingAction.getStatus();
        if (status == AiPendingActionStatus.CONSUMED || status == AiPendingActionStatus.FAILED
                || status == AiPendingActionStatus.EXPIRED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action already finalized: " + status.name());
        }
        if (pendingAction.getExpiresAt() == null || !pendingAction.getExpiresAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "pending action expired");
        }
        if (status == AiPendingActionStatus.PENDING) {
            String attemptId = newAttemptId();
            LocalDateTime leaseExpiresAt = now.plus(EXECUTION_LEASE);
            int updated = pendingActionRepository.claimPending(pendingActionId, attemptId, now, leaseExpiresAt,
                    AiPendingActionStatus.PENDING, AiPendingActionStatus.EXECUTING);
            if (updated != 1) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "pending action claim conflict");
            }
            return claimed(pendingAction, attemptId, leaseExpiresAt);
        }
        if (status == AiPendingActionStatus.EXECUTING) {
            LocalDateTime currentLease = pendingAction.getLeaseExpiresAt();
            boolean leaseActive = currentLease != null && !currentLease.isBefore(now);
            if (leaseActive) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "pending action is already executing under an active lease");
            }
            String attemptId = newAttemptId();
            LocalDateTime leaseExpiresAt = now.plus(EXECUTION_LEASE);
            int updated = pendingActionRepository.reclaimExpiredLease(pendingActionId, attemptId, now, leaseExpiresAt,
                    AiPendingActionStatus.EXECUTING);
            if (updated != 1) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "pending action lease reclaim conflict");
            }
            return claimed(pendingAction, attemptId, leaseExpiresAt);
        }
        throw new BusinessException(ErrorCode.STATE_CONFLICT, "pending action is not claimable");
    }

    @Transactional
    public boolean completeExecution(String pendingActionId, String attemptId, String resultJson) {
        requireFencingArguments(pendingActionId, attemptId);
        LocalDateTime now = LocalDateTime.now();
        int updated = pendingActionRepository.finishFenced(pendingActionId, attemptId,
                AiPendingActionStatus.CONSUMED, resultJson, now, now, AiPendingActionStatus.EXECUTING);
        return updated == 1;
    }

    @Transactional
    public boolean failExecution(String pendingActionId, String attemptId, String resultJson) {
        requireFencingArguments(pendingActionId, attemptId);
        LocalDateTime now = LocalDateTime.now();
        int updated = pendingActionRepository.finishFenced(pendingActionId, attemptId,
                AiPendingActionStatus.FAILED, resultJson, null, now, AiPendingActionStatus.EXECUTING);
        return updated == 1;
    }

    @Transactional
    public int expireStaleActions() {
        LocalDateTime now = LocalDateTime.now();
        int expiredPending = pendingActionRepository.expireStalePending(now,
                AiPendingActionStatus.PENDING, AiPendingActionStatus.EXPIRED);
        int expiredExecuting = pendingActionRepository.expireStaleExecuting(now,
                AiPendingActionStatus.EXECUTING, AiPendingActionStatus.EXPIRED);
        return expiredPending + expiredExecuting;
    }

    private AiPendingAction requireAction(String pendingActionId) {
        if (pendingActionId == null || pendingActionId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "pendingActionId is required");
        }
        return pendingActionRepository.findByPendingActionId(pendingActionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "pending action not found"));
    }

    private void verifyConfirmationToken(AiPendingAction pendingAction, String confirmationToken) {
        if (confirmationToken == null || confirmationToken.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "confirmationToken is required");
        }
        String expected = pendingAction.getConfirmationTokenHash();
        String actual = sha256Hex(pendingAction.getTokenSalt() + confirmationToken);
        if (expected == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "confirmationToken mismatch");
        }
    }

    private void requireFencingArguments(String pendingActionId, String attemptId) {
        if (pendingActionId == null || pendingActionId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "pendingActionId is required");
        }
        if (attemptId == null || attemptId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "attemptId is required");
        }
    }

    private ClaimedPendingAction claimed(AiPendingAction pendingAction, String attemptId,
            LocalDateTime leaseExpiresAt) {
        return new ClaimedPendingAction(pendingAction.getPendingActionId(), attemptId,
                pendingAction.getActionType(), pendingAction.getParentPendingActionId(),
                pendingAction.getActorAccountId(), pendingAction.getActorRole(), pendingAction.getActorStaffId(),
                pendingAction.getActorPatientId(), pendingAction.getActorTargetDoctorStaffId(),
                pendingAction.getTenantId(), pendingAction.getTargetPatientId(),
                pendingAction.getTargetVisitCaseId(), pendingAction.getNormalizedPayloadJson(),
                pendingAction.getPayloadSha256(), pendingAction.getExpiresAt(), leaseExpiresAt);
    }

    private String normalizePayload(Map<String, Object> payload) {
        Map<String, Object> safePayload = payload == null ? Map.of() : payload;
        try {
            return objectMapper.copy()
                    .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                    .writeValueAsString(safePayload);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "pending action payload serialization failed");
        }
    }

    private String randomToken(int byteLength) {
        byte[] bytes = new byte[byteLength];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String newAttemptId() {
        return UUID.randomUUID().toString();
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((value == null ? "" : value)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "confirmation token digest failed");
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
