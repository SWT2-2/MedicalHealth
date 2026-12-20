package com.neusoft.cloudclinic.treatment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.treatment.domain.TreatmentExecutionRecord;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTask;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskType;
import com.neusoft.cloudclinic.treatment.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.treatment.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.treatment.dto.CompleteTaskRequest;
import com.neusoft.cloudclinic.treatment.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.treatment.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.treatment.repository.TreatmentExecutionRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentManualReviewRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentTaskRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/** DEF-003: treatment tasks gate visit-case archiving from creation through completion/refund close. */
class TreatmentArchiveReadinessTest {

    private final TreatmentTaskRepository taskRepository = mock(TreatmentTaskRepository.class);
    private final TreatmentExecutionRecordRepository recordRepository = mock(TreatmentExecutionRecordRepository.class);
    private final TreatmentManualReviewRecordRepository manualReviewRecordRepository =
            mock(TreatmentManualReviewRecordRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final TreatmentOutboxEventPublisher outboxEventPublisher = mock(TreatmentOutboxEventPublisher.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);

    private TreatmentApplicationService service;

    @BeforeEach
    void setUp() {
        service = new TreatmentApplicationService(taskRepository, recordRepository, manualReviewRecordRepository,
                inboxEventRepository, outboxEventPublisher, archiveReadinessClient, patientServiceClient,
                notificationPublishClient);
        when(taskRepository.save(any(TreatmentTask.class))).thenAnswer(invocation -> {
            TreatmentTask task = invocation.getArgument(0);
            ReflectionTestUtils.setField(task, "id", 900L);
            ReflectionTestUtils.setField(task, "version", 0L);
            return task;
        });
        when(recordRepository.save(any(TreatmentExecutionRecord.class))).thenAnswer(invocation -> {
            TreatmentExecutionRecord record = invocation.getArgument(0);
            ReflectionTestUtils.setField(record, "id", 910L);
            return record;
        });
        when(patientServiceClient.patientName(anyLong(), anyString())).thenReturn("张三");
        when(inboxEventRepository.existsByEventIdAndHandlerName(anyString(), anyString())).thenReturn(false);
    }

    @Test
    void creatingTaskReportsTreatmentIncomplete() {
        when(taskRepository.findByPaymentRecordId(101L)).thenReturn(Optional.empty());
        when(taskRepository.findByChargeBillId(201L)).thenReturn(Optional.empty());
        ApplyPaymentSucceededEventRequest request = new ApplyPaymentSucceededEventRequest(
                "evt-tr-create-1", 101L, 201L, "TREATMENT", 301L, 7L, 401L, 100L, 501L, 601L,
                "雾化治疗", 77L, 88L, 2L, "治疗室", new BigDecimal("80.00"),
                LocalDateTime.of(2026, 12, 20, 9, 30), "trace");

        service.applyPaymentSucceeded(request);

        ArgumentCaptor<TreatmentTask> taskCaptor = ArgumentCaptor.forClass(TreatmentTask.class);
        verify(archiveReadinessClient).markTreatmentPending(taskCaptor.capture());
        assertThat(taskCaptor.getValue().getVisitCaseId()).isEqualTo(100L);
        assertThat(taskCaptor.getValue().getStatus()).isEqualTo(TreatmentTaskStatus.CREATED);
        verify(archiveReadinessClient, never()).markTreatmentCompleted(any());
    }

    @Test
    void completingTaskDoesNotArchiveReadyWhileAnotherVisitTaskIsUnfinished() {
        TreatmentTask task = task(10L, 100L, TreatmentTaskStatus.IN_PROGRESS);
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(taskRepository.existsByVisitCaseIdAndStatusNotIn(eq(100L), anyCollection())).thenReturn(true);

        service.complete(treatmentUser(), 10L, new CompleteTaskRequest("雾化完成", "生理盐水"));

        assertThat(task.getStatus()).isEqualTo(TreatmentTaskStatus.COMPLETED);
        verify(archiveReadinessClient, never()).markTreatmentCompleted(any());
    }

    @Test
    void completingLastVisitTaskReportsTreatmentCompleted() {
        TreatmentTask task = task(10L, 100L, TreatmentTaskStatus.IN_PROGRESS);
        when(taskRepository.findById(10L)).thenReturn(Optional.of(task));
        when(taskRepository.existsByVisitCaseIdAndStatusNotIn(eq(100L), anyCollection())).thenReturn(false);

        service.complete(treatmentUser(), 10L, new CompleteTaskRequest("雾化完成", "生理盐水"));

        verify(archiveReadinessClient).markTreatmentCompleted(task);
    }

    @Test
    void refundSuccessClosingTaskReportsCompletedOnlyAfterAggregateCheck() {
        TreatmentTask task = task(10L, 100L, TreatmentTaskStatus.CREATED);
        when(taskRepository.findByChargeBillId(201L)).thenReturn(Optional.of(task));
        when(taskRepository.existsByVisitCaseIdAndStatusNotIn(eq(100L), anyCollection())).thenReturn(false);
        ApplyRefundTerminalEventRequest request = new ApplyRefundTerminalEventRequest(
                "evt-tr-refund-1", "RefundSucceededEvent", 501L, 201L, 101L, "TREATMENT", 10L, 7L,
                new BigDecimal("80.00"), "SUCCEEDED", "billing-service", "source-evt", "trace");

        service.applyRefundTerminal(request);

        assertThat(task.getStatus()).isEqualTo(TreatmentTaskStatus.CANCELLED);
        verify(archiveReadinessClient).markTreatmentCompleted(task);
    }

    private TreatmentTask task(Long id, Long visitCaseId, TreatmentTaskStatus status) {
        TreatmentTask task = new TreatmentTask();
        ReflectionTestUtils.setField(task, "id", id);
        ReflectionTestUtils.setField(task, "version", 1L);
        task.setTaskNo("TR" + id);
        task.setTaskType(TreatmentTaskType.TREATMENT);
        task.setStatus(status);
        task.setVisitCaseId(visitCaseId);
        task.setPatientId(7L);
        task.setDoctorStaffId(77L);
        task.setChargeBillId(201L);
        task.setPaymentRecordId(101L);
        task.setItemName("雾化治疗");
        return task;
    }

    private CurrentUserInfo treatmentUser() {
        return new CurrentUserInfo(9001L, "TREATMENT", Set.of("TREATMENT"), null, 900L, 2L, null,
                "default", 1L, 1L);
    }
}
