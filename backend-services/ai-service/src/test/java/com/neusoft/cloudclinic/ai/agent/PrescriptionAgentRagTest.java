package com.neusoft.cloudclinic.ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiMedicalTechClient;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient;
import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.TcmCatalogMappingRegistry;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.PrescriptionAssistRequest;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.ToolCallingTestAdapters;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.config.JpaAutoConfiguration;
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
import org.mockito.InOrder;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.tool.ToolCallback;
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
 * Phase 2 acceptance test for the TCM pharmacopoeia RAG branch inside the AI prescription
 * assistant.
 *
 * <p>The full Spring AI tool-calling round, the pending action state machine and the deterministic
 * rule engine run for real against H2; only the downstream clients, the RAG sidecar and the
 * knowledge service are mocked.</p>
 */
@DataJpaTest
@Import({PrescriptionAgentService.class, VisitClinicalBundleLoader.class, DrugSafetyRuleService.class,
        AiPendingActionService.class, AiAgentRecordSupport.class, AgentToolFactory.class,
        DegradedAgentToolOrchestrator.class, TcmCatalogMappingRegistry.class, JacksonConfig.class,
        JpaAutoConfiguration.class, PrescriptionAgentRagTest.AiAdapterTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.datasource.url=jdbc:h2:mem:ai_prescription_rag_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PrescriptionAgentRagTest {

    @Autowired
    private PrescriptionAgentService prescriptionAgentService;

    @Autowired
    private AiPendingActionRepository pendingActionRepository;

    @Autowired
    private AiInteractionRecordRepository recordRepository;

    @Autowired
    private PromptTemplateDefinitionRepository templateRepository;

    @Autowired
    private AiDrugSafetyRuleRepository drugSafetyRuleRepository;

    @Autowired
    private ChatModel chatModel;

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

    @MockitoBean
    private RagSidecarClient ragSidecarClient;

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
                + "checkDrugInteractions 与写工具。");
        template.setOwner("seed");
        template.setVersionNote("tcm-rag-test");
        templateRepository.save(template);

        drugSafetyRuleRepository.save(rule("TCM-DDI-001", "MED-TCM-001", "川贝母",
                "MED-TCM-002", "炮附片", DrugRiskLevel.CRITICAL,
                "中药十八反配伍禁忌：川贝母不宜与附子（炮附片）同用（《中国药典》2025年版一部）。"));
        drugSafetyRuleRepository.save(rule("TCM-DDI-002", "MED-TCM-003", "法半夏",
                "MED-TCM-002", "炮附片", DrugRiskLevel.CRITICAL,
                "中药十八反配伍禁忌：半夏（法半夏）不宜与附子（炮附片）同用（《中国药典》2025年版一部）。"));
    }

    @Test
    void tcmAssistReadsClinicalBundleFirstThenQueriesPharmacopoeiaAndHitsTcmDdi001() {
        String traceId = "trace-rx-tcm-rag-1";
        stubVisitCase(traceId, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(traceId))).thenReturn(List.of(
                medicine(1101L, "MED-TCM-001", "川贝母", "川贝母饮片", "3g/袋", "中药饮片"),
                medicine(1102L, "MED-TCM-002", "炮附片", "附子饮片（炮附片）", "6g/袋", "中药饮片")));
        when(knowledgeApplicationService.query(eq(AiScenario.PRESCRIPTION_ASSISTANT), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.PRESCRIPTION_ASSISTANT, "中医 辨证 处方", true,
                        List.of(), List.of(new RagChunkHitResponse(31L, "CH-31", 41L, "DOC-41",
                        "处方用药知识", "中药饮片应按药典规范辨证使用", 92, "vidx-1")),
                        Map.of("provider", "local-deterministic-index")));
        when(ragSidecarClient.compatibilityEvidence(eq(List.of("川贝母", "附子")), eq(traceId)))
                .thenReturn(List.of(new RagSidecarClient.CompatibilityPair("川贝母", "附子", "CRITICAL",
                        "section-0048-008", "中国药典 2025 年版一部", "注意", 60,
                        "不宜与川乌、制川乌、草乌、制草乌、附子同用")));
        when(ragSidecarClient.search(anyString(), any(), any(), any(), eq(traceId)))
                .thenReturn(Optional.of(new RagSidecarClient.SearchResponse("BM25_ONLY", 2,
                        List.of(new RagSidecarClient.SearchHit("section-0048-008", "中国药典 2025 年版一部",
                                "川贝母", null, "药材", "注意", 60,
                                "不宜与川乌、制川乌、草乌、制草乌、附子同用", 1.0)))));
        stubChat(prompt -> "{\"reply\":\"中医辨证考虑痰热咳嗽，川贝母润肺化痰，附子温阳需核对十八反。\","
                        + "\"diagnosisSummary\":\"痰热咳嗽\","
                        + "\"prescriptionItems\":[{\"drugId\":1101,\"dosage\":\"3g\",\"frequency\":\"每日一次\","
                        + "\"durationDays\":3,\"quantity\":1},{\"drugId\":1102,\"dosage\":\"6g\","
                        + "\"frequency\":\"每日一次\",\"durationDays\":3,\"quantity\":1}],"
                        + "\"riskLevel\":\"LOW\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-rag-1", "function", "getVisitClinicalBundle",
                                "{}"),
                        new AssistantMessage.ToolCall("call-search-rag-1", "function", "searchMedicines",
                                "{\"keyword\":\"川贝母 附子\"}"),
                        new AssistantMessage.ToolCall("call-ddi-rag-1", "function", "checkDrugInteractions",
                                "{\"medicineCodes\":[\"MED-TCM-001\",\"MED-TCM-002\"]}")));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "中医辨证，痰热咳嗽，需开具中药饮片处方", null),
                traceId);

        assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("getVisitClinicalBundle", "searchMedicines", "checkDrugInteractions");
        assertThat(response.structuredData()).containsEntry("riskLevel", "CRITICAL");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> findings = (List<Map<String, Object>>) response.structuredData()
                .get("drugSafetyFindings");
        assertThat(findings).anySatisfy(finding -> {
            assertThat(finding).containsEntry("ruleCode", "TCM-DDI-001");
            assertThat(finding).containsEntry("riskLevel", "CRITICAL");
        });
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> compatibility = (List<Map<String, Object>>) response.structuredData()
                .get("compatibilityEvidences");
        assertThat(compatibility).hasSize(1);
        assertThat(compatibility.get(0)).containsEntry("citationId", "section-0048-008")
                .containsEntry("severity", "CRITICAL");
        assertThat((List<Object>) response.structuredData().get("externalCitations"))
                .contains("section-0048-008");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> itemReasons = (List<Map<String, Object>>) response.structuredData()
                .get("itemReasons");
        assertThat(itemReasons).hasSize(2);
        assertThat(itemReasons).allSatisfy(reason -> {
            assertThat(reason.get("reason").toString()).isNotBlank();
            assertThat((List<Object>) reason.get("citationIds")).contains("section-0048-008");
        });

        InOrder inOrder = inOrder(outpatientClient, knowledgeApplicationService, ragSidecarClient);
        inOrder.verify(outpatientClient).getVisitClinicalBundle(eq(8001L), any(), eq(traceId));
        inOrder.verify(knowledgeApplicationService).query(eq(AiScenario.PRESCRIPTION_ASSISTANT), anyString(),
                eq(3));
        inOrder.verify(ragSidecarClient).compatibilityEvidence(eq(List.of("川贝母", "附子")), eq(traceId));
        // The prefetched bundle is reused by the audited getVisitClinicalBundle tool: one downstream
        // HTTP call, while the three ordered tool call traces are preserved.
        verify(outpatientClient, times(1)).getVisitClinicalBundle(eq(8001L), any(), eq(traceId));

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        System.out.println("rx-tcm-rag normal-path: recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", riskLevel=" + response.structuredData().get("riskLevel")
                + ", findings=" + findings.stream().map(f -> f.get("ruleCode")).toList()
                + ", compatibilityCitation=" + compatibility.get(0).get("citationId")
                + ", externalCitations=" + response.structuredData().get("externalCitations")
                + ", toolCalls=" + response.toolCalls().stream().map(ToolCallTrace::toolName).toList());
    }

    @Test
    void pureWesternAssistSkipsTheRagSidecarCompletely() {
        String traceId = "trace-rx-western-no-rag-1";
        stubVisitCase(traceId, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(traceId))).thenReturn(List.of(
                medicine(11L, "MED-RESP-003", "沙丁胺醇气雾剂", "沙丁胺醇气雾剂", "100μg×200 揿", "气雾剂"),
                medicine(21L, "MED-CARD-002", "酒石酸美托洛尔片", "酒石酸美托洛尔片", "25mg×20 片", "片剂")));
        when(knowledgeApplicationService.query(eq(AiScenario.PRESCRIPTION_ASSISTANT), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.PRESCRIPTION_ASSISTANT, "咳嗽 处方", true, List.of(),
                        List.of(new RagChunkHitResponse(31L, "CH-31", 41L, "DOC-41", "处方用药知识",
                                "支气管扩张剂使用注意", 92, "vidx-1")), Map.of()));
        stubChat(prompt -> "{\"reply\":\"考虑气道痉挛，予支气管扩张剂。\","
                        + "\"diagnosisSummary\":\"急性支气管炎\","
                        + "\"prescriptionItems\":[{\"drugId\":11,\"quantity\":1}],"
                        + "\"riskLevel\":\"LOW\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-rag-2", "function", "getVisitClinicalBundle",
                                "{}"),
                        new AssistantMessage.ToolCall("call-search-rag-2", "function", "searchMedicines", "{}"),
                        new AssistantMessage.ToolCall("call-ddi-rag-2", "function", "checkDrugInteractions",
                                "{\"medicineCodes\":[\"MED-RESP-003\"]}")));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "咳嗽伴喘息，开具西药处方", null), traceId);

        assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("getVisitClinicalBundle", "searchMedicines", "checkDrugInteractions");
        assertThat(response.structuredData()).doesNotContainKeys("compatibilityEvidences",
                "externalCitations", "itemReasons");
        verifyNoInteractions(ragSidecarClient);
        AiInteractionRecord westernRecord = recordRepository.findById(response.recordId()).orElseThrow();
        System.out.println("rx-western zero-pollution: recordNo=" + westernRecord.getRecordNo()
                + ", riskLevel=" + response.structuredData().get("riskLevel")
                + ", sidecarInteractions=0, toolCalls="
                + response.toolCalls().stream().map(ToolCallTrace::toolName).toList());
    }

    private void stubVisitCase(String traceId, String allergyHistory, String pastMedicalHistory) {
        when(outpatientClient.getVisitCase(eq(8001L), anyString())).thenReturn(new AiOutpatientClient.VisitCase(8001L,
                "VC2026122000000001", 4001L, 7001L, "张明", 2L, "中医科", 30L, 77L, "李医生",
                LocalDate.of(2026, 12, 18), 5001L, "IN_CONSULTATION", 0L));
        when(outpatientClient.getVisitClinicalBundle(eq(8001L), any(), anyString()))
                .thenReturn(new AiOutpatientClient.ClinicalBundle(8001L, 7001L, "张明", 77L, 2L, "IN_CONSULTATION",
                        new AiOutpatientClient.InitialConsultation("咳嗽有痰", "咳嗽有痰三天", "咽红"),
                        List.of(new AiOutpatientClient.Diagnosis("Z00.001", "痰热咳嗽", true)), List.of()));
        when(patientClient.getPatientSummary(eq(7001L), any(), anyString()))
                .thenReturn(new AiPatientClient.PatientSummary(7001L, "P2026122000000001", "张明", "13800008000",
                        allergyHistory, pastMedicalHistory));
        when(medicalTechClient.getVisitFinalResults(eq(8001L), any(), anyString()))
                .thenReturn(List.of(new AiMedicalTechClient.VisitFinalResult(9001L, "MT2026122000000001",
                        "胸部 X 线正位片", "IMAGE", "双肺纹理增粗", "未见实变", LocalDateTime.of(2026, 12, 18, 9,
                        30))));
    }

    private void stubChat(Function<Prompt, String> content, Function<Prompt, List<AssistantMessage.ToolCall>> calls) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            List<AssistantMessage.ToolCall> toolCalls = calls.apply(prompt);
            if (!toolCalls.isEmpty()) {
                AssistantMessage assistantMessage = AssistantMessage.builder().content("").toolCalls(toolCalls)
                        .build();
                DefaultToolCallingManager.builder().build()
                        .executeToolCalls(prompt, new ChatResponse(List.of(new Generation(assistantMessage))));
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(content.apply(prompt)))));
        });
    }

    private AiCatalogClient.Medicine medicine(Long id, String code, String genericName, String tradeName,
            String specification, String dosageForm) {
        return new AiCatalogClient.Medicine(id, code, genericName, tradeName, specification, dosageForm, "袋",
                new BigDecimal("18.00"), "ENABLED");
    }

    private AiDrugSafetyRule rule(String code, String codeA, String nameA, String codeB, String nameB,
            DrugRiskLevel risk, String warning) {
        AiDrugSafetyRule rule = new AiDrugSafetyRule();
        rule.setRuleCode(code);
        rule.setRuleType("DDI");
        rule.setMedicineCodeA(codeA);
        rule.setGenericNameA(nameA);
        rule.setMedicineCodeB(codeB);
        rule.setGenericNameB(nameB);
        rule.setRiskLevel(risk);
        rule.setWarningMessage(warning);
        rule.setClinicalAdvice("禁止同方配伍。");
        rule.setEnabled(true);
        return rule;
    }

    private CurrentUserInfo doctor(Long accountId, Long staffId) {
        return new CurrentUserInfo(accountId, "DOCTOR", Set.of("DOCTOR"), null, staffId, 2L, 30L, "default", 1L,
                1L);
    }
}
