package com.neusoft.cloudclinic.patient.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.patient.domain.MessageRole;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PreConsultationMessage;
import com.neusoft.cloudclinic.patient.domain.PreConsultationSession;
import com.neusoft.cloudclinic.patient.domain.PreConsultationStatus;
import com.neusoft.cloudclinic.patient.dto.AiAgentTurnRequest;
import com.neusoft.cloudclinic.patient.dto.AiAgentTurnResponse;
import com.neusoft.cloudclinic.patient.dto.ValidatePreConsultationBindableResponse;
import com.neusoft.cloudclinic.patient.infrastructure.ai.PreConsultationAiClient;
import com.neusoft.cloudclinic.patient.infrastructure.catalog.CatalogClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationBindingRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationMessageRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import com.neusoft.cloudclinic.patient.repository.TriageResultRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PreConsultationApplicationServiceInternalContractTest {

    private final PatientProfileRepository patientProfileRepository = mock(PatientProfileRepository.class);
    private final PreConsultationSessionRepository sessionRepository = mock(PreConsultationSessionRepository.class);
    private final PreConsultationMessageRepository messageRepository = mock(PreConsultationMessageRepository.class);
    private final TriageResultRepository triageResultRepository = mock(TriageResultRepository.class);
    private final PreConsultationBindingRepository bindingRepository = mock(PreConsultationBindingRepository.class);
    private final CatalogClient catalogClient = mock(CatalogClient.class);
    private final PreConsultationAiClient aiClient = mock(PreConsultationAiClient.class);
    private final PatientOutboxEventPublisher outboxEventPublisher = mock(PatientOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final List<PreConsultationMessage> savedMessages = new ArrayList<>();

    private PreConsultationApplicationService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new PreConsultationApplicationService(patientProfileRepository, sessionRepository,
                messageRepository, triageResultRepository, bindingRepository, catalogClient, aiClient,
                new ObjectMapper(), outboxEventPublisher, idempotencyService);
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
        when(sessionRepository.save(any(PreConsultationSession.class))).thenAnswer(invocation -> {
            PreConsultationSession session = invocation.getArgument(0);
            if (session.getId() == null) {
                ReflectionTestUtils.setField(session, "id", 501L);
            }
            return session;
        });
        when(messageRepository.save(any(PreConsultationMessage.class))).thenAnswer(invocation -> {
            PreConsultationMessage message = invocation.getArgument(0);
            savedMessages.add(message);
            return message;
        });
        when(messageRepository.countBySessionId(anyLong())).thenAnswer(invocation -> {
            Long sessionId = invocation.getArgument(0);
            return (int) savedMessages.stream()
                    .filter(message -> Objects.equals(message.getSessionId(), sessionId))
                    .count();
        });
        when(messageRepository.findBySessionIdOrderByTurnNoAsc(anyLong())).thenAnswer(invocation -> {
            Long sessionId = invocation.getArgument(0);
            return savedMessages.stream()
                    .filter(message -> Objects.equals(message.getSessionId(), sessionId))
                    .sorted(java.util.Comparator.comparing(PreConsultationMessage::getTurnNo))
                    .toList();
        });
    }

    @Test
    void patientNewTurnPersistsMessagesAndSummaryWithoutCallingAiClient() {
        stubPatient(100L);
        InternalActorEnvelope actor = new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null,
                "default");
        AiAgentTurnRequest request = new AiAgentTurnRequest(actor, null, "咳嗽", "干咳三天", "无特殊病史",
                "门诊就诊", "咳嗽三天怎么办", "建议呼吸内科就诊", "咳嗽三天，建议呼吸内科就诊", null, null,
                "AIR-AGENT-1", "呼吸道知识命中");

        AiAgentTurnResponse response = service.recordAiAgentTurn(actor, request, "ai-turn-key-1");

        assertThat(response.sessionId()).isEqualTo(501L);
        assertThat(response.patientId()).isEqualTo(100L);
        assertThat(response.status()).isEqualTo(PreConsultationStatus.TRIAGE_READY);
        assertThat(response.conversationSummary()).isEqualTo("咳嗽三天，建议呼吸内科就诊");
        assertThat(response.messages()).hasSize(2);
        assertThat(response.messages().get(0).role()).isEqualTo(MessageRole.PATIENT);
        assertThat(response.messages().get(0).content()).isEqualTo("咳嗽三天怎么办");
        assertThat(response.messages().get(0).turnNo()).isEqualTo(1);
        assertThat(response.messages().get(1).role()).isEqualTo(MessageRole.AI);
        assertThat(response.messages().get(1).content()).isEqualTo("建议呼吸内科就诊");
        assertThat(response.messages().get(1).turnNo()).isEqualTo(2);
        assertThat(response.messages().get(1).aiRecordId()).isEqualTo("AIR-AGENT-1");
        verify(idempotencyService).execute(eq("ai-turn-key-1"), eq("PATIENT_PRECONSULTATION_AI_TURN"),
                eq("patient:100:session:new"), eq(request), eq(AiAgentTurnResponse.class), any());
        verifyNoInteractions(aiClient, catalogClient, triageResultRepository);
    }

    @Test
    void adminAppendsTurnToExistingSessionOfVerifiedTargetPatient() {
        stubPatient(200L);
        PreConsultationSession session = existingSession(501L, 200L, PreConsultationStatus.TRIAGE_COMPLETED);
        when(sessionRepository.findById(501L)).thenReturn(Optional.of(session));
        savedMessages.add(existingMessage(501L, MessageRole.PATIENT, 1));
        savedMessages.add(existingMessage(501L, MessageRole.AI, 2));
        InternalActorEnvelope actor = new InternalActorEnvelope(1L, "ADMIN", null, null, 200L, null,
                "default");
        AiAgentTurnRequest request = new AiAgentTurnRequest(actor, 501L, null, null, null, null,
                "追加主诉", "追加建议", "更新后的分诊摘要", null, null, null, null);

        AiAgentTurnResponse response = service.recordAiAgentTurn(actor, request, "ai-turn-key-2");

        assertThat(response.sessionId()).isEqualTo(501L);
        assertThat(response.conversationSummary()).isEqualTo("更新后的分诊摘要");
        assertThat(response.messages()).hasSize(4);
        assertThat(response.messages().get(2).content()).isEqualTo("追加主诉");
        assertThat(response.messages().get(2).turnNo()).isEqualTo(3);
        assertThat(response.messages().get(3).content()).isEqualTo("追加建议");
        assertThat(response.messages().get(3).turnNo()).isEqualTo(4);
        assertThat(session.getConversationSummary()).isEqualTo("更新后的分诊摘要");
        verifyNoInteractions(aiClient, catalogClient);
    }

    @Test
    void patientCannotRecordTurnForAnotherPatient() {
        InternalActorEnvelope actor = new InternalActorEnvelope(10L, "PATIENT", null, 100L, 200L, null,
                "default");
        AiAgentTurnRequest request = new AiAgentTurnRequest(actor, null, "咳嗽", null, null, null,
                "message", null, null, null, null, null, null);

        assertThatThrownBy(() -> service.recordAiAgentTurn(actor, request, "ai-turn-key-3"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("患者只能为本人记录预问诊 AI 对话")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verifyNoInteractions(aiClient, catalogClient);
    }

    @Test
    void adminWithoutTargetPatientIsRejected() {
        InternalActorEnvelope actor = new InternalActorEnvelope(1L, "ADMIN", null, null, null, null,
                "default");
        AiAgentTurnRequest request = new AiAgentTurnRequest(actor, null, "咳嗽", null, null, null,
                "message", null, null, null, null, null, null);

        assertThatThrownBy(() -> service.recordAiAgentTurn(actor, request, "ai-turn-key-4"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void doctorCannotRecordAiTurn() {
        InternalActorEnvelope actor = new InternalActorEnvelope(1L, "DOCTOR", 50L, null, 100L, 50L,
                "default");
        AiAgentTurnRequest request = new AiAgentTurnRequest(actor, null, "咳嗽", null, null, null,
                "message", null, null, null, null, null, null);

        assertThatThrownBy(() -> service.recordAiAgentTurn(actor, request, "ai-turn-key-5"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void adminCannotAppendToAnotherPatientsSession() {
        stubPatient(200L);
        PreConsultationSession session = existingSession(501L, 300L, PreConsultationStatus.TRIAGE_READY);
        when(sessionRepository.findById(501L)).thenReturn(Optional.of(session));
        InternalActorEnvelope actor = new InternalActorEnvelope(1L, "ADMIN", null, null, 200L, null,
                "default");
        AiAgentTurnRequest request = new AiAgentTurnRequest(actor, 501L, null, null, null, null,
                "message", null, null, null, null, null, null);

        assertThatThrownBy(() -> service.recordAiAgentTurn(actor, request, "ai-turn-key-6"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("预问诊会话不属于目标患者")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verifyNoInteractions(aiClient, catalogClient);
    }

    @Test
    void closedSessionCannotReceiveAiTurn() {
        stubPatient(200L);
        PreConsultationSession session = existingSession(501L, 200L, PreConsultationStatus.CLOSED);
        when(sessionRepository.findById(501L)).thenReturn(Optional.of(session));
        InternalActorEnvelope actor = new InternalActorEnvelope(1L, "ADMIN", null, null, 200L, null,
                "default");
        AiAgentTurnRequest request = new AiAgentTurnRequest(actor, 501L, null, null, null, null,
                "message", null, null, null, null, null, null);

        assertThatThrownBy(() -> service.recordAiAgentTurn(actor, request, "ai-turn-key-7"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        verifyNoInteractions(aiClient, catalogClient);
    }

    @Test
    void validateBindableChecksExistenceOwnershipAndRegistrationBinding() {
        PreConsultationSession bindableSession = existingSession(700L, 100L, PreConsultationStatus.TRIAGE_READY);
        when(sessionRepository.findById(700L)).thenReturn(Optional.of(bindableSession));
        PreConsultationSession boundSession = existingSession(701L, 100L, PreConsultationStatus.BOUND_REGISTRATION);
        boundSession.setRegistrationId(900L);
        when(sessionRepository.findById(701L)).thenReturn(Optional.of(boundSession));
        when(sessionRepository.findById(999L)).thenReturn(Optional.empty());

        ValidatePreConsultationBindableResponse ok = service.validateBindable(700L, 100L);
        assertThat(ok.bindable()).isTrue();
        assertThat(ok.reason()).isNull();

        ValidatePreConsultationBindableResponse bound = service.validateBindable(701L, 100L);
        assertThat(bound.bindable()).isFalse();
        assertThat(bound.reason()).isEqualTo("ALREADY_BOUND");
        assertThat(bound.registrationId()).isEqualTo(900L);

        ValidatePreConsultationBindableResponse crossPatient = service.validateBindable(700L, 200L);
        assertThat(crossPatient.bindable()).isFalse();
        assertThat(crossPatient.reason()).isEqualTo("PATIENT_MISMATCH");

        ValidatePreConsultationBindableResponse missing = service.validateBindable(999L, 100L);
        assertThat(missing.bindable()).isFalse();
        assertThat(missing.reason()).isEqualTo("SESSION_NOT_FOUND");
        verifyNoInteractions(aiClient, catalogClient);
    }

    @Test
    void visitCaseSummaryKeepsCompatibilityWithoutActorAndRejectsCrossPatientActor() {
        PreConsultationSession session = existingSession(501L, 100L, PreConsultationStatus.TRIAGE_COMPLETED);
        ReflectionTestUtils.setField(session, "visitCaseId", 801L);
        session.setConversationSummary("预问诊摘要");
        when(sessionRepository.findByVisitCaseId(801L)).thenReturn(Optional.of(session));
        stubPatient(100L);

        assertThat(service.getDoctorInitialSummaryByVisitCase(801L).patientName()).isEqualTo("测试患者");
        assertThat(service.getDoctorInitialSummaryByVisitCase(801L,
                new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null, "default"))
                .sessionId()).isEqualTo(501L);
        assertThat(service.getDoctorInitialSummaryByVisitCase(801L,
                new InternalActorEnvelope(1L, "DOCTOR", 50L, null, null, null, "default"))
                .patientName()).isEqualTo("测试患者");

        assertThatThrownBy(() -> service.getDoctorInitialSummaryByVisitCase(801L,
                new InternalActorEnvelope(10L, "PATIENT", null, 200L, 200L, null, "default")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    private void stubPatient(Long patientId) {
        PatientProfile profile = new PatientProfile();
        ReflectionTestUtils.setField(profile, "id", patientId);
        profile.setRealName("测试患者");
        when(patientProfileRepository.findById(patientId)).thenReturn(Optional.of(profile));
    }

    private PreConsultationSession existingSession(Long id, Long patientId, PreConsultationStatus status) {
        PreConsultationSession session = new PreConsultationSession();
        ReflectionTestUtils.setField(session, "id", id);
        session.setPatientId(patientId);
        session.setSessionNo("PCS2026121800" + id);
        session.setStatus(status);
        session.setPromptVersion("patient-preconsultation-v1");
        ReflectionTestUtils.setField(session, "updatedAt", LocalDateTime.of(2026, 12, 18, 10, 0));
        return session;
    }

    private PreConsultationMessage existingMessage(Long sessionId, MessageRole role, int turnNo) {
        PreConsultationMessage message = new PreConsultationMessage();
        message.setSessionId(sessionId);
        message.setRole(role);
        message.setContent(role == MessageRole.PATIENT ? "历史用户消息" : "历史 AI 消息");
        message.setTurnNo(turnNo);
        message.setPromptVersion("patient-preconsultation-v1");
        return message;
    }
}
