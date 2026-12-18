package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.ClaimedPendingAction;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.IssuedPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.config.JpaAutoConfiguration;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@DataJpaTest
@Import({AiPendingActionService.class, ObjectMapper.class, JpaAutoConfiguration.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.datasource.url=jdbc:h2:mem:ai_pending_action_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AiPendingActionServiceTest {

    @Autowired
    private AiPendingActionService service;

    @Autowired
    private AiPendingActionRepository repository;

    private final CurrentUserInfo patientActor = new CurrentUserInfo(1001L, "PATIENT", Set.of("PATIENT"), 7L,
            null, null, null, "default", 1L, 1L);

    @BeforeEach
    void cleanDatabase() {
        repository.deleteAll();
    }

    @Test
    void issueTokenUsesSecureRandomAndOnlyStoresSaltedSha256Hash() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scheduleId", 101L);
        payload.put("preConsultationSessionId", "PCS-1");
        payload.put("doctorStaffId", 201L);

        IssuedPendingAction issued = service.createPendingAction(patientActor, AiPendingActionType.CREATE_REGISTRATION,
                null, 7L, null, 201L, payload);

        assertThat(issued.pendingActionId()).matches("[0-9a-f-]{36}");
        assertThat(issued.confirmationToken()).matches("[A-Za-z0-9_-]{43}");
        assertThat(issued.expiresAt()).isAfter(LocalDateTime.now().plusMinutes(14));
        AiPendingAction stored = repository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        assertThat(stored.getAttemptId()).isNull();
        assertThat(stored.getActionType()).isEqualTo(AiPendingActionType.CREATE_REGISTRATION);
        assertThat(stored.getActorAccountId()).isEqualTo(1001L);
        assertThat(stored.getActorRole()).isEqualTo("PATIENT");
        assertThat(stored.getActorPatientId()).isEqualTo(7L);
        assertThat(stored.getActorTargetDoctorStaffId()).isEqualTo(201L);
        assertThat(stored.getTenantId()).isEqualTo("default");
        assertThat(stored.getTargetPatientId()).isEqualTo(7L);
        assertThat(stored.getTokenSalt()).matches("[A-Za-z0-9_-]{22}");
        assertThat(stored.getConfirmationTokenHash()).hasSize(64)
                .isNotEqualTo(issued.confirmationToken())
                .isEqualTo(sha256Hex(stored.getTokenSalt() + issued.confirmationToken()));
        assertThat(stored.getNormalizedPayloadJson())
                .isEqualTo("{\"doctorStaffId\":201,\"preConsultationSessionId\":\"PCS-1\",\"scheduleId\":101}");
        assertThat(stored.getPayloadSha256()).isEqualTo(sha256Hex(stored.getNormalizedPayloadJson()));

        Throwable invalidTokenFailure = catchThrowable(
                () -> service.claimForExecution(issued.pendingActionId(), "wrong-confirmation-token"));
        assertThat(invalidTokenFailure)
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(403);
                    assertThat(ex.getDetailMessage()).isEqualTo("confirmationToken mismatch");
                });
        BusinessException invalidToken = (BusinessException) invalidTokenFailure;
        System.out.println("pending-action invalid-token anomaly: httpStatus="
                + invalidToken.getErrorCode().httpStatus().value() + ", code=" + invalidToken.getErrorCode().name()
                + ", message=" + invalidToken.getDetailMessage());
        assertThatThrownBy(() -> service.claimForExecution(issued.pendingActionId(), " "))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(400);
                });
        assertThat(repository.findByPendingActionId(issued.pendingActionId()).orElseThrow().getStatus())
                .isEqualTo(AiPendingActionStatus.PENDING);

        ClaimedPendingAction claim = service.claimForExecution(issued.pendingActionId(),
                issued.confirmationToken());
        System.out.println("pending-action normal-path: pendingActionId=" + issued.pendingActionId()
                + ", attemptId=" + claim.attemptId() + ", leaseExpiresAt=" + claim.leaseExpiresAt()
                + ", status=" + AiPendingActionStatus.EXECUTING);
        assertThat(claim.attemptId()).matches("[0-9a-f-]{36}");
        assertThat(claim.normalizedPayloadJson()).isEqualTo(stored.getNormalizedPayloadJson());
        assertThat(claim.payloadSha256()).isEqualTo(stored.getPayloadSha256());
        assertThat(claim.leaseExpiresAt()).isAfter(LocalDateTime.now().plusSeconds(50));
        AiPendingAction executing = repository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
        assertThat(executing.getStatus()).isEqualTo(AiPendingActionStatus.EXECUTING);
        assertThat(executing.getAttemptId()).isEqualTo(claim.attemptId());
        assertThat(executing.getExecutingAt()).isNotNull();
        assertThat(executing.getLeaseExpiresAt()).isAfter(LocalDateTime.now().plusSeconds(50));
    }

    @Test
    void expiredPendingActionIsRejectedAndScheduledCleanupExpiresStalePendingAndExecutingRows() {
        IssuedPendingAction expiredPending = service.createPendingAction(patientActor,
                AiPendingActionType.SAVE_AND_ARCHIVE_RECORD, null, 7L, 88L, null, Map.of("recordId", 1));
        AiPendingAction pendingRow = repository.findByPendingActionId(expiredPending.pendingActionId()).orElseThrow();
        pendingRow.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        repository.saveAndFlush(pendingRow);

        assertThatThrownBy(() -> service.claimForExecution(expiredPending.pendingActionId(),
                expiredPending.confirmationToken()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(409);
                    assertThat(ex.getDetailMessage()).isEqualTo("pending action expired");
                });
        assertThat(repository.findByPendingActionId(expiredPending.pendingActionId()).orElseThrow().getStatus())
                .isEqualTo(AiPendingActionStatus.PENDING);

        IssuedPendingAction staleExecuting = service.createPendingAction(patientActor,
                AiPendingActionType.CREATE_REGISTRATION, null, 7L, null, null, Map.of("scheduleId", 2));
        service.claimForExecution(staleExecuting.pendingActionId(), staleExecuting.confirmationToken());
        AiPendingAction executingRow = repository.findByPendingActionId(staleExecuting.pendingActionId())
                .orElseThrow();
        executingRow.setLeaseExpiresAt(LocalDateTime.now().minusMinutes(2));
        executingRow.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        repository.saveAndFlush(executingRow);

        IssuedPendingAction liveExecuting = service.createPendingAction(patientActor,
                AiPendingActionType.CREATE_REGISTRATION, null, 7L, null, null, Map.of("scheduleId", 3));
        service.claimForExecution(liveExecuting.pendingActionId(), liveExecuting.confirmationToken());
        AiPendingAction liveExecutingRow = repository.findByPendingActionId(liveExecuting.pendingActionId())
                .orElseThrow();
        liveExecutingRow.setLeaseExpiresAt(LocalDateTime.now().minusMinutes(1));
        repository.saveAndFlush(liveExecutingRow);

        IssuedPendingAction activePending = service.createPendingAction(patientActor,
                AiPendingActionType.SAVE_PRESCRIPTION, null, 7L, 99L, null, Map.of("visitCaseId", 99L));

        int expired = service.expireStaleActions();

        assertThat(expired).isEqualTo(2);
        assertThat(repository.findByPendingActionId(expiredPending.pendingActionId()).orElseThrow().getStatus())
                .isEqualTo(AiPendingActionStatus.EXPIRED);
        assertThat(repository.findByPendingActionId(staleExecuting.pendingActionId()).orElseThrow().getStatus())
                .isEqualTo(AiPendingActionStatus.EXPIRED);
        assertThat(repository.findByPendingActionId(liveExecuting.pendingActionId()).orElseThrow().getStatus())
                .isEqualTo(AiPendingActionStatus.EXECUTING);
        assertThat(repository.findByPendingActionId(activePending.pendingActionId()).orElseThrow().getStatus())
                .isEqualTo(AiPendingActionStatus.PENDING);
    }

    @Test
    void leaseExpiryRecoveryIssuesNewAttemptAndStaleAttemptCannotOverwriteFencedTerminalState() {
        IssuedPendingAction issued = service.createPendingAction(patientActor,
                AiPendingActionType.SAVE_PRESCRIPTION, null, 7L, 55L, 301L,
                Map.of("visitCaseId", 55L, "items", List.of("MED-001")));
        ClaimedPendingAction firstAttempt = service.claimForExecution(issued.pendingActionId(),
                issued.confirmationToken());

        assertThatThrownBy(() -> service.claimForExecution(issued.pendingActionId(), issued.confirmationToken()))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(409);
                    assertThat(ex.getDetailMessage()).contains("active lease");
                });

        AiPendingAction executing = repository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
        executing.setLeaseExpiresAt(LocalDateTime.now().minusSeconds(1));
        repository.saveAndFlush(executing);

        ClaimedPendingAction secondAttempt = service.claimForExecution(issued.pendingActionId(),
                issued.confirmationToken());
        assertThat(secondAttempt.attemptId()).isNotEqualTo(firstAttempt.attemptId());

        assertThat(service.completeExecution(issued.pendingActionId(), firstAttempt.attemptId(),
                "{\"stale\":true}")).isFalse();
        assertThat(service.failExecution(issued.pendingActionId(), firstAttempt.attemptId(),
                "{\"staleFailure\":true}")).isFalse();
        AiPendingAction afterStale = repository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
        assertThat(afterStale.getStatus()).isEqualTo(AiPendingActionStatus.EXECUTING);
        assertThat(afterStale.getAttemptId()).isEqualTo(secondAttempt.attemptId());
        assertThat(afterStale.getResultJson()).isNull();

        assertThat(service.completeExecution(issued.pendingActionId(), secondAttempt.attemptId(),
                "{\"prescriptionId\":501}")).isTrue();
        AiPendingAction consumed = repository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
        assertThat(consumed.getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        assertThat(consumed.getAttemptId()).isEqualTo(secondAttempt.attemptId());
        assertThat(consumed.getResultJson()).isEqualTo("{\"prescriptionId\":501}");
        assertThat(consumed.getConsumedAt()).isNotNull();

        assertThat(service.failExecution(issued.pendingActionId(), firstAttempt.attemptId(),
                "{\"overwrite\":true}")).isFalse();
        assertThat(service.completeExecution(issued.pendingActionId(), firstAttempt.attemptId(),
                "{\"overwrite\":true}")).isFalse();
        AiPendingAction finalState = repository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
        assertThat(finalState.getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        assertThat(finalState.getResultJson()).isEqualTo("{\"prescriptionId\":501}");
    }

    @Test
    void concurrentClaimersOnlyOneWinsThePendingAction() throws Exception {
        IssuedPendingAction issued = service.createPendingAction(patientActor,
                AiPendingActionType.CREATE_REGISTRATION, null, 7L, null, 101L, Map.of("scheduleId", 101L));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Object> claimTask = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                return service.claimForExecution(issued.pendingActionId(), issued.confirmationToken());
            } catch (BusinessException ex) {
                return ex;
            }
        };
        try {
            Future<Object> first = pool.submit(claimTask);
            Future<Object> second = pool.submit(claimTask);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Object> outcomes = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            List<ClaimedPendingAction> winners = outcomes.stream()
                    .filter(ClaimedPendingAction.class::isInstance)
                    .map(ClaimedPendingAction.class::cast)
                    .toList();
            List<BusinessException> losers = outcomes.stream()
                    .filter(BusinessException.class::isInstance)
                    .map(BusinessException.class::cast)
                    .toList();
            assertThat(winners).hasSize(1);
            assertThat(losers).hasSize(1);
            assertThat(losers.get(0).getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
            assertThat(losers.get(0).getErrorCode().httpStatus().value()).isEqualTo(409);
            AiPendingAction stored = repository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
            assertThat(stored.getStatus()).isEqualTo(AiPendingActionStatus.EXECUTING);
            assertThat(stored.getAttemptId()).isEqualTo(winners.get(0).attemptId());
        } finally {
            pool.shutdownNow();
        }
    }

    private String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
