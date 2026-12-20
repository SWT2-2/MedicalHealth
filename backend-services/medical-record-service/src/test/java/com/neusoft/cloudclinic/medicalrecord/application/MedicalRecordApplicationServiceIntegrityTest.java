package com.neusoft.cloudclinic.medicalrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.util.ContentDigestUtil;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordIntegrityResponse;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveReadinessRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordDraftRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class MedicalRecordApplicationServiceIntegrityTest {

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

    @BeforeEach
    void setUp() {
        service = new MedicalRecordApplicationService(draftRepository, recordRepository, archiveRepository,
                readinessRepository, inboxEventRepository, outboxEventPublisher, idempotencyService,
                new ObjectMapper(), aiSceneClient, notificationPublishClient, outpatientServiceClient);
    }

    @Test
    void returnsStableMd5DigestForRecordCoreText() {
        MedicalRecord record = record(42L, 60L, 100L);
        when(recordRepository.findById(42L)).thenReturn(Optional.of(record));

        MedicalRecordIntegrityResponse response = service.integrity(doctor(60L), 42L);

        assertThat(response.recordId()).isEqualTo(42L);
        assertThat(response.digestAlgorithm()).isEqualTo("MD5");
        assertThat(response.contentDigest())
                .isEqualTo(ContentDigestUtil.md5Hex(MedicalRecordApplicationService.coreText(record)))
                .hasSize(32);
        assertThat(response.verified()).isTrue();
        assertThat(Instant.parse(response.checkedAt())).isNotNull();
    }

    @Test
    void changedClinicalTextBreaksTheOriginalDigest() {
        MedicalRecord record = record(42L, 60L, 100L);
        String originalDigest = ContentDigestUtil.md5Hex(MedicalRecordApplicationService.coreText(record));
        record.setDiagnosis("急性支气管炎（已修改）");

        String changedDigest = ContentDigestUtil.md5Hex(MedicalRecordApplicationService.coreText(record));

        assertThat(changedDigest).isNotEqualTo(originalDigest);
        assertThat(ContentDigestUtil.verify(MedicalRecordApplicationService.coreText(record), originalDigest))
                .isFalse();
    }

    @Test
    void otherDoctorAndAnonymousCannotReadIntegrity() {
        MedicalRecord record = record(42L, 60L, 100L);
        when(recordRepository.findById(42L)).thenReturn(Optional.of(record));

        assertThatThrownBy(() -> service.integrity(doctor(99L), 42L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(com.neusoft.cloudclinic.common.api.ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.integrity(null, 42L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(com.neusoft.cloudclinic.common.api.ErrorCode.AUTH_REQUIRED);
        verifyNoInteractions(draftRepository, archiveRepository, idempotencyService);
    }

    @Test
    void missingRecordReturnsNotFound() {
        when(recordRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.integrity(doctor(60L), 404L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(com.neusoft.cloudclinic.common.api.ErrorCode.NOT_FOUND);
    }

    private MedicalRecord record(Long id, Long doctorStaffId, Long patientId) {
        MedicalRecord record = new MedicalRecord();
        ReflectionTestUtils.setField(record, "id", id);
        record.setRecordNo("MR-TEST-42");
        record.setDoctorStaffId(doctorStaffId);
        record.setPatientId(patientId);
        record.setChiefComplaint("主诉：头痛三天");
        record.setPresentIllness("现病史：阵发性头痛，无发热");
        record.setPastHistory("既往史：无特殊");
        record.setPhysicalExam("查体：体温正常");
        record.setAuxiliaryExamSummary("辅助检查：暂缺");
        record.setTreatmentSummary("处置：对症治疗");
        record.setDiagnosis("紧张性头痛");
        record.setTreatmentAdvice("注意休息，随诊");
        return record;
    }

    private CurrentUserInfo doctor(Long staffId) {
        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, staffId, 10L, 20L,
                "default", 0L, 0L);
    }
}
