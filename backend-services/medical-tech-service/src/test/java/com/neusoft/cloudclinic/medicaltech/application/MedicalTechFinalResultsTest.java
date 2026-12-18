package com.neusoft.cloudclinic.medicaltech.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.medicaltech.domain.FinalResult;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTask;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskStatus;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import com.neusoft.cloudclinic.medicaltech.dto.VisitFinalResultResponse;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.medicaltech.repository.AiPreliminaryReportRepository;
import com.neusoft.cloudclinic.medicaltech.repository.FinalResultRepository;
import com.neusoft.cloudclinic.medicaltech.repository.ImageAiAnalysisRecordRepository;
import com.neusoft.cloudclinic.medicaltech.repository.MedicalTechTaskRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class MedicalTechFinalResultsTest {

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
    }

    @Test
    void doctorOwnVisitReceivesFinalResultsWithoutFabricatedAbnormalFlag() throws Exception {
        MedicalTechTask task = task(700L, 801L, 50L, "血常规", MedicalTechTaskType.LAB_TEST);
        FinalResult result = finalResult(900L, 700L, "白细胞升高", "感染可能",
                LocalDateTime.of(2026, 12, 18, 10, 30));
        when(taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(801L)).thenReturn(List.of(task));
        when(finalResultRepository.findByTaskId(700L)).thenReturn(Optional.of(result));

        List<VisitFinalResultResponse> results = service.getVisitFinalResults(801L, doctorActor(50L));

        assertThat(results).singleElement().satisfies(value -> {
            assertThat(value.taskId()).isEqualTo(700L);
            assertThat(value.taskNo()).isEqualTo("MT700");
            assertThat(value.itemName()).isEqualTo("血常规");
            assertThat(value.taskType()).isEqualTo(MedicalTechTaskType.LAB_TEST);
            assertThat(value.resultContent()).isEqualTo("白细胞升高");
            assertThat(value.conclusion()).isEqualTo("感染可能");
            assertThat(value.confirmedAt()).isEqualTo(LocalDateTime.of(2026, 12, 18, 10, 30));
        });
        assertThat(objectMapper.writeValueAsString(results)).doesNotContain("abnormalFlag");
    }

    @Test
    void tasksWithoutFinalResultAreSkipped() {
        MedicalTechTask withResult = task(700L, 801L, 50L, "血常规", MedicalTechTaskType.LAB_TEST);
        MedicalTechTask withoutResult = task(701L, 801L, 50L, "胸部CT", MedicalTechTaskType.EXAMINATION);
        when(taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(801L))
                .thenReturn(List.of(withResult, withoutResult));
        when(finalResultRepository.findByTaskId(700L)).thenReturn(Optional.of(finalResult(900L, 700L,
                "白细胞升高", "感染可能", LocalDateTime.of(2026, 12, 18, 10, 30))));
        when(finalResultRepository.findByTaskId(701L)).thenReturn(Optional.empty());

        List<VisitFinalResultResponse> results = service.getVisitFinalResults(801L, doctorActor(50L));

        assertThat(results).extracting(VisitFinalResultResponse::taskId).containsExactly(700L);
    }

    @Test
    void doctorFromAnotherVisitIsRejected() {
        when(taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(801L))
                .thenReturn(List.of(task(700L, 801L, 50L, "血常规", MedicalTechTaskType.LAB_TEST)));

        assertThatThrownBy(() -> service.getVisitFinalResults(801L, doctorActor(51L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("医生只能读取本人就诊的检查检验结果")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void adminMustSpecifyTargetDoctorMatchingVisitTasks() {
        when(taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(801L))
                .thenReturn(List.of(task(700L, 801L, 50L, "血常规", MedicalTechTaskType.LAB_TEST)));
        when(finalResultRepository.findByTaskId(700L)).thenReturn(Optional.of(finalResult(900L, 700L,
                "白细胞升高", "感染可能", LocalDateTime.of(2026, 12, 18, 10, 30))));

        assertThat(service.getVisitFinalResults(801L,
                new InternalActorEnvelope(1L, "ADMIN", null, null, null, 50L, "default"))).hasSize(1);
        assertThatThrownBy(() -> service.getVisitFinalResults(801L,
                new InternalActorEnvelope(1L, "ADMIN", null, null, null, 51L, "default")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.getVisitFinalResults(801L,
                new InternalActorEnvelope(1L, "ADMIN", null, null, null, null, "default")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void patientRoleIsRejected() {
        InternalActorEnvelope patient = new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null,
                "default");

        assertThatThrownBy(() -> service.getVisitFinalResults(801L, patient))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.getVisitFinalResults(801L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    private MedicalTechTask task(Long id, Long visitCaseId, Long doctorStaffId, String itemName,
            MedicalTechTaskType taskType) {
        MedicalTechTask task = new MedicalTechTask();
        ReflectionTestUtils.setField(task, "id", id);
        task.setTaskNo("MT" + id);
        task.setTaskType(taskType);
        task.setStatus(MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED);
        task.setVisitCaseId(visitCaseId);
        task.setDoctorStaffId(doctorStaffId);
        task.setItemName(itemName);
        return task;
    }

    private FinalResult finalResult(Long id, Long taskId, String content, String conclusion,
            LocalDateTime confirmedAt) {
        FinalResult result = new FinalResult();
        ReflectionTestUtils.setField(result, "id", id);
        result.setTaskId(taskId);
        result.setResultContent(content);
        result.setConclusion(conclusion);
        result.setConfirmedAt(confirmedAt);
        return result;
    }

    private InternalActorEnvelope doctorActor(Long staffId) {
        return new InternalActorEnvelope(1L, "DOCTOR", staffId, null, null, null, "default");
    }
}
