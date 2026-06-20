package com.neusoft.cloudclinic.outpatient.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;

import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.outpatient.domain.AiSuggestionDraft;
import com.neusoft.cloudclinic.outpatient.domain.DiagnosisRecord;
import com.neusoft.cloudclinic.outpatient.domain.InitialConsultationRecord;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrder;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;
import com.neusoft.cloudclinic.outpatient.domain.SuggestionType;
import com.neusoft.cloudclinic.outpatient.domain.VisitCase;
import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import com.neusoft.cloudclinic.outpatient.dto.ApplyRegistrationPaidEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ConfirmMedicalOrderRequest;
import com.neusoft.cloudclinic.outpatient.dto.CreateAiSuggestionDraftRequest;
import com.neusoft.cloudclinic.outpatient.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.outpatient.dto.SaveDiagnosisRequest;
import com.neusoft.cloudclinic.outpatient.dto.SaveInitialConsultationRequest;
import com.neusoft.cloudclinic.outpatient.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.outpatient.repository.AiSuggestionDraftRepository;
import com.neusoft.cloudclinic.outpatient.repository.DiagnosisRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.InitialConsultationRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.MedicalOrderRepository;
import com.neusoft.cloudclinic.outpatient.repository.VisitCaseRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class OutpatientApplicationServiceTest {

    private final VisitCaseRepository visitCaseRepository = mock(VisitCaseRepository.class);
    private final InitialConsultationRecordRepository initialRepository = mock(InitialConsultationRecordRepository.class);
    private final DiagnosisRecordRepository diagnosisRepository = mock(DiagnosisRecordRepository.class);
    private final AiSuggestionDraftRepository aiSuggestionRepository = mock(AiSuggestionDraftRepository.class);
    private final MedicalOrderRepository medicalOrderRepository = mock(MedicalOrderRepository.class);
    private final OutpatientOutboxEventPublisher outboxEventPublisher = mock(OutpatientOutboxEventPublisher.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final OutpatientApplicationService service = new OutpatientApplicationService(
            visitCaseRepository, initialRepository, diagnosisRepository, aiSuggestionRepository,
            medicalOrderRepository, outboxEventPublisher, billingServiceClient, idempotencyService,
            aiSceneClient, new com.fasterxml.jackson.databind.ObjectMapper());

    OutpatientApplicationServiceTest() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
        when(billingServiceClient.createOrderBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(701L, "UNPAID", true));
        when(aiSceneClient.invoke(any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(new AiSceneClient.AiSceneInvokeResponse(901L, "AIR901", "ORDER_SUGGESTION",
                        "SUCCEEDED", "SPRING_AI", "order-v1", true,
                        Map.of("examSuggestions", List.of("血常规"), "treatmentSuggestions", List.of("雾化评估")),
                        List.of(), Map.of()));
    }

    @Test
    void applyRegistrationPaidCreatesVisitCaseIdempotently() {
        when(visitCaseRepository.findByRegistrationId(11L))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(visitCase()));
        when(visitCaseRepository.save(any(VisitCase.class))).thenAnswer(invocation -> {
            VisitCase saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            return saved;
        });

        var created = service.applyRegistrationPaid(paidEvent());
        var duplicate = service.applyRegistrationPaid(paidEvent());

        assertThat(created.registrationId()).isEqualTo(11L);
        assertThat(created.status()).isEqualTo(VisitCaseStatus.WAITING);
        assertThat(duplicate.id()).isEqualTo(101L);
        verify(visitCaseRepository, times(1)).save(any(VisitCase.class));
        ArgumentCaptor<Map> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(outboxEventPublisher).publish(eq("VisitCaseCreatedEvent"), eq("VisitCase"), eq(101L),
                any(), eq("outpatient.visit-case.created.v1"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue())
                .containsEntry("visitCaseId", 101L)
                .containsEntry("registrationId", 11L)
                .containsEntry("patientId", 501L)
                .containsEntry("departmentId", 12L)
                .containsEntry("departmentName", "全科门诊")
                .containsEntry("doctorProfileId", 21L)
                .containsEntry("doctorStaffId", 301L)
                .containsEntry("doctorName", "医生A")
                .containsEntry("appointmentDate", "2026-06-17")
                .containsEntry("chargeBillId", 701L)
                .containsEntry("queueTicketId", 901L)
                .containsEntry("paymentRecordId", 801L)
                .containsEntry("sourceEventId", "event-1")
                .containsEntry("sourcePaymentEventId", "pay-event-1")
                .containsEntry("status", "WAITING");
    }

    @Test
    void visitCaseAndOverviewQueriesReturnBasics() {
        VisitCase visitCase = visitCase();
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase));
        when(visitCaseRepository.findByPatientIdOrderByCreatedAtDesc(501L)).thenReturn(List.of(visitCase));
        when(initialRepository.findByVisitCaseId(101L)).thenReturn(Optional.of(new InitialConsultationRecord()));
        when(diagnosisRepository.findByVisitCaseIdOrderByIdAsc(101L)).thenReturn(List.of(new DiagnosisRecord()));
        when(medicalOrderRepository.findByVisitCaseIdOrderByIdAsc(101L)).thenReturn(List.of(new MedicalOrder()));

        assertThat(service.getVisitCase(patientUser(), 101L).visitNo()).isEqualTo("VIS101");
        var overview = service.listMine(patientUser()).get(0);
        assertThat(overview.hasInitialConsultation()).isTrue();
        assertThat(overview.diagnosisCount()).isEqualTo(1);
        assertThat(overview.orderCount()).isEqualTo(1);
    }

    @Test
    void saveInitialConsultationUpsertsRecord() {
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase()));
        when(initialRepository.findByVisitCaseId(101L)).thenReturn(Optional.empty());
        when(initialRepository.save(any(InitialConsultationRecord.class))).thenAnswer(invocation -> {
            InitialConsultationRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 201L);
            return saved;
        });

        var response = service.saveInitial(doctorUser(), 101L,
                new SaveInitialConsultationRequest("头痛", "持续三天", "体温正常"));

        assertThat(response.id()).isEqualTo(201L);
        assertThat(response.chiefComplaint()).isEqualTo("头痛");
    }

    @Test
    void saveDiagnosisStoresDoctorStaffId() {
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase()));
        when(diagnosisRepository.save(any(DiagnosisRecord.class))).thenAnswer(invocation -> {
            DiagnosisRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 301L);
            return saved;
        });

        var response = service.saveDiagnosis(doctorUser(), 101L,
                new SaveDiagnosisRequest("R51", "头痛", true));

        assertThat(response.id()).isEqualTo(301L);
        assertThat(response.doctorStaffId()).isEqualTo(301L);
    }

    @Test
    void aiSuggestionDraftDoesNotPublishMedicalOrderEvent() {
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase()));
        when(aiSuggestionRepository.save(any(AiSuggestionDraft.class))).thenAnswer(invocation -> {
            AiSuggestionDraft saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 401L);
            return saved;
        });

        var response = service.createAiSuggestionDraft(doctorUser(), 101L,
                new CreateAiSuggestionDraftRequest(SuggestionType.MEDICAL_ORDER, "{\"orders\":[]}", null));

        assertThat(response.id()).isEqualTo(401L);
        assertThat(response.status().name()).isEqualTo("DRAFT");
        assertThat(response.source()).isEqualTo("SPRING_AI");
        assertThat(response.contentJson()).contains("AIR901", "血常规");
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void confirmMedicalOrderPublishesOutboxEvent() {
        VisitCase visitCase = visitCase();
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase));
        when(medicalOrderRepository.save(any(MedicalOrder.class))).thenAnswer(invocation -> {
            MedicalOrder saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 501L);
            return saved;
        });

        var response = service.confirmMedicalOrder(doctorUser(), 101L,
                new ConfirmMedicalOrderRequest(MedicalOrderType.EXAMINATION, 6001L, "胸部CT", 1, "必要时复查"),
                "idem-order");

        assertThat(response.id()).isEqualTo(501L);
        assertThat(response.chargeBillId()).isEqualTo(701L);
        assertThat(visitCase.getStatus()).isEqualTo(VisitCaseStatus.ORDER_CONFIRMED);
        verify(billingServiceClient).createOrderBill(any(), any());
        verify(outboxEventPublisher).publish(eq("MedicalOrderConfirmedEvent"), eq("MedicalOrder"), eq(501L),
                isNull(), eq("medical-order.confirmed.v1"), org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    void confirmMedicalOrderRejectsDirectCtForOrdinaryColdWithoutJustification() {
        VisitCase visitCase = visitCase();
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase));
        InitialConsultationRecord initial = new InitialConsultationRecord();
        initial.setChiefComplaint("普通感冒三天");
        initial.setPresentIllness("鼻塞流涕，无胸痛和呼吸困难");
        when(initialRepository.findByVisitCaseId(101L)).thenReturn(Optional.of(initial));
        DiagnosisRecord diagnosis = new DiagnosisRecord();
        diagnosis.setDiagnosisName("普通感冒");
        when(diagnosisRepository.findByVisitCaseIdOrderByIdAsc(101L)).thenReturn(List.of(diagnosis));

        assertThatThrownBy(() -> service.confirmMedicalOrder(doctorUser(), 101L,
                new ConfirmMedicalOrderRequest(MedicalOrderType.EXAMINATION, 6001L, "胸部CT", 1, "筛查"),
                "idem-cold-ct"))
                .isInstanceOf(com.neusoft.cloudclinic.common.exception.BusinessException.class)
                .hasMessageContaining("ordinary cold");

        verify(medicalOrderRepository, never()).save(any());
        verify(billingServiceClient, never()).createOrderBill(any(), any());
    }

    @Test
    void confirmMedicalOrderAllowsCtWhenColdVisitHasRedFlagJustification() {
        VisitCase visitCase = visitCase();
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase));
        InitialConsultationRecord initial = new InitialConsultationRecord();
        initial.setChiefComplaint("感冒后持续高热伴胸痛");
        initial.setPresentIllness("考虑肺炎风险，需排查");
        when(initialRepository.findByVisitCaseId(101L)).thenReturn(Optional.of(initial));
        when(diagnosisRepository.findByVisitCaseIdOrderByIdAsc(101L)).thenReturn(List.of());
        when(medicalOrderRepository.save(any(MedicalOrder.class))).thenAnswer(invocation -> {
            MedicalOrder saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 502L);
            return saved;
        });

        var response = service.confirmMedicalOrder(doctorUser(), 101L,
                new ConfirmMedicalOrderRequest(MedicalOrderType.EXAMINATION, 6001L, "胸部CT", 1, "肺炎风险排查"),
                "idem-red-flag-ct");

        assertThat(response.id()).isEqualTo(502L);
        verify(billingServiceClient).createOrderBill(any(), any());
    }

    @Test
    void patientCannotReadOtherPatientVisitCase() {
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase()));

        assertThatThrownBy(() -> service.getVisitCase(otherPatientUser(), 101L))
                .isInstanceOf(com.neusoft.cloudclinic.common.exception.BusinessException.class);
    }

    @Test
    void sameDepartmentNurseCanReadButCannotWriteVisitCase() {
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase()));

        assertThat(service.getVisitCase(nurseUser(), 101L).id()).isEqualTo(101L);
        assertThatThrownBy(() -> service.saveInitial(nurseUser(), 101L,
                new SaveInitialConsultationRequest("头痛", "持续三天", "体温正常")))
                .isInstanceOf(com.neusoft.cloudclinic.common.exception.BusinessException.class);
        verify(initialRepository, never()).save(any());
    }

    @Test
    void doctorCannotWriteOtherDoctorVisitCase() {
        when(visitCaseRepository.findById(101L)).thenReturn(Optional.of(visitCase()));

        assertThatThrownBy(() -> service.confirmMedicalOrder(otherDoctorUser(), 101L,
                new ConfirmMedicalOrderRequest(MedicalOrderType.EXAMINATION, 6001L, "胸部CT", 1, "必要时复查"),
                "idem-order-other"))
                .isInstanceOf(com.neusoft.cloudclinic.common.exception.BusinessException.class);

        verify(medicalOrderRepository, never()).save(any());
        verify(outboxEventPublisher, never()).publish(eq("MedicalOrderConfirmedEvent"), any(), any(), any(), any(), any());
    }

    private ApplyRegistrationPaidEventRequest paidEvent() {
        return new ApplyRegistrationPaidEventRequest("event-1", 11L, 501L, 12L, "全科门诊",
                21L, 301L, "医生A", LocalDate.of(2026, 6, 17), 701L, 801L, 901L, "pay-event-1", "trace-1");
    }

    private VisitCase visitCase() {
        VisitCase visitCase = new VisitCase();
        ReflectionTestUtils.setField(visitCase, "id", 101L);
        visitCase.setVisitNo("VIS101");
        visitCase.setRegistrationId(11L);
        visitCase.setPatientId(501L);
        visitCase.setDepartmentId(12L);
        visitCase.setDepartmentName("全科门诊");
        visitCase.setDoctorProfileId(21L);
        visitCase.setDoctorStaffId(301L);
        visitCase.setDoctorName("医生A");
        visitCase.setAppointmentDate(LocalDate.of(2026, 6, 17));
        visitCase.setChargeBillId(701L);
        visitCase.setStatus(VisitCaseStatus.WAITING);
        return visitCase;
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"), 501L,
                null, null, null, "default", 1L, 1L);
    }

    private CurrentUserInfo otherPatientUser() {
        return new CurrentUserInfo(3L, "PATIENT", Set.of("PATIENT"), 999L,
                null, null, null, "default", 1L, 1L);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                301L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo otherDoctorUser() {
        return new CurrentUserInfo(4L, "DOCTOR", Set.of("DOCTOR"), null,
                302L, 12L, 22L, "default", 1L, 1L);
    }

    private CurrentUserInfo nurseUser() {
        return new CurrentUserInfo(5L, "NURSE", Set.of("NURSE"), null,
                401L, 12L, null, "default", 1L, 1L);
    }
}
