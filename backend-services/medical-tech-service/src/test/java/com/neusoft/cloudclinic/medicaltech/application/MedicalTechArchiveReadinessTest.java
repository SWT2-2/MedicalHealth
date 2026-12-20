package com.neusoft.cloudclinic.medicaltech.application;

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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicaltech.domain.FinalResult;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTask;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskStatus;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import com.neusoft.cloudclinic.medicaltech.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CreateFinalResultRequest;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.medicaltech.repository.AiPreliminaryReportRepository;
import com.neusoft.cloudclinic.medicaltech.repository.FinalResultRepository;
import com.neusoft.cloudclinic.medicaltech.repository.ImageAiAnalysisRecordRepository;
import com.neusoft.cloudclinic.medicaltech.repository.MedicalTechTaskRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/** DEF-003: medical-tech tasks gate visit-case archiving from creation through terminal closure. */
class MedicalTechArchiveReadinessTest {

    private final MedicalTechTaskRepository taskRepository = mock(MedicalTechTaskRepository.class);
    private final AiPreliminaryReportRepository aiReportRepository = mock(AiPreliminaryReportRepository.class);
    private final FinalResultRepository finalResultRepository = mock(FinalResultRepository.class);
    private final ImageAiAnalysisRecordRepository imageAnalysisRepository =
            mock(ImageAiAnalysisRecordRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final MedicalTechOutboxEventPublisher outboxEventPublisher = mock(MedicalTechOutboxEventPublisher.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private MedicalTechApplicationService service;

    @BeforeEach
    void setUp() {
        service = new MedicalTechApplicationService(taskRepository, aiReportRepository, finalResultRepository,
                imageAnalysisRepository, inboxEventRepository, outboxEventPublisher, aiSceneClient,
                archiveReadinessClient, patientServiceClient, objectMapper, notificationPublishClient);
        when(taskRepository.save(any(MedicalTechTask.class))).thenAnswer(invocation -> {
            MedicalTechTask task = invocation.getArgument(0);
            ReflectionTestUtils.setField(task, "id", 900L);
            ReflectionTestUtils.setField(task, "version", 0L);
            return task;
        });
        when(finalResultRepository.save(any(FinalResult.class))).thenAnswer(invocation -> {
            FinalResult result = invocation.getArgument(0);
            ReflectionTestUtils.setField(result, "id", 910L);
            return result;
        });
        when(finalResultRepository.findByTaskId(anyLong())).thenReturn(Optional.empty());
        when(patientServiceClient.patientName(anyLong(), anyString())).thenReturn("张三");
        when(inboxEventRepository.existsByEventIdAndHandlerName(anyString(), anyString())).thenReturn(false);
    }

    @Test
    void creatingTaskReportsMedicalTechResultIncomplete() {
        when(taskRepository.findByPaymentRecordId(101L)).thenReturn(Optional.empty());
        when(taskRepository.findByChargeBillId(201L)).thenReturn(Optional.empty());
        ApplyPaymentSucceededEventRequest request = new ApplyPaymentSucceededEventRequest(
                "evt-mt-create-1", 101L, 201L, "LAB_TEST", 301L, 7L, 401L, 801L, 501L, 601L,
                "血常规", 77L, 88L, 2L, "检验科", new BigDecimal("30.00"),
                LocalDateTime.of(2026, 12, 20, 9, 0), "trace");

        service.applyPaymentSucceeded(request);

        ArgumentCaptor<MedicalTechTask> taskCaptor = ArgumentCaptor.forClass(MedicalTechTask.class);
        verify(archiveReadinessClient).markMedicalTechResultPending(taskCaptor.capture());
        assertThat(taskCaptor.getValue().getVisitCaseId()).isEqualTo(801L);
        assertThat(taskCaptor.getValue().getStatus()).isEqualTo(MedicalTechTaskStatus.CREATED);
        verify(archiveReadinessClient, never()).markMedicalTechResultCompleted(any());
    }

    @Test
    void finalResultIsNotArchivedReadyWhileAnotherVisitTaskIsUnfinished() {
        MedicalTechTask task = task(700L, 801L, MedicalTechTaskStatus.COMPLETED);
        when(taskRepository.findById(700L)).thenReturn(Optional.of(task));
        when(taskRepository.existsByVisitCaseIdAndStatusNotIn(eq(801L), anyCollection())).thenReturn(true);

        service.confirmFinalResult(techUser(), 700L, new CreateFinalResultRequest("白细胞升高", "感染可能"));

        assertThat(task.getStatus()).isEqualTo(MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED);
        verify(archiveReadinessClient, never()).markMedicalTechResultCompleted(any());
    }

    @Test
    void finalResultOfLastTaskReportsMedicalTechResultCompleted() {
        MedicalTechTask task = task(700L, 801L, MedicalTechTaskStatus.COMPLETED);
        when(taskRepository.findById(700L)).thenReturn(Optional.of(task));
        when(taskRepository.existsByVisitCaseIdAndStatusNotIn(eq(801L), anyCollection())).thenReturn(false);

        service.confirmFinalResult(techUser(), 700L, new CreateFinalResultRequest("白细胞升高", "感染可能"));

        verify(archiveReadinessClient).markMedicalTechResultCompleted(task);
    }

    @Test
    void refundSuccessClosingTaskReportsCompletedOnlyAfterAggregateCheck() {
        MedicalTechTask task = task(700L, 801L, MedicalTechTaskStatus.CREATED);
        when(taskRepository.findByChargeBillId(201L)).thenReturn(Optional.of(task));
        when(taskRepository.existsByVisitCaseIdAndStatusNotIn(eq(801L), anyCollection())).thenReturn(false);
        ApplyRefundTerminalEventRequest request = new ApplyRefundTerminalEventRequest(
                "evt-mt-refund-1", "RefundSucceededEvent", 501L, 201L, 101L, "LAB_TEST", 700L, 7L,
                new BigDecimal("30.00"), "SUCCEEDED", "billing-service", "source-evt", "trace");

        service.applyRefundTerminal(request);

        assertThat(task.getStatus()).isEqualTo(MedicalTechTaskStatus.CANCELLED);
        verify(archiveReadinessClient).markMedicalTechResultCompleted(task);
    }

    private MedicalTechTask task(Long id, Long visitCaseId, MedicalTechTaskStatus status) {
        MedicalTechTask task = new MedicalTechTask();
        ReflectionTestUtils.setField(task, "id", id);
        ReflectionTestUtils.setField(task, "version", 1L);
        task.setTaskNo("MT" + id);
        task.setTaskType(MedicalTechTaskType.LAB_TEST);
        task.setStatus(status);
        task.setVisitCaseId(visitCaseId);
        task.setPatientId(7L);
        task.setDoctorStaffId(50L);
        task.setChargeBillId(201L);
        task.setPaymentRecordId(101L);
        task.setItemName("血常规");
        return task;
    }

    private CurrentUserInfo techUser() {
        return new CurrentUserInfo(9001L, "MEDICAL_TECH", Set.of("MEDICAL_TECH"), null, 900L, 2L, null,
                "default", 1L, 1L);
    }
}
