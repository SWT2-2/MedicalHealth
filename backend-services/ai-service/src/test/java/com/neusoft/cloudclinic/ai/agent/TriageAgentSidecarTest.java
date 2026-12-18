package com.neusoft.cloudclinic.ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.AiRegistrationClient;
import com.neusoft.cloudclinic.ai.client.LangChainSidecarClient;
import com.neusoft.cloudclinic.ai.client.LangChainTriageResult;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.ToolCallingTestAdapters;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.config.JpaAutoConfiguration;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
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
 * Phase 2 acceptance tests for the optional LangGraph sidecar enrichment in
 * {@link TriageAgentService}.
 *
 * <p>The real triage flow (Spring AI tool-calling, pending action state machine and interaction
 * record persistence against H2) runs unchanged; only the downstream clients, the RAG query and
 * the {@link LangChainSidecarClient} are mocked. The three cases cover the complete sidecar
 * contract: a returned graph trace is mounted into {@code structuredData}, an empty result is a
 * no-op, and any unexpected runtime failure degrades safely without breaking the primary
 * Spring AI answer.</p>
 */
@DataJpaTest
@Import({TriageAgentService.class, AiPendingActionService.class, AiAgentRecordSupport.class,
        AgentToolFactory.class, DegradedAgentToolOrchestrator.class, JacksonConfig.class,
        JpaAutoConfiguration.class, TriageAgentSidecarTest.AiAdapterTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.datasource.url=jdbc:h2:mem:ai_triage_sidecar_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TriageAgentSidecarTest {

    @Autowired
    private TriageAgentService triageAgentService;

    @Autowired
    private AiInteractionRecordRepository recordRepository;

    @Autowired
    private AiPendingActionRepository pendingActionRepository;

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

    @MockitoBean
    private LangChainSidecarClient langChainSidecarClient;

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
        template.setVersionNote("phase2-sidecar-test");
        templateRepository.save(template);

        when(knowledgeApplicationService.query(eq(AiScenario.TRIAGE_AGENT), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.TRIAGE_AGENT, "咳嗽三天", true, List.of(),
                        List.of(new RagChunkHitResponse(11L, "CH-11", 21L, "DOC-21", "门诊导诊知识",
                                "咳嗽持续三天建议呼吸内科就诊", 88, "vidx-1")),
                        Map.of("provider", "local-deterministic-index")));
    }

    @Test
    void sidecarGraphTraceIsMountedIntoStructuredData() {
        String traceId = "trace-sidecar-service-1";
        stubTriageDependencies(traceId);
        LangChainTriageResult sidecar = sidecarResult();
        when(langChainSidecarClient.triageGraph(any(TriageChatRequest.class), eq(traceId)))
                .thenReturn(Optional.of(sidecar));

        AiAgentResponse response = triageAgentService.chat(patient(1001L, 7L), triageRequest(), traceId);

        assertThat(response.stage()).isEqualTo(TriageAgentService.STAGE_TRIAGE_CHAT);
        assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(response.reply()).contains("呼吸内科");

        Map<String, Object> structuredData = response.structuredData();
        assertThat(structuredData)
                .containsEntry("orchestrationEngine",
                        TriageAgentService.ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR)
                .containsEntry("langGraphRiskFlags", List.of("RED_FLAG:胸痛"));
        @SuppressWarnings("unchecked")
        List<LangChainTriageResult.NodeTrace> graphTrace =
                (List<LangChainTriageResult.NodeTrace>) structuredData.get("langGraphTrace");
        assertThat(graphTrace).isNotNull();
        assertThat(graphTrace).extracting(LangChainTriageResult.NodeTrace::node)
                .containsExactly("collect_intent", "symptom_analyze", "dept_route", "safety_check");
        assertThat(graphTrace).allSatisfy(node -> assertThat(node.status()).isEqualTo("OK"));
        // The sidecar is additive enrichment: the Spring AI payload must remain untouched.
        assertThat(structuredData).containsKeys("extractedInfo", "followUpQuestions",
                "recommendedDepartments", "availableSchedules", "ragHit", "degraded");

        verify(langChainSidecarClient).triageGraph(any(TriageChatRequest.class), eq(traceId));

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.SUCCEEDED);
        assertThat(record.getResultJson())
                .contains("langGraphTrace", "RED_FLAG:胸痛",
                        TriageAgentService.ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR);
        assertThat(response.pendingAction()).isNull();

        System.out.println("[phase2-sidecar] mounted-path recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", nodes=" + graphTrace.stream().map(LangChainTriageResult.NodeTrace::node).toList()
                + ", riskFlags=" + structuredData.get("langGraphRiskFlags")
                + ", orchestrationEngine=" + structuredData.get("orchestrationEngine"));
    }

    @Test
    void emptySidecarResultLeavesStructuredDataUntouched() {
        String traceId = "trace-sidecar-service-2";
        stubTriageDependencies(traceId);
        when(langChainSidecarClient.triageGraph(any(TriageChatRequest.class), eq(traceId)))
                .thenReturn(Optional.empty());

        AiAgentResponse response = triageAgentService.chat(patient(1001L, 7L), triageRequest(), traceId);

        assertThat(response.reply()).contains("呼吸内科");
        assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(response.structuredData())
                .doesNotContainKeys("langGraphTrace", "langGraphRiskFlags", "orchestrationEngine")
                .containsKeys("extractedInfo", "recommendedDepartments", "availableSchedules");
        verify(langChainSidecarClient).triageGraph(any(TriageChatRequest.class), eq(traceId));

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.SUCCEEDED);
        assertThat(record.getResultJson())
                .doesNotContain("langGraphTrace", "orchestrationEngine", "SPRING_AI+LANGGRAPH_SIDECAR");
        assertThat(response.pendingAction()).isNull();

        System.out.println("[phase2-sidecar] empty-path recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", sidecarKeys=absent, reply=" + response.reply());
    }

    @Test
    void sidecarRuntimeFailureDegradesSafelyWithoutBreakingTriage() {
        String traceId = "trace-sidecar-service-3";
        stubTriageDependencies(traceId);
        when(langChainSidecarClient.triageGraph(any(TriageChatRequest.class), eq(traceId)))
                .thenThrow(new IllegalStateException("sidecar 503 Service Unavailable"));

        AiAgentResponse response = triageAgentService.chat(patient(1001L, 7L), triageRequest(), traceId);

        assertThat(response.stage()).isEqualTo(TriageAgentService.STAGE_TRIAGE_CHAT);
        assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(response.reply()).contains("呼吸内科");
        assertThat(response.structuredData())
                .doesNotContainKeys("langGraphTrace", "langGraphRiskFlags", "orchestrationEngine")
                .containsKeys("extractedInfo", "recommendedDepartments");
        verify(langChainSidecarClient).triageGraph(any(TriageChatRequest.class), eq(traceId));

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.SUCCEEDED);
        assertThat(record.getResultJson()).doesNotContain("langGraphTrace", "orchestrationEngine");

        System.out.println("[phase2-sidecar] failure-path recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", mode=" + response.mode()
                + ", status=" + record.getStatus()
                + ", sidecarFailure=swallowed");
    }

    // ------------------------------------------------------------- fixtures

    private void stubTriageDependencies(String traceId) {
        when(catalogClient.listDepartments(traceId))
                .thenReturn(List.of(department(2L, "呼吸内科")));
        when(catalogClient.findAvailableSchedules(eq(2L), isNull(), isNull(), isNull(), eq(traceId)))
                .thenReturn(List.of(schedule(3001L, 2L, "呼吸内科", 33L, "李医生",
                        LocalDate.of(2026, 12, 20), "MORNING", "15.00")));
        when(patientClient.recordAiAgentTurn(any(), anyString(), eq(traceId)))
                .thenReturn(new AiPatientClient.AiAgentTurn(501L, "PCS2026122000000001", 7L, "TRIAGE_READY",
                        "咳嗽三天", List.of()));
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> new ChatResponse(List.of(
                new Generation(new AssistantMessage("""
                        {"reply":"建议您到呼吸内科就诊。",
                         "extractedInfo":{"chiefComplaint":"咳嗽","duration":"3天"},
                         "followUpQuestions":["是否伴有发热？"],
                         "recommendedDepartments":[{"departmentName":"呼吸内科","departmentId":2,
                          "reason":"咳嗽三天"}]}
                        """)))));
    }

    private TriageChatRequest triageRequest() {
        return new TriageChatRequest(null, null, "咳嗽三天，早上有痰", "咳嗽", "咳嗽三天，早上有痰", null,
                "门诊", 2L, null);
    }

    private LangChainTriageResult sidecarResult() {
        return new LangChainTriageResult("langgraph", "DETERMINISTIC",
                List.of("呼吸内科"),
                List.of("RED_FLAG:胸痛"),
                List.of("症状从什么时候开始、已经持续多久了？"),
                "LangGraph 导诊评估：建议首诊 呼吸内科。",
                List.of(new LangChainTriageResult.NodeTrace("collect_intent", "OK",
                                "intent=SYMPTOM_CONSULTATION_INTENT", 1),
                        new LangChainTriageResult.NodeTrace("symptom_analyze", "OK",
                                "symptomKeywords=咳嗽,痰", 2),
                        new LangChainTriageResult.NodeTrace("dept_route", "OK",
                                "recommendedDepartments=呼吸内科", 1),
                        new LangChainTriageResult.NodeTrace("safety_check", "OK",
                                "riskFlags=RED_FLAG:胸痛", 1)));
    }

    private CurrentUserInfo patient(Long accountId, Long patientId) {
        return new CurrentUserInfo(accountId, "PATIENT", Set.of("PATIENT"), patientId, null, null, null,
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
}
