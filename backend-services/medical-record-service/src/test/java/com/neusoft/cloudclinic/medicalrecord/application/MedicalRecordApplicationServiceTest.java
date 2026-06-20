package com.neusoft.cloudclinic.medicalrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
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
import com.neusoft.cloudclinic.medicalrecord.dto.AiStreamCompletedEventRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ApplyAiFinalRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveCaseRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveChecklistRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.GenerateMedicalRecordRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordContentRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.SaveMedicalRecordRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.UpdateArchiveReadinessRequest;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveReadinessRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordDraftRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class MedicalRecordApplicationServiceTest {

    private final MedicalRecordDraftRepository draftRepository = mock(MedicalRecordDraftRepository.class);
    private final MedicalRecordRepository recordRepository = mock(MedicalRecordRepository.class);
    private final CaseArchiveRepository archiveRepository = mock(CaseArchiveRepository.class);
    private final CaseArchiveReadinessRepository readinessRepository = mock(CaseArchiveReadinessRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final MedicalRecordOutboxEventPublisher outboxEventPublisher = mock(MedicalRecordOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final MedicalRecordApplicationService service = new MedicalRecordApplicationService(
            draftRepository, recordRepository, archiveRepository, readinessRepository, inboxEventRepository,
            outboxEventPublisher, idempotencyService, new ObjectMapper(), aiSceneClient);

    MedicalRecordApplicationServiceTest() {
        when(aiSceneClient.invoke(any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(new AiSceneClient.AiSceneInvokeResponse(701L, "AIR701", "MEDICAL_RECORD_DRAFT",
                        "SUCCEEDED", "SPRING_AI", "record-v1", true,
                        Map.of("chiefComplaint", "咳嗽三天", "presentIllness", "咳嗽伴低热",
                                "diagnosis", "上呼吸道感染", "treatmentAdvice", "按医嘱治疗"),
                        List.of(), Map.of()));
    }

    @Test
    void generateDraftCreatesOrUpdatesAiMedicalRecordDraft() {
        when(draftRepository.findTopByVisitCaseIdOrderByIdDesc(80001L)).thenReturn(Optional.empty());
        when(draftRepository.save(any(MedicalRecordDraft.class))).thenAnswer(invocation -> {
            MedicalRecordDraft saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        var response = service.generateDraft(staffUser(), generateRequest(false));

        assertThat(response.id()).isEqualTo(101L);
        assertThat(response.status()).isEqualTo(MedicalRecordDraftStatus.READY);
        assertThat(response.aiRecordId()).isEqualTo("AIR701");
        assertThat(response.chiefComplaint()).isEqualTo("咳嗽三天");
        verify(draftRepository).save(any(MedicalRecordDraft.class));
    }

    @Test
    void generateDraftRequiresDoctorOrAdminIdentity() {
        assertThatThrownBy(() -> service.generateDraft(patientUser(), generateRequest(false)))
                .isInstanceOf(BusinessException.class);

        verify(aiSceneClient, never()).invoke(any(), any(), any(), any(), any(), any(), anyBoolean());
        verify(draftRepository, never()).save(any());
    }

    @Test
    void aiFinalWritesBackDraftButDoesNotCreateConfirmedMedicalRecord() {
        MedicalRecordDraft draft = draft(101L);
        when(draftRepository.findById(101L)).thenReturn(Optional.of(draft));

        var response = service.applyAiFinal(new ApplyAiFinalRequest(101L, "ai-final-1", true, false, content("最终诊断")));

        assertThat(response.status()).isEqualTo(MedicalRecordDraftStatus.READY);
        assertThat(response.finalWrittenAt()).isNotNull();
        assertThat(response.diagnosis()).isEqualTo("最终诊断");
        org.mockito.Mockito.verifyNoInteractions(recordRepository);
    }

    @Test
    void aiStreamCompletedEventCreatesReadyDraftAndRecordsInboxProcessed() {
        when(inboxEventRepository.existsByEventIdAndHandlerName("evt-ai-stream-1",
                "medical-record.ai-stream-completed")).thenReturn(false);
        when(draftRepository.findTopByVisitCaseIdOrderByIdDesc(80001L)).thenReturn(Optional.empty());
        when(draftRepository.save(any(MedicalRecordDraft.class))).thenAnswer(invocation -> {
            MedicalRecordDraft saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        var response = service.applyAiStreamCompleted(aiStreamCompletedEvent("evt-ai-stream-1"));

        assertThat(response.status()).isEqualTo(MedicalRecordDraftStatus.READY);
        assertThat(response.visitCaseId()).isEqualTo(80001L);
        assertThat(response.patientId()).isEqualTo(1001L);
        assertThat(response.aiRecordId()).isEqualTo("AIR0001");
        assertThat(response.aiStreamSessionId()).isEqualTo("AIS0001");
        assertThat(response.chiefComplaint()).isEqualTo("咳嗽三天");
        assertThat(response.diagnosis()).isEqualTo("上呼吸道感染");
        assertThat(response.finalWrittenAt()).isNotNull();

        ArgumentCaptor<InboxEvent> inboxCaptor = ArgumentCaptor.forClass(InboxEvent.class);
        verify(inboxEventRepository).save(inboxCaptor.capture());
        assertThat(inboxCaptor.getValue().getEventId()).isEqualTo("evt-ai-stream-1");
        assertThat(inboxCaptor.getValue().getHandlerName()).isEqualTo("medical-record.ai-stream-completed");
        assertThat(inboxCaptor.getValue().getSourceService()).isEqualTo("ai-service");
        assertThat(inboxCaptor.getValue().getStatus()).isEqualTo(InboxStatus.PROCESSED);
        assertThat(inboxCaptor.getValue().getProcessedAt()).isNotNull();
    }

    @Test
    void aiStreamCompletedDuplicateEventReturnsExistingDraftWithoutRewrite() {
        MedicalRecordDraft draft = draft(101L);
        draft.setStatus(MedicalRecordDraftStatus.READY);
        draft.setDiagnosis("上呼吸道感染");
        when(inboxEventRepository.existsByEventIdAndHandlerName("evt-ai-stream-1",
                "medical-record.ai-stream-completed")).thenReturn(true);
        when(draftRepository.findTopByVisitCaseIdOrderByIdDesc(80001L)).thenReturn(Optional.of(draft));

        var response = service.applyAiStreamCompleted(aiStreamCompletedEvent("evt-ai-stream-1"));

        assertThat(response.id()).isEqualTo(101L);
        assertThat(response.status()).isEqualTo(MedicalRecordDraftStatus.READY);
        assertThat(response.diagnosis()).isEqualTo("上呼吸道感染");
        org.mockito.Mockito.verify(draftRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void doctorConfirmsDraftAndSavesFormalMedicalRecord() {
        MedicalRecordDraft draft = draft(101L);
        when(draftRepository.findById(101L)).thenReturn(Optional.of(draft));
        when(recordRepository.findByVisitCaseId(80001L)).thenReturn(Optional.empty());
        when(recordRepository.save(any(MedicalRecord.class))).thenAnswer(invocation -> {
            MedicalRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 201L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        stubIdempotency();

        var record = service.saveConfirmed(staffUser(), saveRequest(), "medical-record-save-1");

        assertThat(record.id()).isEqualTo(201L);
        assertThat(record.status()).isEqualTo(MedicalRecordStatus.CONFIRMED);
        assertThat(record.confirmedByStaffId()).isEqualTo(301L);
        assertThat(draft.getStatus()).isEqualTo(MedicalRecordDraftStatus.CONFIRMED);
    }

    @Test
    void saveConfirmedRequiresDoctorOrAdminIdentity() {
        stubIdempotency();

        assertThatThrownBy(() -> service.saveConfirmed(patientUser(), saveRequest(), "medical-record-save-patient"))
                .isInstanceOf(BusinessException.class);

        verify(recordRepository, never()).save(any());
    }

    @Test
    void compatibleListAndDetailUseSameFormalRecordModel() {
        MedicalRecord record = record(201L, MedicalRecordStatus.CONFIRMED);
        when(recordRepository.findByVisitCaseIdOrderByCreatedAtDesc(80001L)).thenReturn(List.of(record));
        when(recordRepository.findById(201L)).thenReturn(Optional.of(record));

        assertThat(service.list(staffUser(), 80001L)).extracting("id").containsExactly(201L);
        assertThat(service.detail(staffUser(), 201L).visitCaseId()).isEqualTo(80001L);
        assertThat(service.detail(patientUser(), 201L).visitCaseId()).isEqualTo(80001L);
    }

    @Test
    void doctorCanListFormalRecordsByPatientIdOrNumericKeyword() {
        MedicalRecord record = record(201L, MedicalRecordStatus.CONFIRMED);
        when(recordRepository.findByPatientIdOrderByCreatedAtDesc(1001L)).thenReturn(List.of(record));

        assertThat(service.list(staffUser(), null, 1001L, null)).extracting("id").containsExactly(201L);
        assertThat(service.list(staffUser(), null, null, "1001")).extracting("id").containsExactly(201L);
    }

    @Test
    void doctorCanListFormalRecordsByPatientNameKeyword() {
        MedicalRecord record = record(201L, MedicalRecordStatus.CONFIRMED);
        when(recordRepository.findByPatientNameContainingIgnoreCaseOrderByCreatedAtDesc("陈晓"))
                .thenReturn(List.of(record));

        assertThat(service.list(staffUser(), null, null, "陈晓")).extracting("id").containsExactly(201L);
    }

    @Test
    void patientCannotListOtherPatientRecords() {
        assertThatThrownBy(() -> service.list(patientUser(), null, 1002L, null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.list(patientUser(), null, null, "1002"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void anonymousCannotListOrReadMedicalRecords() {
        MedicalRecord record = record(201L, MedicalRecordStatus.CONFIRMED);
        when(recordRepository.findById(201L)).thenReturn(Optional.of(record));

        assertThatThrownBy(() -> service.list(null, null, 1001L, null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.detail(null, 201L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void patientCannotReadOtherPatientRecordDetail() {
        MedicalRecord record = record(201L, MedicalRecordStatus.CONFIRMED);
        record.setPatientId(1002L);
        when(recordRepository.findById(201L)).thenReturn(Optional.of(record));

        assertThatThrownBy(() -> service.detail(patientUser(), 201L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void archiveCheckReturnsBlockingAndWarningIssues() {
        when(recordRepository.findByVisitCaseId(80001L)).thenReturn(Optional.of(record(201L, MedicalRecordStatus.CONFIRMED)));
        when(readinessRepository.findByVisitCaseId(80001L)).thenReturn(Optional.of(readiness(false, true, false, true, false)));
        when(archiveRepository.findByVisitCaseId(80001L)).thenReturn(Optional.empty());
        when(archiveRepository.save(any(CaseArchive.class))).thenAnswer(invocation -> {
            CaseArchive saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 301L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        var checked = service.checkArchive(staffUser(), 80001L,
                new ArchiveChecklistRequest(false, true, false, true, false, true, true, true));

        assertThat(checked.blocking()).extracting("code")
                .contains("UNPAID", "REFUND_IN_PROGRESS", "RESULT_NOT_COMPLETED", "DISPENSE_NOT_COMPLETED");
        assertThat(checked.warnings()).extracting("severity").containsOnly(ArchiveIssueSeverity.WARNING);
    }

    @Test
    void archiveCheckIgnoresClientCompletionBooleansAndBlocksWhenServerFactsMissing() {
        when(recordRepository.findByVisitCaseId(80001L)).thenReturn(Optional.of(record(201L, MedicalRecordStatus.CONFIRMED)));
        when(readinessRepository.findByVisitCaseId(80001L)).thenReturn(Optional.empty());
        when(archiveRepository.findByVisitCaseId(80001L)).thenReturn(Optional.empty());
        when(archiveRepository.save(any(CaseArchive.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var checked = service.checkArchive(staffUser(), 80001L,
                new ArchiveChecklistRequest(true, false, true, true, true, false, false, false));

        assertThat(checked.blocking()).extracting("code")
                .contains("UNPAID", "REFUND_IN_PROGRESS", "RESULT_NOT_COMPLETED", "DISPENSE_NOT_COMPLETED");
    }

    @Test
    void archiveCheckRequiresDoctorOrAdminIdentity() {
        assertThatThrownBy(() -> service.checkArchive(patientUser(), 80001L,
                new ArchiveChecklistRequest(false, false, false, false, false, false, false, false)))
                .isInstanceOf(BusinessException.class);

        verify(archiveRepository, never()).save(any());
    }

    @Test
    void archiveReadinessUpdatePersistsServerFactsForArchiveCheck() {
        when(readinessRepository.findByVisitCaseId(80001L)).thenReturn(Optional.empty());
        when(readinessRepository.save(any(CaseArchiveReadiness.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.updateArchiveReadiness(new UpdateArchiveReadinessRequest(80001L,
                true, false, true, true, true, Map.of("producer", "billing-service")));

        ArgumentCaptor<CaseArchiveReadiness> captor = ArgumentCaptor.forClass(CaseArchiveReadiness.class);
        verify(readinessRepository).save(captor.capture());
        assertThat(captor.getValue().getVisitCaseId()).isEqualTo(80001L);
        assertThat(captor.getValue().getPaymentCompleted()).isTrue();
        assertThat(captor.getValue().getRefundInProgress()).isFalse();
        assertThat(captor.getValue().getMedicalTechResultCompleted()).isTrue();
        assertThat(captor.getValue().getTreatmentCompleted()).isTrue();
        assertThat(captor.getValue().getDispenseCompleted()).isTrue();
        assertThat(captor.getValue().getSourceSnapshot()).contains("billing-service");
        assertThat(captor.getValue().getLastFactAt()).isNotNull();
    }

    @Test
    void archiveRejectsWhenBlockingExists() {
        when(recordRepository.findByVisitCaseId(80001L)).thenReturn(Optional.of(record(201L, MedicalRecordStatus.CONFIRMED)));
        when(readinessRepository.findByVisitCaseId(80001L)).thenReturn(Optional.of(readiness(false, false, true, true, true)));
        when(archiveRepository.findByVisitCaseId(80001L)).thenReturn(Optional.empty());
        when(archiveRepository.save(any(CaseArchive.class))).thenAnswer(invocation -> invocation.getArgument(0));

        stubIdempotency();

        assertThatThrownBy(() -> service.archive(staffUser(), new ArchiveCaseRequest(80001L,
                new ArchiveChecklistRequest(false, false, true, true, true, false, false, false)),
                "case-archive-blocking-1"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void archiveSucceedsWithoutBlockingAndPublishesCaseArchivedEvent() {
        MedicalRecord record = record(201L, MedicalRecordStatus.CONFIRMED);
        CaseArchive archive = archive(301L);
        when(recordRepository.findByVisitCaseId(80001L)).thenReturn(Optional.of(record));
        when(readinessRepository.findByVisitCaseId(80001L)).thenReturn(Optional.of(readiness(true, false, true, true, true)));
        when(archiveRepository.findByVisitCaseId(80001L))
                .thenReturn(Optional.of(archive))
                .thenReturn(Optional.of(archive));
        when(archiveRepository.save(any(CaseArchive.class))).thenAnswer(invocation -> invocation.getArgument(0));

        stubIdempotency();

        var archived = service.archive(staffUser(), new ArchiveCaseRequest(80001L,
                new ArchiveChecklistRequest(true, false, true, true, true, false, true, true)),
                "case-archive-1");

        assertThat(archived.status()).isEqualTo(CaseArchiveStatus.ARCHIVED);
        assertThat(record.getStatus()).isEqualTo(MedicalRecordStatus.ARCHIVED);
        verify(outboxEventPublisher).publish(eq("CaseArchivedEvent"), eq("CaseArchive"), eq(301L),
                eq(0L), eq("medical-record.case.archived.v1"), anyMap());
    }

    private GenerateMedicalRecordRequest generateRequest(boolean degraded) {
        return new GenerateMedicalRecordRequest(80001L, 1001L, "陈晓", 301L, 12L, "ai-1", "stream-1",
                "visit snapshot", true, degraded, content("上呼吸道感染"));
    }

    private AiStreamCompletedEventRequest aiStreamCompletedEvent(String eventId) {
        return new AiStreamCompletedEventRequest(eventId, "AiStreamCompletedEvent", "ai-service", "trace-1",
                "VISIT", "80001", 0, "ai-stream-completed:AIS0001", "MEDICAL_RECORD_DRAFT",
                1L, "AIR0001", 2L, "AIS0001", 1001L, 301L,
                "主诉：咳嗽三天。诊断：上呼吸道感染。",
                Map.of("chiefComplaint", "咳嗽三天", "presentIllness", "咳嗽伴低热",
                        "diagnosis", "上呼吸道感染", "treatmentAdvice", "按医嘱治疗"),
                true, false, Map.of("provider", "ai-service-test-provider"));
    }

    private SaveMedicalRecordRequest saveRequest() {
        return new SaveMedicalRecordRequest(101L, 80001L, 1001L, "陈晓", 301L, 12L, content("上呼吸道感染"));
    }

    private MedicalRecordContentRequest content(String diagnosis) {
        return new MedicalRecordContentRequest("咳嗽三天", "咳嗽伴低热", "无特殊既往史",
                "咽部充血", "血常规轻度异常", "已完成处方和发药", diagnosis, "按医嘱治疗");
    }

    private MedicalRecordDraft draft(Long id) {
        MedicalRecordDraft draft = new MedicalRecordDraft();
        ReflectionTestUtils.setField(draft, "id", id);
        ReflectionTestUtils.setField(draft, "version", 0L);
        draft.setDraftNo("MRD" + id);
        draft.setVisitCaseId(80001L);
        draft.setPatientId(1001L);
        draft.setStatus(MedicalRecordDraftStatus.GENERATING);
        return draft;
    }

    private MedicalRecord record(Long id, MedicalRecordStatus status) {
        MedicalRecord record = new MedicalRecord();
        ReflectionTestUtils.setField(record, "id", id);
        ReflectionTestUtils.setField(record, "version", 0L);
        record.setRecordNo("MR" + id);
        record.setVisitCaseId(80001L);
        record.setPatientId(1001L);
        record.setPatientName("陈晓");
        record.setDoctorStaffId(301L);
        record.setStatus(status);
        record.setDiagnosis("上呼吸道感染");
        return record;
    }

    private CaseArchive archive(Long id) {
        CaseArchive archive = new CaseArchive();
        ReflectionTestUtils.setField(archive, "id", id);
        ReflectionTestUtils.setField(archive, "version", 0L);
        archive.setArchiveNo("CA" + id);
        archive.setVisitCaseId(80001L);
        archive.setMedicalRecordId(201L);
        archive.setPatientId(1001L);
        archive.setDoctorStaffId(301L);
        archive.setStatus(CaseArchiveStatus.CHECKED);
        archive.setBlockingJson("[]");
        archive.setWarningJson("[]");
        return archive;
    }

    private CaseArchiveReadiness readiness(boolean paid, boolean refunding, boolean techDone,
            boolean treatmentDone, boolean dispensed) {
        CaseArchiveReadiness readiness = new CaseArchiveReadiness();
        readiness.setVisitCaseId(80001L);
        readiness.setPaymentCompleted(paid);
        readiness.setRefundInProgress(refunding);
        readiness.setMedicalTechResultCompleted(techDone);
        readiness.setTreatmentCompleted(treatmentDone);
        readiness.setDispenseCompleted(dispensed);
        return readiness;
    }

    private CurrentUserInfo staffUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                301L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"), 1001L,
                null, null, null, "default", 1L, 1L);
    }

    @SuppressWarnings("unchecked")
    private void stubIdempotency() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> ((Supplier<Object>) invocation.getArgument(5)).get());
    }
}
