package com.neusoft.cloudclinic.medicalrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.domain.IdempotencyRecord;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.IdempotencyRecordRepository;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchive;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveReadiness;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveStatus;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordStatus;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveReadinessPreviewResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveIssueResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordContentRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.VisitCaseSnapshot;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveReadinessRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordDraftRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordRepository;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * T4-3 internal contract tests: the readiness preview must stay read-only, save-and-archive is
 * state driven (fresh save, resume from SAVED_PENDING_ARCHIVE, idempotent replay when archived) and
 * cross-doctor access must be rejected with 403.
 */
class MedicalRecordApplicationServiceAiTest {

    private static final Long VISIT_CASE_ID = 7001L;
    private static final Long DOCTOR_STAFF_ID = 77L;

    private final MedicalRecordDraftRepository draftRepository = mock(MedicalRecordDraftRepository.class);
    private final MedicalRecordRepository recordRepository = mock(MedicalRecordRepository.class);
    private final CaseArchiveRepository archiveRepository = mock(CaseArchiveRepository.class);
    private final CaseArchiveReadinessRepository readinessRepository = mock(CaseArchiveReadinessRepository.class);
    private final MedicalRecordOutboxEventPublisher outboxEventPublisher = mock(MedicalRecordOutboxEventPublisher.class);
    private final IdempotencyRecordRepository keys = mock(IdempotencyRecordRepository.class);
    private final IdempotencyService idempotencyService = spy(new IdempotencyService(keys,
            new ObjectMapper().findAndRegisterModules()));
    private final OutpatientServiceClient outpatientServiceClient = mock(OutpatientServiceClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);

    private final AtomicReference<MedicalRecord> recordHolder = new AtomicReference<>();
    private final AtomicReference<CaseArchive> archiveHolder = new AtomicReference<>();

    private final MedicalRecordApplicationService service = new MedicalRecordApplicationService(
            draftRepository,
            recordRepository,
            archiveRepository,
            readinessRepository,
            mock(InboxEventRepository.class),
            outboxEventPublisher,
            idempotencyService,
            new ObjectMapper().findAndRegisterModules(),
            mock(AiSceneClient.class),
            notificationPublishClient,
            outpatientServiceClient);

    @BeforeEach
    void setUp() {
        var snapshots = new HashMap<String, IdempotencyRecord>();
        when(keys.findByIdempotencyKey(anyString())).thenAnswer(i -> Optional.ofNullable(snapshots.get(i.getArgument(0))));
        when(keys.saveAndFlush(any(IdempotencyRecord.class))).thenAnswer(invocation -> {
            IdempotencyRecord saved = invocation.getArgument(0);
            snapshots.put(saved.getIdempotencyKey(), saved);
            return saved;
        });
        when(outpatientServiceClient.getVisitCase(eq(VISIT_CASE_ID), anyString()))
                .thenReturn(new VisitCaseSnapshot(VISIT_CASE_ID, "V202612180001", 900L, 100L, "张三", 2L, "内科",
                        30L, DOCTOR_STAFF_ID, "李医生", LocalDate.of(2026, 12, 18), 800L, "IN_CONSULTATION", 1L));
        when(recordRepository.findByVisitCaseId(VISIT_CASE_ID))
                .thenAnswer(invocation -> Optional.ofNullable(recordHolder.get()));
        when(recordRepository.save(any(MedicalRecord.class))).thenAnswer(invocation -> {
            MedicalRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                ReflectionTestUtils.setField(record, "id", 6001L);
            }
            recordHolder.set(record);
            return record;
        });
        when(archiveRepository.findByVisitCaseId(VISIT_CASE_ID))
                .thenAnswer(invocation -> Optional.ofNullable(archiveHolder.get()));
        when(archiveRepository.save(any(CaseArchive.class))).thenAnswer(invocation -> {
            CaseArchive archive = invocation.getArgument(0);
            if (archive.getId() == null) {
                ReflectionTestUtils.setField(archive, "id", 9101L);
            }
            archiveHolder.set(archive);
            return archive;
        });
        when(outpatientServiceClient.applyCaseArchived(any())).thenReturn(true);
    }

    @Test
    void previewArchiveReadinessIsReadOnlyAndSeparatesRecordFromExternalBlocking() {
        recordHolder.set(record(MedicalRecordStatus.CONFIRMED));
        when(readinessRepository.findByVisitCaseId(VISIT_CASE_ID)).thenReturn(Optional.empty());

        ArchiveReadinessPreviewResponse preview = service.previewArchiveReadiness(doctorActor(DOCTOR_STAFF_ID),
                VISIT_CASE_ID);

        assertThat(preview.recordConfirmed()).isTrue();
        assertThat(preview.recordId()).isEqualTo(6001L);
        assertThat(preview.recordVersion()).isZero();
        assertThat(preview.externalBlocking()).extracting(ArchiveIssueResponse::code).containsExactly("UNPAID");
        assertThat(preview.externalBlocking()).extracting(ArchiveIssueResponse::code)
                .doesNotContain("MEDICAL_RECORD_NOT_CONFIRMED");
        assertThat(preview.archiveStatus()).isNull();
        verify(archiveRepository, never()).save(any(CaseArchive.class));
        verify(readinessRepository, never()).save(any(CaseArchiveReadiness.class));
        verify(recordRepository, never()).save(any(MedicalRecord.class));
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void previewKeepsMissingRecordInsideRecordDimensionOnly() {
        when(readinessRepository.findByVisitCaseId(VISIT_CASE_ID))
                .thenReturn(Optional.of(readiness(true, false, true, true)));

        ArchiveReadinessPreviewResponse preview = service.previewArchiveReadiness(doctorActor(DOCTOR_STAFF_ID),
                VISIT_CASE_ID);

        assertThat(preview.recordConfirmed()).isFalse();
        assertThat(preview.recordId()).isNull();
        assertThat(preview.recordVersion()).isNull();
        assertThat(preview.externalBlocking()).extracting(ArchiveIssueResponse::code)
                .containsExactly("RESULT_NOT_COMPLETED");
        verify(archiveRepository, never()).save(any(CaseArchive.class));
    }

    @Test
    void previewRejectsAnotherDoctorVisit() {
        assertThatThrownBy(() -> service.previewArchiveReadiness(doctorActor(99L), VISIT_CASE_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(recordRepository, archiveRepository, readinessRepository);
    }

    @Test
    void createReplayAndVersionedContinuationArchiveOnlyOnce() {
        doAnswer(invocation -> {
            MedicalRecord stored = recordHolder.get();
            ReflectionTestUtils.setField(stored, "version", stored.getStatus() == MedicalRecordStatus.ARCHIVED ? 1L : 0L);
            return null;
        }).when(recordRepository).flush();
        var actor = doctorActor(DOCTOR_STAFF_ID);
        var create = new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, content(), "CREATE_AND_ARCHIVE", null, null);
        var pending = service.saveAndArchiveForAi(actor, create, "create");
        assertThat(pending.status()).isEqualTo("SAVED_PENDING_ARCHIVE");
        assertThat(pending.recordVersion()).isZero();
        when(readinessRepository.findByVisitCaseId(VISIT_CASE_ID)).thenReturn(Optional.of(readiness(true, true, true, true)));
        assertThat(service.saveAndArchiveForAi(actor, create, "create")).isEqualTo(pending);
        assertThatThrownBy(() -> service.saveAndArchiveForAi(actor, create, "other"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));
        verifyNoInteractions(outboxEventPublisher);

        var resume = new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, null, "ARCHIVE_EXISTING",
                pending.recordId(), pending.recordVersion());
        var archived = service.saveAndArchiveForAi(actor, resume, "resume");
        assertThat(archived.status()).isEqualTo("ARCHIVED");
        assertThat(archived.savedNow()).isFalse();
        assertThat(archived.recordId()).isEqualTo(pending.recordId());
        assertThat(archived.recordVersion()).isEqualTo(1L);
        assertThat(service.saveAndArchiveForAi(actor, resume, "resume")).isEqualTo(archived);
        verify(recordRepository).save(any(MedicalRecord.class));
        verify(outboxEventPublisher).publish(eq("CaseArchivedEvent"), any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({"6001,", "6001,1", "6002,0", ",0"})
    void continuationRejectsMissingOrChangedIdentityBeforeArchiveCheck(Long id, Long version) {
        recordHolder.set(record(MedicalRecordStatus.CONFIRMED));
        var request = new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, null, "ARCHIVE_EXISTING", id, version);
        assertThatThrownBy(() -> service.saveAndArchiveForAi(doctorActor(DOCTOR_STAFF_ID), request, "resume"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));
        verifyNoInteractions(archiveRepository, outboxEventPublisher);
        verify(recordRepository, never()).save(any());
    }

    @Test
    void saveAndArchiveSavesThenArchivesWhenNoExternalBlocking() {
        when(readinessRepository.findByVisitCaseId(VISIT_CASE_ID))
                .thenReturn(Optional.of(readiness(true, true, true, true)));

        AiSaveAndArchiveResponse response = service.saveAndArchiveForAi(doctorActor(DOCTOR_STAFF_ID),
                new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, content()), "agent:pa-1:emr");

        assertThat(response.status()).isEqualTo(AiSaveAndArchiveResponse.STATUS_ARCHIVED);
        assertThat(response.savedNow()).isTrue();
        assertThat(response.recordId()).isEqualTo(6001L);
        assertThat(response.archiveId()).isEqualTo(9101L);
        assertThat(recordHolder.get().getStatus()).isEqualTo(MedicalRecordStatus.ARCHIVED);
        assertThat(recordHolder.get().getPatientId()).isEqualTo(100L);
        assertThat(recordHolder.get().getDoctorStaffId()).isEqualTo(DOCTOR_STAFF_ID);
        assertThat(recordHolder.get().getPatientName()).isEqualTo("张三");
        assertThat(archiveHolder.get().getStatus()).isEqualTo(CaseArchiveStatus.ARCHIVED);

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(idempotencyService, org.mockito.Mockito.times(2))
                .execute(keys.capture(), any(), any(), any(), any(), any());
        assertThat(keys.getAllValues()).containsExactly("agent:pa-1:emr:save", "agent:pa-1:emr:archive");
    }

    @Test
    void saveAndArchiveResumesFromSavedPendingArchiveWithoutSavingAgain() {
        recordHolder.set(record(MedicalRecordStatus.CONFIRMED));
        when(readinessRepository.findByVisitCaseId(VISIT_CASE_ID))
                .thenReturn(Optional.of(readiness(true, true, false, true)));

        AiSaveAndArchiveResponse response = service.saveAndArchiveForAi(doctorActor(DOCTOR_STAFF_ID),
                new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, content()), "agent:pa-2:emr");

        assertThat(response.status()).isEqualTo(AiSaveAndArchiveResponse.STATUS_SAVED_PENDING_ARCHIVE);
        assertThat(response.savedNow()).isFalse();
        assertThat(response.recordId()).isEqualTo(6001L);
        assertThat(response.blocking()).extracting(ArchiveIssueResponse::code)
                .containsExactly("RESULT_NOT_COMPLETED");
        verify(recordRepository, never()).save(any(MedicalRecord.class));
        // Only the archive sub-step is attempted; the save sub-key is never used.
        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(idempotencyService, org.mockito.Mockito.times(0))
                .execute(eq("agent:pa-2:emr:save"), any(), any(), any(), any(), any());
        assertThat(keys.getAllValues()).isEmpty();
        assertThat(archiveHolder.get().getStatus()).isEqualTo(CaseArchiveStatus.CHECKED);
    }

    @Test
    void saveAndArchiveReturnsArchivedReplayForAlreadyArchivedCase() {
        recordHolder.set(record(MedicalRecordStatus.ARCHIVED));
        CaseArchive archived = new CaseArchive();
        ReflectionTestUtils.setField(archived, "id", 9200L);
        archived.setArchiveNo("CA9200");
        archived.setVisitCaseId(VISIT_CASE_ID);
        archived.setStatus(CaseArchiveStatus.ARCHIVED);
        archiveHolder.set(archived);
        when(readinessRepository.findByVisitCaseId(VISIT_CASE_ID))
                .thenReturn(Optional.of(readiness(true, true, true, true)));

        AiSaveAndArchiveResponse response = service.saveAndArchiveForAi(doctorActor(DOCTOR_STAFF_ID),
                new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, content()), "agent:pa-3:emr");

        assertThat(response.status()).isEqualTo(AiSaveAndArchiveResponse.STATUS_ARCHIVED);
        assertThat(response.archiveId()).isEqualTo(9200L);
        assertThat(response.archiveNo()).isEqualTo("CA9200");
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
        verify(archiveRepository, never()).save(any(CaseArchive.class));
    }

    @Test
    void saveAndArchiveRejectsCrossDoctorVisitBeforeWriting() {
        assertThatThrownBy(() -> service.saveAndArchiveForAi(doctorActor(99L),
                new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, content()), "agent:pa-4:emr"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        verify(recordRepository, never()).save(any(MedicalRecord.class));
        verifyNoInteractions(idempotencyService);
    }

    @Test
    void saveAndArchiveRejectsExistingRecordOwnedByAnotherDoctor() {
        MedicalRecord foreign = record(MedicalRecordStatus.CONFIRMED);
        foreign.setDoctorStaffId(88L);
        recordHolder.set(foreign);
        when(readinessRepository.findByVisitCaseId(VISIT_CASE_ID))
                .thenReturn(Optional.of(readiness(true, true, true, true)));

        assertThatThrownBy(() -> service.saveAndArchiveForAi(doctorActor(DOCTOR_STAFF_ID),
                new AiSaveAndArchiveRequest(null, VISIT_CASE_ID, content()), "agent:pa-5:emr"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("medical record belongs to another doctor");

        verify(recordRepository, never()).save(any(MedicalRecord.class));
    }

    private CaseArchiveReadiness readiness(boolean payment, boolean resultDone, boolean treatmentDone,
            boolean dispensed) {
        CaseArchiveReadiness readiness = new CaseArchiveReadiness();
        readiness.setVisitCaseId(VISIT_CASE_ID);
        readiness.setPaymentCompleted(payment);
        readiness.setRefundInProgress(false);
        readiness.setMedicalTechResultCompleted(resultDone);
        readiness.setTreatmentCompleted(treatmentDone);
        readiness.setDispenseCompleted(dispensed);
        return readiness;
    }

    private MedicalRecord record(MedicalRecordStatus status) {
        MedicalRecord record = new MedicalRecord();
        ReflectionTestUtils.setField(record, "id", 6001L);
        ReflectionTestUtils.setField(record, "version", 0L);
        record.setRecordNo("MR6001");
        record.setVisitCaseId(VISIT_CASE_ID);
        record.setPatientId(100L);
        record.setPatientName("张三");
        record.setDoctorStaffId(DOCTOR_STAFF_ID);
        record.setDepartmentId(2L);
        record.setStatus(status);
        return record;
    }

    private MedicalRecordContentRequest content() {
        return new MedicalRecordContentRequest("咳嗽三天", "干咳，无发热", "无特殊病史", "咽部充血",
                "血常规正常", "对症治疗", "急性上呼吸道感染 (J06.9)", "多饮水，必要时复诊");
    }

    private InternalActorEnvelope doctorActor(Long staffId) {
        return new InternalActorEnvelope(20L, "DOCTOR", staffId, null, 100L, staffId, "default");
    }

}
