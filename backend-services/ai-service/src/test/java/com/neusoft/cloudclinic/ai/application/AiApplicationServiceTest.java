package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.AiStreamFragment;
import com.neusoft.cloudclinic.ai.domain.AiStreamSession;
import com.neusoft.cloudclinic.ai.domain.AiStreamStatus;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateStatus;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateVersion;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamCancelRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamReadTokenRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateCreateRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplatePublishRequest;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamFragmentRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamSessionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateVersionRepository;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class AiApplicationServiceTest {

    private final AiInteractionRecordRepository recordRepository = mock(AiInteractionRecordRepository.class);
    private final PromptTemplateDefinitionRepository templateRepository = mock(PromptTemplateDefinitionRepository.class);
    private final PromptTemplateVersionRepository templateVersionRepository = mock(PromptTemplateVersionRepository.class);
    private final AiStreamSessionRepository streamSessionRepository = mock(AiStreamSessionRepository.class);
    private final AiStreamFragmentRepository streamFragmentRepository = mock(AiStreamFragmentRepository.class);
    private final KnowledgeApplicationService knowledgeApplicationService = mock(KnowledgeApplicationService.class);
    private final AiModelAdapter aiModelAdapter = new DeterministicTestModelAdapter();
    private final AiOutboxEventPublisher outboxEventPublisher = mock(AiOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final Map<Long, AiInteractionRecord> records = new HashMap<>();
    private final Map<Long, PromptTemplateDefinition> templates = new HashMap<>();
    private final Map<Long, List<PromptTemplateVersion>> templateVersions = new HashMap<>();
    private final Map<String, AiStreamSession> sessions = new HashMap<>();
    private final Map<Long, List<AiStreamFragment>> fragments = new HashMap<>();
    private final AiApplicationService service = new AiApplicationService(recordRepository, templateRepository,
            templateVersionRepository, streamSessionRepository, streamFragmentRepository, knowledgeApplicationService,
            aiModelAdapter, outboxEventPublisher, idempotencyService, new ObjectMapper(), transactionTemplate,
            notificationPublishClient);

    @Test
    void allRequiredScenesCreateRecordAndReturnStableModelContract() {
        stubRepositories();
        for (AiScenario scenario : EnumSet.allOf(AiScenario.class)) {
            var response = service.invoke(new AiSceneRequest(scenario, "VISIT", "9001",
                    1001L, 301L, Map.of("chiefComplaint", "咳嗽")), "ai-invoke-" + scenario.name());

            assertThat(response.aiRecordId()).isNotNull();
            assertThat(response.scenario()).isEqualTo(scenario);
            assertThat(response.status()).isEqualTo(AiCallStatus.SUCCEEDED);
            assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
            assertThat(response.promptVersion()).endsWith("-v1");
            assertThat(response.result()).isNotEmpty();
            assertThat(response.metadata()).containsKey("springAiBoundary");
        }
    }

    @Test
    void ragMissAddsWarningAndMetadataWithoutBlockingModelResult() {
        stubRepositories();

        var response = service.invoke(new AiSceneRequest(AiScenario.TRIAGE, "PRE_CONSULTATION",
                "pc-1", 1001L, null, Map.of()), "ai-invoke-rag-miss");

        assertThat(response.ragHit()).isFalse();
        assertThat(response.warnings()).contains("RAG_MISSED");
        assertThat(response.metadata()).containsKey("rag");
        assertThat(response.result()).containsKey("recommendedDepartmentName");
    }

    @Test
    void ragHitIsInjectedIntoNonStreamingModelPromptAndResult() {
        stubRepositories();
        when(knowledgeApplicationService.query(any(AiScenario.class), any(String.class), any(Integer.class)))
                .thenReturn(ragHit(AiScenario.TRIAGE, "咳嗽伴低热超过三天时，建议优先呼吸内科评估。"));

        var response = service.invoke(new AiSceneRequest(AiScenario.TRIAGE, "PRE_CONSULTATION",
                "pc-rag-hit", 1001L, null, Map.of("chiefComplaint", "咳嗽低热三天")),
                "ai-invoke-rag-hit");

        assertThat(response.ragHit()).isTrue();
        assertThat(response.metadata()).containsEntry("ragContextUsed", true);
        assertThat(response.metadata().get("renderedPromptChecksumSource").toString())
                .contains("知识库 RAG 上下文")
                .contains("咳嗽伴低热超过三天时，建议优先呼吸内科评估。");
        assertThat(response.result()).containsEntry("ragGrounded", true);
        assertThat(response.result()).containsKey("ragReferences");
        assertThat(response.metadata()).containsKeys("rag", "ragHits", "ragContext");
    }

    @Test
    void promptTemplateMissingFailsFast() {
        when(templateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(AiScenario.TRIAGE))
                .thenReturn(Optional.empty());

        stubIdempotency();

        assertThatThrownBy(() -> service.invoke(new AiSceneRequest(AiScenario.TRIAGE, null,
                null, null, null, Map.of()), "ai-invoke-missing-template"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void promptTemplateCanBeCreatedPublishedAndUsedByInvocation() {
        stubRepositories();

        var created = service.createPromptTemplate(new PromptTemplateCreateRequest(AiScenario.TRIAGE,
                "验收分诊 Prompt", List.of("chiefComplaint"), Map.of("type", "object"),
                List.of("must be reviewed by doctor"), "根据 cough remaining 生成分诊建议，必须返回结构化 JSON。",
                "acceptance draft"), "prompt-create-1");
        assertThat(created.active()).isFalse();

        var published = service.publishPromptTemplate(created.id(),
                new PromptTemplatePublishRequest(created.latestVersion(), List.of(1L), "acceptance publish",
                        "acceptance-admin"),
                "prompt-publish-1");
        assertThat(published.active()).isTrue();
        assertThat(published.activeVersion()).isEqualTo(created.latestVersion());
        verify(outboxEventPublisher).publish(eq("PromptTemplatePublishedEvent"),
                eq("PromptTemplateDefinition"), eq(created.id()), eq(0L),
                eq("ai.prompt-template.published.v1"), eq("PROMPT_TEMPLATE"),
                eq(String.valueOf(created.id())), eq("acceptance-admin"), eq(null),
                eq("prompt:" + created.id() + ":" + created.latestVersion() + ":publish"), anyMap());

        var response = service.invoke(new AiSceneRequest(AiScenario.TRIAGE, "ACCEPTANCE", "prompt-rag",
                1001L, 1L, Map.of("keyword", "cough remaining")), "ai-new-template");
        assertThat(response.promptVersion()).isEqualTo(created.latestVersion());
    }

    @Test
    void streamSessionAppendsChunksAndWritesFinalBackToRecord() {
        stubRepositories();
        var created = service.createStreamSession(new AiStreamCreateRequest(AiScenario.MEDICAL_RECORD_DRAFT,
                "VISIT", "9001", 1001L, 301L, Map.of("source", "visit snapshot"),
                "MANUAL", null, null, null), "ai-stream-create-1");

        assertThat(created.status()).isEqualTo(AiStreamStatus.OPEN);

        var afterFirst = service.appendChunk(created.streamSessionNo(), new AiStreamChunkRequest("主诉：咳嗽。", false),
                "ai-stream-chunk-1");
        assertThat(afterFirst.chunks()).hasSize(1);

        var completed = service.appendChunk(created.streamSessionNo(), new AiStreamChunkRequest("诊断待确认。", true),
                "trace-ai-stream-1", "ai-stream-chunk-2");

        assertThat(completed.status()).isEqualTo(AiStreamStatus.COMPLETED);
        assertThat(completed.finalResult()).isEqualTo("主诉：咳嗽。诊断待确认。");
        assertThat(completed.finalResultUrl()).endsWith("/final-result");
        assertThat(completed.streamAuthClaims()).containsEntry("businessObjectType", "VISIT");
        assertThat(completed.chunks()).extracting("eventType").containsExactly("chunk", "final");
        assertThat(service.streamChunks(created.streamSessionNo(), 1)).hasSize(1)
                .first()
                .extracting("finalChunk")
                .isEqualTo(true);
        var fragments = service.streamFragments(created.streamSessionNo(), 1, 2);
        assertThat(fragments.fragments()).hasSize(2);
        assertThat(fragments.terminalStatus()).isEqualTo(AiStreamStatus.COMPLETED);
        assertThat(service.streamFinalResult(created.streamSessionNo()).finalVersion()).isEqualTo(1);
        var renewed = service.renewReadToken(created.streamSessionNo(),
                new AiStreamReadTokenRequest(AiScenario.MEDICAL_RECORD_DRAFT, "VISIT", "9001",
                        "TOKEN_EXPIRED", 2),
                "ai-stream-read-token-1");
        assertThat(renewed.streamAccessToken()).isNotEqualTo(completed.streamAccessToken());
        assertThat(renewed.streamStatusUrl()).endsWith(created.streamSessionNo());
        assertThat(service.records(AiScenario.MEDICAL_RECORD_DRAFT, "VISIT", "9001", 10))
                .extracting("aiRecordId")
                .contains(completed.aiRecordId());
        AiInteractionRecord record = records.get(completed.aiRecordId());
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.COMPLETED);
        assertThat(readMap(record.getMetadataJson())).containsKey("springAiBoundary");
        assertThat(readMap(record.getMetadataJson()).get("springAiBoundary").toString()).contains("adapter");
        verify(outboxEventPublisher).publish(eq("AiStreamCompletedEvent"), eq("AiStreamSession"),
                eq(completed.streamSessionId()), eq(0L), eq("ai.stream.completed.v1"), eq("VISIT"),
                eq("9001"), eq("301"), eq("trace-ai-stream-1"),
                eq("ai-stream-completed:" + completed.streamSessionNo()), anyMap());
    }

    @Test
    void automaticStreamSessionStartsModelWithRagContext() {
        stubRepositories();
        ReflectionTestUtils.setField(service, "streamExecutor", (Executor) Runnable::run);
        when(knowledgeApplicationService.query(any(AiScenario.class), any(String.class), any(Integer.class)))
                .thenReturn(ragHit(AiScenario.PRESCRIPTION_REVIEW,
                        "处方审核必须核对患者过敏史、既往用药反应和药物相互作用。"));

        var created = service.createStreamSession(new AiStreamCreateRequest(AiScenario.PRESCRIPTION_REVIEW,
                "PRESCRIPTION", "rx-rag-hit", 1001L, 301L, Map.of("keyword", "过敏史"),
                "AUTO", null, null, null), "ai-stream-auto-rag");

        AiInteractionRecord record = records.get(created.aiRecordId());
        assertThat(record.getStatus()).isEqualTo(AiCallStatus.COMPLETED);
        Map<String, Object> metadata = readMap(record.getMetadataJson());
        assertThat(metadata).containsKey("springAiBoundary");
        assertThat(metadata).containsEntry("ragContextUsed", true);
        assertThat(metadata.get("ragContext").toString())
                .contains("处方审核必须核对患者过敏史、既往用药反应和药物相互作用。");
        assertThat(record.getResultJson()).contains("ragReferences");
    }

    @Test
    void streamSessionCanBeCancelledBeforeFinalChunk() {
        stubRepositories();
        var created = service.createStreamSession(new AiStreamCreateRequest(AiScenario.TRIAGE,
                "VISIT", "cancel-1", 1001L, 301L, Map.of("source", "cancel"),
                "MANUAL", null, null, null), "ai-stream-cancel-create");

        var cancelled = service.cancelStreamSession(created.streamSessionNo(),
                new AiStreamCancelRequest("user closed panel", 0), "ai-stream-cancel-1");

        assertThat(cancelled.status()).isEqualTo(AiStreamStatus.CANCELLED);
        assertThat(cancelled.failureReason()).isEqualTo("user closed panel");
        assertThat(records.get(cancelled.aiRecordId()).getStatus()).isEqualTo(AiCallStatus.FAILED);
    }

    private void stubRepositories() {
        stubIdempotency();
        when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                ((org.springframework.transaction.support.TransactionCallback<?>) invocation.getArgument(0))
                        .doInTransaction(null));
        org.mockito.Mockito.doAnswer(invocation -> {
            ((java.util.function.Consumer<?>) invocation.getArgument(0)).accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        for (AiScenario scenario : AiScenario.values()) {
            PromptTemplateDefinition template = template(scenario);
            templates.put((long) scenario.ordinal() + 1, template);
            when(templateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(scenario))
                    .thenAnswer(invocation -> templates.values().stream()
                            .filter(item -> item.getScenario() == invocation.getArgument(0) && item.isActive())
                            .reduce((first, second) -> second));
        }
        when(templateRepository.findAll()).thenAnswer(invocation -> List.copyOf(templates.values()));
        when(templateRepository.findById(any(Long.class)))
                .thenAnswer(invocation -> Optional.ofNullable(templates.get(invocation.getArgument(0))));
        when(templateRepository.findByScenarioOrderByIdDesc(any(AiScenario.class)))
                .thenAnswer(invocation -> templates.values().stream()
                        .filter(template -> template.getScenario() == invocation.getArgument(0))
                        .toList());
        when(templateRepository.save(any(PromptTemplateDefinition.class))).thenAnswer(invocation -> {
            PromptTemplateDefinition template = invocation.getArgument(0);
            if (template.getId() == null) {
                ReflectionTestUtils.setField(template, "id", 100L + templates.size());
                ReflectionTestUtils.setField(template, "version", 0L);
            }
            templates.put(template.getId(), template);
            return template;
        });
        when(templateVersionRepository.save(any(PromptTemplateVersion.class))).thenAnswer(invocation -> {
            PromptTemplateVersion version = invocation.getArgument(0);
            if (version.getId() == null) {
                ReflectionTestUtils.setField(version, "id", 1000L + templateVersions.values().stream()
                        .mapToLong(List::size).sum());
                ReflectionTestUtils.setField(version, "version", 0L);
            }
            templateVersions.computeIfAbsent(version.getTemplateId(), ignored -> new ArrayList<>()).add(version);
            return version;
        });
        when(templateVersionRepository.countByScenario(any(AiScenario.class))).thenAnswer(invocation ->
                templateVersions.values().stream()
                        .flatMap(List::stream)
                        .filter(version -> version.getScenario() == invocation.getArgument(0))
                        .count());
        when(templateVersionRepository.findFirstByTemplateIdOrderByIdDesc(any(Long.class))).thenAnswer(invocation ->
                templateVersions.getOrDefault(invocation.getArgument(0), List.of()).stream()
                        .reduce((first, second) -> second));
        when(templateVersionRepository.findByTemplateIdOrderByIdDesc(any(Long.class))).thenAnswer(invocation -> {
            List<PromptTemplateVersion> versions = new ArrayList<>(
                    templateVersions.getOrDefault(invocation.getArgument(0), List.of()));
            java.util.Collections.reverse(versions);
            return versions;
        });
        when(templateVersionRepository.findByTemplateIdAndStatusOrderByIdDesc(any(Long.class),
                any(PromptTemplateStatus.class))).thenAnswer(invocation -> templateVersions
                        .getOrDefault(invocation.getArgument(0), List.of()).stream()
                        .filter(version -> version.getStatus() == invocation.getArgument(1))
                        .toList());
        when(templateVersionRepository.findByTemplateIdAndTemplateVersion(any(Long.class), any(String.class)))
                .thenAnswer(invocation -> templateVersions.getOrDefault(invocation.getArgument(0), List.of()).stream()
                        .filter(version -> version.getTemplateVersion().equals(invocation.getArgument(1)))
                        .findFirst());
        when(recordRepository.save(any(AiInteractionRecord.class))).thenAnswer(invocation -> {
            AiInteractionRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                ReflectionTestUtils.setField(record, "id", (long) records.size() + 1);
                ReflectionTestUtils.setField(record, "version", 0L);
            }
            records.put(record.getId(), record);
            return record;
        });
        when(recordRepository.findById(any(Long.class))).thenAnswer(invocation -> Optional.ofNullable(records.get(invocation.getArgument(0))));
        when(recordRepository.findAll()).thenAnswer(invocation -> List.copyOf(records.values()));
        when(recordRepository.findByScenarioOrderByIdDesc(any(AiScenario.class))).thenAnswer(invocation -> records
                .values().stream()
                .filter(record -> record.getScenario() == invocation.getArgument(0))
                .toList());
        when(recordRepository.findByBusinessTypeAndBusinessIdOrderByIdDesc(any(String.class), any(String.class)))
                .thenAnswer(invocation -> records.values().stream()
                        .filter(record -> invocation.getArgument(0).equals(record.getBusinessType())
                                && invocation.getArgument(1).equals(record.getBusinessId()))
                        .toList());
        when(knowledgeApplicationService.query(any(AiScenario.class), any(String.class), any(Integer.class)))
                .thenReturn(new RagQueryResponse(AiScenario.TRIAGE, "咳嗽", false, List.of("RAG_MISSED"),
                        List.of(), Map.of("provider", "LOCAL_DETERMINISTIC")));
        when(streamSessionRepository.save(any(AiStreamSession.class))).thenAnswer(invocation -> {
            AiStreamSession session = invocation.getArgument(0);
            if (session.getId() == null) {
                ReflectionTestUtils.setField(session, "id", (long) sessions.size() + 1);
                ReflectionTestUtils.setField(session, "version", 0L);
            }
            sessions.put(session.getSessionNo(), session);
            return session;
        });
        when(streamSessionRepository.findBySessionNo(any(String.class)))
                .thenAnswer(invocation -> Optional.ofNullable(sessions.get(invocation.getArgument(0))));
        when(streamFragmentRepository.save(any(AiStreamFragment.class))).thenAnswer(invocation -> {
            AiStreamFragment fragment = invocation.getArgument(0);
            ReflectionTestUtils.setField(fragment, "id", (long) fragments.values().stream().mapToInt(List::size).sum() + 1);
            ReflectionTestUtils.setField(fragment, "version", 0L);
            fragments.computeIfAbsent(fragment.getStreamSessionId(), ignored -> new ArrayList<>()).add(fragment);
            return fragment;
        });
        when(streamFragmentRepository.findByStreamSessionIdOrderBySequenceNoAsc(any(Long.class)))
                .thenAnswer(invocation -> List.copyOf(fragments.getOrDefault(invocation.getArgument(0), List.of())));
        when(streamFragmentRepository.findByStreamSessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(
                any(Long.class), any(Integer.class)))
                .thenAnswer(invocation -> fragments.getOrDefault(invocation.getArgument(0), List.of()).stream()
                        .filter(fragment -> fragment.getSequenceNo() > invocation.<Integer>getArgument(1))
                        .toList());
    }

    @SuppressWarnings("unchecked")
    private void stubIdempotency() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> ((Supplier<Object>) invocation.getArgument(5)).get());
    }

    private PromptTemplateDefinition template(AiScenario scenario) {
        PromptTemplateDefinition template = new PromptTemplateDefinition();
        ReflectionTestUtils.setField(template, "id", (long) scenario.ordinal() + 1);
        template.setScenario(scenario);
        template.setTemplateVersion(scenario.name().toLowerCase().replace('_', '-') + "-v1");
        template.setTitle(scenario.name());
        template.setActive(true);
        template.setTemplateBody("deterministic test prompt");
        return template;
    }

    private RagQueryResponse ragHit(AiScenario scenario, String content) {
        return new RagQueryResponse(scenario, "咳嗽", true, List.of(),
                List.of(new RagChunkHitResponse(1L, "KCHKMED000001", 1L, "KDOCMED000001",
                        "呼吸内科常见知识", content, 980, "medical-knowledge-100-v1")),
                Map.of("provider", "LOCAL_DETERMINISTIC", "hitCount", 1));
    }

    private Map<String, Object> readMap(String json) {
        try {
            return new ObjectMapper().readValue(json, new com.fasterxml.jackson.core.type.TypeReference<>() {
            });
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private static class DeterministicTestModelAdapter implements AiModelAdapter {
        @Override
        public AiModelResult generate(AiModelRequest request) {
            Map<String, Object> result = new LinkedHashMap<>();
            switch (request.scenario()) {
                case TRIAGE -> {
                    result.put("recommendedDepartmentName", "呼吸内科");
                    result.put("urgency", "MEDIUM");
                    result.put("summary", "根据主诉建议优先呼吸内科评估。");
                }
                case PRESCRIPTION_REVIEW -> {
                    result.put("riskLevel", "LOW");
                    result.put("reviewStatus", "READY_FOR_CONFIRM");
                    result.put("medicationSuggestions", "确认过敏史后可由医生决定。");
                }
                default -> result.put("summary", request.scenario().name() + " deterministic result");
            }
            if (Boolean.TRUE.equals(request.ragContext().get("hit"))) {
                result.put("ragReferences", request.ragContext().get("hits"));
                result.put("ragGrounded", true);
            }
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("provider", "deterministic-test-adapter");
            metadata.put("springAiBoundary", Map.of("adapter", getClass().getSimpleName()));
            metadata.put("renderedPromptChecksumSource", request.promptTemplate()
                    + "\n知识库 RAG 上下文：" + request.ragContext());
            metadata.put("promptVersion", request.promptVersion());
            metadata.put("scenario", request.scenario().name());
            metadata.put("ragContextUsed", Boolean.TRUE.equals(request.ragContext().get("hit")));
            return new AiModelResult(result, List.of(), metadata, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED);
        }
    }
}
