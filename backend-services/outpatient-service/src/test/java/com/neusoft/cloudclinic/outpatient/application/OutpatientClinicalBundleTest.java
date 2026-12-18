package com.neusoft.cloudclinic.outpatient.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.outpatient.domain.DiagnosisRecord;
import com.neusoft.cloudclinic.outpatient.domain.InitialConsultationRecord;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrder;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;
import com.neusoft.cloudclinic.outpatient.domain.VisitCase;
import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import com.neusoft.cloudclinic.outpatient.dto.ClinicalBundleResponse;
import com.neusoft.cloudclinic.outpatient.dto.PatientSummaryResponse;
import com.neusoft.cloudclinic.outpatient.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.registration.RegistrationServiceClient;
import com.neusoft.cloudclinic.outpatient.repository.AiSuggestionDraftRepository;
import com.neusoft.cloudclinic.outpatient.repository.DiagnosisRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.InitialConsultationRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.MedicalOrderRepository;
import com.neusoft.cloudclinic.outpatient.repository.VisitCaseRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class OutpatientClinicalBundleTest {

    private final VisitCaseRepository visitCaseRepository = mock(VisitCaseRepository.class);
    private final InitialConsultationRecordRepository initialRepository = mock(InitialConsultationRecordRepository.class);
    private final DiagnosisRecordRepository diagnosisRepository = mock(DiagnosisRecordRepository.class);
    private final AiSuggestionDraftRepository aiSuggestionRepository = mock(AiSuggestionDraftRepository.class);
    private final MedicalOrderRepository medicalOrderRepository = mock(MedicalOrderRepository.class);
    private final OutpatientOutboxEventPublisher outboxEventPublisher = mock(OutpatientOutboxEventPublisher.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final CatalogServiceClient catalogServiceClient = mock(CatalogServiceClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final RegistrationServiceClient registrationServiceClient = mock(RegistrationServiceClient.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);

    private OutpatientApplicationService service;
    private VisitCase visitCase;

    @BeforeEach
    void setUp() {
        service = new OutpatientApplicationService(visitCaseRepository, initialRepository, diagnosisRepository,
                aiSuggestionRepository, medicalOrderRepository, outboxEventPublisher, billingServiceClient,
                catalogServiceClient, patientServiceClient, registrationServiceClient, archiveReadinessClient,
                idempotencyService, aiSceneClient, new ObjectMapper());
        visitCase = new VisitCase();
        ReflectionTestUtils.setField(visitCase, "id", 1L);
        visitCase.setVisitNo("VIS1");
        visitCase.setRegistrationId(200L);
        visitCase.setPatientId(100L);
        visitCase.setDepartmentId(30L);
        visitCase.setDepartmentName("呼吸内科");
        visitCase.setDoctorProfileId(40L);
        visitCase.setDoctorStaffId(50L);
        visitCase.setDoctorName("王医生");
        visitCase.setAppointmentDate(LocalDate.of(2026, 12, 18));
        visitCase.setStatus(VisitCaseStatus.IN_CONSULTATION);
        when(visitCaseRepository.findById(1L)).thenReturn(Optional.of(visitCase));
        when(patientServiceClient.getSummary(1L, 200L, 100L, null))
                .thenReturn(new PatientSummaryResponse(100L, "张三"));
        when(initialRepository.findByVisitCaseId(1L)).thenReturn(Optional.empty());
        when(diagnosisRepository.findByVisitCaseIdOrderByIdAsc(1L)).thenReturn(List.of());
        when(medicalOrderRepository.findByVisitCaseIdOrderByIdAsc(1L)).thenReturn(List.of());
    }

    @Test
    void doctorOwnsVisitReceivesRealClinicalFields() {
        InitialConsultationRecord initial = new InitialConsultationRecord();
        initial.setVisitCaseId(1L);
        initial.setChiefComplaint("咳嗽");
        initial.setPresentIllness("干咳三天");
        initial.setPhysicalExam("咽部充血");
        when(initialRepository.findByVisitCaseId(1L)).thenReturn(Optional.of(initial));
        DiagnosisRecord diagnosis = new DiagnosisRecord();
        diagnosis.setVisitCaseId(1L);
        diagnosis.setDiagnosisCode("J06.900");
        diagnosis.setDiagnosisName("急性上呼吸道感染");
        diagnosis.setPrimaryDiagnosis(true);
        when(diagnosisRepository.findByVisitCaseIdOrderByIdAsc(1L)).thenReturn(List.of(diagnosis));
        MedicalOrder order = new MedicalOrder();
        order.setVisitCaseId(1L);
        order.setOrderType(MedicalOrderType.LAB_TEST);
        order.setItemId(20L);
        order.setItemName("血常规");
        order.setQuantity(1);
        order.setInstructions("空腹");
        when(medicalOrderRepository.findByVisitCaseIdOrderByIdAsc(1L)).thenReturn(List.of(order));

        ClinicalBundleResponse bundle = service.getClinicalBundle(1L, doctorActor(50L));

        assertThat(bundle.visitCaseId()).isEqualTo(1L);
        assertThat(bundle.patientId()).isEqualTo(100L);
        assertThat(bundle.patientName()).isEqualTo("张三");
        assertThat(bundle.doctorStaffId()).isEqualTo(50L);
        assertThat(bundle.departmentId()).isEqualTo(30L);
        assertThat(bundle.status()).isEqualTo(VisitCaseStatus.IN_CONSULTATION);
        assertThat(bundle.initialConsultation().chiefComplaint()).isEqualTo("咳嗽");
        assertThat(bundle.initialConsultation().presentIllness()).isEqualTo("干咳三天");
        assertThat(bundle.initialConsultation().physicalExam()).isEqualTo("咽部充血");
        assertThat(bundle.diagnoses()).singleElement().satisfies(value -> {
            assertThat(value.diagnosisCode()).isEqualTo("J06.900");
            assertThat(value.diagnosisName()).isEqualTo("急性上呼吸道感染");
            assertThat(value.primaryDiagnosis()).isTrue();
        });
        assertThat(bundle.medicalOrders()).singleElement().satisfies(value -> {
            assertThat(value.orderType()).isEqualTo(MedicalOrderType.LAB_TEST);
            assertThat(value.itemName()).isEqualTo("血常规");
            assertThat(value.quantity()).isEqualTo(1);
            assertThat(value.instructions()).isEqualTo("空腹");
        });
    }

    @Test
    void doctorFromAnotherVisitIsRejected() {
        assertThatThrownBy(() -> service.getClinicalBundle(1L, doctorActor(51L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("医生只能读取本人就诊的临床数据")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verifyNoInteractions(patientServiceClient);
    }

    @Test
    void adminAllowedOnlyWhenTargetDoctorMatchesVisitDoctor() {
        ClinicalBundleResponse allowed = service.getClinicalBundle(1L, adminActor(50L));
        assertThat(allowed.visitCaseId()).isEqualTo(1L);

        assertThatThrownBy(() -> service.getClinicalBundle(1L, adminActor(51L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.getClinicalBundle(1L, adminActor(null)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void patientRoleIsRejected() {
        InternalActorEnvelope patient = new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null,
                "default");

        assertThatThrownBy(() -> service.getClinicalBundle(1L, patient))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.getClinicalBundle(1L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    private InternalActorEnvelope doctorActor(Long staffId) {
        return new InternalActorEnvelope(1L, "DOCTOR", staffId, null, null, null, "default");
    }

    private InternalActorEnvelope adminActor(Long targetDoctorStaffId) {
        return new InternalActorEnvelope(1L, "ADMIN", null, null, null, targetDoctorStaffId, "default");
    }
}
