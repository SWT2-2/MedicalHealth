package com.neusoft.cloudclinic.ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.agent.AiAgentResponse.PendingActionView;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.ClinicalRuleService;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiMedicalRecordClient;
import com.neusoft.cloudclinic.ai.client.AiMedicalTechClient;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiClinicalRule;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordAssistRequest;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordConfirmRequest;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordContentRequest;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.ToolCallingTestAdapters;
import com.neusoft.cloudclinic.ai.repository.AiClinicalRuleRepository;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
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
 * Unit/service tests for T4-3: the genuine Spring AI tool-calling engine runs on top of a mocked
 * {@link ChatModel} whose answers contain real {@code tool_calls}; the clinical rule registry, the
 * pending action state machine and the interaction records run for real against an H2 schema; only
 * the downstream clients and the RAG query are mocked.
 */
@DataJpaTest
@Import({MedicalRecordAgentService.class, MedicalRecordEvidenceService.class, VisitClinicalBundleLoader.class, ClinicalRuleService.class,
        AiPendingActionService.class, AiAgentRecordSupport.class, AgentToolFactory.class,
        DegradedAgentToolOrchestrator.class, JacksonConfig.class, JpaAutoConfiguration.class,
        MedicalRecordAgentServiceTest.AiAdapterTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.datasource.url=jdbc:h2:mem:ai_medical_record_agent_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MedicalRecordAgentServiceTest {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    @Autowired
    private MedicalRecordAgentService medicalRecordAgentService;

    @Autowired
    private AiPendingActionRepository pendingActionRepository;

    @Autowired
    private AiInteractionRecordRepository recordRepository;

    @Autowired
    private PromptTemplateDefinitionRepository templateRepository;

    @Autowired
    private AiClinicalRuleRepository clinicalRuleRepository;

    @Autowired
    private ChatModel chatModel;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AiOutpatientClient outpatientClient;

    @MockitoBean
    private AiPrescriptionClient prescriptionClient;

    @MockitoBean
    private AiMedicalRecordClient medicalRecordClient;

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
        reset(chatModel);
        recordRepository.deleteAll();
        pendingActionRepository.deleteAll();
        templateRepository.deleteAll();
        clinicalRuleRepository.deleteAll();

        PromptTemplateDefinition template = new PromptTemplateDefinition();
        template.setScenario(AiScenario.MEDICAL_RECORD_ASSISTANT);
        template.setTemplateVersion("medical-record-assistant-v1");
        template.setTitle("AI 病例助手 Agent Prompt");
        template.setActive(true);
        template.setTemplateBody("你是门诊 AI 病例助手，可使用 resolveClinicalRule、getVisitClinicalBundle、"
                + "getVisitPrescriptions、previewArchiveReadiness 与 saveAndArchiveMedicalRecord 工具。");
        template.setOwner("seed");
        template.setVersionNote("phase3b-test");
        templateRepository.save(template);

        // Real seed rows copied from V9_2_0__ai_agent_tool_calling_foundation.sql.
        clinicalRuleRepository.save(clinicalRule("OUTPATIENT_FIRST_VISIT", "门诊初诊诊疗规则",
                "[\"chiefComplaint\",\"presentIllness\",\"pastHistory\",\"physicalExam\","
                        + "\"auxiliaryExamSummary\",\"treatmentSummary\",\"diagnosis\",\"treatmentAdvice\"]",
                "[\"采集主诉与现病史\",\"核对既往史与过敏史\",\"完成体格检查\",\"按适应证开立检查检验\","
                        + "\"形成初步诊断\",\"生成治疗方案与处方草案\",\"医生确认病历后归档\"]",
                "依据门诊初诊诊疗规则，完整采集主诉、现病史、既往史、体格检查及辅助检查依据。"));
        clinicalRuleRepository.save(clinicalRule("FOLLOW_UP_VISIT", "门诊复诊诊疗规则",
                "[\"chiefComplaint\",\"presentIllness\",\"pastHistory\",\"physicalExam\","
                        + "\"auxiliaryExamSummary\",\"diagnosis\",\"treatmentAdvice\"]",
                "[\"对比上次就诊记录\",\"评估症状与体征变化\",\"复核检查检验结果\","
                        + "\"评估原治疗方案疗效与不良反应\",\"调整诊断与治疗方案\",\"安排随访计划\"]",
                "依据门诊复诊诊疗规则，重点对比历次就诊资料与检查检验变化。"));
        clinicalRuleRepository.save(clinicalRule("CHRONIC_DISEASE_MANAGEMENT", "慢性病管理诊疗规则",
                "[\"chiefComplaint\",\"pastHistory\",\"physicalExam\",\"auxiliaryExamSummary\","
                        + "\"diagnosis\",\"treatmentAdvice\"]",
                "[\"评估慢病控制指标\",\"核对长期用药依从性\",\"筛查药物不良反应与相互作用\","
                        + "\"进行生活方式干预指导\",\"调整长期治疗方案\",\"制定随访与复查计划\"]",
                "依据慢性病管理诊疗规则，综合既往史、用药史与随访指标评估慢病控制情况。"));

        when(knowledgeApplicationService.query(eq(AiScenario.MEDICAL_RECORD_ASSISTANT), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.MEDICAL_RECORD_ASSISTANT, "门诊初诊 病历", true,
                        List.of(), List.of(new RagChunkHitResponse(41L, "CH-41", 51L, "DOC-51", "病历书写知识",
                        "门诊病历必须包含主诉、现病史、既往史、体格检查、辅助检查、诊断与处理意见", 95, "vidx-1")),
                        Map.of("provider", "local-deterministic-index")));
    }

    // ------------------------------------------------------------------ assist

    @Test
    void assistResolvesEachOfTheThreeClinicalRulesAndFillsAllEightFields() throws Exception {
        List<String> ruleCodes = List.of("OUTPATIENT_FIRST_VISIT", "FOLLOW_UP_VISIT",
                "CHRONIC_DISEASE_MANAGEMENT");
        for (String ruleCode : ruleCodes) {
            String traceId = "trace-emr-assist-" + ruleCode;
            stubVisitContext(traceId);
            stubChatRound("{\"reply\":\"已按诊疗规则生成病历草案。\",\"medicalRecordContent\":"
                            + "{\"chiefComplaint\":\"咳嗽伴喘息三天\",\"diagnosis\":\"急性支气管炎（J20.900）\"}}",
                    "OUTPATIENT_FIRST_VISIT"); // A model argument cannot override the selected rule.

            AiAgentResponse response = medicalRecordAgentService.assist(doctor(3001L, 77L),
                    new MedicalRecordAssistRequest(8001L, null, ruleCode, "重点核对用药"), traceId);

            assertThat(response.scenario()).isEqualTo(AiScenario.MEDICAL_RECORD_ASSISTANT);
            assertThat(response.stage()).isEqualTo(MedicalRecordAgentService.STAGE_MEDICAL_RECORD_ASSIST);
            assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
            assertThat(response.recordId()).isNotNull();
            assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                    .containsExactly("resolveClinicalRule", "getVisitClinicalBundle", "getVisitPrescriptions",
                            "previewArchiveReadiness");
            assertThat(response.toolCalls()).allSatisfy(trace -> assertThat(trace.success()).isTrue());

            Map<String, Object> structuredData = response.structuredData();
            assertThat(structuredData).containsKeys("fieldEvidence", "qualityIssues");
            assertThat(structuredData.get("workflowTrace").toString()).startsWith("[Step[step=MEDICATION")
                    .contains(switch (ruleCode) {
                        case "FOLLOW_UP_VISIT" -> "COMPARE_REPORTS";
                        case "CHRONIC_DISEASE_MANAGEMENT" -> "CONTROL";
                        default -> "HISTORY";
                    });
            @SuppressWarnings("unchecked")
            Map<String, Object> clinicalRule = (Map<String, Object>) structuredData.get("clinicalRule");
            assertThat(clinicalRule).containsEntry("ruleCode", ruleCode).containsEntry("version", "v1");
            @SuppressWarnings("unchecked")
            Map<String, Object> content = (Map<String, Object>) structuredData.get("medicalRecordContent");
            assertThat(content).containsOnlyKeys(MedicalRecordAgentService.CONTENT_FIELDS);
            assertThat(content).containsEntry("chiefComplaint", "咳嗽伴喘息三天")
                    .containsEntry("diagnosis", "急性支气管炎（J20.900）");
            // The untouched fields are grounded in the real aggregated data, never invented.
            assertThat(content.get("presentIllness")).isEqualTo("咳嗽三天，夜间加重，伴喘息");
            assertThat(content.get("pastHistory")).isEqualTo("高血压病史 6 年");
            assertThat(content.get("physicalExam")).isEqualTo("双肺可闻及哮鸣音");
            assertThat(text(content.get("auxiliaryExamSummary"))).contains("胸部 X 线正位片");
            assertThat(text(content.get("treatmentSummary"))).contains("奥美拉唑肠溶胶囊").doesNotContain("沙丁胺醇气雾剂");
            assertThat(text(content.get("treatmentAdvice"))).contains("奥美拉唑肠溶胶囊");
            @SuppressWarnings("unchecked")
            List<String> missingFields = (List<String>) structuredData.get("missingFields");
            assertThat(missingFields).isEmpty();
            @SuppressWarnings("unchecked")
            Map<String, Object> archivePreview = (Map<String, Object>) structuredData.get("archivePreview");
            assertThat(archivePreview).containsEntry("available", true).containsEntry("recordConfirmed", false);

            PendingActionView pendingAction = response.pendingAction();
            assertThat(pendingAction).isNotNull();
            assertThat(pendingAction.actionType()).isEqualTo(AiPendingActionType.SAVE_AND_ARCHIVE_RECORD);
            assertThat(pendingAction.payloadSummary()).contains(ruleCode, "ruleVersion=v1");

            AiPendingAction stored = pendingActionRepository.findByPendingActionId(pendingAction.pendingActionId())
                    .orElseThrow();
            assertThat(stored.getTargetPatientId()).isEqualTo(7001L);
            assertThat(stored.getTargetVisitCaseId()).isEqualTo(8001L);
            assertThat(stored.getNormalizedPayloadJson()).contains("\"clinicalRuleCode\":\"" + ruleCode + "\"",
                    "\"clinicalRuleVersion\":\"v1\"", "\"patientId\":7001", "\"doctorStaffId\":77");
            assertThat(stored.getNormalizedPayloadJson()).contains("chiefComplaint", "presentIllness",
                    "pastHistory", "physicalExam", "auxiliaryExamSummary", "treatmentSummary", "diagnosis",
                    "treatmentAdvice");

            AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
            assertThat(record.getScenario()).isEqualTo(AiScenario.MEDICAL_RECORD_ASSISTANT);
            assertThat(record.getPromptVersion()).isEqualTo("medical-record-assistant-v1");
            assertThat(record.getStatus()).isEqualTo(AiCallStatus.SUCCEEDED);
            Map<String, Object> metadata = readMap(record.getMetadataJson());
            assertThat(metadata).containsKeys("toolCalls", "pendingActionId", "clinicalRuleCode");
            assertThat(metadata.get("clinicalRuleCode")).isEqualTo(ruleCode);
            assertThat(metadata.get("clinicalRuleVersion")).isEqualTo("v1");
            assertThat(metadata.get("pendingActionId")).isEqualTo(pendingAction.pendingActionId());

            System.out.println("emr-assist normal-path: ruleCode=" + ruleCode
                    + ", recordId=" + response.recordId() + ", recordNo=" + record.getRecordNo()
                    + ", pendingActionId=" + pendingAction.pendingActionId()
                    + ", contentFields=" + content.size() + ", missingFields=0"
                    + ", toolCalls=" + response.toolCalls().stream().map(ToolCallTrace::toolName).toList());
        }
    }

    @Test
    void offlineDegradedAssistStillExecutesAllFourReadOnlyToolsAndProducesEightFieldDraft() {
        String traceId = "trace-emr-degraded-1";
        stubVisitContext(traceId);
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new RuntimeException("provider offline: connection refused"));

        AiAgentResponse response = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, null, null), traceId);

        assertThat(response.mode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(response.recordId()).isNotNull();
        assertThat(response.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("resolveClinicalRule", "getVisitClinicalBundle", "getVisitPrescriptions",
                        "previewArchiveReadiness");
        assertThat(response.toolCalls()).allSatisfy(trace -> assertThat(trace.success()).isTrue());
        Map<String, Object> structuredData = response.structuredData();
        @SuppressWarnings("unchecked")
        Map<String, Object> content = (Map<String, Object>) structuredData.get("medicalRecordContent");
        assertThat(content).containsOnlyKeys(MedicalRecordAgentService.CONTENT_FIELDS);
        assertThat(content).containsEntry("chiefComplaint", "咳嗽伴喘息三天");
        assertThat(structuredData).containsEntry("degraded", true);
        assertThat(response.pendingAction()).isNotNull();
        assertThat(response.pendingAction().actionType()).isEqualTo(AiPendingActionType.SAVE_AND_ARCHIVE_RECORD);
        @SuppressWarnings("unchecked")
        Map<String, Object> clinicalRule = (Map<String, Object>) structuredData.get("clinicalRule");
        assertThat(clinicalRule).containsEntry("ruleCode",
                MedicalRecordAgentService.DEFAULT_CLINICAL_RULE_CODE);

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(record.getMode()).isEqualTo(AiCallMode.DEGRADED);
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.DEGRADED);

        System.out.println("emr-assist degraded-path: recordId=" + response.recordId()
                + ", recordNo=" + record.getRecordNo()
                + ", pendingActionId=" + response.pendingAction().pendingActionId()
                + ", ruleCode=" + clinicalRule.get("ruleCode")
                + ", mode=" + response.mode()
                + ", toolCalls=" + response.toolCalls().stream().map(ToolCallTrace::toolName).toList());
    }

    // ----------------------------------------------------------------- confirm

    @Test
    void savedPendingArchiveChainsArchiveExistingRecordAndResumeArchivesWithDoctorAdjustment() {
        String assistTrace = "trace-emr-assist-confirm-1";
        stubVisitContext(assistTrace);
        stubChatRound("{\"reply\":\"病历草案已生成。\",\"medicalRecordContent\":{\"chiefComplaint\":"
                        + "\"咳嗽伴喘息三天\",\"diagnosis\":\"急性支气管炎（J20.900）\"}}",
                MedicalRecordAgentService.DEFAULT_CLINICAL_RULE_CODE);
        AiAgentResponse assist = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, null, "完成初诊病历书写"), assistTrace);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        String confirmTrace = "trace-emr-confirm-1";
        reset(chatModel);
        templateRepository.deleteAll();
        BusinessException invalid = catchBusinessException(() -> medicalRecordAgentService.confirm(doctor(3001L, 77L),
                new MedicalRecordConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null,
                        List.of("diagnosis")), "idem-emr-invalid", confirmTrace));
        assertThat(invalid.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(pendingActionRepository.findByPendingActionId(pending.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
        when(medicalRecordClient.saveAndArchive(any(), eq("agent:" + pending.pendingActionId() + ":emr"),
                eq(confirmTrace))).thenReturn(new AiMedicalRecordClient.SaveAndArchiveResult(
                MedicalRecordAgentService.STATUS_SAVED_PENDING_ARCHIVE, 8001L, 6001L, "MR2026122000000001",
                9101L, "ARCV2026122000000001",
                List.of(new AiMedicalRecordClient.ArchiveIssue("ERROR", "EXTERNAL_RESULT_UNCONFIRMED",
                        "检查检验未确认")),
                List.of(new AiMedicalRecordClient.ArchiveIssue("WARN", "NO_PRESCRIPTION",
                        "本次就诊暂无处方")), true, 0L));

        AiAgentResponse savedPendingArchive = medicalRecordAgentService.confirm(doctor(3001L, 77L),
                new MedicalRecordConfirmRequest(pending.pendingActionId(), pending.confirmationToken(),
                        new MedicalRecordContentRequest(null, null, null, "双肺呼吸音粗，可闻及少量哮鸣音",
                                null, null, null, null), List.of("treatmentSummary")),
                "idem-emr-1", confirmTrace);

        assertThat(savedPendingArchive.stage())
                .isEqualTo(MedicalRecordAgentService.STAGE_MEDICAL_RECORD_SAVED_PENDING_ARCHIVE);
        assertThat(savedPendingArchive.structuredData()).containsEntry("status",
                MedicalRecordAgentService.STATUS_SAVED_PENDING_ARCHIVE)
                .containsEntry("recordId", 6001L)
                .containsEntry("recordNo", "MR2026122000000001");
        assertThat(savedPendingArchive.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("saveAndArchiveMedicalRecord");
        // The doctor adjustment really reached the downstream write.
        ArgumentCaptor<AiMedicalRecordClient.AiSaveAndArchiveRequest> firstSaveCaptor =
                ArgumentCaptor.forClass(AiMedicalRecordClient.AiSaveAndArchiveRequest.class);
        verify(medicalRecordClient).saveAndArchive(firstSaveCaptor.capture(),
                eq("agent:" + pending.pendingActionId() + ":emr"), eq(confirmTrace));
        assertThat(firstSaveCaptor.getValue().visitCaseId()).isEqualTo(8001L);
        assertThat(firstSaveCaptor.getValue().operation()).isEqualTo("CREATE_AND_ARCHIVE");
        assertThat(firstSaveCaptor.getValue().content().treatmentSummary()).isNull();
        assertThat(savedPendingArchive.mode()).isEqualTo(AiCallMode.DIRECT_TOOL);
        assertThat(firstSaveCaptor.getValue().content().physicalExam())
                .isEqualTo("双肺呼吸音粗，可闻及少量哮鸣音");
        assertThat(firstSaveCaptor.getValue().content().chiefComplaint()).isEqualTo("咳嗽伴喘息三天");
        assertThat(firstSaveCaptor.getValue().content().diagnosis()).isEqualTo("急性支气管炎（J20.900）");
        assertThat(firstSaveCaptor.getValue().actor().role()).isEqualTo("DOCTOR");
        assertThat(firstSaveCaptor.getValue().actor().targetPatientId()).isEqualTo(7001L);

        PendingActionView archivePendingAction = savedPendingArchive.pendingAction();
        assertThat(archivePendingAction).isNotNull();
        assertThat(archivePendingAction.actionType()).isEqualTo(AiPendingActionType.ARCHIVE_EXISTING_RECORD);
        assertThat(savedPendingArchive.structuredData()).containsEntry("followUpPendingActionId",
                archivePendingAction.pendingActionId());
        AiPendingAction original = pendingActionRepository.findByPendingActionId(pending.pendingActionId())
                .orElseThrow();
        assertThat(original.getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        assertThat(original.getResultJson()).contains("SAVED_PENDING_ARCHIVE", "6001",
                "MR2026122000000001", archivePendingAction.pendingActionId());
        AiPendingAction archiveRow = pendingActionRepository
                .findByPendingActionId(archivePendingAction.pendingActionId()).orElseThrow();
        assertThat(archiveRow.getParentPendingActionId()).isEqualTo(pending.pendingActionId());
        assertThat(archiveRow.getActionType()).isEqualTo(AiPendingActionType.ARCHIVE_EXISTING_RECORD);
        assertThat(archiveRow.getNormalizedPayloadJson()).contains("\"recordId\":6001",
                "\"recordNo\":\"MR2026122000000001\"", "\"clinicalRuleCode\":\"OUTPATIENT_FIRST_VISIT\"");
        // The pending action result_json and the AI audit result_json are written with the same
        // reply and follow-up pending fields that the HTTP response exposes.
        assertThat(readMap(original.getResultJson())).containsEntry("reply", savedPendingArchive.reply())
                .containsEntry("pendingActionId", archivePendingAction.pendingActionId())
                .containsEntry("pendingActionType", AiPendingActionType.ARCHIVE_EXISTING_RECORD.name())
                .containsEntry("pendingActionExpiresAt", archivePendingAction.expiresAt().toString());
        AiInteractionRecord savedAudit = recordRepository.findById(savedPendingArchive.recordId()).orElseThrow();
        assertThat(readMap(savedAudit.getResultJson())).containsEntry("reply", savedPendingArchive.reply())
                .containsEntry("pendingActionId", archivePendingAction.pendingActionId())
                .containsEntry("pendingActionType", AiPendingActionType.ARCHIVE_EXISTING_RECORD.name())
                .containsEntry("pendingActionExpiresAt", archivePendingAction.expiresAt().toString());

        // The blocking fact is cleared downstream: resuming archives the existing record.
        String resumeTrace = "trace-emr-resume-1";
        when(medicalRecordClient.saveAndArchive(any(), eq("agent:" + archivePendingAction.pendingActionId()
                + ":emr"), eq(resumeTrace))).thenReturn(new AiMedicalRecordClient.SaveAndArchiveResult(
                MedicalRecordAgentService.STATUS_ARCHIVED, 8001L, 6001L, "MR2026122000000001", 9101L,
                "ARCV2026122000000001", List.of(), List.of(), false, 1L));

        AiAgentResponse archived = medicalRecordAgentService.confirm(doctor(3001L, 77L),
                new MedicalRecordConfirmRequest(archivePendingAction.pendingActionId(),
                        archivePendingAction.confirmationToken(), null),
                "idem-emr-2", resumeTrace);

        assertThat(archived.stage()).isEqualTo(MedicalRecordAgentService.STAGE_MEDICAL_RECORD_ARCHIVED);
        assertThat(archived.pendingAction()).isNull();
        assertThat(archived.structuredData()).containsEntry("status", MedicalRecordAgentService.STATUS_ARCHIVED)
                .containsEntry("archiveId", 9101L)
                .containsEntry("archiveNo", "ARCV2026122000000001")
                .containsEntry("recordId", 6001L);
        assertThat(archived.toolCalls()).extracting(ToolCallTrace::toolName)
                .containsExactly("saveAndArchiveMedicalRecord");
        verify(medicalRecordClient, times(2)).saveAndArchive(any(), anyString(), anyString());
        assertThat(pendingActionRepository.findByPendingActionId(archivePendingAction.pendingActionId())
                .orElseThrow().getStatus()).isEqualTo(AiPendingActionStatus.CONSUMED);
        AiInteractionRecord archivedAudit = recordRepository.findById(archived.recordId()).orElseThrow();
        assertThat(readMap(archivedAudit.getResultJson())).containsEntry("reply", archived.reply());

        // No new record was saved: the downstream received exactly the same visit case twice with
        // two independent derived idempotency keys, and reused the stored record both times.
        ArgumentCaptor<AiMedicalRecordClient.AiSaveAndArchiveRequest> secondSaveCaptor =
                ArgumentCaptor.forClass(AiMedicalRecordClient.AiSaveAndArchiveRequest.class);
        verify(medicalRecordClient, times(2)).saveAndArchive(secondSaveCaptor.capture(), anyString(),
                anyString());
        var resumed = secondSaveCaptor.getAllValues().get(1);
        assertThat(resumed.operation()).isEqualTo("ARCHIVE_EXISTING");
        assertThat(resumed.content()).isNull();
        assertThat(resumed.expectedRecordId()).isEqualTo(6001L);
        assertThat(resumed.expectedVersion()).isZero();
        assertThat(archived.mode()).isEqualTo(AiCallMode.DIRECT_TOOL);
        verifyNoInteractions(chatModel);

        System.out.println("emr-confirm chained-path: assistRecordId=" + assist.recordId()
                + ", savedRecordId=" + savedPendingArchive.recordId()
                + ", recordIdDownstream=6001, recordNo=MR2026122000000001"
                + ", archiveId=9101, archiveNo=ARCV2026122000000001"
                + ", originalPendingActionId=" + pending.pendingActionId() + " -> CONSUMED"
                + ", archivePendingActionId=" + archivePendingAction.pendingActionId() + " -> CONSUMED"
                + ", archivedRecordId=" + archived.recordId()
                + ", derivedKey1=agent:" + pending.pendingActionId() + ":emr"
                + ", derivedKey2=agent:" + archivePendingAction.pendingActionId() + ":emr"
                + ", saveAndArchiveInvocations=2");
    }

    // ------------------------------------------------------------- anomalies

    @Test
    void crossDoctorTamperedTokenAndMissingIdempotencyAreRejected() {
        String assistTrace = "trace-emr-assist-anomaly-1";
        stubVisitContext(assistTrace);
        stubChatRound("{\"reply\":\"病历草案已生成。\",\"medicalRecordContent\":{\"chiefComplaint\":"
                        + "\"咳嗽伴喘息三天\"}}",
                MedicalRecordAgentService.DEFAULT_CLINICAL_RULE_CODE);
        AiAgentResponse assist = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, null, "完成初诊病历书写"), assistTrace);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        BusinessException crossAccount = catchBusinessException(() -> medicalRecordAgentService.confirm(
                doctor(9999L, 77L),
                new MedicalRecordConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null),
                "idem-emr-cross-1", "trace-emr-cross-1"));
        assertThat(crossAccount.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(crossAccount.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(crossAccount.getDetailMessage()).isEqualTo("pending action was issued to another account");
        System.out.println("emr-confirm cross-account anomaly: httpStatus="
                + crossAccount.getErrorCode().httpStatus().value() + ", code="
                + crossAccount.getErrorCode().name() + ", message=" + crossAccount.getDetailMessage());

        BusinessException tampered = catchBusinessException(() -> medicalRecordAgentService.confirm(
                doctor(3001L, 77L),
                new MedicalRecordConfirmRequest(pending.pendingActionId(), "tampered-confirmation-token", null),
                "idem-emr-tamper-1", "trace-emr-tamper-1"));
        assertThat(tampered.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(tampered.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(tampered.getDetailMessage()).isEqualTo("confirmationToken mismatch");
        System.out.println("emr-confirm tampered-token anomaly: httpStatus="
                + tampered.getErrorCode().httpStatus().value() + ", code=" + tampered.getErrorCode().name()
                + ", message=" + tampered.getDetailMessage());

        BusinessException missingKey = catchBusinessException(() -> medicalRecordAgentService.confirm(
                doctor(3001L, 77L),
                new MedicalRecordConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null),
                "  ", "trace-emr-missing-key-1"));
        assertThat(missingKey.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(missingKey.getErrorCode().httpStatus().value()).isEqualTo(400);
        assertThat(missingKey.getDetailMessage()).isEqualTo("Idempotency-Key is required");
        System.out.println("emr-confirm missing-idempotency anomaly: httpStatus="
                + missingKey.getErrorCode().httpStatus().value() + ", code="
                + missingKey.getErrorCode().name() + ", message=" + missingKey.getDetailMessage());

        BusinessException crossDoctorAssist = catchBusinessException(() -> medicalRecordAgentService.assist(
                doctor(3002L, 78L), new MedicalRecordAssistRequest(8001L, null, null, "越权尝试"),
                "trace-emr-cross-doctor-1"));
        assertThat(crossDoctorAssist.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(crossDoctorAssist.getErrorCode().httpStatus().value()).isEqualTo(403);
        assertThat(crossDoctorAssist.getDetailMessage())
                .isEqualTo("doctor can only use the AI medical record assistant for their own visit case");
        System.out.println("emr-assist cross-doctor anomaly: httpStatus="
                + crossDoctorAssist.getErrorCode().httpStatus().value() + ", code="
                + crossDoctorAssist.getErrorCode().name() + ", message="
                + crossDoctorAssist.getDetailMessage());

        assertThat(pendingActionRepository.findByPendingActionId(pending.pendingActionId()).orElseThrow()
                .getStatus()).isEqualTo(AiPendingActionStatus.PENDING);
    }

    @Test
    void oversizedClinicalTextKeepsFullHttpResponseButBoundsPersistedAssistResult() throws Exception {
        String traceId = "trace-emr-oversize-assist";
        stubVisitContext(traceId);
        String huge = "咳".repeat(5000);
        when(outpatientClient.getVisitClinicalBundle(eq(8001L), any(), anyString()))
                .thenReturn(new AiOutpatientClient.ClinicalBundle(8001L, 7001L, "张明", 77L, 2L, "IN_CONSULTATION",
                        new AiOutpatientClient.InitialConsultation(huge, huge, huge),
                        List.of(new AiOutpatientClient.Diagnosis("J20.900", "急性支气管炎", true)),
                        List.of(new AiOutpatientClient.MedicalOrder("TREATMENT", "换药", 1, "保持干燥"))));
        when(patientClient.getPatientSummary(eq(7001L), any(), anyString()))
                .thenReturn(new AiPatientClient.PatientSummary(7001L, "P2026122000000001", "张明", "13800008000",
                        "青霉素过敏", huge));
        when(medicalTechClient.getVisitFinalResults(eq(8001L), any(), anyString()))
                .thenReturn(List.of(new AiMedicalTechClient.VisitFinalResult(9001L, "MT2026122000000001",
                        "胸部 X 线正位片", "IMAGE", huge, huge, LocalDateTime.of(2026, 12, 18, 9, 30))));
        when(prescriptionClient.getPrescriptionsByVisit(eq(8001L), any(), anyString()))
                .thenReturn(manyPrescriptions(80, 10, 60));
        stubChatRound("{\"reply\":\"已按规则生成病历草案。\"}", MedicalRecordAgentService.DEFAULT_CLINICAL_RULE_CODE);

        AiAgentResponse response = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, null, "重点核对本次用药"), traceId);

        Map<String, Object> structuredData = response.structuredData();
        assertThat(structuredData).containsKeys("archivePreview", "fieldEvidence", "workflowTrace",
                "qualityIssues", "medicalRecordContent", "pendingActionId", "pendingActionType");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> prescriptions = (List<Map<String, Object>>) structuredData.get("prescriptions");
        assertThat(prescriptions).hasSize(80);
        assertThat((List<?>) prescriptions.get(0).get("items")).hasSize(10);
        @SuppressWarnings("unchecked")
        Map<String, Object> content = (Map<String, Object>) structuredData.get("medicalRecordContent");
        assertThat(((String) content.get("chiefComplaint")).length()).isEqualTo(2000);
        assertThat(bytes((String) content.get("chiefComplaint"))).isLessThanOrEqualTo(6000);
        assertThat(((String) content.get("treatmentAdvice")).length()).isEqualTo(1500);
        assertThat(bytes((String) content.get("treatmentAdvice"))).isLessThanOrEqualTo(4500);
        @SuppressWarnings("unchecked")
        List<MedicalRecordEvidenceService.Issue> issues =
                (List<MedicalRecordEvidenceService.Issue>) structuredData.get("qualityIssues");
        assertThat(issues).extracting(MedicalRecordEvidenceService.Issue::code).contains("TOO_LONG");
        assertThat(objectMapper.writeValueAsString(structuredData).getBytes(StandardCharsets.UTF_8).length)
                .isGreaterThan(60_000);

        AiInteractionRecord record = recordRepository.findById(response.recordId()).orElseThrow();
        assertThat(bytes(record.getResultJson())).isLessThan(60_000);
        Map<String, Object> persisted = readMap(record.getResultJson());
        assertThat(persisted).containsKeys("visitCaseId", "clinicalRule", "medicalRecordContent", "missingFields",
                "archivePreview", "workflowTrace", "fieldEvidence", "qualityIssues", "pendingActionId",
                "pendingActionType");
        @SuppressWarnings("unchecked")
        Map<String, Object> persistedContent = (Map<String, Object>) persisted.get("medicalRecordContent");
        assertThat(persistedContent.get("chiefComplaint")).isEqualTo(content.get("chiefComplaint"));
        assertThat(response.pendingAction()).isNotNull();
    }

    @Test
    void pendingActionPayloadIsValidJsonWithinSixtyKilobytesAndMatchesPayloadSha256() throws Exception {
        String traceId = "trace-emr-payload-hash";
        stubVisitContext(traceId);
        stubChatRound("{\"reply\":\"病历草案已生成。\",\"medicalRecordContent\":{\"chiefComplaint\":\"咳嗽伴喘息三天\"}}",
                MedicalRecordAgentService.DEFAULT_CLINICAL_RULE_CODE);

        AiAgentResponse response = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, null, "重点核对本次用药"), traceId);

        PendingActionView pending = response.pendingAction();
        assertThat(pending).isNotNull();
        AiPendingAction stored = pendingActionRepository.findByPendingActionId(pending.pendingActionId())
                .orElseThrow();
        String normalizedJson = stored.getNormalizedPayloadJson();
        assertThat(bytes(normalizedJson)).isLessThan(60_000);
        assertThat(objectMapper.readValue(normalizedJson, MAP_TYPE)).containsKeys("visitCaseId", "patientId",
                "doctorStaffId", "clinicalRuleCode", "content");
        assertThat(sha256Hex(normalizedJson)).isEqualTo(stored.getPayloadSha256());
    }

    @Test
    void maxLengthFieldsKeepConfirmResultJsonWithinSixtyKilobytesForPendingActionAndAudit() throws Exception {
        String traceId = "trace-emr-confirm-oversize";
        stubVisitContext(traceId);
        when(outpatientClient.getVisitClinicalBundle(eq(8001L), any(), anyString()))
                .thenReturn(new AiOutpatientClient.ClinicalBundle(8001L, 7001L, "张明", 77L, 2L, "IN_CONSULTATION",
                        new AiOutpatientClient.InitialConsultation("咳".repeat(2200), "诉".repeat(1700),
                                "查".repeat(1700)),
                        List.of(new AiOutpatientClient.Diagnosis("J20.900", "诊".repeat(700), true)),
                        List.of(new AiOutpatientClient.MedicalOrder("TREATMENT", "嘱".repeat(1700), 1,
                                "医".repeat(1700)))));
        when(patientClient.getPatientSummary(eq(7001L), any(), anyString()))
                .thenReturn(new AiPatientClient.PatientSummary(7001L, "P2026122000000001", "张明", "13800008000",
                        "青霉素过敏", "史".repeat(1700)));
        when(medicalTechClient.getVisitFinalResults(eq(8001L), any(), anyString()))
                .thenReturn(List.of(new AiMedicalTechClient.VisitFinalResult(9001L, "MT2026122000000001",
                        "胸部 X 线正位片", "IMAGE", "报".repeat(1700), null,
                        LocalDateTime.of(2026, 12, 18, 9, 30))));
        when(prescriptionClient.getPrescriptionsByVisit(eq(8001L), any(), anyString())).thenReturn(List.of());
        stubChatRound("{\"reply\":\"已生成病历草案。\"}", MedicalRecordAgentService.DEFAULT_CLINICAL_RULE_CODE);

        AiAgentResponse assist = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, null, "重点核对本次用药"), traceId);
        @SuppressWarnings("unchecked")
        Map<String, Object> content = (Map<String, Object>) assist.structuredData().get("medicalRecordContent");
        assertThat(((String) content.get("chiefComplaint")).length()).isEqualTo(2000);
        assertThat(((String) content.get("presentIllness")).length()).isEqualTo(1500);
        assertThat(((String) content.get("diagnosis")).length()).isEqualTo(512);
        PendingActionView pending = assist.pendingAction();
        assertThat(pending).isNotNull();

        List<AiMedicalRecordClient.ArchiveIssue> warnings = new ArrayList<>();
        for (int index = 0; index < 15; index++) {
            warnings.add(new AiMedicalRecordClient.ArchiveIssue("WARN", "W" + index, "警".repeat(1000)));
        }
        when(medicalRecordClient.saveAndArchive(any(), anyString(), anyString()))
                .thenReturn(new AiMedicalRecordClient.SaveAndArchiveResult(
                        MedicalRecordAgentService.STATUS_SAVED_PENDING_ARCHIVE, 8001L, 6001L,
                        "MR2026122000000001", 9101L, "ARCV2026122000000001", List.of(), warnings, true, 0L));

        AiAgentResponse confirmed = medicalRecordAgentService.confirm(doctor(3001L, 77L),
                new MedicalRecordConfirmRequest(pending.pendingActionId(), pending.confirmationToken(), null),
                "idem-emr-oversize-1", "trace-emr-confirm-oversize-2");

        assertThat(confirmed.stage())
                .isEqualTo(MedicalRecordAgentService.STAGE_MEDICAL_RECORD_SAVED_PENDING_ARCHIVE);
        assertThat(confirmed.pendingAction()).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> responseContent = (Map<String, Object>) confirmed.structuredData().get("content");
        assertThat(((String) responseContent.get("chiefComplaint")).length()).isEqualTo(2000);
        assertThat(((String) responseContent.get("presentIllness")).length()).isEqualTo(1500);
        assertThat(confirmed.structuredData()).containsEntry("reply", confirmed.reply());

        AiPendingAction original = pendingActionRepository.findByPendingActionId(pending.pendingActionId())
                .orElseThrow();
        assertThat(bytes(original.getResultJson())).isLessThan(60_000);
        Map<String, Object> persisted = readMap(original.getResultJson());
        assertThat(persisted).containsKeys("visitCaseId", "status", "archived", "recordId", "recordNo",
                "recordVersion", "archiveId", "archiveNo", "savedNow", "blocking", "warnings", "content", "reply",
                "pendingActionId", "pendingActionType", "pendingActionExpiresAt");
        assertThat(persisted.get("pendingActionId")).isEqualTo(confirmed.pendingAction().pendingActionId());
        assertThat(persisted.get("reply")).isEqualTo(confirmed.reply());

        AiInteractionRecord audit = recordRepository.findById(confirmed.recordId()).orElseThrow();
        assertThat(bytes(audit.getResultJson())).isLessThan(60_000);
        Map<String, Object> auditResult = readMap(audit.getResultJson());
        assertThat(auditResult).containsKeys("visitCaseId", "status", "archived", "recordId", "recordNo",
                "recordVersion", "archiveId", "archiveNo", "savedNow", "blocking", "warnings", "content", "reply",
                "pendingActionId", "pendingActionType", "pendingActionExpiresAt");
        assertThat(auditResult.get("pendingActionId")).isEqualTo(persisted.get("pendingActionId"));
        assertThat(auditResult.get("reply")).isEqualTo(confirmed.reply());
    }

    @Test
    void archivedVisitWithConflictingIntentSkipsRuleReviewAndReturnsReadOnlyArchive() {
        String traceId = "trace-emr-archived-conflict";
        stubVisitContext(traceId);
        when(medicalRecordClient.previewArchiveReadiness(eq(8001L), any(), anyString()))
                .thenReturn(new AiMedicalRecordClient.ArchiveReadinessPreview(8001L, true, 6001L,
                        "MR2026122000000001", "CONFIRMED", "ARCHIVED", 9101L, "ARCV2026122000000001",
                        List.of(), List.of(), 1L));
        stubChatRound("{\"reply\":\"病案已归档。\"}", MedicalRecordAgentService.DEFAULT_CLINICAL_RULE_CODE);

        AiAgentResponse response = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, "OUTPATIENT_FIRST_VISIT", "按复诊整理"), traceId);

        assertThat(response.stage()).isEqualTo(MedicalRecordAgentService.STAGE_MEDICAL_RECORD_ASSIST);
        assertThat(response.pendingAction()).isNull();
        assertThat(response.structuredData()).containsKeys("medicalRecordContent", "fieldEvidence",
                "workflowTrace", "archivePreview", "qualityIssues");
        @SuppressWarnings("unchecked")
        Map<String, Object> preview = (Map<String, Object>) response.structuredData().get("archivePreview");
        assertThat(preview).containsEntry("archiveStatus", "ARCHIVED");
        assertThat(pendingActionRepository.count()).isZero();
    }

    // ------------------------------------------------------------- fixtures

    private void stubVisitContext(String traceId) {
        when(outpatientClient.getVisitCase(eq(8001L), anyString())).thenReturn(new AiOutpatientClient.VisitCase(
                8001L, "VC2026122000000001", 4001L, 7001L, "张明", 2L, "呼吸内科", 30L, 77L, "李医生",
                LocalDate.of(2026, 12, 18), 5001L, "IN_CONSULTATION", 0L));
        when(outpatientClient.getVisitClinicalBundle(eq(8001L), any(), anyString()))
                .thenReturn(new AiOutpatientClient.ClinicalBundle(8001L, 7001L, "张明", 77L, 2L, "IN_CONSULTATION",
                        new AiOutpatientClient.InitialConsultation("咳嗽伴喘息三天", "咳嗽三天，夜间加重，伴喘息",
                                "双肺可闻及哮鸣音"),
                        List.of(new AiOutpatientClient.Diagnosis("J20.900", "急性支气管炎", true)),
                        List.of(new AiOutpatientClient.MedicalOrder("DRUG", "沙丁胺醇气雾剂", 1, "按需吸入"))));
        when(patientClient.getPatientSummary(eq(7001L), any(), anyString()))
                .thenReturn(new AiPatientClient.PatientSummary(7001L, "P2026122000000001", "张明", "13800008000",
                        "青霉素过敏", "高血压病史 6 年"));
        when(medicalTechClient.getVisitFinalResults(eq(8001L), any(), anyString()))
                .thenReturn(List.of(new AiMedicalTechClient.VisitFinalResult(9001L, "MT2026122000000001",
                        "胸部 X 线正位片", "IMAGE", "双肺纹理增粗", "未见实变", LocalDateTime.of(2026, 12, 18, 9,
                        30))));
        when(prescriptionClient.getPrescriptionsByVisit(eq(8001L), any(), anyString()))
                .thenReturn(List.of(new AiPrescriptionClient.PrescriptionView(5001L, "RX2026122000000001",
                        "CONFIRMED", 6001L, 8001L, 4001L, 7001L, 77L, 2L, "急性支气管炎（J20.900）", null,
                        new BigDecimal("36.00"), 7001L, null, null, 5001L, 0L,
                        List.of(new AiPrescriptionClient.PrescriptionLine(1L, 31L, "奥美拉唑肠溶胶囊", "20mg",
                                "口服", "每日一次", 7, 1, new BigDecimal("18.00"), new BigDecimal("18.00"),
                                null)), null)));
        when(medicalRecordClient.previewArchiveReadiness(eq(8001L), any(), anyString()))
                .thenReturn(new AiMedicalRecordClient.ArchiveReadinessPreview(8001L, false, null, null, null,
                        "NOT_ARCHIVED", null, null,
                        List.of(new AiMedicalRecordClient.ArchiveIssue("ERROR", "RECORD_NOT_CONFIRMED",
                                "病历尚未医生确认")), List.of(), null));
    }

    private void stubChatRound(String content, String toolArgumentRuleCode) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            assertThat(prompt.getOptions()).isInstanceOf(ToolCallingChatOptions.class);
            ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(options.getToolContext()).containsKey(ToolExecutionContext.TOOL_CONTEXT_KEY);
            List<ToolCallback> callbacks = options.getToolCallbacks();
            assertThat(callbacks).hasSize(4);
            List<AssistantMessage.ToolCall> toolCalls = List.of(
                    new AssistantMessage.ToolCall("call-rule-1", "function", "resolveClinicalRule",
                            "{\"ruleCode\":\"" + toolArgumentRuleCode + "\"}"),
                    new AssistantMessage.ToolCall("call-bundle-1", "function", "getVisitClinicalBundle", "{}"),
                    new AssistantMessage.ToolCall("call-rx-1", "function", "getVisitPrescriptions", "{}"),
                    new AssistantMessage.ToolCall("call-preview-1", "function", "previewArchiveReadiness", "{}"));
            AssistantMessage assistantMessage = AssistantMessage.builder().content("").toolCalls(toolCalls)
                    .build();
            ToolExecutionResult executionResult = DefaultToolCallingManager.builder().build()
                    .executeToolCalls(prompt, new ChatResponse(List.of(new Generation(assistantMessage))));
            assertThat(executionResult.conversationHistory()).isNotEmpty();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
        });
    }

    @Test
    void conflictingIntentRequiresReviewBeforeGeneratingAnyPendingAction() {
        stubVisitContext("review");
        var response = medicalRecordAgentService.assist(doctor(3001L, 77L),
                new MedicalRecordAssistRequest(8001L, null, "OUTPATIENT_FIRST_VISIT", "按复诊整理"), "review");
        assertThat(response.stage()).isEqualTo("MEDICAL_RECORD_RULE_REVIEW");
        assertThat(response.structuredData()).containsEntry("suggestedRuleCode", "FOLLOW_UP_VISIT");
        assertThat(pendingActionRepository.count()).isZero();
        verifyNoInteractions(chatModel);
    }

    private AiClinicalRule clinicalRule(String ruleCode, String name, String requiredFields, String workflowSteps,
            String promptFragment) {
        AiClinicalRule rule = new AiClinicalRule();
        rule.setRuleCode(ruleCode);
        rule.setVersion("v1");
        rule.setName(name);
        rule.setRequiredFieldsJson(requiredFields);
        rule.setWorkflowStepsJson(workflowSteps);
        rule.setPromptFragment(promptFragment);
        rule.setEnabled(true);
        return rule;
    }

    private List<AiPrescriptionClient.PrescriptionView> manyPrescriptions(int count, int linesPerPrescription,
            int nameLength) {
        List<AiPrescriptionClient.PrescriptionView> prescriptions = new ArrayList<>();
        for (int index = 1; index <= count; index++) {
            List<AiPrescriptionClient.PrescriptionLine> lines = new ArrayList<>();
            for (int line = 1; line <= linesPerPrescription; line++) {
                lines.add(new AiPrescriptionClient.PrescriptionLine((long) line, (long) line,
                        "药".repeat(nameLength), "20mg", "口服", "每日一次", 7, 1,
                        new BigDecimal("18.00"), new BigDecimal("18.00"), null));
            }
            prescriptions.add(new AiPrescriptionClient.PrescriptionView(5000L + index, "RX" + index, "CONFIRMED",
                    6001L, 8001L, 4001L, 7001L, 77L, 2L, "急性支气管炎", null, new BigDecimal("36.00"),
                    7001L, null, null, 5000L + index, 0L, lines, null));
        }
        return prescriptions;
    }

    private int bytes(String value) {
        return value == null ? 0 : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private String text(Object value) {
        return value == null ? "" : value.toString();
    }

    private CurrentUserInfo doctor(Long accountId, Long staffId) {
        return new CurrentUserInfo(accountId, "DOCTOR", Set.of("DOCTOR"), null, staffId, 2L, 30L, "default", 1L,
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
