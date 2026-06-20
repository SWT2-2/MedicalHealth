package com.neusoft.cloudclinic.medicaltech.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicaltech.domain.AiPreliminaryReport;
import com.neusoft.cloudclinic.medicaltech.domain.AiReportStatus;
import com.neusoft.cloudclinic.medicaltech.domain.FinalResult;
import com.neusoft.cloudclinic.medicaltech.domain.ImageAiAnalysisRecord;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTask;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskStatus;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import com.neusoft.cloudclinic.medicaltech.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CompleteTaskRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CreateAiPreliminaryReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CreateFinalResultRequest;
import com.neusoft.cloudclinic.medicaltech.dto.RequestAiReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ReviewAiAnalysisRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ReviewAiReportRequest;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneInvokeResponse;
import com.neusoft.cloudclinic.medicaltech.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.medicaltech.repository.AiPreliminaryReportRepository;
import com.neusoft.cloudclinic.medicaltech.repository.FinalResultRepository;
import com.neusoft.cloudclinic.medicaltech.repository.ImageAiAnalysisRecordRepository;
import com.neusoft.cloudclinic.medicaltech.repository.MedicalTechTaskRepository;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class MedicalTechApplicationServiceTest {

    private final MedicalTechTaskRepository taskRepository = mock(MedicalTechTaskRepository.class);
    private final AiPreliminaryReportRepository aiReportRepository = mock(AiPreliminaryReportRepository.class);
    private final FinalResultRepository finalResultRepository = mock(FinalResultRepository.class);
    private final ImageAiAnalysisRecordRepository imageAnalysisRepository = mock(ImageAiAnalysisRecordRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final MedicalTechOutboxEventPublisher outboxEventPublisher = mock(MedicalTechOutboxEventPublisher.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final MedicalTechApplicationService service = new MedicalTechApplicationService(
            taskRepository, aiReportRepository, finalResultRepository, imageAnalysisRepository,
            inboxEventRepository, outboxEventPublisher, aiSceneClient, archiveReadinessClient, new ObjectMapper(),
            notificationPublishClient);

    @Test
    void paymentSucceededCreatesExaminationTaskIdempotently() {
        when(taskRepository.findByPaymentRecordId(820001L)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(task(101L, MedicalTechTaskType.EXAMINATION, MedicalTechTaskStatus.CREATED)));
        when(taskRepository.findByChargeBillId(810001L)).thenReturn(Optional.empty());
        when(taskRepository.save(any(MedicalTechTask.class))).thenAnswer(invocation -> {
            MedicalTechTask saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            return saved;
        });

        var created = service.applyPaymentSucceeded(payment("EXAMINATION", 810001L, 820001L, "胸部CT"));
        var duplicate = service.applyPaymentSucceeded(payment("EXAMINATION", 810001L, 820001L, "胸部CT"));

        assertThat(created.taskType()).isEqualTo(MedicalTechTaskType.EXAMINATION);
        assertThat(created.status()).isEqualTo(MedicalTechTaskStatus.CREATED);
        assertThat(duplicate.id()).isEqualTo(101L);
        verify(taskRepository, times(1)).save(any(MedicalTechTask.class));
    }

    @Test
    void paymentSucceededCreatesLabTestTaskIdempotently() {
        when(taskRepository.findByPaymentRecordId(820002L)).thenReturn(Optional.empty())
                .thenReturn(Optional.empty());
        when(taskRepository.findByChargeBillId(810002L)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(task(102L, MedicalTechTaskType.LAB_TEST, MedicalTechTaskStatus.CREATED)));
        when(taskRepository.save(any(MedicalTechTask.class))).thenAnswer(invocation -> {
            MedicalTechTask saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 102L);
            return saved;
        });

        var created = service.applyPaymentSucceeded(payment("LAB_TEST", 810002L, 820002L, "血常规"));
        var duplicate = service.applyPaymentSucceeded(payment("LAB_TEST", 810002L, 820002L, "血常规"));

        assertThat(created.taskType()).isEqualTo(MedicalTechTaskType.LAB_TEST);
        assertThat(created.status()).isEqualTo(MedicalTechTaskStatus.CREATED);
        assertThat(duplicate.id()).isEqualTo(102L);
        verify(taskRepository, times(1)).save(any(MedicalTechTask.class));
    }

    @Test
    void examinationFlowsAcceptStartCompleteAndFinalResult() {
        MedicalTechTask task = task(101L, MedicalTechTaskType.EXAMINATION, MedicalTechTaskStatus.CREATED);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(finalResultRepository.findByTaskId(101L)).thenReturn(Optional.empty());
        when(finalResultRepository.save(any(FinalResult.class))).thenAnswer(invocation -> {
            FinalResult saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 301L);
            return saved;
        });

        assertThat(service.accept(staffUser(), 101L).status()).isEqualTo(MedicalTechTaskStatus.ACCEPTED);
        assertThat(service.start(staffUser(), 101L).status()).isEqualTo(MedicalTechTaskStatus.IN_PROGRESS);
        assertThat(service.complete(staffUser(), 101L, new CompleteTaskRequest("影像采集完成")).status())
                .isEqualTo(MedicalTechTaskStatus.COMPLETED);
        var result = service.confirmFinalResult(staffUser(), 101L,
                new CreateFinalResultRequest("影像所见正常", "未见明显异常"));

        assertThat(result.id()).isEqualTo(301L);
        assertThat(task.getStatus()).isEqualTo(MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED);
        verify(outboxEventPublisher).publish(eq("MedicalTechTaskCompletedEvent"), eq("MedicalTechTask"), eq(101L),
                isNull(), eq("medical-tech.task.completed.v1"), anyMap());
    }

    @Test
    void labTestRequiresSampleBeforeAcceptThenCompletesWithFinalResult() {
        MedicalTechTask task = task(102L, MedicalTechTaskType.LAB_TEST, MedicalTechTaskStatus.CREATED);
        when(taskRepository.findById(102L)).thenReturn(Optional.of(task));
        when(finalResultRepository.findByTaskId(102L)).thenReturn(Optional.empty());
        when(finalResultRepository.save(any(FinalResult.class))).thenAnswer(invocation -> {
            FinalResult saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 302L);
            return saved;
        });

        assertThatThrownBy(() -> service.accept(staffUser(), 102L)).isInstanceOf(BusinessException.class);
        assertThat(service.collectSample(staffUser(), 102L).status()).isEqualTo(MedicalTechTaskStatus.SAMPLE_COLLECTED);
        assertThat(service.accept(staffUser(), 102L).status()).isEqualTo(MedicalTechTaskStatus.ACCEPTED);
        assertThat(service.start(staffUser(), 102L).status()).isEqualTo(MedicalTechTaskStatus.IN_PROGRESS);
        assertThat(service.complete(staffUser(), 102L, new CompleteTaskRequest("样本检测完成")).status())
                .isEqualTo(MedicalTechTaskStatus.COMPLETED);

        var result = service.confirmFinalResult(staffUser(), 102L,
                new CreateFinalResultRequest("白细胞正常", "血常规正常"));
        assertThat(result.id()).isEqualTo(302L);
        verify(outboxEventPublisher).publish(eq("MedicalTechTaskCompletedEvent"), eq("MedicalTechTask"), eq(102L),
                isNull(), eq("medical-tech.task.completed.v1"), anyMap());
    }

    @Test
    void aiPreliminaryReportReviewDoesNotCompleteTask() {
        MedicalTechTask task = task(101L, MedicalTechTaskType.EXAMINATION, MedicalTechTaskStatus.IN_PROGRESS);
        AiPreliminaryReport report = new AiPreliminaryReport();
        ReflectionTestUtils.setField(report, "id", 201L);
        report.setTaskId(101L);
        report.setReportContent("AI 初步提示轻微炎症");
        report.setSource("mock-ai");
        report.setStatus(AiReportStatus.READY_FOR_REVIEW);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(aiReportRepository.save(any(AiPreliminaryReport.class))).thenAnswer(invocation -> {
            AiPreliminaryReport saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 201L);
            return saved;
        });
        when(aiReportRepository.findById(201L)).thenReturn(Optional.of(report));

        var created = service.createAiReport(staffUser(), 101L,
                new CreateAiPreliminaryReportRequest("AI 初步提示轻微炎症", "mock-ai"));
        var reviewed = service.reviewAiReport(staffUser(), 201L,
                new ReviewAiReportRequest(true, null, null, "同意", null));

        assertThat(created.status()).isEqualTo(AiReportStatus.READY_FOR_REVIEW);
        assertThat(reviewed.status()).isEqualTo(AiReportStatus.ADOPTED);
        assertThat(task.getStatus()).isEqualTo(MedicalTechTaskStatus.IN_PROGRESS);
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void generatedAiReportStoresAiSnapshotAndDoesNotCompleteTask() {
        MedicalTechTask task = task(101L, MedicalTechTaskType.EXAMINATION, MedicalTechTaskStatus.COMPLETED);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(aiSceneClient.invoke(eq("EXAMINATION_REPORT_ASSIST"), eq("MEDICAL_TECH_TASK"), eq("101"),
                eq(1001L), eq(301L), anyMap(), eq(false)))
                .thenReturn(new AiSceneInvokeResponse(501L, "AIR501", "EXAMINATION_REPORT_ASSIST",
                        "SUCCEEDED", "MOCK", "examination-report-assist-v1", false,
                        java.util.Map.of("impression", "AI 初步检查报告仅供复核"),
                        java.util.List.of("RAG_MISSED"), java.util.Map.of("provider", "stable-mock")));
        when(aiReportRepository.save(any(AiPreliminaryReport.class))).thenAnswer(invocation -> {
            AiPreliminaryReport saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 202L);
            return saved;
        });

        var report = service.requestAiReport(staffUser(), 101L, new RequestAiReportRequest(false, java.util.Map.of()));

        assertThat(report.aiRecordId()).isEqualTo(501L);
        assertThat(report.aiScenario()).isEqualTo("EXAMINATION_REPORT_ASSIST");
        assertThat(report.structuredResultJson()).contains("impression");
        assertThat(report.status()).isEqualTo(AiReportStatus.READY_FOR_REVIEW);
        assertThat(task.getStatus()).isEqualTo(MedicalTechTaskStatus.COMPLETED);
    }

    @Test
    void imageAnalysisStoresOverlayAndRequiresReviewBeforeFormalResult() {
        MedicalTechTask task = task(101L, MedicalTechTaskType.EXAMINATION, MedicalTechTaskStatus.COMPLETED);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(task));
        when(aiSceneClient.invoke(eq("IMAGE_ANALYSIS"), eq("IMAGE_ATTACHMENT"), eq("img-101"),
                eq(1001L), eq(301L), anyMap(), eq(false)))
                .thenReturn(new AiSceneInvokeResponse(601L, "AIR601", "IMAGE_ANALYSIS",
                        "SUCCEEDED", "MOCK", "image-analysis-v1", false,
                        java.util.Map.of("findings", java.util.List.of("未识别明显占位性病变"),
                                "confidence", "MOCK_STABLE", "riskLevel", "LOW",
                                "overlayHints", java.util.List.of("肺野区域")),
                        java.util.List.of(), java.util.Map.of("provider", "stable-mock")));
        when(imageAnalysisRepository.save(any(ImageAiAnalysisRecord.class))).thenAnswer(invocation -> {
            ImageAiAnalysisRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 401L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        var analysis = service.requestImageAnalysis(staffUser(), 101L,
                new RequestAiReportRequest(false, java.util.Map.of("imageId", "img-101")));

        assertThat(analysis.id()).isEqualTo(401L);
        assertThat(analysis.aiRecordId()).isEqualTo(601L);
        assertThat(analysis.reviewStatus()).isEqualTo(AiReportStatus.READY_FOR_REVIEW);
        assertThat(analysis.overlayJson()).contains("coordinateSystem", "boxes", "checksum");
        assertThat(task.getStatus()).isEqualTo(MedicalTechTaskStatus.COMPLETED);

        ImageAiAnalysisRecord record = new ImageAiAnalysisRecord();
        ReflectionTestUtils.setField(record, "id", 401L);
        ReflectionTestUtils.setField(record, "version", 0L);
        record.setTaskId(101L);
        record.setImageId("img-101");
        record.setFindingText(analysis.findingText());
        record.setOverlayJson(analysis.overlayJson());
        record.setOverlaySchemaVersion("1.0");
        record.setOverlayCoordinateSystem("NORMALIZED");
        record.setSource("ai-service");
        record.setReviewStatus(AiReportStatus.READY_FOR_REVIEW);
        record.setAiRecordId(601L);
        record.setAiRecordNo("AIR601");
        when(imageAnalysisRepository.findById(401L)).thenReturn(Optional.of(record));

        var reviewed = service.reviewImageAnalysis(staffUser(), 401L,
                new ReviewAiAnalysisRequest(ReviewAiAnalysisRequest.Action.MODIFY,
                        "医技复核后：未见明显异常", null, "复核采纳", 0L));

        assertThat(reviewed.reviewStatus()).isEqualTo(AiReportStatus.MODIFIED_ADOPTED);
        assertThat(reviewed.findingText()).contains("医技复核后");
    }

    @Test
    void doctorCanReadVisitMedicalTechResultsWithFinalResult() {
        MedicalTechTask task = task(101L, MedicalTechTaskType.EXAMINATION,
                MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED);
        FinalResult result = new FinalResult();
        ReflectionTestUtils.setField(result, "id", 301L);
        result.setTaskId(101L);
        result.setResultContent("影像所见正常");
        result.setConclusion("未见明显异常");
        when(taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(80001L)).thenReturn(java.util.List.of(task));
        when(finalResultRepository.findByTaskId(101L)).thenReturn(Optional.of(result));

        var results = service.listVisitResults(doctorUser(), 80001L);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).status()).isEqualTo(MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED);
        assertThat(results.get(0).finalResult()).isNotNull();
        assertThat(results.get(0).finalResult().conclusion()).isEqualTo("未见明显异常");
    }

    @Test
    void patientCannotReadVisitMedicalTechResults() {
        assertThatThrownBy(() -> service.listVisitResults(patientUser(), 80001L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void examinationAndLabRolesCannotOperateEachOthersTasks() {
        MedicalTechTask examination = task(101L, MedicalTechTaskType.EXAMINATION, MedicalTechTaskStatus.CREATED);
        MedicalTechTask lab = task(102L, MedicalTechTaskType.LAB_TEST, MedicalTechTaskStatus.CREATED);
        when(taskRepository.findById(101L)).thenReturn(Optional.of(examination));
        when(taskRepository.findById(102L)).thenReturn(Optional.of(lab));

        assertThat(service.accept(examDoctor(), 101L).status()).isEqualTo(MedicalTechTaskStatus.ACCEPTED);
        assertThatThrownBy(() -> service.accept(examDoctor(), 102L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.collectSample(labDoctor(), 101L)).isInstanceOf(BusinessException.class);
    }

    @Test
    void labDoctorCannotRequestImageAnalysisForLabTask() {
        MedicalTechTask lab = task(102L, MedicalTechTaskType.LAB_TEST, MedicalTechTaskStatus.COMPLETED);
        when(taskRepository.findById(102L)).thenReturn(Optional.of(lab));

        assertThatThrownBy(() -> service.requestImageAnalysis(labDoctor(), 102L,
                new RequestAiReportRequest(false, java.util.Map.of())))
                .isInstanceOf(BusinessException.class);
        verify(aiSceneClient, never()).invoke(eq("IMAGE_ANALYSIS"), any(), any(), any(), any(), anyMap(), anyBoolean());
    }

    private ApplyPaymentSucceededEventRequest payment(String businessType, Long chargeBillId,
            Long paymentRecordId, String itemName) {
        return new ApplyPaymentSucceededEventRequest("event-" + paymentRecordId, paymentRecordId, chargeBillId,
                businessType, 90001L, 1001L, 90001L, 80001L, 70001L, 6001L, itemName,
                301L, 12L, 21L, "放射科", java.math.BigDecimal.TEN, java.time.LocalDateTime.now(),
                "trace-" + paymentRecordId);
    }

    private MedicalTechTask task(Long id, MedicalTechTaskType taskType, MedicalTechTaskStatus status) {
        MedicalTechTask task = new MedicalTechTask();
        ReflectionTestUtils.setField(task, "id", id);
        task.setTaskNo("MT" + id);
        task.setTaskType(taskType);
        task.setStatus(status);
        task.setMedicalOrderId(90001L);
        task.setVisitCaseId(80001L);
        task.setRegistrationId(70001L);
        task.setPatientId(1001L);
        task.setChargeBillId(810001L);
        task.setPaymentRecordId(820001L);
        task.setItemId(6001L);
        task.setItemName(taskType == MedicalTechTaskType.EXAMINATION ? "胸部CT" : "血常规");
        return task;
    }

    private CurrentUserInfo staffUser() {
        return new CurrentUserInfo(2L, "MEDICAL_TECH", Set.of("MEDICAL_TECH"), null,
                301L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo examDoctor() {
        return new CurrentUserInfo(3L, "EXAM_DOCTOR", Set.of("EXAM_DOCTOR"), null,
                302L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo labDoctor() {
        return new CurrentUserInfo(4L, "LAB_DOCTOR", Set.of("LAB_DOCTOR"), null,
                303L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(5L, "DOCTOR", Set.of("DOCTOR"), null,
                304L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(6L, "PATIENT", Set.of("PATIENT"), 1001L,
                null, null, null, "default", 1L, 1L);
    }
}
