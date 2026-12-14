package com.neusoft.cloudclinic.outpatient.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.outpatient.domain.DiagnosisRecord;
import com.neusoft.cloudclinic.outpatient.domain.InitialConsultationRecord;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrder;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;
import com.neusoft.cloudclinic.outpatient.domain.VisitCase;
import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import com.neusoft.cloudclinic.outpatient.dto.ApplyCaseArchivedEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ApplyQueueChangedEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ConfirmMedicalOrderRequest;
import com.neusoft.cloudclinic.outpatient.dto.CompleteRegistrationVisitCommand;
import com.neusoft.cloudclinic.outpatient.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.outpatient.dto.MedicalRecordHomeResponse;
import com.neusoft.cloudclinic.outpatient.dto.PatientSummaryResponse;
import com.neusoft.cloudclinic.outpatient.dto.SaveDiagnosisRequest;
import com.neusoft.cloudclinic.outpatient.dto.SaveInitialConsultationRequest;
import com.neusoft.cloudclinic.outpatient.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.catalog.CatalogServiceClient.MedicalItemSnapshot;
import java.math.BigDecimal;
import com.neusoft.cloudclinic.outpatient.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.registration.RegistrationServiceClient;
import com.neusoft.cloudclinic.outpatient.repository.AiSuggestionDraftRepository;
import com.neusoft.cloudclinic.outpatient.repository.DiagnosisRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.InitialConsultationRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.MedicalOrderRepository;
import com.neusoft.cloudclinic.outpatient.repository.VisitCaseRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

class OutpatientApplicationServiceMedicalRecordHomeTest {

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
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient = mock(MedicalRecordArchiveReadinessClient.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final List<DiagnosisRecord> diagnoses = new ArrayList<>();
    private final List<MedicalOrder> orders = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(10);

    private OutpatientApplicationService service;
    private VisitCase visitCase;
    private InitialConsultationRecord initial;

    @BeforeEach
    void setUp() {
        service = new OutpatientApplicationService(visitCaseRepository, initialRepository, diagnosisRepository,
                aiSuggestionRepository, medicalOrderRepository, outboxEventPublisher, billingServiceClient,
                catalogServiceClient, patientServiceClient, registrationServiceClient, archiveReadinessClient,
                idempotencyService, aiSceneClient, new ObjectMapper());
        visitCase = visitCase();
        when(visitCaseRepository.findById(1L)).thenReturn(Optional.of(visitCase));
        when(patientServiceClient.getSummary(1L, 200L, 100L, null)).thenReturn(new PatientSummaryResponse(100L, "Alice"));
        when(initialRepository.findByVisitCaseId(1L)).thenAnswer(invocation -> Optional.ofNullable(initial));
        when(diagnosisRepository.findByVisitCaseIdOrderByIdAsc(1L)).thenReturn(diagnoses);
        when(medicalOrderRepository.findByVisitCaseIdOrderByIdAsc(1L)).thenReturn(orders);
        when(aiSuggestionRepository.findByVisitCaseIdOrderByIdDesc(1L)).thenReturn(List.of());
        when(initialRepository.save(any(InitialConsultationRecord.class))).thenAnswer(invocation -> {
            initial = invocation.getArgument(0);
            setId(initial);
            return initial;
        });
        when(diagnosisRepository.save(any(DiagnosisRecord.class))).thenAnswer(invocation -> {
            DiagnosisRecord record = invocation.getArgument(0);
            setId(record);
            diagnoses.add(record);
            return record;
        });
        when(medicalOrderRepository.save(any(MedicalOrder.class))).thenAnswer(invocation -> {
            MedicalOrder order = invocation.getArgument(0);
            if (order.getId() == null) {
                setId(order);
                orders.add(order);
            }
            return order;
        });
        when(billingServiceClient.createOrderBill(any(), any())).thenReturn(new CreateChargeBillResult(900L, "UNPAID", true));
        when(registrationServiceClient.completeVisit(any())).thenReturn(true);
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
    }

    @Test
    void readsCompleteHomeViewWithEmptyClinicalRecords() {
        MedicalRecordHomeResponse home = service.getMedicalRecordHome(doctor(), 1L);

        assertThat(home.visitCase().id()).isEqualTo(1L);
        assertThat(home.patientSummary().patientName()).isEqualTo("Alice");
        assertThat(home.initialConsultation()).isNull();
        assertThat(home.diagnoses()).isEmpty();
        assertThat(home.medicalOrders()).isEmpty();
        assertThat(home.workflowStatus().registrationFeeLinked()).isTrue();
        assertThat(home.workflowStatus().hasDiagnosis()).isFalse();
    }

    @Test
    void savedInitialAndDiagnosisAreVisibleInHomeView() {
        service.saveInitial(doctor(), 1L, new SaveInitialConsultationRequest("cough", "two days", "normal"));
        service.saveDiagnosis(doctor(), 1L, new SaveDiagnosisRequest("J06.900", "URI", true));

        MedicalRecordHomeResponse home = service.getMedicalRecordHome(doctor(), 1L);

        assertThat(home.initialConsultation().chiefComplaint()).isEqualTo("cough");
        assertThat(home.diagnoses()).extracting("diagnosisName").containsExactly("URI");
        assertThat(home.workflowStatus().hasInitialConsultation()).isTrue();
        assertThat(home.workflowStatus().hasDiagnosis()).isTrue();
    }

    @Test
    void confirmedMedicalOrderUpdatesHomeStatusAndChargeLink() {
        when(catalogServiceClient.getMedicalItem(20L, null))
                .thenReturn(new MedicalItemSnapshot(20L, "Blood test", "LAB_TEST", new BigDecimal("28.00"), "ENABLED"));
        service.confirmMedicalOrder(doctor(), 1L,
                new ConfirmMedicalOrderRequest(MedicalOrderType.LAB_TEST, 20L, "Blood test", 1, "routine",
                        null, "doctor reviewed"),
                "order-key-1");

        MedicalRecordHomeResponse home = service.getMedicalRecordHome(doctor(), 1L);

        assertThat(home.medicalOrders()).hasSize(1);
        assertThat(home.medicalOrders().get(0).chargeBillId()).isEqualTo(900L);
        assertThat(home.workflowStatus().hasMedicalOrder()).isTrue();
        assertThat(home.workflowStatus().orderChargeLinked()).isTrue();
        assertThat(home.visitCase().status()).isEqualTo(VisitCaseStatus.ORDER_CONFIRMED);
    }

    @Test
    void confirmMedicalOrderFailsBeforePublishingWhenChargeBillCreationFails() {
        when(catalogServiceClient.getMedicalItem(anyLong(), any()))
                .thenReturn(new MedicalItemSnapshot(20L, "Blood test", "LAB_TEST", new BigDecimal("28.00"), "ENABLED"));
        when(billingServiceClient.createOrderBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(null, "BILL_PENDING", false));

        assertThatThrownBy(() -> service.confirmMedicalOrder(doctor(), 1L,
                new ConfirmMedicalOrderRequest(MedicalOrderType.LAB_TEST, 20L, "Blood test", 1, "routine",
                        null, "doctor reviewed"),
                "order-key-bill-failed"))
                .isInstanceOf(com.neusoft.cloudclinic.common.exception.BusinessException.class)
                .hasMessageContaining("charge bill creation failed");

        assertThat(visitCase.getStatus()).isEqualTo(VisitCaseStatus.IN_CONSULTATION);
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void archivedCaseCompletesRegistrationAndQueueReadModel() {
        LocalDateTime archivedAt = LocalDateTime.of(2026, 6, 29, 10, 30);

        service.applyCaseArchived(new ApplyCaseArchivedEventRequest(1L, 700L, 800L, "CA1",
                archivedAt, "case-archived:800", "trace-800"));

        assertThat(visitCase.getStatus()).isEqualTo(VisitCaseStatus.COMPLETED);
        ArgumentCaptor<CompleteRegistrationVisitCommand> commandCaptor =
                ArgumentCaptor.forClass(CompleteRegistrationVisitCommand.class);
        verify(registrationServiceClient).completeVisit(commandCaptor.capture());
        CompleteRegistrationVisitCommand command = commandCaptor.getValue();
        assertThat(command.registrationId()).isEqualTo(200L);
        assertThat(command.visitCaseId()).isEqualTo(1L);
        assertThat(command.medicalRecordId()).isEqualTo(700L);
        assertThat(command.archiveId()).isEqualTo(800L);
        assertThat(command.archiveNo()).isEqualTo("CA1");
        assertThat(command.archivedAt()).isEqualTo(archivedAt);
    }

    @Test
    void queueAcceptedEventMovesWaitingVisitIntoConsultation() {
        visitCase.setStatus(VisitCaseStatus.WAITING);
        when(visitCaseRepository.findByRegistrationId(200L)).thenReturn(Optional.of(visitCase));

        var response = service.applyQueueChanged(new ApplyQueueChangedEventRequest(
                "queue-event-1", 200L, 21L, "IN_CONSULTATION", "QUEUE_ACCEPTED", "trace-queue"));

        assertThat(response.status()).isEqualTo(VisitCaseStatus.IN_CONSULTATION);
        assertThat(visitCase.getStatus()).isEqualTo(VisitCaseStatus.IN_CONSULTATION);
    }

    private VisitCase visitCase() {
        VisitCase value = new VisitCase();
        ReflectionTestUtils.setField(value, "id", 1L);
        value.setVisitNo("VIS1");
        value.setRegistrationId(200L);
        value.setPatientId(100L);
        value.setDepartmentId(30L);
        value.setDepartmentName("General");
        value.setDoctorProfileId(40L);
        value.setDoctorStaffId(50L);
        value.setDoctorName("Dr. Test");
        value.setAppointmentDate(LocalDate.of(2026, 6, 25));
        value.setChargeBillId(800L);
        value.setStatus(VisitCaseStatus.IN_CONSULTATION);
        return value;
    }

    private CurrentUserInfo doctor() {
        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, 50L, 30L, 40L, "default", 1, 1);
    }

    private void setId(Object entity) {
        ReflectionTestUtils.setField(entity, "id", ids.getAndIncrement());
    }
}
