package com.neusoft.cloudclinic.treatment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.treatment.domain.TreatmentExecutionRecord;
import com.neusoft.cloudclinic.treatment.domain.TreatmentExecutionRecordStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentManualReviewRecord;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTask;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskType;
import com.neusoft.cloudclinic.treatment.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.treatment.dto.CompleteTaskRequest;
import com.neusoft.cloudclinic.treatment.dto.CorrectTreatmentExecutionRecordRequest;
import com.neusoft.cloudclinic.treatment.dto.CreateTreatmentExecutionRecordRequest;
import com.neusoft.cloudclinic.treatment.dto.ResolveManualReviewRequest;
import com.neusoft.cloudclinic.treatment.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.treatment.repository.TreatmentExecutionRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentManualReviewRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentTaskRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class TreatmentApplicationServiceTest {

    private final TreatmentTaskRepository taskRepository = mock(TreatmentTaskRepository.class);
    private final TreatmentExecutionRecordRepository recordRepository = mock(TreatmentExecutionRecordRepository.class);
    private final TreatmentManualReviewRecordRepository manualReviewRecordRepository =
            mock(TreatmentManualReviewRecordRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final TreatmentOutboxEventPublisher outboxEventPublisher = mock(TreatmentOutboxEventPublisher.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final TreatmentApplicationService service = new TreatmentApplicationService(
            taskRepository, recordRepository, manualReviewRecordRepository, inboxEventRepository, outboxEventPublisher,
            archiveReadinessClient, notificationPublishClient);

    @Test
    void paymentSucceededCreatesTreatmentTaskIdempotently() {
        when(taskRepository.findByPaymentRecordId(820101L)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(task(101L, TreatmentTaskStatus.CREATED)));
        when(taskRepository.findByChargeBillId(810101L)).thenReturn(Optional.empty());
        when(taskRepository.save(any(TreatmentTask.class))).thenAnswer(invocation -> {
            TreatmentTask saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            return saved;
        });

        var created = service.applyPaymentSucceeded(payment("TREATMENT", 810101L, 820101L, "雾化治疗"));
        var duplicate = service.applyPaymentSucceeded(payment("TREATMENT", 810101L, 820101L, "雾化治疗"));

        assertThat(created.taskType()).isEqualTo(TreatmentTaskType.TREATMENT);
        assertThat(created.status()).isEqualTo(TreatmentTaskStatus.CREATED);
        assertThat(duplicate.id()).isEqualTo(101L);
        verify(taskRepository, times(1)).save(any(TreatmentTask.class));
    }

    @Test
    void rejectsUnsupportedPaymentType() {
        assertThatThrownBy(() -> service.applyPaymentSucceeded(
                payment("EXAMINATION", 810101L, 820101L, "胸部CT")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void treatmentFlowsAcceptStartCompleteAndPublishesCompletedEvent() {
        TreatmentTask task = task(101L, TreatmentTaskStatus.CREATED);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(recordRepository.save(any(TreatmentExecutionRecord.class))).thenAnswer(invocation -> {
            TreatmentExecutionRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 301L);
            return saved;
        });

        assertThat(service.accept(staffUser(), 101L).status()).isEqualTo(TreatmentTaskStatus.ACCEPTED);
        assertThat(service.start(staffUser(), 101L).status()).isEqualTo(TreatmentTaskStatus.IN_PROGRESS);
        assertThat(service.complete(staffUser(), 101L,
                new CompleteTaskRequest("雾化治疗完成", "一次性雾化管")).status())
                .isEqualTo(TreatmentTaskStatus.COMPLETED);

        assertThat(task.getStatus()).isEqualTo(TreatmentTaskStatus.COMPLETED);
        verify(recordRepository).save(any(TreatmentExecutionRecord.class));
        verify(outboxEventPublisher).publish(eq("TreatmentCompletedEvent"), eq("TreatmentTask"), eq(101L),
                isNull(), eq("treatment.completed.v1"), anyMap());
    }

    @Test
    void rejectsIllegalStateTransitions() {
        TreatmentTask task = task(101L, TreatmentTaskStatus.CREATED);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));

        assertThatThrownBy(() -> service.start(staffUser(), 101L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.complete(staffUser(), 101L,
                new CompleteTaskRequest("未开始直接完成", null))).isInstanceOf(BusinessException.class);
    }

    @Test
    void writesAndQueriesExecutionRecords() {
        TreatmentTask task = task(101L, TreatmentTaskStatus.IN_PROGRESS);
        TreatmentExecutionRecord record = record(301L, 101L, "治疗中追加记录");
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(recordRepository.save(any(TreatmentExecutionRecord.class))).thenAnswer(invocation -> {
            TreatmentExecutionRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 301L);
            return saved;
        });
        when(recordRepository.findByTaskIdOrderByRecordedAtDesc(101L)).thenReturn(List.of(record));

        var created = service.createExecutionRecord(staffUser(), 101L,
                new CreateTreatmentExecutionRecordRequest("治疗中追加记录", "敷料"));
        var records = service.listExecutionRecords(staffUser(), 101L);

        assertThat(created.id()).isEqualTo(301L);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).executionContent()).isEqualTo("治疗中追加记录");
    }

    @Test
    void correctsCompletedExecutionRecordAndPublishesEvent() {
        TreatmentTask task = task(101L, TreatmentTaskStatus.COMPLETED);
        TreatmentExecutionRecord oldRecord = record(301L, 101L, "旧记录");
        when(recordRepository.findById(301L)).thenReturn(Optional.of(oldRecord));
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(recordRepository.save(any(TreatmentExecutionRecord.class))).thenAnswer(invocation -> {
            TreatmentExecutionRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 302L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        var corrected = service.correctExecutionRecord(staffUser(), 301L,
                new CorrectTreatmentExecutionRecordRequest("更正后记录", "更正材料", "录入错误"));

        assertThat(corrected.id()).isEqualTo(302L);
        assertThat(oldRecord.getRecordStatus()).isEqualTo(TreatmentExecutionRecordStatus.VOIDED_BY_CORRECTION);
        assertThat(oldRecord.getCorrectedByRecordId()).isEqualTo(302L);
        verify(outboxEventPublisher).publish(eq("TreatmentExecutionRecordCorrectedEvent"),
                eq("TreatmentExecutionRecord"), eq(302L), eq(0L),
                eq("treatment.execution-record.corrected.v1"), anyMap());
    }

    @Test
    void resolvesManualReviewAndClosesTask() {
        TreatmentTask task = task(101L, TreatmentTaskStatus.IN_PROGRESS);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(manualReviewRecordRepository.save(any(TreatmentManualReviewRecord.class))).thenAnswer(invocation -> {
            TreatmentManualReviewRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 401L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        var resolved = service.resolveManualReview(staffUser(), 101L,
                new ResolveManualReviewRequest("REFUND_CONFIRMED", "退款后人工闭合", "RF201", true));

        assertThat(resolved.id()).isEqualTo(401L);
        assertThat(task.getStatus()).isEqualTo(TreatmentTaskStatus.MANUAL_CLOSED);
        verify(outboxEventPublisher).publish(eq("TreatmentManualReviewResolvedEvent"),
                eq("TreatmentManualReviewRecord"), eq(401L), eq(0L),
                eq("treatment.manual-review.resolved.v1"), anyMap());
    }

    @Test
    void patientCannotListOrOperateTreatmentTasks() {
        TreatmentTask task = task(101L, TreatmentTaskStatus.CREATED);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));

        assertThatThrownBy(() -> service.listByType(patientUser(), TreatmentTaskType.TREATMENT))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getTask(patientUser(), 101L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.accept(patientUser(), 101L))
                .isInstanceOf(BusinessException.class);
    }

    private ApplyPaymentSucceededEventRequest payment(String businessType, Long chargeBillId,
            Long paymentRecordId, String itemName) {
        return new ApplyPaymentSucceededEventRequest("event-" + paymentRecordId, paymentRecordId, chargeBillId,
                businessType, 90011L, 1001L, 90011L, 80001L, 70001L, 6101L, itemName,
                301L, 12L, 21L, "治疗科", java.math.BigDecimal.TEN, java.time.LocalDateTime.now(),
                "trace-" + paymentRecordId);
    }

    private TreatmentTask task(Long id, TreatmentTaskStatus status) {
        TreatmentTask task = new TreatmentTask();
        ReflectionTestUtils.setField(task, "id", id);
        task.setTaskNo("TR" + id);
        task.setTaskType(TreatmentTaskType.TREATMENT);
        task.setStatus(status);
        task.setMedicalOrderId(90011L);
        task.setVisitCaseId(80001L);
        task.setRegistrationId(70001L);
        task.setPatientId(1001L);
        task.setChargeBillId(810101L);
        task.setPaymentRecordId(820101L);
        task.setItemId(6101L);
        task.setItemName("雾化治疗");
        return task;
    }

    private TreatmentExecutionRecord record(Long id, Long taskId, String content) {
        TreatmentExecutionRecord record = new TreatmentExecutionRecord();
        ReflectionTestUtils.setField(record, "id", id);
        record.setTaskId(taskId);
        record.setExecutionContent(content);
        record.setMaterialsUsed("敷料");
        record.setOperatorStaffId(301L);
        record.setRecordStatus(TreatmentExecutionRecordStatus.CONFIRMED);
        record.setRecordedAt(java.time.LocalDateTime.now());
        return record;
    }

    private CurrentUserInfo staffUser() {
        return new CurrentUserInfo(2L, "TREATMENT", Set.of("TREATMENT"), null,
                301L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(3L, "PATIENT", Set.of("PATIENT"), 1001L,
                null, null, null, "default", 1L, 1L);
    }
}
