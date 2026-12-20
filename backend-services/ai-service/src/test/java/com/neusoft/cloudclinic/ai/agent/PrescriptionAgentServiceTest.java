package com.neusoft.cloudclinic.ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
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
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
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
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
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
 * Unit/service tests for T4-2: the genuine Spring AI tool-calling engine runs on top of a mocked
 * {@link ChatModel} whose answers contain real {@code tool_calls}; the pending action state machine,
 * the interaction records and the deterministic DDI rules run for real against an H2 schema; only the
 * downstream clients and the RAG query are mocked.
 */
@DataJpaTest
@Import({PrescriptionAgentService.class, VisitClinicalBundleLoader.class, DrugSafetyRuleService.class,
        AiPendingActionService.class, AiAgentRecordSupport.class, AgentToolFactory.class,
        DegradedAgentToolOrchestrator.class, JacksonConfig.class, JpaAutoConfiguration.class,
        PrescriptionAgentServiceTest.AiAdapterTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.datasource.url=jdbc:h2:mem:ai_prescription_agent_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PrescriptionAgentServiceTest {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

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

    @Autowired
    private ObjectMapper objectMapper;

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
        template.setVersionNote("phase3b-test");
        templateRepository.save(template);

        // Real seed rows copied from V9_2_0__ai_agent_tool_calling_foundation.sql.
        drugSafetyRuleRepository.save(rule("DS-ALLERGY-001", "ALLERGY", "MED-001", "阿莫西林胶囊", null, null,
                "青霉素", DrugRiskLevel.CRITICAL,
                "患者过敏史提示青霉素过敏，阿莫西林胶囊属于青霉素类抗菌药物，存在严重过敏反应风险。", "禁止使用。"));
        drugSafetyRuleRepository.save(rule("DS-DDI-004", "DDI", "MED-RESP-003", "沙丁胺醇气雾剂",
                "MED-CARD-002", "酒石酸美托洛尔片", null, DrugRiskLevel.HIGH,
                "酒石酸美托洛尔片为非选择性β受体阻滞剂，可能拮抗沙丁胺醇气雾剂的支气管扩张作用。", "避免合并使用。"));
        drugSafetyRuleRepository.save(rule("DS-DDI-008", "DDI", "MED-DIG-001", "奥美拉唑肠溶胶囊", "MED-DIG-002",
                "蒙脱石散", null, DrugRiskLevel.LOW,
                "蒙脱石散可能吸附奥美拉唑肠溶胶囊，降低其吸收。", "两种药物错开至少 2 小时服用。"));

        when(knowledgeApplicationService.query(eq(AiScenario.PRESCRIPTION_ASSISTANT), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.PRESCRIPTION_ASSISTANT, "支气管炎 处方", true, List.of(),
                        List.of(new RagChunkHitResponse(31L, "CH-31", 41L, "DOC-41", "处方用药知识",
                                "急性支气管炎无细菌感染证据时避免常规使用抗菌药物", 92, "vidx-1")),
                        Map.of("provider", "local-deterministic-index")));
    }

    // ------------------------------------------------------------------ assist

    @Test
    void assistWithRealToolCallsBuildsDraftAndIssuesSavePrescriptionPendingAction() throws Exception {
        String traceId = "trace-rx-assist-1";
        stubVisitCase(traceId, "青霉素过敏", "高血压病史 6 年");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(traceId))).thenReturn(List.of(
                medicine(11L, "MED-RESP-003", "沙丁胺醇气雾剂", "100μg×200 揿", "气雾剂"),
                medicine(21L, "MED-CARD-002", "酒石酸美托洛尔片", "25mg×20 片", "片剂"),
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊")));
        stubChat(prompt -> "{\"reply\":\"初步考虑急性支气管炎，建议雾化吸入并监测心功能。\","
                        + "\"diagnosisSummary\":\"急性支气管炎（J20.900）\","
                        + "\"prescriptionItems\":[{\"drugId\":11,\"dosage\":\"1 揿\",\"frequency\":\"每日三次\","
                        + "\"durationDays\":5,\"quantity\":2},{\"drugId\":21,\"dosage\":\"25mg\","
                        + "\"frequency\":\"每日一次\",\"durationDays\":7,\"quantity\":1}],"
                        + "\"medicationSuggestions\":\"沙丁胺醇气雾剂按需吸入；美托洛尔需心内科会诊后使用。\","
                        + "\"interactionWarnings\":\"沙丁胺醇与美托洛尔存在拮抗风险。\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-1", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-1", "function", "searchMedicines",
                                "{\"keyword\":\"急性支气管炎\"}"),
                        new AssistantMessage.ToolCall("call-ddi-1", "function", "checkDrugInteractions",
                                "{\"medicineCodes\":[\"MED-RESP-003\",\"MED-CARD-002\"]}")));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "咳嗽伴喘息，需要开具处方", null), traceId);

        assertThat(response.scenario()).isEqualTo(AiScenario.PRESCRIPTION_ASSISTANT);
        assertThat(response.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_ASSIST);
        assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(response.recordId()).isNotNull();
        assertThat(response.reply()).contains("急性支气管炎");
        assertThat(response.ragHits()).hasSize(1);
        assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("getVisitClinicalBundle", "searchMedicines", "checkDrugInteractions");
        assertThat(response.toolCalls()).allSatisfy(trace -> assertThat(trace.success()).isTrue());

        Map<String, Object> structuredData = response.structuredData();
        assertThat(structuredData).containsEntry("visitCaseId", 8001L);
        assertThat(structuredData).containsEntry("riskLevel", "HIGH");
        assertThat(structuredData).containsEntry("degraded", false);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItems = (List<Map<String, Object>>) structuredData.get("draftItems");
        assertThat(draftItems).hasSize(2);
        assertThat(draftItems.get(0)).containsEntry("drugId", 11L).containsEntry("drugName", "沙丁胺醇气雾剂")
                .containsEntry("quantity", 2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ddiFindings = (List<Map<String, Object>>) structuredData.get("ddiFindings");
        assertThat(ddiFindings).extracting(finding -> finding.get("ruleCode")).containsExactly("DS-DDI-004");
        assertThat(ddiFindings.get(0)).containsEntry("riskLevel", "HIGH");

        PendingActionView pendingAction = response.pendingAction();
        assertThat(pendingAction).isNotNull();
        assertThat(pendingAction.actionType()).isEqualTo(AiPendingActionType.SAVE_PRESCRIPTION);
        assertThat(pendingAction.confirmationToken()).isNotBlank();
        assertThat(pendingAction.payloadSummary()).contains("SAVE_PRESCRIPTION", "visitCaseId=8001",
                "risk=HIGH");

        AiPendingAction stored = pendingActionRepository.findByPendingActionId(pendingAction.pendingActionId())
                .orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        assertThat(stored.getActorRole()).isEqualTo("DOCTOR");
        assertThat(stored.getActorAccountId()).isEqualTo(3001L);
        assertThat(stored.getActorStaffId()).isEqualTo(77L);
        assertThat(stored.getTargetPatientId()).isEqualTo(7001L);
        assertThat(stored.getTargetVisitCaseId()).isEqualTo(8001L);
        assertThat(stored.getActorTargetDoctorStaffId()).isEqualTo(77L);
        assertThat(stored.getNormalizedPayloadJson()).contains("\"patientId\":7001", "\"doctorStaffId\":77",
                "\"visitCaseId\":8001", "\"riskLevel\":\"HIGH\"");

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getScenario()).isEqualTo(AiScenario.PRESCRIPTION_ASSISTANT);
        assertThat(record.getPromptVersion()).isEqualTo("prescription-assistant-v1");
        assertThat(record.getMode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.SUCCEEDED);
        assertThat(record.getBusinessType()).isEqualTo("VISIT_CASE");
        assertThat(record.getBusinessId()).isEqualTo("8001");
        assertThat(record.isRagHit()).isTrue();
        Map<String, Object> metadata = readMap(record.getMetadataJson());
        assertThat(metadata).containsKeys("toolCalls", "pendingActionId", "clinicalRuleCode");
        assertThat(metadata.get("pendingActionId")).isEqualTo(pendingAction.pendingActionId());
        assertThat(metadata).containsEntry("resolvedTargetPatientId", 7001)
                .containsEntry("resolvedTargetDoctorStaffId", 77);

        System.out.println("rx-assist normal-path: recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", pendingActionId=" + pendingAction.pendingActionId()
                + ", confirmationTokenLength=" + pendingAction.confirmationToken().length()
                + ", visitCaseId=8001, patientId=7001, riskLevel=" + structuredData.get("riskLevel")
                + ", draftItems=" + draftItems.size()
                + ", toolCalls=" + response.toolCalls().stream().map(ToolCallTrace::toolName).toList()
                + ", mode=" + response.mode());
    }

    @Test
    void offlineDegradedAssistStillExecutesAllThreeReadOnlyToolsAndForcesHighRisk() {
        String traceId = "trace-rx-degraded-1";
        stubVisitCase(traceId, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(traceId))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊"),
                medicine(32L, "MED-DIG-002", "蒙脱石散", "3g×10 袋", "散剂")));
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new RuntimeException("provider offline: connection refused"));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), traceId);

        assertThat(response.mode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(response.recordId()).isNotNull();
        assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("getVisitClinicalBundle", "searchMedicines", "checkDrugInteractions");
        assertThat(response.toolCalls()).allSatisfy(trace -> {
            assertThat(trace.success()).isTrue();
            assertThat(trace.argumentsSummary()).isNotBlank();
            assertThat(trace.resultSummary()).isNotBlank();
        });
        // The deterministic DDI rule itself is LOW, but a degraded round must force at least HIGH.
        assertThat(response.structuredData()).containsEntry("riskLevel", "HIGH")
                .containsEntry("degraded", true);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItems = (List<Map<String, Object>>) response.structuredData()
                .get("draftItems");
        assertThat(draftItems).hasSize(2);
        assertThat(response.pendingAction()).isNotNull();
        assertThat(response.pendingAction().actionType()).isEqualTo(AiPendingActionType.SAVE_PRESCRIPTION);
        assertThat(pendingActionRepository.count()).isEqualTo(1);

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getMode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.DEGRADED);
        assertThat(readMap(record.getMetadataJson()).get("degraded")).isEqualTo(true);

        System.out.println("rx-assist degraded-path: recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", pendingActionId=" + response.pendingAction().pendingActionId()
                + ", mode=" + response.mode() + ", forcedRiskLevel="
                + response.structuredData().get("riskLevel") + ", toolCalls="
                + response.toolCalls().stream().map(ToolCallTrace::toolName).toList());
    }

    // ----------------------------------------------------------------- confirm

    @Test
    void doctorAdjustedItemsRecomputeDdiAndChainOverrideWithoutDuplicateDraft() {
        String assistTrace = "trace-rx-assist-override-1";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(assistTrace))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊"),
                medicine(32L, "MED-DIG-002", "蒙脱石散", "3g×10 袋", "散剂"),
                medicine(11L, "MED-RESP-003", "沙丁胺醇气雾剂", "100μg×200 揿", "气雾剂"),
                medicine(21L, "MED-CARD-002", "酒石酸美托洛尔片", "25mg×20 片", "片剂")));
        stubChat(prompt -> "{\"reply\":\"建议抑酸联合止泻治疗。\","
                        + "\"diagnosisSummary\":\"急性胃肠炎（K52.900）\","
                        + "\"prescriptionItems\":[{\"drugId\":31,\"dosage\":\"20mg\",\"frequency\":\"每日一次\","
                        + "\"durationDays\":7,\"quantity\":1},{\"drugId\":32,\"dosage\":\"3g\","
                        + "\"frequency\":\"每日三次\",\"durationDays\":3,\"quantity\":1}]}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-2", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-2", "function", "searchMedicines",
                                "{\"keyword\":\"急性胃肠炎\"}"),
                        new AssistantMessage.ToolCall("call-ddi-2", "function", "checkDrugInteractions",
                                "{\"medicineCodes\":[\"MED-DIG-001\",\"MED-DIG-002\"]}")));

        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻三天，需要开具处方", null), assistTrace);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();
        assertThat(assist.structuredData()).containsEntry("riskLevel", "LOW");

        String confirmTrace = "trace-rx-confirm-override-1";
        stubWriteRound(confirmTrace, "ai-save-draft",
                "{\"reply\":\"处方草案已保存，等待医生手工放行。\"}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5001L, "RX2026122000000001", 3L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7001L, 5001L, 3L, "READY_FOR_CONFIRM", "HIGH",
                        "风险提示", "沙丁胺醇与美托洛尔拮抗", "{}", LocalDateTime.now(), null, 0L));

        // The doctor replaces the low risk draft with a real high risk combination.
        List<PrescriptionItemRequest> adjusted = List.of(
                new PrescriptionItemRequest(11L, "沙丁胺醇气雾剂", "1 揿", "吸入", "每日三次", 5, 2, null),
                new PrescriptionItemRequest(21L, "酒石酸美托洛尔片", "25mg", "口服", "每日一次", 7, 1, null));

        AiAgentResponse blocked = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        adjusted),
                "idem-rx-override-1", confirmTrace);

        assertThat(blocked.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.structuredData()).containsEntry("code",
                PrescriptionAgentService.RESULT_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.structuredData()).containsEntry("status",
                PrescriptionAgentService.RESULT_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.structuredData()).containsEntry("riskLevel", "HIGH");
        assertThat(blocked.structuredData()).containsEntry("itemsChanged", true);
        assertThat(blocked.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("ai-save-draft", "ai-save-review");
        PendingActionView overridePendingAction = blocked.pendingAction();
        assertThat(overridePendingAction).isNotNull();
        assertThat(overridePendingAction.actionType())
                .isEqualTo(AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE);
        assertThat(blocked.structuredData()).containsEntry("followUpPendingActionId",
                overridePendingAction.pendingActionId());

        AiPendingAction original = pendingActionRepository.findByPendingActionId(pending.pendingActionId())
                .orElseThrow();
        assertThat(original.getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        assertThat(original.getResultJson()).contains("DRAFT_REQUIRES_OVERRIDE", "5001", "7001",
                overridePendingAction.pendingActionId());
        AiPendingAction overrideRow = pendingActionRepository
                .findByPendingActionId(overridePendingAction.pendingActionId()).orElseThrow();
        assertThat(overrideRow.getParentPendingActionId()).isEqualTo(pending.pendingActionId());
        assertThat(overrideRow.getActionType()).isEqualTo(AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE);
        assertThat(overrideRow.getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        assertThat(overrideRow.getNormalizedPayloadJson()).contains("\"prescriptionId\":5001",
                "\"aiReviewRecordId\":7001", "\"riskLevel\":\"HIGH\"");

        // A replayed token may not create a second draft.
        assertThatThrownBy(() -> prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        adjusted), "idem-rx-replay-1", "trace-rx-replay-1"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(409);
                    assertThat(ex.getDetailMessage()).contains("already finalized");
                });
        verify(prescriptionClient, times(1)).saveDraft(any(), anyString(), anyString());
        verify(prescriptionClient, times(1)).saveReview(any(), anyString(), anyString());
        verify(prescriptionClient, never()).confirm(any(), anyString(), anyString());

        // The follow-up resumes with ai-confirm only and its own derived idempotency key.
        String overrideTrace = "trace-rx-override-confirm-1";
        stubWriteRound(overrideTrace, "ai-confirm", "{\"reply\":\"处方已确认。\"}");
        when(prescriptionClient.confirm(any(), anyString(), eq(overrideTrace)))
                .thenReturn(prescription(5001L, "RX2026122000000001", "CONFIRMED", 7001L,
                        "已与患者沟通 DDI 风险并获知情同意"));

        AiAgentResponse confirmed = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(overridePendingAction.pendingActionId(),
                        overridePendingAction.confirmationToken(), "已与患者沟通 DDI 风险并获知情同意", null),
                "idem-rx-override-2", overrideTrace);

        assertThat(confirmed.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_CONFIRMED);
        assertThat(confirmed.structuredData()).containsEntry("status", "CONFIRMED")
                .containsEntry("prescriptionId", 5001L)
                .containsEntry("confirmedAiReviewId", 7001L)
                .containsEntry("manualOverrideReason", "已与患者沟通 DDI 风险并获知情同意");
        assertThat(confirmed.toolCalls()).extracting(ToolCallTrace::toolName).containsExactly("ai-confirm");
        ArgumentCaptor<AiPrescriptionClient.AiConfirmRequest> confirmCaptor =
                ArgumentCaptor.forClass(AiPrescriptionClient.AiConfirmRequest.class);
        verify(prescriptionClient, times(1)).confirm(confirmCaptor.capture(),
                eq("agent:" + overridePendingAction.pendingActionId() + ":rx:confirm"), eq(overrideTrace));
        assertThat(confirmCaptor.getValue().prescriptionId()).isEqualTo(5001L);
        assertThat(confirmCaptor.getValue().aiReviewRecordId()).isEqualTo(7001L);
        assertThat(confirmCaptor.getValue().manualOverrideReason())
                .isEqualTo("已与患者沟通 DDI 风险并获知情同意");
        assertThat(confirmCaptor.getValue().actor().role()).isEqualTo("DOCTOR");
        assertThat(confirmCaptor.getValue().actor().staffId()).isEqualTo(77L);
        assertThat(confirmCaptor.getValue().actor().targetPatientId()).isEqualTo(7001L);
        assertThat(pendingActionRepository.findByPendingActionId(overridePendingAction.pendingActionId())
                .orElseThrow().getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);

        // Still exactly one draft and one review across the whole two-phase journey.
        verify(prescriptionClient, times(1)).saveDraft(any(), anyString(), anyString());
        verify(prescriptionClient, times(1)).saveReview(any(), anyString(), anyString());
        assertThat(pendingActionRepository.count()).isEqualTo(2);

        System.out.println("rx-confirm override-path: assistRecordId=" + assist.recordId()
                + ", draftRecordId=" + blocked.recordId()
                + ", originalPendingActionId=" + pending.pendingActionId() + " -> CONSUMED"
                + ", prescriptionId=5001, prescriptionNo=RX2026122000000001, aiReviewRecordId=7001"
                + ", overridePendingActionId=" + overridePendingAction.pendingActionId()
                + ", confirmedRecordId=" + confirmed.recordId()
                + ", overrideConfirmKey=agent:" + overridePendingAction.pendingActionId() + ":rx:confirm"
                + ", saveDraftInvocations=1, saveReviewInvocations=1");
    }

    @Test
    void confirmWithoutAdjustmentCallsAllThreeWriteToolsWithDerivedKeys() {
        String assistTrace = "trace-rx-assist-low-1";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(assistTrace))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊"),
                medicine(32L, "MED-DIG-002", "蒙脱石散", "3g×10 袋", "散剂")));
        stubChat(prompt -> "{\"reply\":\"建议抑酸联合止泻治疗。\","
                        + "\"diagnosisSummary\":\"急性胃肠炎（K52.900）\","
                        + "\"prescriptionItems\":[{\"drugId\":31,\"dosage\":\"20mg\",\"frequency\":\"每日一次\","
                        + "\"durationDays\":7,\"quantity\":1},{\"drugId\":32,\"dosage\":\"3g\","
                        + "\"frequency\":\"每日三次\",\"durationDays\":3,\"quantity\":1}]}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-3", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-3", "function", "searchMedicines",
                                "{\"keyword\":\"急性胃肠炎\"}"),
                        new AssistantMessage.ToolCall("call-ddi-3", "function", "checkDrugInteractions",
                                "{\"genericNames\":[\"奥美拉唑肠溶胶囊\",\"蒙脱石散\"]}")));
        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "腹泻，需要开具处方", null), assistTrace);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();
        assertThat(assist.structuredData()).containsEntry("riskLevel", "LOW");

        String confirmTrace = "trace-rx-confirm-low-1";
        stubWriteRound(confirmTrace, "ai-save-draft",
                "{\"reply\":\"处方已保存并确认。\"}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5002L, "RX2026122000000002", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7002L, 5002L, 1L, "READY_FOR_CONFIRM", "LOW",
                        "AI审核通过", "未发现明确药物相互作用风险。", "{}", LocalDateTime.now(), null, 0L));
        when(prescriptionClient.confirm(any(), anyString(), eq(confirmTrace)))
                .thenReturn(prescription(5002L, "RX2026122000000002", "CONFIRMED", 7002L, null));

        AiAgentResponse confirmed = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null),
                "idem-rx-low-1", confirmTrace);

        assertThat(confirmed.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_CONFIRMED);
        assertThat(confirmed.structuredData()).containsEntry("status", "CONFIRMED")
                .containsEntry("itemsChanged", false)
                .containsEntry("prescriptionNo", "RX2026122000000002");
        assertThat(confirmed.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("ai-save-draft", "ai-save-review", "ai-confirm");
        assertThat(confirmed.pendingAction()).isNull();

        verify(prescriptionClient).saveDraft(any(), eq("agent:" + pending.pendingActionId() + ":rx:draft"),
                eq(confirmTrace));
        verify(prescriptionClient).saveReview(any(), eq("agent:" + pending.pendingActionId() + ":rx:review"),
                eq(confirmTrace));
        verify(prescriptionClient).confirm(any(), eq("agent:" + pending.pendingActionId() + ":rx:confirm"),
                eq(confirmTrace));

        // The review write must bind the persisted ai-service interaction record (non blank aiRecordId)
        // and a non blank rawResult.
        ArgumentCaptor<AiPrescriptionClient.AiSaveReviewRequest> reviewCaptor =
                ArgumentCaptor.forClass(AiPrescriptionClient.AiSaveReviewRequest.class);
        verify(prescriptionClient).saveReview(reviewCaptor.capture(), anyString(), eq(confirmTrace));
        AiPrescriptionClient.AiSaveReviewRequest reviewRequest = reviewCaptor.getValue();
        assertThat(reviewRequest.aiRecordId()).isNotBlank().isEqualTo(String.valueOf(confirmed.recordId()));
        assertThat(reviewRequest.rawResult()).contains("\"riskLevel\":\"LOW\"").contains("DS-DDI-008");
        assertThat(reviewRequest.prescriptionId()).isEqualTo(5002L);
        assertThat(reviewRequest.prescriptionVersion()).isEqualTo(1L);
        assertThat(reviewRequest.degraded()).isFalse();
        assertThat(reviewRequest.deterministicDdiRisk()).isEqualTo("LOW");

        AiPendingAction consumed = pendingActionRepository.findByPendingActionId(pending.pendingActionId())
                .orElseThrow();
        assertThat(consumed.getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        assertThat(consumed.getResultJson()).contains("5002", "RX2026122000000002", "CONFIRMED");
        AiInteractionRecord record = recordRepository.findById(confirmed.recordId()).orElseThrow();
        assertThat(record.getBusinessType()).isEqualTo("PRESCRIPTION");
        assertThat(record.getBusinessId()).isEqualTo("5002");

        System.out.println("rx-confirm low-risk-path: recordId=" + confirmed.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", pendingActionId=" + pending.pendingActionId() + " -> CONSUMED"
                + ", prescriptionId=5002, prescriptionNo=RX2026122000000002, status=CONFIRMED"
                + ", aiRecordIdBound=" + reviewRequest.aiRecordId()
                + ", toolCalls=" + confirmed.toolCalls().stream().map(ToolCallTrace::toolName).toList());
    }

    @Test
    void offlineDegradedConfirmStopsAtDraftAndForcesHighRiskReview() {
        String assistTrace = "trace-rx-assist-degrade-confirm-1";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(assistTrace))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊")));
        stubChat(prompt -> "{\"reply\":\"建议抑酸治疗。\",\"prescriptionItems\":[{\"drugId\":31,"
                        + "\"quantity\":1}]}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-4", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-4", "function", "searchMedicines", "{}"),
                        new AssistantMessage.ToolCall("call-ddi-4", "function", "checkDrugInteractions", "{}")));
        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "胃部不适", null), assistTrace);
        PendingActionView pending = assist.pendingAction();

        String confirmTrace = "trace-rx-confirm-degraded-1";
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("provider offline"));
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5003L, "RX2026122000000003", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7003L, 5003L, 1L, "READY_FOR_CONFIRM", "HIGH",
                        "降级审核", "降级提示", "{}", LocalDateTime.now(), null, 0L));

        AiAgentResponse blocked = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null),
                "idem-rx-degraded-1", confirmTrace);

        assertThat(blocked.stage()).isEqualTo(PrescriptionAgentService.STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE);
        assertThat(blocked.mode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(blocked.structuredData()).containsEntry("code",
                PrescriptionAgentService.RESULT_DRAFT_REQUIRES_OVERRIDE)
                .containsEntry("riskLevel", "HIGH")
                .containsEntry("degraded", true);
        assertThat(blocked.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("ai-save-draft", "ai-save-review");
        ArgumentCaptor<AiPrescriptionClient.AiSaveReviewRequest> reviewCaptor =
                ArgumentCaptor.forClass(AiPrescriptionClient.AiSaveReviewRequest.class);
        verify(prescriptionClient).saveReview(reviewCaptor.capture(), anyString(), eq(confirmTrace));
        assertThat(reviewCaptor.getValue().degraded()).isTrue();
        assertThat(reviewCaptor.getValue().riskLevel()).isEqualTo("HIGH");
        verify(prescriptionClient, never()).confirm(any(), anyString(), anyString());
        assertThat(blocked.pendingAction()).isNotNull();
        assertThat(blocked.pendingAction().actionType())
                .isEqualTo(AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE);

        System.out.println("rx-confirm degraded-path: recordId=" + blocked.recordId()
                + ", pendingActionId=" + pending.pendingActionId() + " -> CONSUMED"
                + ", prescriptionId=5003, forcedRiskLevel=HIGH, degradedReview=true"
                + ", followUpPendingActionId=" + blocked.pendingAction().pendingActionId()
                + ", aiConfirmInvoked=false");
    }

    // ------------------------------------------------------------- anomalies

    @Test
    void crossDoctorTamperedTokenAndMissingIdempotencyAreRejected() {
        String assistTrace = "trace-rx-assist-anomaly-1";
        stubVisitCase(assistTrace, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(assistTrace))).thenReturn(List.of(
                medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊")));
        stubChat(prompt -> "{\"reply\":\"建议抑酸治疗。\",\"prescriptionItems\":[{\"drugId\":31,"
                        + "\"quantity\":1}]}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-5", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-5", "function", "searchMedicines", "{}"),
                        new AssistantMessage.ToolCall("call-ddi-5", "function", "checkDrugInteractions", "{}")));
        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "胃部不适", null), assistTrace);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        // Another doctor account with the same visit owner staff id still may not confirm.
        BusinessException otherAccount = catchBusinessException(() -> prescriptionAgentService.confirm(
                doctor(9999L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null), "idem-rx-cross-1", "trace-rx-cross-1"));
        assertThat(otherAccount.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(otherAccount.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(otherAccount.getDetailMessage()).isEqualTo("pending action was issued to another account");
        System.out.println("rx-confirm cross-account anomaly: httpStatus="
                + otherAccount.getErrorCode().httpStatus().value() + ", code="
                + otherAccount.getErrorCode().name() + ", message=" + otherAccount.getDetailMessage());

        BusinessException tampered = catchBusinessException(() -> prescriptionAgentService.confirm(
                doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), "tampered-confirmation-token", null,
                        null), "idem-rx-tamper-1", "trace-rx-tamper-1"));
        assertThat(tampered.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(tampered.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(tampered.getDetailMessage()).isEqualTo("confirmationToken mismatch");
        System.out.println("rx-confirm tampered-token anomaly: httpStatus="
                + tampered.getErrorCode().httpStatus().value() + ", code=" + tampered.getErrorCode().name()
                + ", message=" + tampered.getDetailMessage());

        BusinessException missingKey = catchBusinessException(() -> prescriptionAgentService.confirm(
                doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null), "   ", "trace-rx-missing-key-1"));
        assertThat(missingKey.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(missingKey.getErrorCode().httpStatus().value()).isEqualTo(400);
        assertThat(missingKey.getDetailMessage()).isEqualTo("Idempotency-Key is required");
        System.out.println("rx-confirm missing-idempotency anomaly: httpStatus="
                + missingKey.getErrorCode().httpStatus().value() + ", code="
                + missingKey.getErrorCode().name() + ", message=" + missingKey.getDetailMessage());

        BusinessException wrongRole = catchBusinessException(() -> prescriptionAgentService.confirm(
                admin(4001L, 88L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null), "idem-rx-role-1", "trace-rx-role-1"));
        assertThat(wrongRole.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(wrongRole.getDetailMessage()).isEqualTo("pending action was issued to another role");

        BusinessException crossDoctorAssist = catchBusinessException(() -> prescriptionAgentService.assist(
                doctor(3002L, 78L), new PrescriptionAssistRequest(8001L, null, "胃部不适", null),
                "trace-rx-cross-doctor-assist-1"));
        assertThat(crossDoctorAssist.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(crossDoctorAssist.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(crossDoctorAssist.getDetailMessage())
                .isEqualTo("doctor can only use the AI prescription assistant for their own visit case");
        System.out.println("rx-assist cross-doctor anomaly: httpStatus="
                + crossDoctorAssist.getErrorCode().httpStatus().value() + ", code="
                + crossDoctorAssist.getErrorCode().name() + ", message="
                + crossDoctorAssist.getDetailMessage());

        BusinessException adminWithoutTarget = catchBusinessException(() -> prescriptionAgentService.assist(
                admin(4001L, 88L), new PrescriptionAssistRequest(8001L, null, "胃部不适", null),
                "trace-rx-admin-assist-1"));
        assertThat(adminWithoutTarget.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(adminWithoutTarget.getDetailMessage())
                .isEqualTo("targetDoctorStaffId is required for ADMIN actors");
        System.out.println("rx-assist admin-missing-target anomaly: httpStatus="
                + adminWithoutTarget.getErrorCode().httpStatus().value() + ", code="
                + adminWithoutTarget.getErrorCode().name() + ", message="
                + adminWithoutTarget.getDetailMessage());

        assertThat(pendingActionRepository.findByPendingActionId(pending.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
    }

    @Test
    void shortManualOverrideReasonIsRejectedBeforeClaimingTheToken() {
        String assistTrace = "trace-rx-assist-short-reason-1";
        stubVisitCase(assistTrace, "青霉素过敏", "否认慢性病史");
        when(catalogClient.searchMedicines(anyString(), any(), anyInt(), eq(assistTrace))).thenReturn(List.of(
                medicine(1L, "MED-001", "阿莫西林胶囊", "0.25g×24 粒", "胶囊")));
        stubChat(prompt -> "{\"reply\":\"考虑细菌感染。\",\"prescriptionItems\":[{\"drugId\":1,"
                        + "\"quantity\":1}]}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-6", "function", "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-6", "function", "searchMedicines", "{}"),
                        new AssistantMessage.ToolCall("call-ddi-6", "function", "checkDrugInteractions", "{}")));
        AiAgentResponse assist = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "发热咳嗽", null), assistTrace);
        assertThat(assist.structuredData()).containsEntry("riskLevel", "CRITICAL");
        PendingActionView pending = assist.pendingAction();

        String confirmTrace = "trace-rx-confirm-short-1";
        stubWriteRound(confirmTrace, "ai-save-draft", "{}");
        when(prescriptionClient.saveDraft(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.DraftResult(5004L, "RX2026122000000004", 1L, "DRAFT"));
        when(prescriptionClient.saveReview(any(), anyString(), eq(confirmTrace)))
                .thenReturn(new AiPrescriptionClient.ReviewView(7004L, 5004L, 1L, "READY_FOR_CONFIRM",
                        "CRITICAL", "过敏禁用", "青霉素过敏", "{}", LocalDateTime.now(), null, 0L));
        AiAgentResponse blocked = prescriptionAgentService.confirm(doctor(3001L, 77L),
                new PrescriptionConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        null), "idem-rx-short-1", confirmTrace);
        assertThat(blocked.structuredData()).containsEntry("riskLevel", "CRITICAL");
        PendingActionView overridePending = blocked.pendingAction();

        BusinessException shortReason = catchBusinessException(() -> prescriptionAgentService.confirm(
                doctor(3001L, 77L), new PrescriptionConfirmRequest(overridePending.pendingActionId(),
                        overridePending.confirmationToken(), "同意", null),
                "idem-rx-short-2", "trace-rx-short-2"));
        assertThat(shortReason.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(shortReason.getErrorCode().httpStatus().value()).isEqualTo(400);
        assertThat(shortReason.getDetailMessage()).contains("manualOverrideReason of at least 4 characters");
        // The token is not burnt: the follow-up action is still claimable.
        assertThat(pendingActionRepository.findByPendingActionId(overridePending.pendingActionId())
                .orElseThrow().getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        System.out.println("rx-confirm short-override-reason anomaly: httpStatus="
                + shortReason.getErrorCode().httpStatus().value() + ", code="
                + shortReason.getErrorCode().name() + ", message=" + shortReason.getDetailMessage()
                + ", followUpStatus=" + AiPendingActionStatus.PENDING);
    }

    // ------------------------------------------------- medicine intent fallback

    @Test
    void assistFallsBackToUnfilteredCatalogWhenKeywordReturnsNoMedicine() {
        String traceId = "trace-rx-search-fallback-1";
        stubVisitCase(traceId, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(any(), any(), anyInt(), eq(traceId))).thenAnswer(invocation -> {
            Object keyword = invocation.getArgument(0);
            if (keyword == null || keyword.toString().isBlank()) {
                return List.of(medicine(31L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg×14 粒", "胶囊"));
            }
            return List.of();
        });
        stubChat(prompt -> "{\"reply\":\"已根据真实目录生成草案。\",\"diagnosisSummary\":\"急性支气管炎\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-fb-1", "function", "getVisitClinicalBundle",
                                "{}"),
                        new AssistantMessage.ToolCall("call-search-fb-1", "function", "searchMedicines",
                                "{\"keyword\":\"急性支气管炎\"}"),
                        new AssistantMessage.ToolCall("call-ddi-fb-1", "function", "checkDrugInteractions",
                                "{}")));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "咳嗽三天，需要开具处方", null), traceId);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItems = (List<Map<String, Object>>) response.structuredData()
                .get("draftItems");
        assertThat(draftItems).isNotEmpty();
        assertThat(draftItems.get(0)).containsEntry("drugId", 31L)
                .containsEntry("drugName", "奥美拉唑肠溶胶囊");
        assertThat(response.structuredData()).doesNotContainKey("draftUnavailableReason");
        assertThat(response.pendingAction()).isNotNull();
        assertThat(response.pendingAction().actionType()).isEqualTo(AiPendingActionType.SAVE_PRESCRIPTION);
    }

    @Test
    void tcmIntentPrefersMedTcmCatalogEntriesAndStillIssuesPendingAction() {
        String traceId = "trace-rx-search-tcm-1";
        stubVisitCase(traceId, "无药物过敏史", "否认慢性病史");
        when(catalogClient.searchMedicines(any(), any(), anyInt(), eq(traceId))).thenAnswer(invocation -> {
            Object keyword = invocation.getArgument(0);
            if (keyword != null && keyword.toString().startsWith("MED-TCM-")) {
                return List.of(
                        medicine(1101L, "MED-TCM-001", "川贝母", "3g/袋", "中药饮片"),
                        medicine(1105L, "MED-TCM-005", "甘草", "6g/袋", "中药饮片"));
            }
            return List.of();
        });
        stubChat(prompt -> "{\"reply\":\"中医辨证考虑痰热咳嗽，已按真实中药饮片目录生成草案。\"}",
                prompt -> List.of(
                        new AssistantMessage.ToolCall("call-bundle-tcm-1", "function",
                                "getVisitClinicalBundle", "{}"),
                        new AssistantMessage.ToolCall("call-search-tcm-1", "function", "searchMedicines",
                                "{\"keyword\":\"痰热咳嗽\"}"),
                        new AssistantMessage.ToolCall("call-ddi-tcm-1", "function", "checkDrugInteractions",
                                "{}")));

        AiAgentResponse response = prescriptionAgentService.assist(doctor(3001L, 77L),
                new PrescriptionAssistRequest(8001L, null, "中医辨证，痰热咳嗽，需开具中药饮片处方", null),
                traceId);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> recommendedMedicines = (List<Map<String, Object>>) response.structuredData()
                .get("recommendedMedicines");
        assertThat(recommendedMedicines).hasSize(2);
        assertThat(recommendedMedicines).allSatisfy(medicine ->
                assertThat(String.valueOf(medicine.get("medicineCode"))).startsWith("MED-TCM-"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItems = (List<Map<String, Object>>) response.structuredData()
                .get("draftItems");
        assertThat(draftItems).isNotEmpty();
        assertThat(draftItems.get(0)).containsEntry("drugId", 1101L).containsEntry("drugName", "川贝母");
        assertThat(response.structuredData()).doesNotContainKey("draftUnavailableReason");
        assertThat(response.pendingAction()).isNotNull();
        assertThat(response.pendingAction().actionType()).isEqualTo(AiPendingActionType.SAVE_PRESCRIPTION);
    }

    // ------------------------------------------------------------- fixtures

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
                        "胸部 X 线正位片", "IMAGE", "双肺纹理增粗", "未见实变", LocalDateTime.of(2026, 12, 18, 9,
                        30))));
    }

    private void stubChat(Function<Prompt, String> content, Function<Prompt, List<AssistantMessage.ToolCall>> calls) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            List<AssistantMessage.ToolCall> toolCalls = calls.apply(prompt);
            if (!toolCalls.isEmpty()) {
                assertThat(prompt.getOptions()).isInstanceOf(ToolCallingChatOptions.class);
                ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
                assertThat(options.getToolContext()).containsKey(ToolExecutionContext.TOOL_CONTEXT_KEY);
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

    private void stubWriteRound(String traceId, String toolName, String content) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(options.getToolContext()).containsKey(ToolExecutionContext.TOOL_CONTEXT_KEY);
            List<ToolCallback> callbacks = options.getToolCallbacks();
            List<AssistantMessage.ToolCall> toolCalls = List.of(new AssistantMessage.ToolCall("call-write-1",
                    "function", toolName, "{}"));
            for (AssistantMessage.ToolCall call : toolCalls) {
                assertThat(callbacks).anySatisfy(callback ->
                        assertThat(callback.getToolDefinition().name()).isEqualTo(call.name()));
            }
            ToolExecutionResult executionResult = DefaultToolCallingManager.builder().build()
                    .executeToolCalls(prompt, new ChatResponse(List.of(new Generation(
                            AssistantMessage.builder().content("").toolCalls(toolCalls).build()))));
            assertThat(executionResult.conversationHistory()).isNotEmpty();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
        });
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

    private CurrentUserInfo admin(Long accountId, Long staffId) {
        return new CurrentUserInfo(accountId, "ADMIN", Set.of("ADMIN"), null, staffId, null, null, "default", 1L,
                1L);
    }

    private Map<String, Object> readMap(String json) {
        try {
            return objectMapper.readValue(json, MAP_TYPE);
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
