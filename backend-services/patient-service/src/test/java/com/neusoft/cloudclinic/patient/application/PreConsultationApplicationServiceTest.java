package com.neusoft.cloudclinic.patient.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.patient.domain.AiCallStatus;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.PreConsultationBinding;
import com.neusoft.cloudclinic.patient.domain.PreConsultationSession;
import com.neusoft.cloudclinic.patient.domain.PreConsultationStatus;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;
import com.neusoft.cloudclinic.patient.domain.TriageResult;
import com.neusoft.cloudclinic.patient.domain.TriageUrgency;
import com.neusoft.cloudclinic.patient.dto.AppendPreConsultationMessageRequest;
import com.neusoft.cloudclinic.patient.dto.BindPreConsultationRequest;
import com.neusoft.cloudclinic.patient.dto.CreatePreConsultationSessionRequest;
import com.neusoft.cloudclinic.patient.dto.InternalDoctorInitialSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.RecommendedDoctorSnapshot;
import com.neusoft.cloudclinic.patient.dto.TriageConsultRequest;
import com.neusoft.cloudclinic.patient.dto.TriageResultResponse;
import com.neusoft.cloudclinic.patient.infrastructure.ai.PreConsultationAiClient;
import com.neusoft.cloudclinic.patient.infrastructure.catalog.CatalogClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationBindingRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationMessageRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import com.neusoft.cloudclinic.patient.repository.TriageResultRepository;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PreConsultationApplicationServiceTest {

    private static final CurrentUserInfo TEST_USER = new CurrentUserInfo(
            1L, "PATIENT", Set.of("PATIENT"), 100L, null, null, null, "default", 0L, 0L);

    @Mock
    private PatientProfileRepository patientProfileRepository;
    @Mock
    private PreConsultationSessionRepository sessionRepository;
    @Mock
    private PreConsultationMessageRepository messageRepository;
    @Mock
    private TriageResultRepository triageResultRepository;
    @Mock
    private PreConsultationBindingRepository bindingRepository;
    @Mock
    private CatalogClient catalogClient;
    @Mock
    private PreConsultationAiClient aiClient;
    @Mock
    private ObjectMapper objectMapper;
    @Mock
    private OutboxEventRepository outboxEventRepository;

    private PreConsultationApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        lenient().when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        lenient().when(messageRepository.findBySessionIdOrderByTurnNoAsc(any())).thenReturn(List.of());
        lenient().when(sessionRepository.save(any(PreConsultationSession.class))).thenAnswer(invocation -> {
            PreConsultationSession session = invocation.getArgument(0);
            if (session.getId() == null) {
                setBaseField(session, "id", 1L);
            }
            setBaseField(session, "version", 0L);
            return session;
        });
        lenient().when(triageResultRepository.save(any(TriageResult.class))).thenAnswer(invocation -> {
            TriageResult result = invocation.getArgument(0);
            setBaseField(result, "id", 10L);
            return result;
        });
        lenient().when(bindingRepository.save(any(PreConsultationBinding.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service = new PreConsultationApplicationService(patientProfileRepository, sessionRepository, messageRepository,
                triageResultRepository, bindingRepository, catalogClient, aiClient, objectMapper,
                new PatientOutboxEventPublisher(outboxEventRepository, objectMapper));
    }

    @Test
    void createSessionCreatesAndPublishesEvent() {
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));

        var response = service.createSession(TEST_USER, new CreatePreConsultationSessionRequest("头痛", null, null, null));

        assertThat(response.status()).isIn(PreConsultationStatus.CREATED, PreConsultationStatus.COLLECTING);
        verify(outboxEventRepository).save(argThat(event -> "PatientPreConsultationCreated".equals(event.getEventType())));
    }

    @Test
    void appendMessageTransitionsStatusToAiChatRunning() {
        PreConsultationSession session = session(PreConsultationStatus.COLLECTING);
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session));
        when(messageRepository.countBySessionId(1L)).thenReturn(1);
        when(aiClient.askFollowUp(any())).thenReturn(new PreConsultationAiClient.AiFollowUpResponse(
                "追问", "summary", "mock-ai-1", "rag", "v1", AiCallStatus.DEGRADED, "degraded"));

        service.appendMessage(TEST_USER, 1L, new AppendPreConsultationMessageRequest("持续三天"));

        assertThat(session.getStatus()).isEqualTo(PreConsultationStatus.DEGRADED_COMPLETED);
    }

    @Test
    void appendMessageTransitionsToTriageReadyOnSuccess() {
        PreConsultationSession session = session(PreConsultationStatus.COLLECTING);
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session));
        when(aiClient.askFollowUp(any())).thenReturn(new PreConsultationAiClient.AiFollowUpResponse(
                "追问", "summary", "mock-ai-1", "rag", "v1", AiCallStatus.SUCCEEDED, null));

        service.appendMessage(TEST_USER, 1L, new AppendPreConsultationMessageRequest("持续三天"));

        assertThat(session.getStatus()).isEqualTo(PreConsultationStatus.TRIAGE_READY);
    }

    @Test
    void appendMessageRejectsClosedSession() {
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session(PreConsultationStatus.CLOSED)));

        assertBusinessError(() -> service.appendMessage(TEST_USER, 1L,
                new AppendPreConsultationMessageRequest("持续三天")), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void getSessionReturnsOwnedSession() {
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session(PreConsultationStatus.COLLECTING)));
        when(triageResultRepository.findFirstBySessionIdOrderByCreatedAtDesc(1L)).thenReturn(Optional.empty());

        assertThat(service.getSession(TEST_USER, 1L)).isNotNull();
    }

    @Test
    void triagePersistsResultAndPublishesEvent() {
        mockTriagePath(AiCallStatus.DEGRADED);

        TriageResultResponse response = service.triage(TEST_USER, 1L);

        assertThat(response.departmentName()).isEqualTo("全科");
        assertThat(response.aiCallStatus()).isEqualTo(AiCallStatus.DEGRADED);
        verify(outboxEventRepository).save(argThat(event -> event instanceof OutboxEvent
                && "PatientTriageCompleted".equals(((OutboxEvent) event).getEventType())));
    }

    @Test
    void triageSuccessSetsTriageCompleted() {
        PreConsultationSession session = mockTriagePath(AiCallStatus.SUCCEEDED);

        service.triage(TEST_USER, 1L);

        assertThat(session.getStatus()).isEqualTo(PreConsultationStatus.TRIAGE_COMPLETED);
    }

    @Test
    void triageDegradedSetsDegradedCompleted() {
        PreConsultationSession session = mockTriagePath(AiCallStatus.DEGRADED);

        service.triage(TEST_USER, 1L);

        assertThat(session.getStatus()).isEqualTo(PreConsultationStatus.DEGRADED_COMPLETED);
    }

    @Test
    void triageFallsBackToCatalogRecommendationWhenAiClientFails() {
        PreConsultationSession session = session(PreConsultationStatus.TRIAGE_READY);
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session));
        when(catalogClient.listDepartments(null)).thenReturn(List.of(
                new CatalogClient.CatalogDepartmentSnapshot(8L, "呼吸内科", "呼吸内科", "咳嗽")));
        when(catalogClient.listDoctors(1L, null)).thenReturn(List.of(
                new CatalogClient.CatalogDoctorSnapshot(18L, 118L, "李医生", 8L,
                        "呼吸内科", "主任医师", "呼吸系统疾病", new BigDecimal("35.00"), true)));
        when(aiClient.triage(any())).thenThrow(new RuntimeException("ai downstream unavailable"));

        TriageResultResponse response = service.triage(TEST_USER, 1L);

        assertThat(response.departmentName()).isEqualTo("呼吸内科");
        assertThat(response.aiCallStatus()).isEqualTo(AiCallStatus.DEGRADED);
        assertThat(response.recommendedDoctors()).extracting(RecommendedDoctorSnapshot::doctorName)
                .containsExactly("李医生");
        assertThat(session.getStatus()).isEqualTo(PreConsultationStatus.DEGRADED_COMPLETED);
        ArgumentCaptor<TriageResult> resultCaptor = ArgumentCaptor.forClass(TriageResult.class);
        verify(triageResultRepository).save(resultCaptor.capture());
        assertThat(resultCaptor.getValue().getDegradedReason())
                .startsWith("AI_TRIAGE_DOWNSTREAM_UNAVAILABLE");
    }

    @Test
    void compatConsultWithJwtCreatesSessionAndTriages() {
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));
        PreConsultationSession session = session(PreConsultationStatus.CREATED);
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session));
        when(aiClient.triage(any())).thenReturn(aiTriage(AiCallStatus.DEGRADED));

        TriageResultResponse response = service.compatConsult(TEST_USER,
                new TriageConsultRequest(null, "发热", "咳嗽", null, null));

        assertThat(response).isNotNull();
    }

    @Test
    void compatConsultWithoutJwtCreatesAnonymousSession() {
        when(aiClient.triage(any())).thenReturn(aiTriage(AiCallStatus.DEGRADED));

        service.compatConsult(null, new TriageConsultRequest(null, "发热", null, null, null));

        verify(sessionRepository).save(argThat(session -> session.getPatientId() == null));
    }

    @Test
    void bindRegistrationUpdatesSessionAndPublishesEvent() {
        PreConsultationSession session = session(PreConsultationStatus.TRIAGE_COMPLETED);
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session));

        service.bindRegistration(new BindPreConsultationRequest(1L, 100L, null), "registration-service");

        assertThat(session.getRegistrationId()).isEqualTo(100L);
        assertThat(session.getStatus()).isEqualTo(PreConsultationStatus.BOUND_REGISTRATION);
        verify(outboxEventRepository).save(argThat(event -> "PatientPreConsultationBound".equals(event.getEventType())));
    }

    @Test
    void bindRegistrationRejectsNullRegistrationId() {
        assertBusinessError(() -> service.bindRegistration(new BindPreConsultationRequest(1L, null, null),
                "registration-service"), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void bindVisitUpdatesSessionAndPublishesEvent() {
        PreConsultationSession session = session(PreConsultationStatus.TRIAGE_COMPLETED);
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session));

        service.bindVisit(new BindPreConsultationRequest(1L, null, 200L), "outpatient-service");

        assertThat(session.getVisitCaseId()).isEqualTo(200L);
        assertThat(session.getStatus()).isEqualTo(PreConsultationStatus.BOUND_VISIT);
        verify(outboxEventRepository).save(argThat(event -> "PatientPreConsultationBound".equals(event.getEventType())));
    }

    @Test
    void bindVisitRejectsNullVisitCaseId() {
        assertBusinessError(() -> service.bindVisit(new BindPreConsultationRequest(1L, null, null),
                "outpatient-service"), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void getDoctorInitialSummaryByRegistrationReturnsSummary() {
        when(sessionRepository.findByRegistrationId(100L)).thenReturn(Optional.of(session(PreConsultationStatus.BOUND_REGISTRATION)));

        InternalDoctorInitialSummaryResponse response = service.getDoctorInitialSummaryByRegistration(100L);

        assertThat(response.sessionId()).isEqualTo(1L);
    }

    @Test
    void getDoctorInitialSummaryByRegistrationRejectsNotFound() {
        when(sessionRepository.findByRegistrationId(999L)).thenReturn(Optional.empty());

        assertBusinessError(() -> service.getDoctorInitialSummaryByRegistration(999L), ErrorCode.NOT_FOUND);
    }

    @Test
    void getDoctorInitialSummaryByVisitCaseReturnsSummary() {
        when(sessionRepository.findByVisitCaseId(200L)).thenReturn(Optional.of(session(PreConsultationStatus.BOUND_VISIT)));

        InternalDoctorInitialSummaryResponse response = service.getDoctorInitialSummaryByVisitCase(200L);

        assertThat(response.sessionId()).isEqualTo(1L);
    }

    @Test
    void compatConsultSessionIdNonEmptyValidation() {
        when(sessionRepository.findById(999L)).thenReturn(Optional.empty());

        assertBusinessError(() -> service.compatConsult(TEST_USER,
                new TriageConsultRequest(999L, "发热", null, null, null)), ErrorCode.NOT_FOUND);
    }

    private PreConsultationSession mockTriagePath(AiCallStatus status) {
        PreConsultationSession session = session(PreConsultationStatus.TRIAGE_READY);
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile()));
        when(sessionRepository.findById(1L)).thenReturn(Optional.of(session));
        when(aiClient.triage(any())).thenReturn(aiTriage(status));
        return session;
    }

    private PatientProfile profile() {
        PatientProfile profile = new PatientProfile();
        setBaseField(profile, "id", 100L);
        profile.setPatientNo("P202606170001");
        profile.setRealName("张三");
        profile.setPhone("13800000001");
        profile.setStatus(PatientStatus.ACTIVE);
        profile.setProfileStatus(ProfileStatus.INCOMPLETE);
        return profile;
    }

    private PreConsultationSession session(PreConsultationStatus status) {
        PreConsultationSession session = new PreConsultationSession();
        setBaseField(session, "id", 1L);
        setBaseField(session, "version", 0L);
        session.setPatientId(100L);
        session.setSessionNo("PCS001");
        session.setStatus(status);
        session.setChiefComplaint("头痛");
        session.setPromptVersion("v1");
        session.setAiCallStatus(AiCallStatus.NOT_CALLED);
        return session;
    }

    private PreConsultationAiClient.AiTriageResponse aiTriage(AiCallStatus status) {
        return new PreConsultationAiClient.AiTriageResponse(1L, "全科",
                List.of(new RecommendedDoctorSnapshot(1L, 2L, "王医生", "主任医师", "全科",
                        BigDecimal.TEN, true)),
                "reason", TriageUrgency.MEDIUM, "门诊", "summary", "mock-ai-1", "rag", "v1",
                status, status == AiCallStatus.DEGRADED ? "degraded" : null);
    }

    private void assertBusinessError(ThrowingCall call, ErrorCode errorCode) {
        assertThatThrownBy(call::invoke)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private void setBaseField(Object entity, String fieldName, Object value) {
        try {
            Field field = entity.getClass().getSuperclass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(entity, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void invoke();
    }
}
