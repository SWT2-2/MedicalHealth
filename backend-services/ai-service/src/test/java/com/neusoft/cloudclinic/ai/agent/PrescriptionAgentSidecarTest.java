package com.neusoft.cloudclinic.ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.agent.AiAgentResponse.PendingActionView;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiMedicalTechClient;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient;
import com.neusoft.cloudclinic.ai.client.LangChainPrescriptionRequest;
import com.neusoft.cloudclinic.ai.client.LangChainPrescriptionResult;
import com.neusoft.cloudclinic.ai.client.LangChainSidecarClient;
import com.neusoft.cloudclinic.ai.client.LangChainTriageResult;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.PrescriptionAssistRequest;
import com.neusoft.cloudclinic.ai.dto.PrescriptionConfirmRequest;
import com.neusoft.cloudclinic.ai.dto.PrescriptionItemRequest;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.ToolCallingTestAdapters;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.config.JpaAutoConfiguration;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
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
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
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
 * Phase 2 acceptance tests for the optional LangGraph prescription sidecar inside
 * {@link PrescriptionAgentService}.
 *
 * <p>The genuine T4-2 flow runs untouched (real Spring AI tool calling against a scripted
 * {@code ChatModel}, the pending action state machine and the deterministic DDI rules against H2);
 * only the downstream clients, the RAG query and the {@link LangChainSidecarClient} are mocked. The
 * seven cases cover the whole Phase 2 contract:</p>
 * <ol>
 *   <li>assist mounts the four node trace / counselling points / orchestration engine;</li>
 *   <li>Java {@code CRITICAL} survives a sidecar {@code HIGH} (no downgrade);</li>
 *   <li>Java {@code UNKNOWN} survives a sidecar {@code LOW} and still forces the override gate;</li>
 *   <li>assist sidecar {@code HIGH} + confirm model {@code LOW} still blocks the confirmation;</li>
 *   <li>doctor adjusted items re-run the sidecar on the final lines;</li>
 *   <li>both the normal confirmation and the {@code CONFIRM_PRESCRIPTION_OVERRIDE} confirmation
 *       response keep the sidecar fields;</li>
 *   <li>a throwing client and an absent client provider never break the assist.</li>
 * </ol>
 */
@DataJpaTest
@Import({PrescriptionAgentService.class, VisitClinicalBundleLoader.class, DrugSafetyRuleService.class,
        AiPendingActionService.class, AiAgentRecordSupport.class, AgentToolFactory.class,
        DegradedAgentToolOrchestrator.class, JacksonConfig.class, JpaAutoConfiguration.class,
        PrescriptionAgentSidecarTest.AiAdapterTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.datasource.url=jdbc:h2:mem:ai_prescription_sidecar_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PrescriptionAgentSidecarTest {

    @Autowired
    private PrescriptionAgentService prescriptionAgentService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ChatModel chatModel;

    @Autowired
    private AiInteractionRecordRepository recordRepository;

    @Autowired
    private AiPendingActionRepository pendingActionRepository;

    @Autowired
    private PromptTemplateDefinitionRepository templateRepository;

    @Autowired
    private AiDrugSafetyRuleRepository drugSafetyRuleRepository;

    @MockitoBean
    private AiOutpatientClient outpatientClient;

    @MockitoBean
    private AiCatalogClient catalogClient;

    @MockitoBean
    private AiPrescriptionClient prescriptionClient;

    @MockitoBean
    private AiPatientClient patientClient;

    @MockitoBean
    private AiMedicalTechClient medicalTechClient;

    @MockitoBean
    private KnowledgeApplicationService knowledgeApplicationService;

    @Autowired
    private VisitClinicalBundleLoader clinicalBundleLoader;

    @Autowired
    private DrugSafetyRuleService drugSafetyRuleService;

    @Autowired
    private AgentToolFactory toolFactory;

    @Autowired
    private DegradedAgentToolOrchestrator toolOrchestrator;

    @Autowired
    private AiAgentRecordSupport recordSupport;

    @Autowired
    private AiPendingActionService pendingActionService;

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
        drugSafetyRuleRepository.deleteAll();

        PromptTemplateDefinition template = new PromptTemplateDefinition();
        template.setScenario(AiScenario.PRESCRIPTION_ASSISTANT);
        template.setTemplateVersion("prescription-assistant-v1");
        template.setTitle("AI 处方助手 Agent Prompt");
        template.setActive(true);
        template.setTemplateBody("你是门诊 AI 处方助手，可使用 getVisitClinicalBundle、searchMedicines、"
                + "checkDrugInteractions 与 ai-save-draft / ai-save-review / ai-confirm 工具。");
        template.setOwner("seed");
        template.setVersionNote("phase2-prescription-sidecar-test");
        templateRepository.save(template);

        // Real seed rows copied from V9_2_0__ai_agent_tool_calling_foundation.sql, plus one
        // UNKNOWN interaction rule so the fail-closed UNKNOWN gate can be exercised.
        drugSafetyRuleRepository.save(rule("DS-ALLERGY-001", "ALLERGY", "MED-001", "阿莫西林胶囊", null, null,
                "青霉素", DrugRiskLevel.CRITICAL,
                "患者过敏史提示青霉素过敏，阿莫西林胶囊属于青霉素类抗菌药物，存在严重过敏反应风险。", "禁止使用。"));
        drugSafetyRuleRepository.save(rule("DS-DDI-004", "DDI", "MED-RESP-003", "沙丁胺醇气雾剂",
                "MED-CARD-002", "酒石酸美托洛尔片", null, DrugRiskLevel.HIGH,
                "酒石酸美托洛尔片为非选择性β受体阻滞剂，可能拮抗沙丁胺醇气雾剂的支气管扩张作用。", "避免合并使用。"));
        drugSafetyRuleRepository.save(rule("DS-DDI-008", "DDI", "MED-DIG-001", "奥美拉唑肠溶胶囊", "MED-DIG-002",
                "蒙脱石散", null, DrugRiskLevel.LOW,
                "蒙脱石散可能吸附奥美拉唑肠溶胶囊，降低其吸收。", "两种药物错开至少 2 小时服用。"));
        drugSafetyRuleRepository.save(rule("DS-XX-999", "DDI", "MED-DIG-001", "奥美拉唑肠溶胶囊",
                "MED-UNK-999", "未知相互作用药品", null, DrugRiskLevel.UNKNOWN,
                "该联合用药的相互作用在知识库中尚无确定性结论，需要药师人工复核。", "请药师复核后再确认处方。"));

        when(knowledgeApplicationService.query(eq(AiScenario.PRESCRIPTION_ASSISTANT), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.PRESCRIPTION_ASSISTANT, "处方用药安全", true, List.of(),
                        List.of(new RagChunkHitResponse(31L, "CH-31", 41L, "DOC-41", "处方用药知识",
                                "急性胃肠炎需评估脱水与电解质情况", 92, "vidx-1")),
                        Map.of("provider", "local-deterministic-index")));
    }

    // ------------------------------------------------------- scenario 1

    @Test
    void assistMountsTheFourNodeTraceCounsellingPointsAndSignedSnapshot() {
        String traceId = "trace-rx-sidecar-1";
        stubVisitCase(traceId, "无药物过敏史", "否认慢性病史");
        stubGastroenteritisAssist(traceId);
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(traceId)))
                .thenReturn(Optional.of(sidecarResult("MEDIUM", List.of("DUPLICATE_THERAPY"), List.of(),
                        "LangGraph 处方安全评估：风险等级 MEDIUM。")));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), traceId);

        assertThat(response.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_ASSIST);
        assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
        Map<String, Object> structuredData = response.structuredData();
        assertThat(structuredData)
                .containsEntry("orchestrationEngine",
                        PrescriptionAgentService.ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR)
                .containsEntry("langGraphMode", "DETERMINISTIC")
                .containsEntry("langGraphRiskLevel", "MEDIUM")
                .containsEntry("langGraphRiskFlags", List.of("DUPLICATE_THERAPY"))
                .containsEntry("riskLevel", "MEDIUM");
        @SuppressWarnings("unchecked")
        List<LangChainTriageResult.NodeTrace> graphTrace =
                (List<LangChainTriageResult.NodeTrace>) structuredData.get("langGraphTrace");
        assertThat(graphTrace).extracting(LangChainTriageResult.NodeTrace::node)
                .containsExactly("collect_context", "ddi_allergy_screen", "dosage_llm_review", "risk_gate");
        assertThat(graphTrace).allSatisfy(node -> assertThat(node.status()).isEqualTo("OK"));
        @SuppressWarnings("unchecked")
        List<String> counselingPoints = (List<String>) structuredData.get("counselingPoints");
        assertThat(counselingPoints).isNotEmpty();
        assertThat(structuredData.get("langGraphAlerts")).asList().isNotEmpty();
        // The Spring AI payload itself stays untouched: the sidecar only adds keys.
        assertThat(structuredData).containsKeys("draftItems", "drugSafetyFindings", "ragHit",
                "recommendedMedicines");

        // The request contract: no patient id, exact DraftLine projection.
        ArgumentCaptor<LangChainPrescriptionRequest> captor =
                ArgumentCaptor.forClass(LangChainPrescriptionRequest.class);
        verify(langChainSidecarClient).prescriptionGraph(captor.capture(), eq(traceId));
        LangChainPrescriptionRequest sent = captor.getValue();
        assertThat(sent.diagnosisSummary()).contains("急性胃肠炎");
        assertThat(sent.doctorIntent()).isEqualTo("腹泻，需要开具处方");
        assertThat(sent.allergyHistory()).isEqualTo("无药物过敏史");
        assertThat(sent.pastMedicalHistory()).isEqualTo("否认慢性病史");
        assertThat(sent.items()).extracting(LangChainPrescriptionRequest.DraftItem::drugName)
                .containsExactly("奥美拉唑肠溶胶囊", "蒙脱石散");
        assertThat(sent.items().get(0).genericName()).isNull();
        assertThat(sent.items().get(0).medicineCode()).isNull();
        assertThat(sent.items().get(0).dosage()).isEqualTo("20mg");
        assertThat(sent.items().get(0).frequency()).isEqualTo("每日一次");
        assertThat(sent.items().get(0).durationDays()).isEqualTo(7);
        assertThat(sent.items().get(0).quantity()).isEqualTo(1);
        assertThat(sent.toString())
                .as("the sidecar request must never carry the resolved patient or doctor id")
                .doesNotContain("7001", "8001", "77");

        PendingActionView pending = response.pendingAction();
        assertThat(pending).isNotNull();
        String payloadJson = pendingActionRepository.findByPendingActionId(pending.pendingActionId())
                .orElseThrow().getNormalizedPayloadJson();
        assertThat(payloadJson).contains("\"sidecarRiskLevel\":\"MEDIUM\"", "\"langGraphTrace\"",
                "\"counselingPoints\"", "\"orchestrationEngine\"",
                PrescriptionAgentService.ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR);

        System.out.println("[phase2-rx-sidecar] assist mounted recordId=" + response.recordId()
                + ", nodes=" + graphTrace.stream().map(LangChainTriageResult.NodeTrace::node).toList()
                + ", orchestrationEngine=" + structuredData.get("orchestrationEngine")
                + ", langGraphRiskLevel=" + structuredData.get("langGraphRiskLevel")
                + ", riskLevel=" + structuredData.get("riskLevel")
                + ", counselingPoints=" + counselingPoints.size()
                + ", alerts=" + structuredData.get("langGraphAlerts")
                + ", pendingActionId=" + pending.pendingActionId()
                + ", payloadHasSnapshot=true");
    }

    // ------------------------------------------------------- scenario 2

    @Test
    void javaCriticalAllergyRiskIsNeverDowngradedByASidecarHigh() {
        String traceId = "trace-rx-sidecar-2";
        stubVisitCase(traceId, "青霉素过敏", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(traceId)))
                .thenReturn(List.of(medicine(1L, "MED-001", "阿莫西林胶囊", "0.25g×24 粒", "胶囊")));
        stubChat(prompt -> "{\"reply\":\"考虑细菌感染，建议青霉素类抗感染治疗。\","
                        + "\"diagnosisSummary\":\"急性支气管炎（J20.900）\","
                        + "\"prescriptionItems\":[{\"drugId\":1,\"dosage\":\"0.5g\",\"frequency\":\"每日三次\","
                        + "\"durationDays\":5,\"quantity\":2}],\"riskLevel\":\"LOW\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-c", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-c", "function", "searchMedicines", "{}"),
                        new AssistantMessage.ToolCall("call-ddi-c", "function", "checkDrugInteractions", "{}")));
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(traceId)))
                .thenReturn(Optional.of(sidecarResult("HIGH", List.of("ALLERGY:青霉素"), List.of(),
                        "LangGraph 处方安全评估：风险等级 HIGH。")));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "发热咳嗽", null), traceId);

        // Java deterministic CRITICAL + sidecar HIGH must stay CRITICAL (fail-closed ordering).
        assertThat(response.structuredData())
                .containsEntry("riskLevel", "CRITICAL")
                .containsEntry("langGraphRiskLevel", "HIGH")
                .containsEntry("highRisk", true);
        assertThat(response.structuredData().get("drugSafetyFindings").toString()).contains("DS-ALLERGY-001");

        System.out.println("[phase2-rx-sidecar] CRITICAL+HIGH -> riskLevel="
                + response.structuredData().get("riskLevel") + ", langGraphRiskLevel="
                + response.structuredData().get("langGraphRiskLevel")
                + ", deterministicRule=DS-ALLERGY-001, recordId=" + response.recordId());
    }

    // ------------------------------------------------------- scenario 3

    @Test
    void javaUnknownSurvivesSidecarLowAndStillForcesTheOverrideGate() {
        String assistTrace = "trace-rx-sidecar-3-assist";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(assistTrace))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊"),
                medicine(99L, "MED-UNK-999", "未知相互作用药品", "10mg×10 片", "片剂")));
        stubChat(prompt -> "{\"reply\":\"建议抑酸联合对症治疗。\","
                        + "\"diagnosisSummary\":\"慢性胃炎（K29.500）\","
                        + "\"prescriptionItems\":[{\"drugId\":31,\"quantity\":1},{\"drugId\":99,\"quantity\":1}],"
                        + "\"riskLevel\":\"LOW\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-u", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-u", "function", "searchMedicines", "{}"),
                        new AssistantMessage.ToolCall("call-ddi-u", "function", "checkDrugInteractions", "{}")));
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(assistTrace)))
                .thenReturn(Optional.of(sidecarResult("LOW", List.of(), List.of(),
                        "LangGraph 处方安全评估：风险等级 LOW。")));

        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "胃部不适", null), assistTrace);

        assertThat(assist.structuredData())
                .as("Java UNKNOWN must never be downgraded by a sidecar LOW")
                .containsEntry("riskLevel", "UNKNOWN")
                .containsEntry("langGraphRiskLevel", "LOW")
                .containsEntry("highRisk", true);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        String confirmTrace = "trace-rx-sidecar-3-confirm";
        stubWriteRound("ai-save-draft", "{\"reply\":\"处方草案已保存。\",\"riskLevel\":\"LOW\"}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5101L, "RX2026122000000101", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7101L, 5101L, 1L, "READY_FOR_CONFIRM", "UNKNOWN",
                        "需要药师复核", "存在未知相互作用", "{}", LocalDateTime.now(), null, 0L));

        AiAgentResponse blocked = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null), "idem-rx-sidecar-3", confirmTrace);

        assertThat(blocked.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.structuredData())
                .containsEntry("riskLevel", "UNKNOWN")
                .containsEntry("code", PrescriptionAgentService.RESULT_DRAFT_REQUIRES_OVERRIDE)
                .containsEntry("sidecarRiskLevel", "LOW")
                .containsEntry("langGraphRiskLevel", "LOW");
        assertThat(blocked.pendingAction()).isNotNull();
        assertThat(blocked.pendingAction().actionType().name()).isEqualTo("CONFIRM_PRESCRIPTION_OVERRIDE");
        verify(prescriptionClient, never()).confirm(any(), anyString(), anyString());

        System.out.println("[phase2-rx-sidecar] UNKNOWN+LOW -> riskLevel="
                + blocked.structuredData().get("riskLevel") + ", sidecarRiskLevel="
                + blocked.structuredData().get("sidecarRiskLevel")
                + ", stage=" + blocked.stage()
                + ", followUp=" + blocked.pendingAction().pendingActionId()
                + ", aiConfirmInvoked=false");
    }

    // ------------------------------------------------------- scenario 4

    @Test
    void assistSidecarHighPlusConfirmModelLowIsStillBlocked() {
        String assistTrace = "trace-rx-sidecar-4-assist";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        stubGastroenteritisAssist(assistTrace);
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(assistTrace)))
                .thenReturn(Optional.of(sidecarResult("HIGH", List.of("DDI:奥美拉唑+蒙脱石散"), List.of(),
                        "LangGraph 处方安全评估：风险等级 HIGH。")));

        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), assistTrace);
        assertThat(assist.structuredData()).containsEntry("riskLevel", "HIGH");
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        String confirmTrace = "trace-rx-sidecar-4-confirm";
        // The draft round model insists on LOW: the signed sidecar floor must still block it.
        stubWriteRound("ai-save-draft", "{\"reply\":\"处方已保存。\",\"riskLevel\":\"LOW\"}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5102L, "RX2026122000000102", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7102L, 5102L, 1L, "READY_FOR_CONFIRM", "HIGH",
                        "风险提示", "DDI 提示", "{}", LocalDateTime.now(), null, 0L));

        AiAgentResponse blocked = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null), "idem-rx-sidecar-4", confirmTrace);

        assertThat(blocked.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.structuredData())
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("sidecarRiskLevel", "HIGH")
                .containsEntry("itemsChanged", false);
        assertThat(blocked.pendingAction()).isNotNull();
        assertThat(blocked.pendingAction().actionType().name()).isEqualTo("CONFIRM_PRESCRIPTION_OVERRIDE");
        verify(prescriptionClient, never()).confirm(any(), anyString(), anyString());
        assertThat(blocked.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("ai-save-draft", "ai-save-review");

        System.out.println("[phase2-rx-sidecar] assist HIGH + confirm model LOW -> riskLevel="
                + blocked.structuredData().get("riskLevel") + ", sidecarRiskLevel="
                + blocked.structuredData().get("sidecarRiskLevel") + ", stage=" + blocked.stage()
                + ", followUp=" + blocked.pendingAction().pendingActionId() + ", aiConfirmInvoked=false");
    }

    // ------------------------------------------------------- scenario 5

    @Test
    void changedItemsReRunTheSidecarOnTheFinalLines() {
        String assistTrace = "trace-rx-sidecar-5-assist";
        String confirmTrace = "trace-rx-sidecar-5-confirm";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(assistTrace))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊"),
                medicine(32L, "MED-DIG-002", "蒙脱石散", "3g×10 袋", "散剂"),
                medicine(11L, "MED-RESP-003", "沙丁胺醇气雾剂", "100μg×200 揿", "气雾剂"),
                medicine(21L, "MED-CARD-002", "酒石酸美托洛尔片", "25mg×20 片", "片剂")));
        stubGastroenteritisAssist(assistTrace);
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(assistTrace)))
                .thenReturn(Optional.of(sidecarResult("LOW", List.of("SNAPSHOT_STALE"), List.of(),
                        "LangGraph 处方安全评估：风险等级 LOW。")));
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(confirmTrace)))
                .thenReturn(Optional.of(sidecarResult("HIGH", List.of("DDI:沙丁胺醇+美托洛尔"),
                        List.of("ALLERGY:未发现"), "LangGraph 处方安全评估：风险等级 HIGH。")));

        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), assistTrace);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();
        assertThat(assist.structuredData()).containsEntry("riskLevel", "LOW");

        stubWriteRound("ai-save-draft", "{\"reply\":\"处方草案已保存。\"}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5103L, "RX2026122000000103", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7103L, 5103L, 1L, "READY_FOR_CONFIRM", "HIGH",
                        "风险提示", "沙丁胺醇与美托洛尔拮抗", "{}", LocalDateTime.now(), null, 0L));

        List<PrescriptionItemRequest> adjusted = List.of(
                new PrescriptionItemRequest(11L, "沙丁胺醇气雾剂", "1 揿", "吸入", "每日三次", 5, 2, null),
                new PrescriptionItemRequest(21L, "酒石酸美托洛尔片", "25mg", "口服", "每日一次", 7, 1, null));

        AiAgentResponse blocked = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        adjusted), "idem-rx-sidecar-5", confirmTrace);

        // The sidecar ran twice: once on the assist draft, once on the doctor adjusted final lines.
        ArgumentCaptor<LangChainPrescriptionRequest> captor =
                ArgumentCaptor.forClass(LangChainPrescriptionRequest.class);
        verify(langChainSidecarClient, times(2)).prescriptionGraph(captor.capture(), anyString());
        List<LangChainPrescriptionRequest> requests = captor.getAllValues();
        assertThat(requests.get(0).items()).extracting(LangChainPrescriptionRequest.DraftItem::drugName)
                .containsExactly("奥美拉唑肠溶胶囊", "蒙脱石散");
        assertThat(requests.get(1).items()).extracting(LangChainPrescriptionRequest.DraftItem::drugName)
                .as("the re-run must see the doctor adjusted items, never the stale draft")
                .containsExactly("沙丁胺醇气雾剂", "酒石酸美托洛尔片");
        assertThat(requests.get(1).items().get(0).quantity()).isEqualTo(2);

        assertThat(blocked.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.structuredData())
                .containsEntry("itemsChanged", true)
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("langGraphRiskLevel", "HIGH")
                .containsEntry("sidecarRiskLevel", "HIGH");
        assertThat(blocked.structuredData().get("langGraphRiskFlags").toString())
                .contains("DDI:沙丁胺醇+美托洛尔")
                .as("the fresh snapshot replaces the stale one")
                .doesNotContain("SNAPSHOT_STALE");
        verify(prescriptionClient, never()).confirm(any(), anyString(), anyString());

        System.out.println("[phase2-rx-sidecar] changed items re-run: assistItems="
                + requests.get(0).items().stream().map(LangChainPrescriptionRequest.DraftItem::drugName).toList()
                + ", confirmItems="
                + requests.get(1).items().stream().map(LangChainPrescriptionRequest.DraftItem::drugName).toList()
                + ", riskLevel=" + blocked.structuredData().get("riskLevel")
                + ", riskFlags=" + blocked.structuredData().get("langGraphRiskFlags")
                + ", sidecarInvocations=2");
    }

    // ------------------------------------------------------- scenario 6

    @Test
    void ordinaryAndOverrideConfirmationsBothKeepTheSidecarFields() {
        // --- ordinary confirmation: sidecar MEDIUM, deterministic LOW -> confirm allowed.
        String assistTrace = "trace-rx-sidecar-6-assist-ok";
        String confirmTrace = "trace-rx-sidecar-6-confirm-ok";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        stubGastroenteritisAssist(assistTrace);
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(assistTrace)))
                .thenReturn(Optional.of(sidecarResult("MEDIUM", List.of("DUPLICATE_THERAPY"), List.of(),
                        "LangGraph 处方安全评估：风险等级 MEDIUM。")));
        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), assistTrace);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        stubWriteRound("ai-save-draft", "{\"reply\":\"处方已保存并确认。\",\"riskLevel\":\"MEDIUM\"}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5104L, "RX2026122000000104", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7104L, 5104L, 1L, "READY_FOR_CONFIRM", "MEDIUM",
                        "AI 审核通过", "未发现明确药物相互作用风险。", "{}", LocalDateTime.now(), null, 0L));
        when(prescriptionClient.confirm(any(), anyString(), eq(confirmTrace)))
                .thenReturn(prescription(5104L, "RX2026122000000104", "CONFIRMED", 7104L, null));

        AiAgentResponse confirmed = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null), "idem-rx-sidecar-6-ok", confirmTrace);

        assertThat(confirmed.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_CONFIRMED);
        assertThat(confirmed.structuredData())
                .containsEntry("status", "CONFIRMED")
                .containsEntry("riskLevel", "MEDIUM")
                .containsEntry("orchestrationEngine",
                        PrescriptionAgentService.ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR)
                .containsEntry("langGraphMode", "DETERMINISTIC")
                .containsEntry("langGraphRiskLevel", "MEDIUM")
                .containsEntry("sidecarRiskLevel", "MEDIUM");
        @SuppressWarnings("unchecked")
        List<LangChainTriageResult.NodeTrace> ordinaryTrace =
                (List<LangChainTriageResult.NodeTrace>) confirmed.structuredData().get("langGraphTrace");
        assertThat(ordinaryTrace).extracting(LangChainTriageResult.NodeTrace::node)
                .containsExactly("collect_context", "ddi_allergy_screen", "dosage_llm_review", "risk_gate");
        assertThat((List<?>) confirmed.structuredData().get("counselingPoints")).isNotEmpty();

        // --- override confirmation: sidecar HIGH blocks, then the follow-up keeps every field.
        String blockedAssistTrace = "trace-rx-sidecar-6-assist-blocked";
        String blockedConfirmTrace = "trace-rx-sidecar-6-confirm-blocked";
        String overrideTrace = "trace-rx-sidecar-6-confirm-override";
        stubVisitCase(blockedAssistTrace, "无药物过敏史", "否认慢性病史");
        stubGastroenteritisAssist(blockedAssistTrace);
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class),
                eq(blockedAssistTrace)))
                .thenReturn(Optional.of(sidecarResult("HIGH", List.of("DDI:奥美拉唑+蒙脱石散"), List.of(),
                        "LangGraph 处方安全评估：风险等级 HIGH。")));
        AiAgentResponse blockedAssist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), blockedAssistTrace);
        PendingActionView blockedPending = blockedAssist.pendingAction();
        assertThat(blockedPending).isNotNull();

        stubWriteRound("ai-save-draft", "{\"reply\":\"处方草案已保存。\",\"riskLevel\":\"LOW\"}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(blockedConfirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5105L, "RX2026122000000105", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(blockedConfirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7105L, 5105L, 1L, "READY_FOR_CONFIRM", "HIGH",
                        "风险提示", "DDI 提示", "{}", LocalDateTime.now(), null, 0L));

        AiAgentResponse blocked = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(blockedPending.pendingActionId(),
                        blockedPending.confirmationToken(), null, null),
                "idem-rx-sidecar-6-blocked", blockedConfirmTrace);
        assertThat(blocked.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.structuredData())
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("sidecarRiskLevel", "HIGH")
                .containsEntry("orchestrationEngine",
                        PrescriptionAgentService.ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR);
        assertThat(blocked.structuredData().get("langGraphTrace")).isNotNull();
        assertThat((List<?>) blocked.structuredData().get("counselingPoints")).isNotEmpty();
        PendingActionView overridePending = blocked.pendingAction();
        assertThat(overridePending).isNotNull();

        stubWriteRound("ai-confirm", "{\"reply\":\"处方已确认。\"}");
        when(prescriptionClient.confirm(any(), anyString(), eq(overrideTrace)))
                .thenReturn(prescription(5105L, "RX2026122000000105", "CONFIRMED", 7105L,
                        "已与患者沟通 DDI 风险并获知情同意"));
        AiAgentResponse overrideConfirmed = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(overridePending.pendingActionId(),
                        overridePending.confirmationToken(), "已与患者沟通 DDI 风险并获知情同意", null),
                "idem-rx-sidecar-6-override", overrideTrace);

        assertThat(overrideConfirmed.stage())
                .isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_CONFIRMED);
        assertThat(overrideConfirmed.structuredData())
                .containsEntry("status", "CONFIRMED")
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("sidecarRiskLevel", "HIGH")
                .containsEntry("langGraphRiskLevel", "HIGH")
                .containsEntry("langGraphMode", "DETERMINISTIC")
                .containsEntry("orchestrationEngine",
                        PrescriptionAgentService.ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR)
                .containsEntry("manualOverrideReason", "已与患者沟通 DDI 风险并获知情同意");
        assertThat(overrideConfirmed.structuredData().get("langGraphAlerts")).asList().isNotEmpty();
        @SuppressWarnings("unchecked")
        List<LangChainTriageResult.NodeTrace> overrideTraceNodes =
                (List<LangChainTriageResult.NodeTrace>) overrideConfirmed.structuredData().get("langGraphTrace");
        assertThat(overrideTraceNodes).extracting(LangChainTriageResult.NodeTrace::node)
                .containsExactly("collect_context", "ddi_allergy_screen", "dosage_llm_review", "risk_gate");
        assertThat((List<?>) overrideConfirmed.structuredData().get("counselingPoints")).isNotEmpty();

        System.out.println("[phase2-rx-sidecar] confirm retention: normalRecordId=" + confirmed.recordId()
                + ", normalRisk=" + confirmed.structuredData().get("riskLevel")
                + ", overrideRecordId=" + overrideConfirmed.recordId()
                + ", overrideRisk=" + overrideConfirmed.structuredData().get("riskLevel")
                + ", overrideNodes=" + overrideTraceNodes.stream()
                        .map(LangChainTriageResult.NodeTrace::node).toList()
                + ", overrideCounselingPoints="
                + ((List<?>) overrideConfirmed.structuredData().get("counselingPoints")).size());
    }

    // ------------------------------------------------------- scenario 7

    @Test
    @SuppressWarnings("unchecked")
    void sidecarFailureOrMissingProviderNeverBreaksTheAssist() {
        // (a) the client itself throws: the guard in invokePrescriptionSidecar swallows it.
        String throwingTrace = "trace-rx-sidecar-7-throwing";
        stubVisitCase(throwingTrace, "无药物过敏史", "否认慢性病史");
        stubGastroenteritisAssist(throwingTrace);
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class),
                eq(throwingTrace))).thenThrow(new IllegalStateException("sidecar 503 Service Unavailable"));

        AiAgentResponse throwing = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), throwingTrace);
        assertThat(throwing.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_ASSIST);
        assertThat(throwing.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(throwing.structuredData())
                .doesNotContainKeys("langGraphTrace", "langGraphMode", "orchestrationEngine")
                .containsKeys("draftItems", "drugSafetyFindings");
        assertThat(throwing.pendingAction()).isNotNull();

        // (b) no sidecar client bean at all: ObjectProvider.getIfAvailable() returns null.
        String absentTrace = "trace-rx-sidecar-7-absent";
        stubVisitCase(absentTrace, "无药物过敏史", "否认慢性病史");
        stubGastroenteritisAssist(absentTrace);
        PrescriptionAgentService serviceWithoutSidecar = new PrescriptionAgentService(outpatientClient,
                catalogClient, prescriptionClient, clinicalBundleLoader, drugSafetyRuleService,
                knowledgeApplicationService, toolFactory, toolOrchestrator, recordSupport,
                pendingActionService, pendingActionRepository, objectMapper, mock(ObjectProvider.class));

        AiAgentResponse absent = serviceWithoutSidecar.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), absentTrace);
        assertThat(absent.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_ASSIST);
        assertThat(absent.structuredData())
                .doesNotContainKeys("langGraphTrace", "langGraphMode", "orchestrationEngine")
                .containsKeys("draftItems", "drugSafetyFindings");
        assertThat(absent.pendingAction()).isNotNull();
        verify(langChainSidecarClient, times(1))
                .prescriptionGraph(any(LangChainPrescriptionRequest.class), anyString());

        System.out.println("[phase2-rx-sidecar] degraded paths: throwingRecordId=" + throwing.recordId()
                + " throwingRisk=" + throwing.structuredData().get("riskLevel")
                + ", absentProviderRecordId=" + absent.recordId()
                + " absentRisk=" + absent.structuredData().get("riskLevel")
                + ", sidecarKeys=absent, assistSucceeded=true");
    }

    // -------------------------------------------------------- anomaly gate

    @Test
    void tamperedTokenAndMissingIdempotencyKeyAreRejectedWhileTheSidecarIsEnabled() {
        String traceId = "trace-rx-sidecar-anomaly";
        stubVisitCase(traceId, "无药物过敏史", "否认慢性病史");
        stubGastroenteritisAssist(traceId);
        when(langChainSidecarClient.prescriptionGraph(any(LangChainPrescriptionRequest.class), eq(traceId)))
                .thenReturn(Optional.of(sidecarResult("LOW", List.of(), List.of(),
                        "LangGraph 处方安全评估：风险等级 LOW。")));

        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), traceId);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        // Dirty input: a forged one-time token must stay rejected even with the sidecar enabled and
        // reporting LOW, i.e. the sidecar can never become a bypass for the signature gate.
        BusinessException tampered = catchBusinessException(() -> prescriptionAgentService.confirm(
                doctor(3001L, 77L), new PrescriptionConfirmRequest(pending.pendingActionId(),
                        "tampered-confirmation-token", null, null),
                "idem-rx-sidecar-anomaly-1", "trace-rx-sidecar-anomaly-1"));
        assertThat(tampered.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(tampered.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(tampered.getDetailMessage()).isEqualTo("confirmationToken mismatch");

        BusinessException missingKey = catchBusinessException(() -> prescriptionAgentService.confirm(
                doctor(3001L, 77L), new PrescriptionConfirmRequest(pending.pendingActionId(),
                        pending.confirmationToken(), null, null),
                "   ", "trace-rx-sidecar-anomaly-2"));
        assertThat(missingKey.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(missingKey.getErrorCode().httpStatus().value()).isEqualTo(400);
        assertThat(missingKey.getDetailMessage()).isEqualTo("Idempotency-Key is required");

        // Neither dirty request may burn the one-time token nor reach a downstream write.
        assertThat(pendingActionRepository.findByPendingActionId(pending.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        verify(prescriptionClient, never()).saveDraft(any(), anyString(), anyString());

        System.out.println("[phase2-rx-sidecar] anomaly gate: tamperedToken httpStatus="
                + tampered.getErrorCode().httpStatus().value() + " code=" + tampered.getErrorCode().name()
                + " message=" + tampered.getDetailMessage() + " | blankIdempotencyKey httpStatus="
                + missingKey.getErrorCode().httpStatus().value() + " code=" + missingKey.getErrorCode().name()
                + " message=" + missingKey.getDetailMessage()
                + " | pendingActionStill=" + AiPendingActionStatus.PENDING + " saveDraftInvoked=false");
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

    // ------------------------------------------------------------- fixtures

    private void stubGastroenteritisAssist(String traceId) {
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(traceId))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊"),
                medicine(32L, "MED-DIG-002", "蒙脱石散", "3g×10 袋", "散剂")));
        stubChat(prompt -> "{\"reply\":\"建议抑酸联合止泻治疗。\","
                        + "\"diagnosisSummary\":\"急性胃肠炎（K52.900）\","
                        + "\"prescriptionItems\":[{\"drugId\":31,\"dosage\":\"20mg\",\"frequency\":\"每日一次\","
                        + "\"durationDays\":7,\"quantity\":1},{\"drugId\":32,\"dosage\":\"3g\","
                        + "\"frequency\":\"每日三次\",\"durationDays\":3,\"quantity\":1}],"
                        + "\"riskLevel\":\"LOW\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-g", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-g", "function", "searchMedicines",
                                "{\"keyword\":\"急性胃肠炎\"}"),
                        new AssistantMessage.ToolCall("call-ddi-g", "function", "checkDrugInteractions",
                                "{\"medicineCodes\":[\"MED-DIG-001\",\"MED-DIG-002\"]}")));
    }

    private void stubVisitCase(String traceId, String allergyHistory, String pastMedicalHistory) {
        when(outpatientClient.getVisitCase(eq(8001L), anyString())).thenReturn(new AiOutpatientClient.VisitCase(8001L,
                "VC2026122000000001", 4001L, 7001L, "张明", 2L, "呼吸内科", 30L, 77L, "李医生",
                LocalDate.of(2026, 12, 18), 5001L, "IN_CONSULTATION", 0L));
        when(outpatientClient.getVisitClinicalBundle(eq(8001L), any(), anyString()))
                .thenReturn(new AiOutpatientClient.ClinicalBundle(8001L, 7001L, "张明", 77L, 2L, "IN_CONSULTATION",
                        new AiOutpatientClient.InitialConsultation("咳嗽伴喘息三天", "咳嗽三天，夜间加重，伴喘息",
                                "双肺可闻及哮鸣音"),
                        List.of(new AiOutpatientClient.Diagnosis("J20.900", "急性支气管炎", true)),
                        List.of(new AiOutpatientClient.MedicalOrder("DRUG", "沙丁胺醇气雾剂", 1, "按需吸入"))));
        when(patientClient.getPatientSummary(eq(7001L), any(), anyString()))
                .thenReturn(new AiPatientClient.PatientSummary(7001L, "P2026122000000001", "张明", "13800008000",
                        allergyHistory, pastMedicalHistory));
        when(medicalTechClient.getVisitFinalResults(eq(8001L), any(), anyString()))
                .thenReturn(List.of(new AiMedicalTechClient.VisitFinalResult(9001L, "MT2026122000000001",
                        "胸部 X 线正位片", "IMAGE", "双肺纹理增粗", "未见实变",
                        LocalDateTime.of(2026, 12, 18, 9, 30))));
    }

    private void stubChat(Function<Prompt, String> content, Function<Prompt, List<AssistantMessage.ToolCall>> calls) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            List<AssistantMessage.ToolCall> toolCalls = calls.apply(prompt);
            if (!toolCalls.isEmpty()) {
                ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
                List<ToolCallback> callbacks = options.getToolCallbacks();
                for (AssistantMessage.ToolCall call : toolCalls) {
                    assertThat(callbacks).anySatisfy(callback ->
                            assertThat(callback.getToolDefinition().name()).isEqualTo(call.name()));
                }
                AssistantMessage assistantMessage = AssistantMessage.builder().content("").toolCalls(toolCalls)
                        .build();
                ToolExecutionResult executionResult = DefaultToolCallingManager.builder().build()
                        .executeToolCalls(prompt, new ChatResponse(List.of(new Generation(assistantMessage))));
                assertThat(executionResult.conversationHistory()).isNotEmpty();
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(content.apply(prompt)))));
        });
    }

    private void stubWriteRound(String toolName, String content) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            List<AssistantMessage.ToolCall> toolCalls = List.of(new AssistantMessage.ToolCall("call-write-1",
                    "function", toolName, "{}"));
            ToolExecutionResult executionResult = DefaultToolCallingManager.builder().build()
                    .executeToolCalls(prompt, new ChatResponse(List.of(new Generation(
                            AssistantMessage.builder().content("").toolCalls(toolCalls).build()))));
            assertThat(executionResult.conversationHistory()).isNotEmpty();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
        });
    }

    private LangChainPrescriptionResult sidecarResult(String riskLevel, List<String> riskFlags,
            List<String> allergyAlerts, String summary) {
        return new LangChainPrescriptionResult("langgraph", "DETERMINISTIC", riskLevel, riskFlags,
                List.of("DDI_ALERT:" + riskLevel), allergyAlerts,
                List.of("请严格按照医嘱的剂量与频次服用，不要自行增减。", "用药期间如出现皮疹、呼吸困难请立即就医。"),
                summary,
                List.of(new LangChainTriageResult.NodeTrace("collect_context", "OK", "items=2", 1),
                        new LangChainTriageResult.NodeTrace("ddi_allergy_screen", "OK",
                                "riskFlags=" + riskFlags.size(), 2),
                        new LangChainTriageResult.NodeTrace("dosage_llm_review", "OK",
                                "llm=not_configured; mode=DETERMINISTIC", 1),
                        new LangChainTriageResult.NodeTrace("risk_gate", "OK", "riskLevel=" + riskLevel, 1)));
    }

    private AiCatalogClient.Medicine medicine(Long id, String code, String genericName, String specification,
            String dosageForm) {
        return new AiCatalogClient.Medicine(id, code, genericName, null, specification, dosageForm, "盒",
                new BigDecimal("18.00"), "ENABLED");
    }

    private AiPrescriptionClient.PrescriptionView prescription(Long id, String no, String status, Long reviewId,
            String overrideReason) {
        return new AiPrescriptionClient.PrescriptionView(id, no, status, 6001L, 8001L, 4001L, 7001L, 77L, 2L,
                "急性胃肠炎（K52.900）", null, new BigDecimal("36.00"), reviewId, overrideReason, null, 5001L, 0L,
                List.of(new AiPrescriptionClient.PrescriptionLine(1L, 31L, "奥美拉唑肠溶胶囊", "20mg", "口服",
                        "每日一次", 7, 1, new BigDecimal("18.00"), new BigDecimal("18.00"), null)), null);
    }

    private AiDrugSafetyRule rule(String code, String type, String codeA, String nameA, String codeB, String nameB,
            String allergyKeyword, DrugRiskLevel risk, String warning, String advice) {
        AiDrugSafetyRule rule = new AiDrugSafetyRule();
        rule.setRuleCode(code);
        rule.setRuleType(type);
        rule.setMedicineCodeA(codeA);
        rule.setGenericNameA(nameA);
        rule.setMedicineCodeB(codeB);
        rule.setGenericNameB(nameB);
        rule.setAllergyKeyword(allergyKeyword);
        rule.setRiskLevel(risk);
        rule.setWarningMessage(warning);
        rule.setClinicalAdvice(advice);
        rule.setEnabled(true);
        return rule;
    }

    private CurrentUserInfo doctor(Long accountId, Long staffId) {
        return new CurrentUserInfo(accountId, "DOCTOR", Set.of("DOCTOR"), null, staffId, 2L, 30L, "default", 1L,
                1L);
    }
}
