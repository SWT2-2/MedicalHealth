package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.TcmCatalogMappingRegistry;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamFragmentRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamSessionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateVersionRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 2 acceptance test for ordinary prescription review enrichment through the genuine
 * {@link AiApplicationService} entry point.
 *
 * <p>Only the persistence repositories, the model adapter, the patient client and the RAG sidecar
 * are mocked; the real {@link PrescriptionReviewEnricher}, {@link DrugSafetyRuleService} and
 * {@link TcmCatalogMappingRegistry} run inside {@code invokeInternal} / {@code doInvoke}.</p>
 */
class PrescriptionReviewEnricherTest {

    private final AiInteractionRecordRepository recordRepository = mock(AiInteractionRecordRepository.class);
    private final PromptTemplateDefinitionRepository templateRepository =
            mock(PromptTemplateDefinitionRepository.class);
    private final PromptTemplateVersionRepository templateVersionRepository =
            mock(PromptTemplateVersionRepository.class);
    private final AiStreamSessionRepository streamSessionRepository = mock(AiStreamSessionRepository.class);
    private final AiStreamFragmentRepository streamFragmentRepository = mock(AiStreamFragmentRepository.class);
    private final KnowledgeApplicationService knowledgeApplicationService =
            mock(KnowledgeApplicationService.class);
    private final AiModelAdapter aiModelAdapter = mock(AiModelAdapter.class);
    private final AiOutboxEventPublisher outboxEventPublisher = mock(AiOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final AiPatientClient patientClient = mock(AiPatientClient.class);
    private final RagSidecarClient ragSidecarClient = mock(RagSidecarClient.class);
    private final AiDrugSafetyRuleRepository drugSafetyRuleRepository = mock(AiDrugSafetyRuleRepository.class);
    private final TcmCatalogMappingRegistry mappingRegistry =
            new TcmCatalogMappingRegistry(new ObjectMapper());
    private final DrugSafetyRuleService drugSafetyRuleService =
            new DrugSafetyRuleService(drugSafetyRuleRepository);
    private final PrescriptionReviewEnricher enricher = new PrescriptionReviewEnricher(patientClient,
            drugSafetyRuleService, ragSidecarClient, mappingRegistry);
    private final AiApplicationService service = new AiApplicationService(
            recordRepository,
            templateRepository,
            templateVersionRepository,
            streamSessionRepository,
            streamFragmentRepository,
            knowledgeApplicationService,
            aiModelAdapter,
            outboxEventPublisher,
            idempotencyService,
            new ObjectMapper(),
            mock(TransactionTemplate.class),
            notificationPublishClient,
            enricher);

    @BeforeEach
    void setUp() {
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(),
                eq(AiSceneResponse.class), ArgumentMatchers.<Supplier<AiSceneResponse>>any()))
                .thenAnswer(invocation -> invocation.<Supplier<AiSceneResponse>>getArgument(5).get());
        when(recordRepository.save(any(AiInteractionRecord.class))).thenAnswer(invocation -> {
            AiInteractionRecord record = invocation.getArgument(0);
            ReflectionTestUtils.setField(record, "id", 9001L);
            return record;
        });
        when(templateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(any())).thenAnswer(invocation -> {
            AiScenario scenario = invocation.getArgument(0);
            PromptTemplateDefinition template = new PromptTemplateDefinition();
            template.setScenario(scenario);
            template.setTemplateVersion(scenario.name().toLowerCase() + "-v1");
            template.setTemplateBody("prompt body for " + scenario.name());
            template.setActive(true);
            return Optional.of(template);
        });
        when(knowledgeApplicationService.query(any(), anyString(), eq(3))).thenAnswer(invocation -> {
            AiScenario scenario = invocation.getArgument(0);
            if (scenario == AiScenario.DIAGNOSTIC_ASSIST) {
                return diagnosticRag();
            }
            return new RagQueryResponse(scenario, "处方审核", false, List.of(), List.of(), Map.of());
        });
        when(aiModelAdapter.generate(any(AiModelRequest.class))).thenAnswer(invocation -> {
            AiModelRequest request = invocation.getArgument(0);
            Map<String, Object> result = new LinkedHashMap<>();
            if (request.scenario() == AiScenario.DIAGNOSTIC_ASSIST) {
                result.put("diagnosisName", "急性上呼吸道感染");
                result.put("riskLevel", "LOW");
            } else {
                result.put("riskLevel", "LOW");
                result.put("medicationSuggestions", "AI 建议按说明书使用");
                result.put("interactionWarnings", "未发现明确药物相互作用风险。");
            }
            return new AiModelResult(result, List.of(), Map.of(), AiCallMode.SPRING_AI,
                    AiCallStatus.COMPLETED);
        });
        when(drugSafetyRuleRepository.findByEnabledTrueOrderByRuleCodeAsc()).thenReturn(List.of(
                rule("TCM-DDI-001", "DDI", "MED-TCM-001", "川贝母", "MED-TCM-002", "炮附片", null,
                        DrugRiskLevel.CRITICAL,
                        "中药十八反配伍禁忌：川贝母不宜与附子（炮附片）同用（《中国药典》2025年版一部）。"),
                rule("DS-ALLERGY-001", "ALLERGY", "MED-001", "阿莫西林胶囊", null, null, "青霉素",
                        DrugRiskLevel.CRITICAL,
                        "患者过敏史提示青霉素过敏，阿莫西林胶囊属于青霉素类抗菌药物。")));
        when(patientClient.getPatientSummary(eq(7001L), any(), anyString()))
                .thenReturn(new AiPatientClient.PatientSummary(7001L, "P2026122000000001", "张明",
                        "13800008000", "青霉素过敏", "否认慢性病史"));
        when(ragSidecarClient.compatibilityEvidence(eq(List.of("川贝母", "附子")), anyString()))
                .thenReturn(List.of(new RagSidecarClient.CompatibilityPair("川贝母", "附子", "CRITICAL",
                        "section-0048-008", "中国药典 2025 年版一部", "注意", 60,
                        "不宜与川乌、制川乌、草乌、制草乌、附子同用")));
    }

    @Test
    void realDoInvokePrescriptionReviewMergesTcmDdiAllergyAndPharmacopoeiaEvidence() {
        InternalActorEnvelope actor = new InternalActorEnvelope(3001L, "DOCTOR", 77L, null, 7001L, 77L,
                "default");
        AiSceneRequest request = reviewRequest();

        AiSceneResponse response = service.invokeInternal(request, "idem-review-enrich-1", actor,
                "trace-review-rag-1");

        assertThat(response.result()).containsEntry("riskLevel", "CRITICAL");
        assertThat(response.result()).containsEntry("allergyHistory", "青霉素过敏")
                .containsEntry("allergyHistoryChecked", true);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> findings = (List<Map<String, Object>>) response.result()
                .get("drugSafetyFindings");
        assertThat(findings).extracting(finding -> finding.get("ruleCode"))
                .contains("TCM-DDI-001", "DS-ALLERGY-001");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> compatibility = (List<Map<String, Object>>) response.result()
                .get("compatibilityEvidences");
        assertThat(compatibility).hasSize(1);
        assertThat(compatibility.get(0)).containsEntry("citationId", "section-0048-008")
                .containsEntry("snippet", "不宜与川乌、制川乌、草乌、制草乌、附子同用");
        assertThat((List<Object>) response.result().get("externalCitations")).contains("section-0048-008");

        verify(patientClient).getPatientSummary(eq(7001L), eq(actor), eq("trace-review-rag-1"));
        verify(ragSidecarClient).compatibilityEvidence(eq(List.of("川贝母", "附子")), eq("trace-review-rag-1"));
        ArgumentCaptor<AiInteractionRecord> savedRecord = ArgumentCaptor.forClass(AiInteractionRecord.class);
        verify(recordRepository).save(savedRecord.capture());
        assertThat(savedRecord.getValue().getResultJson())
                .contains("\"riskLevel\":\"CRITICAL\"")
                .contains("TCM-DDI-001")
                .contains("section-0048-008");
        System.out.println("review-enricher normal-path: aiRecordId=" + response.aiRecordId()
                + ", aiRecordNo=" + response.aiRecordNo()
                + ", riskLevel=" + response.result().get("riskLevel")
                + ", findings=" + findings.stream().map(f -> f.get("ruleCode")).toList()
                + ", compatibilityCitation=" + compatibility.get(0).get("citationId")
                + ", allergyHistory=" + response.result().get("allergyHistory"));
    }

    @Test
    void diagnosticAssistWritesAtMostThreeTruncatedRagEvidences() {
        AiSceneRequest request = new AiSceneRequest(AiScenario.DIAGNOSTIC_ASSIST, "VISIT", "8001", 7001L,
                77L, Map.of("chiefComplaint", "咳嗽", "diagnosis", "急性上呼吸道感染"));

        AiSceneResponse response = service.invokeInternal(request, "idem-diagnostic-rag-1",
                new InternalActorEnvelope(3001L, "DOCTOR", 77L, null, 7001L, 77L, "default"),
                "trace-diagnostic-rag-1");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> evidences = (List<Map<String, Object>>) response.result().get("ragEvidences");
        assertThat(evidences).hasSize(3);
        assertThat(evidences).extracting(evidence -> ((Number) evidence.get("chunkId")).intValue())
                .containsExactly(1, 2, 3);
        assertThat(evidences).allSatisfy(evidence -> {
            assertThat(evidence).containsKeys("chunkId", "documentTitle", "content");
            assertThat(evidence.get("content").toString()).hasSizeLessThanOrEqualTo(600);
        });
        assertThat(evidences.get(0)).containsEntry("documentTitle", "药典知识1");
        verifyNoInteractions(patientClient, ragSidecarClient);
        System.out.println("diagnostic-rag-evidences: aiRecordId=" + response.aiRecordId()
                + ", evidences=" + evidences.size()
                + ", firstContentLength=" + evidences.get(0).get("content").toString().length()
                + ", chunkIds=" + evidences.stream().map(e -> e.get("chunkId")).toList());
    }

    @Test
    void missingActorAndUnavailablePatientOrSidecarDegradeWithoutBlockingTheReview() {
        when(patientClient.getPatientSummary(eq(7001L), any(), anyString()))
                .thenThrow(new RuntimeException("patient-service unavailable"));
        when(ragSidecarClient.compatibilityEvidence(any(), anyString()))
                .thenThrow(new RuntimeException("rag sidecar timeout"));

        AiSceneResponse response = service.invokeInternal(reviewRequest(), "idem-review-degrade-1",
                new InternalActorEnvelope(3001L, "DOCTOR", 77L, null, 7001L, 77L, "default"),
                "trace-review-degrade-1");

        assertThat(response.result()).containsEntry("riskLevel", "CRITICAL")
                .containsEntry("allergyHistoryChecked", false);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> findings = (List<Map<String, Object>>) response.result()
                .get("drugSafetyFindings");
        assertThat(findings).extracting(finding -> finding.get("ruleCode")).contains("TCM-DDI-001");
        assertThat(findings).extracting(finding -> finding.get("ruleCode"))
                .doesNotContain("DS-ALLERGY-001");

        AiSceneResponse anonymous = service.invoke(reviewRequest(), "idem-review-actorless-1");
        assertThat(anonymous.result()).containsEntry("allergyHistoryChecked", false);
        System.out.println("review-enricher degradation: patientError+sidecarTimeout -> riskLevel="
                + response.result().get("riskLevel") + ", allergyHistoryChecked="
                + response.result().get("allergyHistoryChecked")
                + ", actorlessAllergyChecked=" + anonymous.result().get("allergyHistoryChecked"));
    }

    private AiSceneRequest reviewRequest() {
        Map<String, Object> prescription = new LinkedHashMap<>();
        prescription.put("prescriptionId", 1500L);
        prescription.put("prescriptionNo", "RX2026122000000001");
        prescription.put("patientId", 7001L);
        prescription.put("doctorStaffId", 77L);
        prescription.put("items", List.of(
                Map.of("drugId", 1101L, "drugName", "川贝母", "quantity", 1),
                Map.of("drugId", 1102L, "drugName", "炮附片", "quantity", 1),
                Map.of("drugId", 1L, "drugName", "阿莫西林胶囊", "quantity", 1)));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("prescription", prescription);
        input.put("doctorProvidedReviewContext", Map.of("medicationSuggestions", "",
                "interactionWarnings", ""));
        return new AiSceneRequest(AiScenario.PRESCRIPTION_REVIEW, "PRESCRIPTION", "1500", 7001L, 77L, input);
    }

    private RagQueryResponse diagnosticRag() {
        List<RagChunkHitResponse> hits = new ArrayList<>();
        for (int index = 1; index <= 4; index++) {
            String content = "药".repeat(900) + index;
            hits.add(new RagChunkHitResponse((long) index, "CH-" + index, (long) (100 + index),
                    "DOC-" + index, "药典知识" + index, content, 90 - index, "vidx-1"));
        }
        return new RagQueryResponse(AiScenario.DIAGNOSTIC_ASSIST, "咳嗽 诊断", true, List.of(), hits,
                Map.of("provider", "local-deterministic-index"));
    }

    private AiDrugSafetyRule rule(String code, String type, String codeA, String nameA, String codeB,
            String nameB, String allergyKeyword, DrugRiskLevel risk, String warning) {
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
        rule.setClinicalAdvice("请人工复核。");
        rule.setEnabled(true);
        return rule;
    }
}
