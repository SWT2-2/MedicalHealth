package com.neusoft.cloudclinic.medicalrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicalrecord.domain.ArchiveIssueSeverity;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchive;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveReadiness;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveStatus;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordDraft;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordDraftStatus;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordStatus;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveCaseRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveChecklistRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.AiStreamCompletedEventRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.CaseArchiveResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.VisitCaseSnapshot;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveReadinessRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordDraftRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordRepository;
import java.util.Optional;
import java.util.Set;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import com.neusoft.cloudclinic.common.exception.BusinessException;

class MedicalRecordApplicationServiceArchiveTest {

    private final MedicalRecordDraftRepository draftRepository = mock(MedicalRecordDraftRepository.class);
    private final MedicalRecordRepository recordRepository = mock(MedicalRecordRepository.class);
    private final CaseArchiveRepository archiveRepository = mock(CaseArchiveRepository.class);
    private final CaseArchiveReadinessRepository readinessRepository = mock(CaseArchiveReadinessRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final MedicalRecordOutboxEventPublisher outboxEventPublisher = mock(MedicalRecordOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final OutpatientServiceClient outpatientServiceClient = mock(OutpatientServiceClient.class);

    private MedicalRecordApplicationService service;
    private MedicalRecord record;
    private MedicalRecordDraft draft;
    private CaseArchive archive;

    @BeforeEach
    void setUp() {
        service = new MedicalRecordApplicationService(draftRepository, recordRepository, archiveRepository,
                readinessRepository, inboxEventRepository, outboxEventPublisher, idempotencyService,
                new ObjectMapper(), aiSceneClient, notificationPublishClient, outpatientServiceClient);
        record = record();
        draft = draft();
        archive = archive();
        when(recordRepository.findByVisitCaseId(10L)).thenReturn(Optional.of(record));
        when(draftRepository.findById(20L)).thenReturn(Optional.of(draft));
        when(archiveRepository.findByVisitCaseId(10L)).thenReturn(Optional.of(archive));
        when(readinessRepository.findByVisitCaseId(10L)).thenReturn(Optional.of(readiness()));
        when(archiveRepository.save(any(CaseArchive.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(outpatientServiceClient.applyCaseArchived(any())).thenReturn(true);
        when(outpatientServiceClient.getVisitCase(any(), anyString()))
                .thenReturn(new VisitCaseSnapshot(10L, "VIS10", 1L, 100L, "Alice", 60L,
                        "Resp", 70L, 50L, "Doctor", null, 1L, "WAITING", 1L));
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    Supplier<?> supplier = invocation.getArgument(5);
                    return supplier.get();
                });
    }

    @Test
    void archiveStatusChecksOwnerAndReadsCheckedStateWithoutWriting() {
        var other = new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null, 99L, 60L, 70L, "default", 1, 1);
        assertThatThrownBy(() -> service.archiveStatus(other, 10L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(recordRepository, archiveRepository, readinessRepository);

        var status = service.archiveStatus(doctor(), 10L);
        assertThat(status.recordVersion()).isEqualTo(1L);
        assertThat(status.archiveStatus()).isEqualTo(CaseArchiveStatus.CHECKED);
        verify(archiveRepository, never()).save(any());
        verifyNoInteractions(outboxEventPublisher, notificationPublishClient);
    }

    @Test
    void repeatedCheckAndArchivePreserveArchivedStateAndPublishOnce() {
        var request = new ArchiveCaseRequest(10L, null);
        var original = service.archive(doctor(), request, "first");
        assertThat(service.checkArchive(doctor(), 10L, null)).isEqualTo(original);
        assertThat(service.archive(doctor(), request, "second")).isEqualTo(original);
        verify(archiveRepository).save(archive);
        verify(outboxEventPublisher).publish(any(), any(), any(), any(), any(), any());
        verify(outpatientServiceClient).applyCaseArchived(any());
        verify(notificationPublishClient).publish(any(), anyString(), anyString());
    }

    @Test
    void concurrentArchiveConflictStopsBeforeEventsOrRemoteCalls() {
        doThrow(new OptimisticLockingFailureException("stale version")).when(recordRepository).flush();
        assertThatThrownBy(() -> service.archive(doctor(), new ArchiveCaseRequest(10L, null), "race"))
                .isInstanceOf(OptimisticLockingFailureException.class);
        verifyNoInteractions(outboxEventPublisher, notificationPublishClient);
        verify(outpatientServiceClient, never()).applyCaseArchived(any());
    }

    @Test
    void checkArchiveAddsAiWarningsFromPersistedDraftEvenWhenChecklistClaimsClean() {
        CaseArchiveResponse response = service.checkArchive(doctor(),
                10L, new ArchiveChecklistRequest(true, false, true, true, true, false, false, false));

        assertThat(response.blocking()).isEmpty();
        assertThat(response.warnings())
                .extracting("code")
                .containsExactlyInAnyOrder("AI_DEGRADED", "RAG_MISSED");
    }

    @Test
    void archiveAddsNotificationWarningWhenNotificationReadModelPublishFails() {
        when(notificationPublishClient.publish(any(NotificationRequestedEventRequest.class), anyString(), anyString()))
                .thenThrow(new IllegalStateException("notification-service unavailable"));

        CaseArchiveResponse response = service.archive(doctor(),
                new ArchiveCaseRequest(10L, new ArchiveChecklistRequest(true, false, true, true, true, false, false, false)),
                "archive-key");

        assertThat(response.status()).isEqualTo(CaseArchiveStatus.ARCHIVED);
        assertThat(record.getStatus()).isEqualTo(MedicalRecordStatus.ARCHIVED);
        assertThat(response.warnings())
                .anySatisfy(issue -> {
                    assertThat(issue.severity()).isEqualTo(ArchiveIssueSeverity.WARNING);
                    assertThat(issue.code()).isEqualTo("NOTIFICATION_FAILED");
                });
        verify(outboxEventPublisher).publish(anyString(), anyString(), any(), any(), anyString(), any());
    }

    @Test
    void archiveAddsOutpatientSyncWarningWhenVisitCaseCompletionSyncFails() {
        when(outpatientServiceClient.applyCaseArchived(any())).thenReturn(false);

        CaseArchiveResponse response = service.archive(doctor(),
                new ArchiveCaseRequest(10L, new ArchiveChecklistRequest(true, false, true, true, true, false, false, false)),
                "archive-key");

        assertThat(response.status()).isEqualTo(CaseArchiveStatus.ARCHIVED);
        assertThat(response.warnings())
                .anySatisfy(issue -> {
                    assertThat(issue.severity()).isEqualTo(ArchiveIssueSeverity.WARNING);
                    assertThat(issue.code()).isEqualTo("OUTPATIENT_SYNC_FAILED");
                });
    }

    @Test
    void archiveAllowsSimpleVisitWhenNonApplicableChecklistItemsAreComplete() {
        CaseArchiveReadiness simpleReadiness = new CaseArchiveReadiness();
        simpleReadiness.setVisitCaseId(10L);
        simpleReadiness.setPaymentCompleted(true);
        simpleReadiness.setRefundInProgress(false);
        when(readinessRepository.findByVisitCaseId(10L)).thenReturn(Optional.of(simpleReadiness));

        CaseArchiveResponse response = service.archive(doctor(),
                new ArchiveCaseRequest(10L, new ArchiveChecklistRequest(true, false, true, true, true, false, false, false)),
                "archive-simple");

        assertThat(response.status()).isEqualTo(CaseArchiveStatus.ARCHIVED);
        assertThat(response.blocking()).isEmpty();
    }

    @Test
    void archiveRejectsMissingPaymentReadinessEvenWhenChecklistClaimsPaid() {
        when(readinessRepository.findByVisitCaseId(10L)).thenReturn(Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.archive(doctor(),
                new ArchiveCaseRequest(10L, new ArchiveChecklistRequest(true, false, true, true, true, false, false, false)),
                "archive-missing-payment"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void archiveChecksVisitAccessBeforeWritingArchiveCheck() {
        when(outpatientServiceClient.getVisitCase(any(), anyString()))
                .thenReturn(new VisitCaseSnapshot(10L, "VIS10", 1L, 100L, "Alice", 60L,
                        "Resp", 70L, 999L, "Other Doctor", null, 1L, "WAITING", 1L));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.archive(doctor(),
                new ArchiveCaseRequest(10L, new ArchiveChecklistRequest(true, false, true, true, true, false, false, false)),
                "archive-forbidden"))
                .isInstanceOf(BusinessException.class);

        verify(archiveRepository, never()).save(any(CaseArchive.class));
    }

    @Test
    void lateAiStreamCompletionDoesNotOverwriteConfirmedDraft() {
        draft.setStatus(MedicalRecordDraftStatus.CONFIRMED);
        draft.setChiefComplaint("医生已确认主诉");
        when(draftRepository.findTopByVisitCaseIdOrderByIdDesc(10L)).thenReturn(Optional.of(draft));
        when(inboxEventRepository.existsByEventIdAndHandlerName("ai-event-late", "medical-record.ai-stream-completed"))
                .thenReturn(false);

        var response = service.applyAiStreamCompleted(new AiStreamCompletedEventRequest(
                "ai-event-late",
                "AiStreamCompletedEvent",
                "ai-service",
                "trace-late",
                "VISIT",
                "10",
                1,
                "ai-event-late",
                "MEDICAL_RECORD_DRAFT",
                900L,
                "AIR900",
                901L,
                "STREAM901",
                100L,
                50L,
                "AI 迟到文本",
                Map.of("chiefComplaint", "AI 覆盖主诉"),
                true,
                false,
                Map.of()));

        assertThat(response.status()).isEqualTo(MedicalRecordDraftStatus.CONFIRMED);
        assertThat(response.chiefComplaint()).isEqualTo("医生已确认主诉");
        verify(draftRepository, never()).save(any(MedicalRecordDraft.class));
    }

    private MedicalRecord record() {
        MedicalRecord value = new MedicalRecord();
        ReflectionTestUtils.setField(value, "id", 30L);
        ReflectionTestUtils.setField(value, "version", 1L);
        value.setRecordNo("MR001");
        value.setDraftId(20L);
        value.setVisitCaseId(10L);
        value.setPatientId(100L);
        value.setPatientName("Alice");
        value.setDoctorStaffId(50L);
        value.setDepartmentId(60L);
        value.setStatus(MedicalRecordStatus.CONFIRMED);
        return value;
    }

    private MedicalRecordDraft draft() {
        MedicalRecordDraft value = new MedicalRecordDraft();
        ReflectionTestUtils.setField(value, "id", 20L);
        value.setDraftNo("MRD001");
        value.setVisitCaseId(10L);
        value.setPatientId(100L);
        value.setDoctorStaffId(50L);
        value.setStatus(MedicalRecordDraftStatus.AI_DEGRADED);
        value.setAiDegraded(true);
        value.setRagHit(false);
        return value;
    }

    private CaseArchive archive() {
        CaseArchive value = new CaseArchive();
        ReflectionTestUtils.setField(value, "id", 40L);
        ReflectionTestUtils.setField(value, "version", 1L);
        value.setArchiveNo("CA001");
        value.setVisitCaseId(10L);
        value.setStatus(CaseArchiveStatus.CHECKED);
        return value;
    }

    private CaseArchiveReadiness readiness() {
        CaseArchiveReadiness value = new CaseArchiveReadiness();
        value.setVisitCaseId(10L);
        value.setPaymentCompleted(true);
        value.setRefundInProgress(false);
        value.setMedicalTechResultCompleted(true);
        value.setTreatmentCompleted(true);
        value.setDispenseCompleted(true);
        return value;
    }

    private CurrentUserInfo doctor() {
        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, 50L, 60L, 70L,
                "default", 1, 1);
    }
}
