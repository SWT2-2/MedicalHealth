package com.neusoft.cloudclinic.treatment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.treatment.domain.TreatmentExecutionRecord;
import com.neusoft.cloudclinic.treatment.domain.TreatmentExecutionRecordStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTask;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskType;
import com.neusoft.cloudclinic.treatment.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.treatment.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.treatment.repository.TreatmentExecutionRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentManualReviewRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentTaskRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class TreatmentApplicationServiceTest {

    private final TreatmentTaskRepository taskRepository = mock(TreatmentTaskRepository.class);
    private final TreatmentExecutionRecordRepository recordRepository = mock(TreatmentExecutionRecordRepository.class);
    private final TreatmentManualReviewRecordRepository manualReviewRecordRepository = mock(TreatmentManualReviewRecordRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final TreatmentOutboxEventPublisher outboxEventPublisher = mock(TreatmentOutboxEventPublisher.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient = mock(MedicalRecordArchiveReadinessClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private TreatmentApplicationService service;
    private TreatmentTask task;
    private TreatmentExecutionRecord record;

    @BeforeEach
    void setUp() {
        service = new TreatmentApplicationService(taskRepository, recordRepository, manualReviewRecordRepository,
                inboxEventRepository, outboxEventPublisher, archiveReadinessClient, patientServiceClient,
                notificationPublishClient);
        task = task(301L);
        record = record();
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(100L)).thenReturn(List.of(task));
        when(recordRepository.findByTaskIdOrderByRecordedAtDesc(10L)).thenReturn(List.of(record));
        when(patientServiceClient.patientName(anyLong(), org.mockito.ArgumentMatchers.anyString())).thenReturn("Alice");
    }

    @Test
    void doctorCanReadOwnVisitTreatmentResultsAndExecutionRecords() {
        assertThat(service.listVisitResults(doctor(301L), 100L)).hasSize(1);
        assertThat(service.listExecutionRecords(doctor(301L), 10L))
                .extracting("executionContent")
                .containsExactly("雾化吸入完成");
    }

    @Test
    void doctorCannotReadOtherDoctorsTreatmentEvidence() {
        assertThatThrownBy(() -> service.listVisitResults(doctor(999L), 100L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.listExecutionRecords(doctor(999L), 10L))
                .isInstanceOf(BusinessException.class);
    }

    private TreatmentTask task(Long doctorStaffId) {
        TreatmentTask value = new TreatmentTask();
        ReflectionTestUtils.setField(value, "id", 10L);
        ReflectionTestUtils.setField(value, "version", 1L);
        value.setTaskNo("TR001");
        value.setTaskType(TreatmentTaskType.TREATMENT);
        value.setStatus(TreatmentTaskStatus.COMPLETED);
        value.setVisitCaseId(100L);
        value.setRegistrationId(200L);
        value.setPatientId(7L);
        value.setDoctorStaffId(doctorStaffId);
        value.setChargeBillId(300L);
        value.setPaymentRecordId(400L);
        value.setItemId(500L);
        value.setItemName("雾化治疗");
        value.setExecutionSummary("患者完成雾化治疗");
        value.setCompletedAt(LocalDateTime.now());
        return value;
    }

    private TreatmentExecutionRecord record() {
        TreatmentExecutionRecord value = new TreatmentExecutionRecord();
        ReflectionTestUtils.setField(value, "id", 20L);
        ReflectionTestUtils.setField(value, "version", 1L);
        value.setTaskId(10L);
        value.setExecutionContent("雾化吸入完成");
        value.setMaterialsUsed("雾化药液");
        value.setOperatorStaffId(800L);
        value.setRecordStatus(TreatmentExecutionRecordStatus.CONFIRMED);
        value.setRecordedAt(LocalDateTime.now());
        return value;
    }

    private CurrentUserInfo doctor(Long staffId) {
        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, staffId,
                60L, 70L, "default", 1, 1);
    }
}
