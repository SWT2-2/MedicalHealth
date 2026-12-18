package com.neusoft.cloudclinic.ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.agent.AiAgentResponse.PendingActionView;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.AiRegistrationClient;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.ai.dto.TriageConfirmRequest;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.ToolCallingTestAdapters;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.config.JpaAutoConfiguration;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unit/service tests for T4-1: the real Spring AI tool-calling engine runs on top of a mocked
 * {@link ChatModel} whose answers contain genuine {@code tool_calls}, the pending action state
 * machine and interaction records are persisted against a real H2 schema, and only the three
 * downstream clients / RAG query are mocked.
 */
@DataJpaTest
@Import({TriageAgentService.class, AiPendingActionService.class, AiAgentRecordSupport.class,
        AgentToolFactory.class, DegradedAgentToolOrchestrator.class, JacksonConfig.class,
        JpaAutoConfiguration.class, TriageAgentServiceTest.AiAdapterTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.datasource.url=jdbc:h2:mem:ai_triage_agent_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TriageAgentServiceTest {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> MAP_LIST_TYPE = new TypeReference<>() {
    };

    @Autowired
    private TriageAgentService triageAgentService;

    @Autowired
    private AiPendingActionService pendingActionService;

    @Autowired
    private AiPendingActionRepository pendingActionRepository;

    @Autowired
    private AiInteractionRecordRepository recordRepository;

    @Autowired
    private PromptTemplateDefinitionRepository templateRepository;

    @Autowired
    private ChatModel chatModel;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AiCatalogClient catalogClient;

    @MockitoBean
    private AiPatientClient patientClient;

    @MockitoBean
    private AiRegistrationClient registrationClient;

    @MockitoBean
    private KnowledgeApplicationService knowledgeApplicationService;

    @TestConfiguration(proxyBeanMethods = false)
    static class AiAdapterTestConfig {

        @Bean
        ChatModel chatModel() {
            return mock(ChatModel.class);
        }

        @Bean
        AiModelAdapter aiModelAdapter(ChatModel chatModel, ObjectMapper objectMapper) {
            return ToolCallingTestAdapters.adapter(chatModel, objectMapper);
        }
    }

    @BeforeEach
    void setUp() {
        recordRepository.deleteAll();
        pendingActionRepository.deleteAll();
        templateRepository.deleteAll();

        PromptTemplateDefinition template = new PromptTemplateDefinition();
        template.setScenario(AiScenario.TRIAGE_AGENT);
        template.setTemplateVersion("triage-agent-v1");
        template.setTitle("AI 导诊助手 Agent Prompt");
        template.setActive(true);
        template.setTemplateBody("你是门诊 AI 导诊助手，可使用 listDepartments、listAvailableDoctorSchedules 与 createRegistration 工具。");
        template.setOwner("seed");
        template.setVersionNote("phase3a-test");
        templateRepository.save(template);

        when(knowledgeApplicationService.query(eq(AiScenario.TRIAGE_AGENT), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.TRIAGE_AGENT, "咳嗽三天", true, List.of(),
                        List.of(new RagChunkHitResponse(11L, "CH-11", 21L, "DOC-21", "门诊导诊知识",
                                "咳嗽持续三天建议呼吸内科就诊", 88, "vidx-1")),
                        Map.of("provider", "local-deterministic-index")));
    }

    @Test
    void chatWithRealToolCallsRecommendsDepartmentsPersistsAiTurnAndIssuesPendingAction() throws Exception {
        String traceId = "trace-triage-chat-1";
        stubReadOnlyCatalog(traceId, List.of(department(2L, "呼吸内科")),
                List.of(schedule(3001L, 2L, "呼吸内科", 33L, "李医生",
                        LocalDate.of(2026, 12, 20), "MORNING", "15.00")));
        when(patientClient.recordAiAgentTurn(any(), anyString(), eq(traceId)))
                .thenReturn(new AiPatientClient.AiAgentTurn(501L, "PCS2026122000000001", 7L, "TRIAGE_READY",
                        "咳嗽三天", List.of(new AiPatientClient.TurnMessage(1L, "AI", "建议呼吸内科就诊", 2,
                                "triage-agent-v1", "1", "RAG_HIT: 1 chunks"))));
        stubChatRound("""
                {"reply":"建议您到呼吸内科就诊，李医生有可挂号排班。",
                 "extractedInfo":{"chiefComplaint":"咳嗽","duration":"3天"},
                 "followUpQuestions":["是否伴有发热？"],
                 "recommendedDepartments":[{"departmentName":"呼吸内科","departmentId":2,"reason":"咳嗽三天"}],
                 "selectedScheduleId":3001}
                """, List.of(
                new AssistantMessage.ToolCall("call-dept-1", "function", "listDepartments", "{}"),
                new AssistantMessage.ToolCall("call-sch-1", "function", "listAvailableDoctorSchedules",
                        "{\"departmentId\":2}")));

        AiAgentResponse response = triageAgentService.chat(patient(1001L, 7L),
                new TriageChatRequest(null, null, "咳嗽三天，早上有痰", "咳嗽", "咳嗽三天，早上有痰", null, "门诊",
                        2L, 3001L),
                traceId);

        assertThat(response.recordId()).isNotNull();
        assertThat(response.scenario()).isEqualTo(AiScenario.TRIAGE_AGENT);
        assertThat(response.stage()).isEqualTo(TriageAgentService.STAGE_TRIAGE_CHAT);
        assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(response.reply()).contains("呼吸内科");
        assertThat(response.ragHits()).hasSize(1);

        assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("listDepartments", "listAvailableDoctorSchedules");
        assertThat(response.toolCalls()).allSatisfy(trace -> {
            assertThat(trace.success()).isTrue();
            assertThat(trace.durationMs()).isGreaterThanOrEqualTo(0L);
        });

        Map<String, Object> structuredData = response.structuredData();
        assertThat(structuredData).containsKeys("extractedInfo", "followUpQuestions",
                "recommendedDepartments", "availableSchedules");
        assertThat(structuredData.get("extractedInfo")).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> extractedInfo = (Map<String, Object>) structuredData.get("extractedInfo");
        assertThat(extractedInfo).containsEntry("chiefComplaint", "咳嗽");
        assertThat((List<String>) structuredData.get("followUpQuestions")).containsExactly("是否伴有发热？");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> schedules = (List<Map<String, Object>>) structuredData.get("availableSchedules");
        assertThat(schedules).hasSize(1);
        assertThat(((Number) schedules.get(0).get("scheduleId")).longValue()).isEqualTo(3001L);
        assertThat(schedules.get(0).get("doctorName")).isEqualTo("李医生");
        assertThat(structuredData).containsEntry("preConsultationSessionId", 501L);
        assertThat(structuredData).containsEntry("preConsultationSessionNo", "PCS2026122000000001");

        PendingActionView pendingAction = response.pendingAction();
        assertThat(pendingAction).isNotNull();
        assertThat(pendingAction.actionType()).isEqualTo(AiPendingActionType.CREATE_REGISTRATION);
        assertThat(pendingAction.confirmationToken()).isNotBlank();
        assertThat(pendingAction.payloadSummary()).contains("scheduleId=3001", "呼吸内科", "李医生");

        AiPendingAction stored = pendingActionRepository.findByPendingActionId(pendingAction.pendingActionId())
                .orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        assertThat(stored.getActorRole()).isEqualTo("PATIENT");
        assertThat(stored.getActorPatientId()).isEqualTo(7L);
        assertThat(stored.getTargetPatientId()).isEqualTo(7L);
        assertThat(stored.getNormalizedPayloadJson()).contains("\"scheduleId\":3001",
                "\"preConsultationSessionId\":501");
        assertThat(stored.getConfirmationTokenHash()).hasSize(64)
                .isNotEqualTo(pendingAction.confirmationToken());

        ArgumentCaptor<AiPatientClient.AiAgentTurnRequest> turnCaptor =
                ArgumentCaptor.forClass(AiPatientClient.AiAgentTurnRequest.class);
        verify(patientClient).recordAiAgentTurn(turnCaptor.capture(),
                eq("agent:" + recordRepository.findById(response.recordId()).orElseThrow().getRecordNo()
                        + ":triage:turn"), eq(traceId));
        AiPatientClient.AiAgentTurnRequest turn = turnCaptor.getValue();
        assertThat(turn.actor().role()).isEqualTo("PATIENT");
        assertThat(turn.actor().patientId()).isEqualTo(7L);
        assertThat(turn.actor().targetPatientId()).isEqualTo(7L);
        assertThat(turn.sessionId()).isNull();
        assertThat(turn.userMessage()).isEqualTo("咳嗽三天，早上有痰");
        assertThat(turn.chiefComplaint()).isEqualTo("咳嗽");
        assertThat(turn.aiRecordId()).isEqualTo(String.valueOf(response.recordId()));
        assertThat(turn.promptVersion()).isEqualTo("triage-agent-v1");

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getRecordNo()).startsWith("AIR");
        assertThat(record.getScenario()).isEqualTo(AiScenario.TRIAGE_AGENT);
        assertThat(record.getPromptVersion()).isEqualTo("triage-agent-v1");
        assertThat(record.getMode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.SUCCEEDED);
        assertThat(record.isRagHit()).isTrue();
        assertThat(record.getBusinessId()).isEqualTo("501");
        Map<String, Object> metadata = readMap(record.getMetadataJson());
        assertThat(metadata).containsKeys("toolCalls", "pendingActionId", "clinicalRuleCode");
        assertThat(metadata.get("pendingActionId")).isEqualTo(pendingAction.pendingActionId());
        List<Map<String, Object>> traceJson = readMapList(objectMapper.writeValueAsString(metadata.get("toolCalls")));
        assertThat(traceJson).hasSize(2);
        assertThat(traceJson.get(0)).containsKeys("toolName", "argumentsSummary", "resultSummary", "success",
                "durationMs");

        System.out.println("triage-chat normal-path: recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", pendingActionId=" + pendingAction.pendingActionId()
                + ", confirmationTokenLength=" + pendingAction.confirmationToken().length()
                + ", preConsultationSessionId=" + structuredData.get("preConsultationSessionId")
                + ", scheduleId=3001, toolCalls=" + response.toolCalls().size()
                + ", mode=" + response.mode());
    }

    @Test
    void offlineDegradedChatStillExecutesRealReadOnlyToolsAndReturnsTraces() {
        String traceId = "trace-triage-degraded-1";
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new RuntimeException("provider offline: connection refused"));
        when(catalogClient.listDepartments(traceId)).thenReturn(List.of(department(2L, "呼吸内科")));
        when(catalogClient.findAvailableSchedules(isNull(), isNull(), isNull(), isNull(), eq(traceId)))
                .thenReturn(List.of(schedule(3001L, 2L, "呼吸内科", 33L, "李医生",
                        LocalDate.of(2026, 12, 20), "MORNING", "15.00")));
        when(patientClient.recordAiAgentTurn(any(), anyString(), eq(traceId)))
                .thenReturn(new AiPatientClient.AiAgentTurn(502L, "PCS2026122000000002", 7L, "TRIAGE_READY",
                        "咳嗽三天", List.of()));

        AiAgentResponse response = triageAgentService.chat(patient(1001L, 7L),
                new TriageChatRequest(null, null, "咳嗽三天", "咳嗽", "咳嗽三天", null, "门诊", null, 3001L),
                traceId);

        assertThat(response.mode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("listDepartments", "listAvailableDoctorSchedules");
        assertThat(response.toolCalls()).allSatisfy(trace -> {
            assertThat(trace.success()).isTrue();
            assertThat(trace.argumentsSummary()).isNotBlank();
            assertThat(trace.resultSummary()).isNotBlank();
        });
        assertThat(response.toolCalls().get(1).resultSummary()).contains("3001");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> schedules = (List<Map<String, Object>>) response.structuredData()
                .get("availableSchedules");
        assertThat(schedules).hasSize(1);
        assertThat(((Number) schedules.get(0).get("scheduleId")).longValue()).isEqualTo(3001L);
        // The deterministic degraded path still creates the two-phase pending action; the write
        // itself is only executed after confirmation.
        assertThat(response.pendingAction()).isNotNull();
        assertThat(pendingActionRepository.count()).isEqualTo(1);
        verify(patientClient).recordAiAgentTurn(any(), anyString(), eq(traceId));

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getMode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.DEGRADED);
        assertThat(readMap(record.getMetadataJson()).get("degraded")).isEqualTo(true);

        System.out.println("triage-chat degraded-path: recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", mode=" + response.mode()
                + ", toolCalls=" + response.toolCalls().stream().map(ToolCallTrace::toolName).toList()
                + ", pendingActionId=" + response.pendingAction().pendingActionId()
                + ", schedules=" + schedules.size());
    }

    @Test
    void doctorNurseClerkAndAdminWithoutTargetPatientAreReadOnlyAndNeverCallAiTurn() {
        String traceId = "trace-triage-readonly-1";
        when(catalogClient.listDepartments(traceId)).thenReturn(List.of(department(2L, "呼吸内科")));
        when(catalogClient.findAvailableSchedules(eq(2L), isNull(), isNull(), isNull(), eq(traceId)))
                .thenReturn(List.of(schedule(3001L, 2L, "呼吸内科", 33L, "李医生",
                        LocalDate.of(2026, 12, 20), "MORNING", "15.00")));
        stubChatRound("""
                {"reply":"建议呼吸内科就诊。",
                 "extractedInfo":{"chiefComplaint":"咳嗽"},
                 "recommendedDepartments":[{"departmentName":"呼吸内科","departmentId":2}]}
                """, List.of());

        List<CurrentUserInfo> readOnlyActors = List.of(
                staff("DOCTOR", 77L), staff("NURSE", 78L),
                staff("REGISTRATION_CLERK", 79L), admin(4001L));
        for (CurrentUserInfo actor : readOnlyActors) {
            AiAgentResponse response = triageAgentService.chat(actor,
                    new TriageChatRequest(null, null, "咳嗽三天", "咳嗽", "咳嗽三天", null, "门诊", null,
                            3001L), traceId);

            assertThat(response.stage()).isEqualTo(TriageAgentService.STAGE_TRIAGE_CHAT);
            assertThat(response.pendingAction()).isNull();
            assertThat(response.structuredData()).doesNotContainKey("preConsultationSessionId");
            assertThat(response.structuredData()).doesNotContainKey("pendingActionId");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> schedules = (List<Map<String, Object>>) response.structuredData()
                    .get("availableSchedules");
            assertThat(schedules).hasSize(1);
            assertThat(response.toolCalls()).allSatisfy(trace -> assertThat(trace.success()).isTrue());
        }
        verifyNoInteractions(patientClient);
        assertThat(pendingActionRepository.count()).isZero();
        assertThat(recordRepository.count()).isEqualTo(readOnlyActors.size());
        System.out.println("triage-readonly normal-path: actors=" + readOnlyActors.stream()
                        .map(CurrentUserInfo::getActiveRole).toList()
                        + ", aiTurnCalls=0, pendingActions=" + pendingActionRepository.count()
                        + ", records=" + recordRepository.count());
    }

    @Test
    void tamperedCrossUserAndMalformedPendingActionsAreRejectedWith403() {
        CurrentUserInfo patient = patient(1001L, 7L);
        AiPendingActionService.IssuedPendingAction issued = pendingActionService.createPendingAction(patient,
                AiPendingActionType.CREATE_REGISTRATION, null, 7L, null, 33L, Map.of("scheduleId", 3001L));

        BusinessException tamperedToken = catchBusinessException(() -> triageAgentService.confirm(patient,
                new TriageConfirmRequest(issued.pendingActionId(), "tampered-confirmation-token"),
                "idem-tamper-1", "trace-confirm-tamper-1"));
        assertThat(tamperedToken.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(tamperedToken.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(tamperedToken.getDetailMessage()).isEqualTo("confirmationToken mismatch");
        assertThat(pendingActionRepository.findByPendingActionId(issued.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        System.out.println("triage confirm tamper-token anomaly: httpStatus="
                + tamperedToken.getErrorCode().httpStatus().value() + ", code="
                + tamperedToken.getErrorCode().name() + ", message=" + tamperedToken.getDetailMessage());

        BusinessException crossPatient = catchBusinessException(() -> triageAgentService.confirm(
                patient(2002L, 8L),
                new TriageConfirmRequest(issued.pendingActionId(), issued.confirmationToken()),
                "idem-cross-1", "trace-confirm-cross-1"));
        assertThat(crossPatient.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(crossPatient.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(crossPatient.getDetailMessage()).isEqualTo("pending action belongs to another patient");
        assertThat(pendingActionRepository.findByPendingActionId(issued.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        System.out.println("triage confirm cross-patient anomaly: httpStatus="
                + crossPatient.getErrorCode().httpStatus().value() + ", code="
                + crossPatient.getErrorCode().name() + ", message=" + crossPatient.getDetailMessage());

        AiPendingActionService.IssuedPendingAction adminIssued = pendingActionService.createPendingAction(
                admin(4100L), AiPendingActionType.CREATE_REGISTRATION, null, 7L, null, 33L,
                Map.of("scheduleId", 3001L));
        BusinessException crossAdmin = catchBusinessException(() -> triageAgentService.confirm(admin(4200L),
                new TriageConfirmRequest(adminIssued.pendingActionId(), adminIssued.confirmationToken()),
                "idem-cross-admin-1", "trace-confirm-cross-admin-1"));
        assertThat(crossAdmin.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(crossAdmin.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(crossAdmin.getDetailMessage())
                .isEqualTo("pending action was issued to another administrator");

        BusinessException doctorConfirm = catchBusinessException(() -> triageAgentService.confirm(
                staff("DOCTOR", 77L),
                new TriageConfirmRequest(issued.pendingActionId(), issued.confirmationToken()),
                "idem-doctor-1", "trace-confirm-doctor-1"));
        assertThat(doctorConfirm.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(doctorConfirm.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(doctorConfirm.getDetailMessage()).contains("cannot confirm AI triage registration");

        BusinessException missingIdempotencyKey = catchBusinessException(() -> triageAgentService.confirm(
                patient, new TriageConfirmRequest(issued.pendingActionId(), issued.confirmationToken()),
                "   ", "trace-confirm-missing-key"));
        assertThat(missingIdempotencyKey.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(missingIdempotencyKey.getErrorCode().httpStatus().value()).isEqualTo(400);
        assertThat(missingIdempotencyKey.getDetailMessage()).isEqualTo("Idempotency-Key is required");
        System.out.println("triage confirm missing-idempotency anomaly: httpStatus="
                + missingIdempotencyKey.getErrorCode().httpStatus().value() + ", code="
                + missingIdempotencyKey.getErrorCode().name() + ", message="
                + missingIdempotencyKey.getDetailMessage());

        AiPendingAction row = pendingActionRepository.findByPendingActionId(issued.pendingActionId()).orElseThrow();
        row.setNormalizedPayloadJson("{\"scheduleId\":9999}");
        pendingActionRepository.saveAndFlush(row);
        BusinessException payloadTamper = catchBusinessException(() -> triageAgentService.confirm(patient,
                new TriageConfirmRequest(issued.pendingActionId(), issued.confirmationToken()),
                "idem-payload-tamper-1", "trace-confirm-payload-tamper-1"));
        assertThat(payloadTamper.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(payloadTamper.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(payloadTamper.getDetailMessage()).isEqualTo("pending action payload signature mismatch");
        assertThat(pendingActionRepository.findByPendingActionId(issued.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.FAILED);
        System.out.println("triage confirm payload-tamper anomaly: httpStatus="
                + payloadTamper.getErrorCode().httpStatus().value() + ", code="
                + payloadTamper.getErrorCode().name() + ", message=" + payloadTamper.getDetailMessage());
    }

    @Test
    void confirmWithModelToolCallConsumesPendingActionAndReturnsRegistrationWithDerivedKey() throws Exception {
        AiAgentResponse chat = chatForPendingAction("trace-confirm-chat-1");
        PendingActionView pending = chat.pendingAction();
        assertThat(pending).isNotNull();

        String confirmTrace = "trace-triage-confirm-1";
        stubConfirmRound();
        when(registrationClient.createRegistration(any(),
                eq("agent:" + pending.pendingActionId() + ":reg"), eq(confirmTrace)))
                .thenReturn(new AiRegistrationClient.AiRegistration(9001L, "REG2026122000000001",
                        "WAITING_PAYMENT", new BigDecimal("15.00"), 7001L));

        AiAgentResponse confirmed = triageAgentService.confirm(patient(1001L, 7L),
                new TriageConfirmRequest(pending.pendingActionId(), pending.confirmationToken()),
                "idem-confirm-1", confirmTrace);

        assertThat(confirmed.recordId()).isNotNull();
        assertThat(confirmed.scenario()).isEqualTo(AiScenario.TRIAGE_AGENT);
        assertThat(confirmed.stage()).isEqualTo(TriageAgentService.STAGE_TRIAGE_CONFIRMED);
        assertThat(confirmed.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(confirmed.pendingAction()).isNull();
        assertThat(confirmed.structuredData()).containsEntry("pendingActionId", pending.pendingActionId());
        assertThat(confirmed.structuredData()).containsEntry("registrationId", 9001L);
        assertThat(confirmed.structuredData()).containsEntry("registrationNo", "REG2026122000000001");
        assertThat(confirmed.structuredData()).containsEntry("status", "WAITING_PAYMENT");
        assertThat(confirmed.structuredData().get("registrationFee"))
                .isEqualTo(new BigDecimal("15.00"));
        assertThat(confirmed.structuredData()).containsEntry("chargeBillId", 7001L);
        assertThat(confirmed.structuredData()).containsEntry("scheduleId", 3001L);
        assertThat(confirmed.structuredData()).containsEntry("preConsultationSessionId", 501L);
        assertThat(confirmed.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("createRegistration");
        assertThat(confirmed.toolCalls().get(0).success()).isTrue();

        ArgumentCaptor<AiRegistrationClient.AiCreateRegistrationRequest> registrationCaptor =
                ArgumentCaptor.forClass(AiRegistrationClient.AiCreateRegistrationRequest.class);
        verify(registrationClient).createRegistration(registrationCaptor.capture(),
                eq("agent:" + pending.pendingActionId() + ":reg"), eq(confirmTrace));
        AiRegistrationClient.AiCreateRegistrationRequest registrationRequest = registrationCaptor.getValue();
        assertThat(registrationRequest.actor().role()).isEqualTo("PATIENT");
        assertThat(registrationRequest.actor().patientId()).isEqualTo(7L);
        assertThat(registrationRequest.actor().targetPatientId()).isEqualTo(7L);
        assertThat(registrationRequest.scheduleId()).isEqualTo(3001L);
        assertThat(registrationRequest.preConsultationSessionId()).isEqualTo(501L);

        AiPendingAction consumed = pendingActionRepository.findByPendingActionId(pending.pendingActionId())
                .orElseThrow();
        assertThat(consumed.getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        assertThat(consumed.getAttemptId()).isNotBlank();
        assertThat(consumed.getConsumedAt()).isNotNull();
        assertThat(consumed.getResultJson()).contains("9001", "REG2026122000000001");

        AiInteractionRecord record = recordRepository.findById(confirmed.recordId()).orElseThrow();
        assertThat(record.getScenario()).isEqualTo(AiScenario.TRIAGE_AGENT);
        assertThat(record.getBusinessType()).isEqualTo("REGISTRATION");
        assertThat(record.getBusinessId()).isEqualTo("9001");
        assertThat(record.getMode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.SUCCEEDED);
        Map<String, Object> metadata = readMap(record.getMetadataJson());
        assertThat(metadata).containsKeys("toolCalls", "pendingActionId", "clinicalRuleCode");
        assertThat(metadata.get("pendingActionId")).isEqualTo(pending.pendingActionId());
        List<Map<String, Object>> traceJson = readMapList(objectMapper.writeValueAsString(metadata.get("toolCalls")));
        assertThat(traceJson).hasSize(1);
        assertThat(traceJson.get(0).get("toolName")).isEqualTo("createRegistration");

        System.out.println("triage-confirm normal-path: recordId=" + confirmed.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", pendingActionId=" + pending.pendingActionId()
                + ", pendingStatus=" + consumed.getStatus()
                + ", registrationId=" + confirmed.structuredData().get("registrationId")
                + ", registrationNo=" + confirmed.structuredData().get("registrationNo")
                + ", status=" + confirmed.structuredData().get("status")
                + ", registrationFee=" + confirmed.structuredData().get("registrationFee")
                + ", chargeBillId=" + confirmed.structuredData().get("chargeBillId")
                + ", idempotencyKey=agent:" + pending.pendingActionId() + ":reg");
    }

    @Test
    void offlineDegradedConfirmStillExecutesControlledWriteToolExactlyOnce() {
        AiAgentResponse chat = chatForPendingAction("trace-confirm-degrade-chat-1");
        PendingActionView pending = chat.pendingAction();
        assertThat(pending).isNotNull();

        String confirmTrace = "trace-triage-confirm-degraded-1";
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("provider offline"));
        when(registrationClient.createRegistration(any(),
                eq("agent:" + pending.pendingActionId() + ":reg"), eq(confirmTrace)))
                .thenReturn(new AiRegistrationClient.AiRegistration(9002L, "REG2026122000000002",
                        "WAITING_PAYMENT", new BigDecimal("15.00"), 7002L));

        AiAgentResponse confirmed = triageAgentService.confirm(patient(1001L, 7L),
                new TriageConfirmRequest(pending.pendingActionId(), pending.confirmationToken()),
                "idem-confirm-degraded-1", confirmTrace);

        assertThat(confirmed.mode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(confirmed.structuredData()).containsEntry("registrationId", 9002L);
        assertThat(confirmed.structuredData()).containsEntry("registrationNo", "REG2026122000000002");
        assertThat(confirmed.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("createRegistration");
        assertThat(confirmed.toolCalls().get(0).success()).isTrue();
        verify(registrationClient, times(1)).createRegistration(any(),
                eq("agent:" + pending.pendingActionId() + ":reg"), eq(confirmTrace));
        assertThat(pendingActionRepository.findByPendingActionId(pending.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        System.out.println("triage-confirm degraded-path: registrationId=9002"
                + ", recordId=" + confirmed.recordId()
                + ", pendingActionId=" + pending.pendingActionId()
                + ", mode=" + confirmed.mode()
                + ", writeToolInvocations=1");
    }

    // ------------------------------------------------------------- fixtures

    private AiAgentResponse chatForPendingAction(String traceId) {
        when(catalogClient.listDepartments(traceId)).thenReturn(List.of(department(2L, "呼吸内科")));
        when(catalogClient.findAvailableSchedules(eq(2L), isNull(), isNull(), isNull(), eq(traceId)))
                .thenReturn(List.of(schedule(3001L, 2L, "呼吸内科", 33L, "李医生",
                        LocalDate.of(2026, 12, 20), "MORNING", "15.00")));
        when(patientClient.recordAiAgentTurn(any(), anyString(), eq(traceId)))
                .thenReturn(new AiPatientClient.AiAgentTurn(501L, "PCS2026122000000001", 7L, "TRIAGE_READY",
                        "咳嗽三天", List.of()));
        stubChatRound("""
                {"reply":"建议呼吸内科就诊。",
                 "extractedInfo":{"chiefComplaint":"咳嗽"},
                 "recommendedDepartments":[{"departmentName":"呼吸内科","departmentId":2}],
                 "selectedScheduleId":3001}
                """, List.of(
                new AssistantMessage.ToolCall("call-dept-1", "function", "listDepartments", "{}"),
                new AssistantMessage.ToolCall("call-sch-1", "function", "listAvailableDoctorSchedules",
                        "{\"departmentId\":2}")));
        return triageAgentService.chat(patient(1001L, 7L),
                new TriageChatRequest(null, null, "咳嗽三天", "咳嗽", "咳嗽三天", null, "门诊", 2L, 3001L),
                traceId);
    }

    private void stubReadOnlyCatalog(String traceId, List<AiCatalogClient.Department> departments,
            List<AiCatalogClient.AvailableSchedule> schedules) {
        when(catalogClient.listDepartments(traceId)).thenReturn(departments);
        when(catalogClient.findAvailableSchedules(eq(2L), isNull(), isNull(), isNull(), eq(traceId)))
                .thenReturn(schedules);
    }

    /**
     * Simulates a provider round: the mocked {@link ChatModel} returns an assistant message with
     * real {@code tool_calls} that are executed by the genuine Spring AI
     * {@code DefaultToolCallingManager}, then answers with the given final content.
     */
    private void stubChatRound(String finalContent, List<AssistantMessage.ToolCall> toolCalls) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(options.getToolContext()).containsKey(ToolExecutionContext.TOOL_CONTEXT_KEY);
            if (!toolCalls.isEmpty()) {
                assertThat(options.getToolCallbacks()).hasSize(2);
                AssistantMessage assistantMessage = AssistantMessage.builder().content("")
                        .toolCalls(toolCalls).build();
                ToolExecutionResult executionResult = DefaultToolCallingManager.builder().build()
                        .executeToolCalls(prompt, new ChatResponse(List.of(new Generation(assistantMessage))));
                assertThat(executionResult.conversationHistory()).isNotEmpty();
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(finalContent))));
        });
    }

    private void stubConfirmRound() {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(options.getToolCallbacks()).hasSize(1);
            assertThat(options.getToolCallbacks().get(0).getToolDefinition().name())
                    .isEqualTo("createRegistration");
            AssistantMessage assistantMessage = AssistantMessage.builder().content("")
                    .toolCalls(List.of(new AssistantMessage.ToolCall("call-reg-1", "function",
                            "createRegistration", "{}")))
                    .build();
            ToolExecutionResult executionResult = DefaultToolCallingManager.builder().build()
                    .executeToolCalls(prompt, new ChatResponse(List.of(new Generation(assistantMessage))));
            assertThat(executionResult.conversationHistory()).isNotEmpty();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(
                    "{\"reply\":\"挂号已确认，请及时支付挂号费。\"}"))));
        });
    }

    private CurrentUserInfo patient(Long accountId, Long patientId) {
        return new CurrentUserInfo(accountId, "PATIENT", Set.of("PATIENT"), patientId, null, null, null,
                "default", 1L, 1L);
    }

    private CurrentUserInfo staff(String role, Long staffId) {
        return new CurrentUserInfo(2000L + staffId, role, Set.of(role), null, staffId, null, null,
                "default", 1L, 1L);
    }

    private CurrentUserInfo admin(Long accountId) {
        return new CurrentUserInfo(accountId, "ADMIN", Set.of("ADMIN"), null, 88L, null, null,
                "default", 1L, 1L);
    }

    private AiCatalogClient.Department department(Long id, String name) {
        return new AiCatalogClient.Department(id, "DEP-" + id, name, "CLINICAL", "门诊楼 2 层",
                true, "咳嗽,发热", "ENABLED");
    }

    private AiCatalogClient.AvailableSchedule schedule(Long scheduleId, Long departmentId, String departmentName,
            Long staffId, String doctorName, LocalDate scheduleDate, String timeSlot, String registrationFee) {
        return new AiCatalogClient.AvailableSchedule(scheduleId, 30L, staffId, doctorName, departmentId,
                departmentName, scheduleDate, timeSlot, 20, 19, new BigDecimal(registrationFee), "AVAILABLE");
    }

    private Map<String, Object> readMap(String json) {
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (Exception ex) {
            throw new IllegalStateException("json parse failed", ex);
        }
    }

    private List<Map<String, Object>> readMapList(String json) {
        try {
            return objectMapper.readValue(json, MAP_LIST_TYPE);
        } catch (Exception ex) {
            throw new IllegalStateException("json parse failed", ex);
        }
    }

    private BusinessException catchBusinessException(ThrowingBusinessCall callable) {
        try {
            callable.call();
        } catch (BusinessException ex) {
            return ex;
        }
        throw new AssertionError("expected BusinessException but call succeeded");
    }

    @FunctionalInterface
    private interface ThrowingBusinessCall {
        void call();
    }
}
