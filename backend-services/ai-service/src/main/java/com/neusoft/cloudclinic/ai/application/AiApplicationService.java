package com.neusoft.cloudclinic.ai.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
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
import com.neusoft.cloudclinic.ai.dto.AiRecordSummaryResponse;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamCancelRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamFinalResultResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamFragmentsResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamReadTokenRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamSessionResponse;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateCreateRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateDisableRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplatePatchRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplatePublishRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateResponse;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateRollbackRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateVersionResponse;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.metrics.AiMetricsRecorder;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamFragmentRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamSessionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateVersionRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AiApplicationService {

    private static final Logger log = LoggerFactory.getLogger(AiApplicationService.class);

    private static final int STREAM_EXECUTOR_CORE_POOL_SIZE = 4;
    private static final int STREAM_EXECUTOR_MAX_POOL_SIZE = 16;
    private static final int STREAM_EXECUTOR_QUEUE_CAPACITY = 64;
    private static final long STREAM_EXECUTOR_KEEP_ALIVE_SECONDS = 60L;
    private static final Duration STREAM_ACCESS_TOKEN_TTL = Duration.ofMinutes(15);
    private static final int DIAGNOSTIC_RAG_EVIDENCE_LIMIT = 3;
    private static final int DIAGNOSTIC_RAG_EVIDENCE_CONTENT_LIMIT = 600;

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };
    private static final Set<String> CONSULTATION_SCENARIO_ROLES = Set.of(
            "PATIENT", "DOCTOR", "NURSE", "REGISTRATION_CLERK", "ADMIN", "ROOT");
    private static final Set<String> CLINICIAN_SCENARIO_ROLES = Set.of("DOCTOR", "ADMIN", "ROOT");
    private static final Set<String> PRESCRIPTION_REVIEW_ROLES = Set.of(
            "DOCTOR", "PHARMACIST", "ADMIN", "ROOT");
    private static final Set<String> MEDICAL_TECH_SCENARIO_ROLES = Set.of(
            "DOCTOR", "MEDICAL_TECH", "ADMIN", "ROOT");
    private static final Set<String> SCHEDULE_SUGGESTION_ROLES = Set.of("ADMIN", "ROOT");
    private static final Set<String> TRIAGE_AGENT_ROLES = Set.of(
            "PATIENT", "DOCTOR", "NURSE", "REGISTRATION_CLERK", "ADMIN");
    private static final Set<String> PRESCRIPTION_ASSISTANT_ROLES = Set.of("DOCTOR", "ADMIN");
    private static final Set<String> MEDICAL_RECORD_ASSISTANT_ROLES = Set.of("DOCTOR", "ADMIN");
    private static final Map<AiScenario, Set<String>> SCENARIO_ROLE_WHITELIST = Map.ofEntries(
            Map.entry(AiScenario.TRIAGE, CONSULTATION_SCENARIO_ROLES),
            Map.entry(AiScenario.PRE_CONSULTATION_CHAT, CONSULTATION_SCENARIO_ROLES),
            Map.entry(AiScenario.DIAGNOSTIC_ASSIST, CLINICIAN_SCENARIO_ROLES),
            Map.entry(AiScenario.ORDER_SUGGESTION, CLINICIAN_SCENARIO_ROLES),
            Map.entry(AiScenario.MEDICAL_RECORD_DRAFT, CLINICIAN_SCENARIO_ROLES),
            Map.entry(AiScenario.PRESCRIPTION_REVIEW, PRESCRIPTION_REVIEW_ROLES),
            Map.entry(AiScenario.EXAMINATION_REPORT_ASSIST, MEDICAL_TECH_SCENARIO_ROLES),
            Map.entry(AiScenario.LAB_REPORT_ASSIST, MEDICAL_TECH_SCENARIO_ROLES),
            Map.entry(AiScenario.IMAGE_ANALYSIS, MEDICAL_TECH_SCENARIO_ROLES),
            Map.entry(AiScenario.SCHEDULE_SUGGESTION, SCHEDULE_SUGGESTION_ROLES),
            Map.entry(AiScenario.TRIAGE_AGENT, TRIAGE_AGENT_ROLES),
            Map.entry(AiScenario.PRESCRIPTION_ASSISTANT, PRESCRIPTION_ASSISTANT_ROLES),
            Map.entry(AiScenario.MEDICAL_RECORD_ASSISTANT, MEDICAL_RECORD_ASSISTANT_ROLES));

    private final AiInteractionRecordRepository recordRepository;
    private final PromptTemplateDefinitionRepository templateRepository;
    private final PromptTemplateVersionRepository templateVersionRepository;
    private final AiStreamSessionRepository streamSessionRepository;
    private final AiStreamFragmentRepository streamFragmentRepository;
    private final KnowledgeApplicationService knowledgeApplicationService;
    private final AiModelAdapter aiModelAdapter;
    private final AiOutboxEventPublisher outboxEventPublisher;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final NotificationPublishClient notificationPublishClient;
    private final ThreadPoolExecutor streamExecutor;
    private final AiMetricsRecorder aiMetricsRecorder;
    private final PrescriptionReviewEnricher prescriptionReviewEnricher;
    private final ConcurrentHashMap<String, Future<?>> activeStreams = new ConcurrentHashMap<>();

    public AiApplicationService(AiInteractionRecordRepository recordRepository,
            PromptTemplateDefinitionRepository templateRepository,
            PromptTemplateVersionRepository templateVersionRepository,
            AiStreamSessionRepository streamSessionRepository,
            AiStreamFragmentRepository streamFragmentRepository, KnowledgeApplicationService knowledgeApplicationService,
            AiModelAdapter aiModelAdapter, AiOutboxEventPublisher outboxEventPublisher,
            IdempotencyService idempotencyService, ObjectMapper objectMapper, TransactionTemplate transactionTemplate,
            NotificationPublishClient notificationPublishClient) {
        this(recordRepository, templateRepository, templateVersionRepository, streamSessionRepository,
                streamFragmentRepository, knowledgeApplicationService, aiModelAdapter, outboxEventPublisher,
                idempotencyService, objectMapper, transactionTemplate, notificationPublishClient,
                AiMetricsRecorder.noop(), null);
    }

    /**
     * Production constructor. The recorder is optional so the existing unit tests that build this
     * service directly keep compiling and running unchanged.
     */
    public AiApplicationService(AiInteractionRecordRepository recordRepository,
            PromptTemplateDefinitionRepository templateRepository,
            PromptTemplateVersionRepository templateVersionRepository,
            AiStreamSessionRepository streamSessionRepository,
            AiStreamFragmentRepository streamFragmentRepository, KnowledgeApplicationService knowledgeApplicationService,
            AiModelAdapter aiModelAdapter, AiOutboxEventPublisher outboxEventPublisher,
            IdempotencyService idempotencyService, ObjectMapper objectMapper, TransactionTemplate transactionTemplate,
            NotificationPublishClient notificationPublishClient,
            ObjectProvider<AiMetricsRecorder> aiMetricsRecorderProvider) {
        this(recordRepository, templateRepository, templateVersionRepository, streamSessionRepository,
                streamFragmentRepository, knowledgeApplicationService, aiModelAdapter, outboxEventPublisher,
                idempotencyService, objectMapper, transactionTemplate, notificationPublishClient,
                aiMetricsRecorderProvider.getIfAvailable(AiMetricsRecorder::noop), null);
    }

    /**
     * Convenience constructor for unit tests that wire the real prescription review enricher.
     */
    public AiApplicationService(AiInteractionRecordRepository recordRepository,
            PromptTemplateDefinitionRepository templateRepository,
            PromptTemplateVersionRepository templateVersionRepository,
            AiStreamSessionRepository streamSessionRepository,
            AiStreamFragmentRepository streamFragmentRepository, KnowledgeApplicationService knowledgeApplicationService,
            AiModelAdapter aiModelAdapter, AiOutboxEventPublisher outboxEventPublisher,
            IdempotencyService idempotencyService, ObjectMapper objectMapper, TransactionTemplate transactionTemplate,
            NotificationPublishClient notificationPublishClient, PrescriptionReviewEnricher prescriptionReviewEnricher) {
        this(recordRepository, templateRepository, templateVersionRepository, streamSessionRepository,
                streamFragmentRepository, knowledgeApplicationService, aiModelAdapter, outboxEventPublisher,
                idempotencyService, objectMapper, transactionTemplate, notificationPublishClient,
                AiMetricsRecorder.noop(), prescriptionReviewEnricher);
    }

    /**
     * Production constructor: the review enricher and the metrics recorder are resolved through
     * providers so existing unit tests that instantiate this service directly keep compiling.
     */
    @Autowired
    public AiApplicationService(AiInteractionRecordRepository recordRepository,
            PromptTemplateDefinitionRepository templateRepository,
            PromptTemplateVersionRepository templateVersionRepository,
            AiStreamSessionRepository streamSessionRepository,
            AiStreamFragmentRepository streamFragmentRepository, KnowledgeApplicationService knowledgeApplicationService,
            AiModelAdapter aiModelAdapter, AiOutboxEventPublisher outboxEventPublisher,
            IdempotencyService idempotencyService, ObjectMapper objectMapper, TransactionTemplate transactionTemplate,
            NotificationPublishClient notificationPublishClient,
            ObjectProvider<AiMetricsRecorder> aiMetricsRecorderProvider,
            ObjectProvider<PrescriptionReviewEnricher> prescriptionReviewEnricherProvider) {
        this(recordRepository, templateRepository, templateVersionRepository, streamSessionRepository,
                streamFragmentRepository, knowledgeApplicationService, aiModelAdapter, outboxEventPublisher,
                idempotencyService, objectMapper, transactionTemplate, notificationPublishClient,
                aiMetricsRecorderProvider.getIfAvailable(AiMetricsRecorder::noop),
                prescriptionReviewEnricherProvider == null ? null
                        : prescriptionReviewEnricherProvider.getIfAvailable());
    }

    private AiApplicationService(AiInteractionRecordRepository recordRepository,
            PromptTemplateDefinitionRepository templateRepository,
            PromptTemplateVersionRepository templateVersionRepository,
            AiStreamSessionRepository streamSessionRepository,
            AiStreamFragmentRepository streamFragmentRepository, KnowledgeApplicationService knowledgeApplicationService,
            AiModelAdapter aiModelAdapter, AiOutboxEventPublisher outboxEventPublisher,
            IdempotencyService idempotencyService, ObjectMapper objectMapper, TransactionTemplate transactionTemplate,
            NotificationPublishClient notificationPublishClient, AiMetricsRecorder aiMetricsRecorder,
            PrescriptionReviewEnricher prescriptionReviewEnricher) {
        this.recordRepository = recordRepository;
        this.templateRepository = templateRepository;
        this.templateVersionRepository = templateVersionRepository;
        this.streamSessionRepository = streamSessionRepository;
        this.streamFragmentRepository = streamFragmentRepository;
        this.knowledgeApplicationService = knowledgeApplicationService;
        this.aiModelAdapter = aiModelAdapter;
        this.outboxEventPublisher = outboxEventPublisher;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
        this.notificationPublishClient = notificationPublishClient;
        this.aiMetricsRecorder = aiMetricsRecorder == null ? AiMetricsRecorder.noop() : aiMetricsRecorder;
        this.prescriptionReviewEnricher = prescriptionReviewEnricher;
        this.streamExecutor = new ThreadPoolExecutor(
                STREAM_EXECUTOR_CORE_POOL_SIZE,
                STREAM_EXECUTOR_MAX_POOL_SIZE,
                STREAM_EXECUTOR_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(STREAM_EXECUTOR_QUEUE_CAPACITY),
                daemonThreadFactory("ai-stream-worker"),
                (runnable, executor) -> {
                    throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                            "AI stream worker pool is saturated");
                });
    }

    @PreDestroy
    public void shutdownStreamExecutor() {
        streamExecutor.shutdownNow();
    }

    private static ThreadFactory daemonThreadFactory(String namePrefix) {
        AtomicInteger sequence = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, namePrefix + "-" + sequence.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }

    @Transactional
    public AiSceneResponse invoke(AiSceneRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_SCENE_INVOKE", businessKey(request),
                request, AiSceneResponse.class, () -> doInvoke(request, null, null));
    }

    @Transactional
    public AiSceneResponse invoke(CurrentUserInfo currentUser, AiSceneRequest request, String idempotencyKey) {
        requireScenarioAccess(currentUser, request.scenario());
        AiSceneRequest scoped = scopeSceneRequest(currentUser, request);
        InternalActorEnvelope actor = new InternalActorEnvelope(currentUser.getAccountId(),
                currentUser.getActiveRole(), currentUser.getStaffId(), currentUser.getPatientId(),
                scoped.patientId(), scoped.operatorStaffId(), currentUser.getTenant());
        return idempotencyService.execute(idempotencyKey, "AI_SCENE_INVOKE", businessKey(scoped),
                scoped, AiSceneResponse.class, () -> doInvoke(scoped, actor, null));
    }

    /**
     * Internal service-to-service entry point. Carries the trusted {@link InternalActorEnvelope}
     * parsed from the {@code X-Actor-*} headers and the propagated {@code X-Trace-Id}, so the
     * prescription review enricher can read the real patient allergy history with the actor the
     * caller was authenticated as (never a fabricated role) and the pharmacopoeia sidecar call
     * stays traceable.
     */
    @Transactional
    public AiSceneResponse invokeInternal(AiSceneRequest request, String idempotencyKey,
            InternalActorEnvelope actor, String traceId) {
        return idempotencyService.execute(idempotencyKey, "AI_SCENE_INVOKE", businessKey(request),
                request, AiSceneResponse.class, () -> doInvoke(request, actor, traceId));
    }

    public void requireScenarioAccess(CurrentUserInfo currentUser, AiScenario scenario) {
        String scenarioName = scenario == null ? "UNKNOWN" : scenario.name();
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "current user is required to access AI scenario " + scenarioName);
        }
        String role = currentUser.getActiveRole();
        Set<String> allowedRoles = scenario == null ? Set.of() : SCENARIO_ROLE_WHITELIST.getOrDefault(scenario, Set.of());
        if (role == null || !allowedRoles.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "role " + role + " cannot access AI scenario " + scenarioName);
        }
    }

    private AiSceneResponse doInvoke(AiSceneRequest request, InternalActorEnvelope actor, String traceId) {
        PromptTemplateDefinition template = templateFor(request.scenario());
        var rag = knowledgeApplicationService.query(request.scenario(), ragKeyword(request), 3);
        Map<String, Object> ragContext = ragContext(rag);
        AiModelRequest modelRequest = new AiModelRequest(request.scenario(),
                template.getTemplateBody(), template.getTemplateVersion(),
                request.input() == null ? Map.of() : request.input(), ragContext);
        AiModelResult modelResult;
        try {
            modelResult = aiModelAdapter.generate(modelRequest);
        } catch (RuntimeException ex) {
            log.warn("AI model unavailable, using degraded fallback scenario={} businessType={} businessId={}",
                    request.scenario(), request.businessType(), request.businessId(), ex);
            modelResult = degradedModelResult(modelRequest, ex);
        }

        // Phase 2 (T4-2): deterministic TCM rule enrichment is merged into the model result before
        // the interaction record is persisted, so the returned scene response and the stored
        // raw_result JSON are guaranteed to agree.
        Map<String, Object> sceneResult = new LinkedHashMap<>(modelResult.result());
        if (request.scenario() == AiScenario.PRESCRIPTION_REVIEW && prescriptionReviewEnricher != null) {
            Map<String, Object> enriched = prescriptionReviewEnricher.enrich(request, sceneResult, actor, traceId);
            if (enriched != null) {
                sceneResult = enriched;
            }
        }
        // Phase 2 (T4-2): diagnostic evidence expansion is bounded server-side so a large RAG chunk
        // can never exceed the TEXT (64KB) capacity of ai_suggestion_draft.content_json.
        if (request.scenario() == AiScenario.DIAGNOSTIC_ASSIST && rag.hit()) {
            sceneResult.put("ragEvidences", diagnosticRagEvidences(rag));
        }

        AiInteractionRecord record = new AiInteractionRecord();
        record.setRecordNo(nextNo("AIR"));
        record.setScenario(request.scenario());
        record.setBusinessType(request.businessType());
        record.setBusinessId(request.businessId());
        record.setPatientId(request.patientId());
        record.setOperatorStaffId(request.operatorStaffId());
        record.setPromptVersion(template.getTemplateVersion());
        record.setMode(modelResult.mode());
        record.setStatus(modelResult.status());
        record.setInputSnapshot(write(request.input() == null ? Map.of() : request.input()));
        record.setResultJson(write(sceneResult));
        List<String> warnings = new ArrayList<>(modelResult.warnings());
        warnings.addAll(rag.warnings().stream().filter(warning -> !warnings.contains(warning)).toList());
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("rag", rag.metadata());
        metadata.put("ragHits", rag.hits());
        metadata.put("ragContext", ragContext);
        metadata.put("ragContextUsed", rag.hit());
        record.setWarningJson(write(warnings));
        record.setMetadataJson(write(metadata));
        record.setRagHit(rag.hit());
        record.setRagSummary(rag.hit()
                ? "RAG_HIT: " + rag.hits().size() + " knowledge chunks matched active vector index"
                : "RAG_MISSED: active vector index returned no knowledge chunks");
        record.setCompletedAt(LocalDateTime.now());
        recordRepository.save(record);
        publishHighRiskNotificationIfNeeded(request, record, sceneResult);
        aiMetricsRecorder.record(request.scenario(), modelResult.mode(), modelResult.status());

        return toSceneResponse(record);
    }

    /**
     * Builds the bounded {@code ragEvidences} list for a diagnostic assist response: at most three
     * chunks, each {@code content} truncated to at most 600 characters.
     */
    private List<Map<String, Object>> diagnosticRagEvidences(RagQueryResponse rag) {
        List<Map<String, Object>> evidences = new ArrayList<>();
        if (rag == null || rag.hits() == null) {
            return evidences;
        }
        for (RagChunkHitResponse hit : rag.hits()) {
            if (evidences.size() >= DIAGNOSTIC_RAG_EVIDENCE_LIMIT) {
                break;
            }
            if (hit == null) {
                continue;
            }
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("chunkId", hit.chunkId());
            evidence.put("documentTitle", hit.documentTitle());
            evidence.put("content", truncateForTextColumn(hit.content(),
                    DIAGNOSTIC_RAG_EVIDENCE_CONTENT_LIMIT));
            evidences.add(evidence);
        }
        return evidences;
    }

    private String truncateForTextColumn(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private void publishHighRiskNotificationIfNeeded(AiSceneRequest request, AiInteractionRecord record,
            Map<String, Object> result) {
        if (request.scenario() != AiScenario.PRESCRIPTION_REVIEW || !isHighRisk(result.get("riskLevel"))) {
            return;
        }
        String eventId = "ai-high-risk:" + record.getId();
        Long departmentId = nestedLong(request.input(), "prescription", "departmentId");
        Long visitCaseId = nestedLong(request.input(), "prescription", "visitCaseId");
        Long doctorStaffId = nestedLong(request.input(), "prescription", "doctorStaffId");
        try {
            notificationPublishClient.publish(new NotificationRequestedEventRequest(
                    eventId,
                    "AiHighRiskDetectedEvent",
                    null,
                    null,
                    "ai-service",
                    "AI_HIGH_RISK",
                    null,
                    null,
                    doctorStaffId,
                    "DOCTOR",
                    departmentId,
                    visitCaseId,
                    "AI 发现高风险用药",
                    "处方 " + request.businessId() + " 的 AI 审核风险等级为 " + result.get("riskLevel"),
                    "CRITICAL",
                    request.businessType(),
                    request.businessId(),
                    "ai-high-risk:" + record.getId()), eventId, "notification:ai-high-risk:" + record.getId());
        } catch (RuntimeException ex) {
            log.warn("Failed to publish AI high risk notification recordId={}", record.getId(), ex);
        }
    }

    private boolean isHighRisk(Object value) {
        if (value == null) {
            return false;
        }
        String normalized = value.toString().trim().toUpperCase();
        return normalized.contains("HIGH") || normalized.contains("CRITICAL") || normalized.contains("高风险");
    }

    private Long nestedLong(Map<String, Object> source, String objectKey, String valueKey) {
        if (source == null || !source.containsKey(objectKey)) {
            return null;
        }
        Object nested = source.get(objectKey);
        if (!(nested instanceof Map<?, ?> map)) {
            return null;
        }
        Object value = map.get(valueKey);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || value.toString().isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Transactional(readOnly = true)
    public AiSceneResponse record(Long recordId) {
        return toSceneResponse(requireRecord(recordId));
    }

    @Transactional(readOnly = true)
    public AiSceneResponse record(CurrentUserInfo currentUser, Long recordId) {
        AiInteractionRecord record = requireRecord(recordId);
        requireRecordAccess(currentUser, record);
        return toSceneResponse(record);
    }

    @Transactional(readOnly = true)
    public List<AiRecordSummaryResponse> records(AiScenario scenario, String businessType, String businessId,
            int limit) {
        int cappedLimit = limit <= 0 ? 20 : Math.min(limit, 100);
        List<AiInteractionRecord> records;
        if (businessType != null && !businessType.isBlank() && businessId != null && !businessId.isBlank()) {
            records = recordRepository.findByBusinessTypeAndBusinessIdOrderByIdDesc(businessType, businessId);
        } else if (scenario != null) {
            records = recordRepository.findByScenarioOrderByIdDesc(scenario);
        } else {
            records = recordRepository.findAll().stream()
                    .sorted((left, right) -> right.getId().compareTo(left.getId()))
                    .toList();
        }
        return records.stream().limit(cappedLimit).map(this::toRecordSummaryResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<AiRecordSummaryResponse> records(CurrentUserInfo currentUser, AiScenario scenario, String businessType,
            String businessId, int limit) {
        requireAuthenticated(currentUser);
        return records(scenario, businessType, businessId, limit).stream()
                .filter(summary -> canAccessRecordSummary(currentUser, summary))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PromptTemplateResponse> promptTemplates() {
        return templateRepository.findAll().stream().map(this::toTemplateResponse).toList();
    }

    @Transactional
    public PromptTemplateResponse createPromptTemplate(PromptTemplateCreateRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_PROMPT_TEMPLATE_CREATE",
                "prompt:" + request.scene() + ":" + request.name(), request, PromptTemplateResponse.class,
                () -> doCreatePromptTemplate(request));
    }

    private PromptTemplateResponse doCreatePromptTemplate(PromptTemplateCreateRequest request) {
        validateContent(request.content());
        String version = nextTemplateVersion(request.scene());
        PromptTemplateDefinition template = new PromptTemplateDefinition();
        template.setScenario(request.scene());
        template.setTemplateVersion(version);
        template.setTitle(request.name().trim());
        template.setActive(false);
        template.setTemplateBody(request.content().trim());
        template.setOwner("admin");
        template.setVersionNote(textOrDefault(request.versionNote(), "draft created"));
        templateRepository.save(template);

        PromptTemplateVersion draft = newVersion(template, version, PromptTemplateStatus.DRAFT,
                request.name(), request.variables(), request.outputSchema(), request.safetyRules(),
                request.content(), template.getVersionNote());
        templateVersionRepository.save(draft);
        return toTemplateResponse(template);
    }

    @Transactional
    public PromptTemplateResponse patchPromptTemplate(Long templateId, PromptTemplatePatchRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_PROMPT_TEMPLATE_PATCH",
                "prompt:" + templateId + ":patch:" + textOrDefault(request.baseVersion(), "latest"),
                request, PromptTemplateResponse.class, () -> doPatchPromptTemplate(templateId, request));
    }

    private PromptTemplateResponse doPatchPromptTemplate(Long templateId, PromptTemplatePatchRequest request) {
        PromptTemplateDefinition template = requireTemplate(templateId);
        PromptTemplateVersion base = request.baseVersion() == null || request.baseVersion().isBlank()
                ? latestVersion(templateId)
                : templateVersionRepository.findByTemplateIdAndTemplateVersion(templateId, request.baseVersion())
                        .orElseThrow(() -> new BusinessException(ErrorCode.STATE_CONFLICT, "base version not found"));
        String content = textOrDefault(request.content(), base.getTemplateBody());
        validateContent(content);
        String title = textOrDefault(request.name(), base.getTitle());
        String version = nextTemplateVersion(template.getScenario());
        PromptTemplateVersion draft = newVersion(template, version, PromptTemplateStatus.DRAFT, title,
                request.variables() == null ? readList(base.getVariableJson()) : request.variables(),
                request.outputSchema() == null ? readMap(base.getOutputSchemaJson()) : request.outputSchema(),
                request.safetyRules() == null ? readList(base.getSafetyRulesJson()) : request.safetyRules(),
                content, textOrDefault(request.editNote(), "draft edited from " + base.getTemplateVersion()));
        templateVersionRepository.save(draft);
        template.setTemplateVersion(version);
        template.setTitle(title);
        template.setTemplateBody(content);
        template.setActive(false);
        template.setVersionNote(draft.getVersionNote());
        return toTemplateResponse(template);
    }

    @Transactional(readOnly = true)
    public List<PromptTemplateVersionResponse> promptTemplateVersions(Long templateId, PromptTemplateStatus status) {
        requireTemplate(templateId);
        List<PromptTemplateVersion> versions = status == null
                ? templateVersionRepository.findByTemplateIdOrderByIdDesc(templateId)
                : templateVersionRepository.findByTemplateIdAndStatusOrderByIdDesc(templateId, status);
        return versions.stream().map(this::toTemplateVersionResponse).toList();
    }

    @Transactional
    public PromptTemplateResponse publishPromptTemplate(Long templateId, PromptTemplatePublishRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_PROMPT_TEMPLATE_PUBLISH",
                "prompt:" + templateId + ":" + request.version() + ":publish",
                request, PromptTemplateResponse.class, () -> doPublishPromptTemplate(templateId, request));
    }

    private PromptTemplateResponse doPublishPromptTemplate(Long templateId, PromptTemplatePublishRequest request) {
        PromptTemplateDefinition template = requireTemplate(templateId);
        PromptTemplateVersion target = templateVersionRepository
                .findByTemplateIdAndTemplateVersion(templateId, request.version())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt version not found"));
        validateContent(target.getTemplateBody());
        templateVersionRepository.findByTemplateIdAndStatusOrderByIdDesc(templateId, PromptTemplateStatus.PUBLISHED)
                .forEach(version -> {
                    version.setStatus(PromptTemplateStatus.DISABLED);
                    version.setDisabledAt(LocalDateTime.now());
                });
        target.setStatus(PromptTemplateStatus.PUBLISHED);
        target.setPublishedAt(LocalDateTime.now());
        target.setPublishedBy(textOrDefault(request.publishedBy(), "admin"));
        target.setVersionNote(textOrDefault(request.publishNote(), target.getVersionNote()));
        target.setValidationReportJson(write(Map.of(
                "status", "PASS",
                "sampleCount", request.validationSampleIds() == null ? 0 : request.validationSampleIds().size(),
                "checkedAt", LocalDateTime.now().toString())));
        templateRepository.findByScenarioOrderByIdDesc(template.getScenario()).forEach(existing -> {
            if (!existing.getId().equals(template.getId())) {
                existing.setActive(false);
            }
        });
        template.setTemplateVersion(target.getTemplateVersion());
        template.setTitle(target.getTitle());
        template.setTemplateBody(target.getTemplateBody());
        template.setActive(true);
        template.setOwner(target.getPublishedBy());
        template.setVersionNote(target.getVersionNote());
        publishPromptTemplateEvent(template, target, "publish");
        return toTemplateResponse(template);
    }

    @Transactional
    public PromptTemplateResponse rollbackPromptTemplate(Long templateId, PromptTemplateRollbackRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_PROMPT_TEMPLATE_ROLLBACK",
                "prompt:" + templateId + ":rollback:" + request.targetVersion(),
                request, PromptTemplateResponse.class, () -> doRollbackPromptTemplate(templateId, request));
    }

    private PromptTemplateResponse doRollbackPromptTemplate(Long templateId, PromptTemplateRollbackRequest request) {
        PromptTemplateDefinition template = requireTemplate(templateId);
        PromptTemplateVersion target = templateVersionRepository
                .findByTemplateIdAndTemplateVersion(templateId, request.targetVersion())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt version not found"));
        String previous = template.getTemplateVersion();
        templateVersionRepository.findByTemplateIdAndStatusOrderByIdDesc(templateId, PromptTemplateStatus.PUBLISHED)
                .forEach(version -> {
                    version.setStatus(PromptTemplateStatus.ROLLED_BACK);
                    version.setDisabledAt(LocalDateTime.now());
                    version.setRollbackFrom(target.getTemplateVersion());
                });
        target.setStatus(PromptTemplateStatus.PUBLISHED);
        target.setPublishedAt(LocalDateTime.now());
        target.setPublishedBy("rollback");
        target.setRollbackFrom(previous);
        target.setVersionNote(textOrDefault(request.reason(), "rollback from " + previous));
        template.setTemplateVersion(target.getTemplateVersion());
        template.setTitle(target.getTitle());
        template.setTemplateBody(target.getTemplateBody());
        template.setActive(true);
        template.setVersionNote(target.getVersionNote());
        publishPromptTemplateEvent(template, target, "rollback");
        return toTemplateResponse(template);
    }

    @Transactional
    public PromptTemplateResponse disablePromptTemplate(Long templateId, PromptTemplateDisableRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_PROMPT_TEMPLATE_DISABLE",
                "prompt:" + templateId + ":disable:" + textOrDefault(request.version(), "active"),
                request, PromptTemplateResponse.class, () -> doDisablePromptTemplate(templateId, request));
    }

    private PromptTemplateResponse doDisablePromptTemplate(Long templateId, PromptTemplateDisableRequest request) {
        PromptTemplateDefinition template = requireTemplate(templateId);
        String targetVersion = textOrDefault(request.version(), template.getTemplateVersion());
        PromptTemplateVersion version = templateVersionRepository
                .findByTemplateIdAndTemplateVersion(templateId, targetVersion)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt version not found"));
        Long replacementTemplateId = request.replacementTemplateId();
        if (version.getStatus() == PromptTemplateStatus.PUBLISHED
                && (replacementTemplateId == null || replacementTemplateId.equals(templateId))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "active prompt requires replacement before disable");
        }
        PromptTemplateDefinition replacement = null;
        PromptTemplateVersion replacementVersion = null;
        if (replacementTemplateId != null && !replacementTemplateId.equals(templateId)) {
            replacement = requireTemplate(replacementTemplateId);
            if (replacement.getScenario() != template.getScenario()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "replacement prompt template must belong to the same scenario");
            }
            replacementVersion = templateVersionRepository
                    .findFirstByTemplateIdOrderByIdDesc(replacementTemplateId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.STATE_CONFLICT,
                            "replacement prompt template has no publishable version"));
            validateContent(replacementVersion.getTemplateBody());
        }
        version.setStatus(PromptTemplateStatus.DISABLED);
        version.setDisabledAt(LocalDateTime.now());
        version.setVersionNote(textOrDefault(request.reason(), version.getVersionNote()));
        if (version.getTemplateVersion().equals(template.getTemplateVersion())) {
            template.setActive(false);
            template.setVersionNote(version.getVersionNote());
        }
        if (replacement != null) {
            activateReplacementTemplate(replacement, replacementVersion);
        }
        return toTemplateResponse(template);
    }

    private void activateReplacementTemplate(PromptTemplateDefinition template, PromptTemplateVersion target) {
        LocalDateTime now = LocalDateTime.now();
        templateVersionRepository.findByTemplateIdAndStatusOrderByIdDesc(template.getId(),
                        PromptTemplateStatus.PUBLISHED)
                .stream()
                .filter(existing -> !Objects.equals(existing.getId(), target.getId()))
                .forEach(existing -> {
                    existing.setStatus(PromptTemplateStatus.DISABLED);
                    existing.setDisabledAt(now);
                });
        target.setStatus(PromptTemplateStatus.PUBLISHED);
        target.setPublishedAt(now);
        target.setPublishedBy(textOrDefault(target.getPublishedBy(), "replacement"));
        target.setDisabledAt(null);
        template.setTemplateVersion(target.getTemplateVersion());
        template.setTitle(target.getTitle());
        template.setTemplateBody(target.getTemplateBody());
        template.setActive(true);
        template.setOwner(target.getPublishedBy());
        template.setVersionNote(target.getVersionNote());
        templateRepository.findByScenarioOrderByIdDesc(template.getScenario()).forEach(existing -> {
            if (!Objects.equals(existing.getId(), template.getId())) {
                existing.setActive(false);
            }
        });
        publishPromptTemplateEvent(template, target, "activate-replacement");
    }

    @Transactional
    public AiStreamSessionResponse createStreamSession(AiStreamCreateRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_STREAM_CREATE", businessKey(request),
                request, AiStreamSessionResponse.class, () -> doCreateStreamSession(request));
    }

    @Transactional
    public AiStreamSessionResponse createStreamSession(CurrentUserInfo currentUser, AiStreamCreateRequest request,
            String idempotencyKey) {
        requireScenarioAccess(currentUser, request.scenario());
        AiStreamCreateRequest scoped = scopeStreamRequest(currentUser, request);
        return idempotencyService.execute(idempotencyKey, "AI_STREAM_CREATE", businessKey(scoped),
                scoped, AiStreamSessionResponse.class, () -> doCreateStreamSession(scoped));
    }

    private AiStreamSessionResponse doCreateStreamSession(AiStreamCreateRequest request) {
        validateStreamBusiness(request);
        PromptTemplateDefinition template = templateFor(request.scenario());
        var rag = knowledgeApplicationService.query(request.scenario(), ragKeyword(new AiSceneRequest(
                request.scenario(), request.businessType(), request.businessId(), request.patientId(),
                request.operatorStaffId(), request.input())), 3);
        Map<String, Object> ragContext = ragContext(rag);

        AiInteractionRecord record = new AiInteractionRecord();
        record.setRecordNo(nextNo("AIR"));
        record.setScenario(request.scenario());
        record.setBusinessType(request.businessType());
        record.setBusinessId(request.businessId());
        record.setPatientId(request.patientId());
        record.setOperatorStaffId(request.operatorStaffId());
        record.setPromptVersion(template.getTemplateVersion());
        record.setMode(AiCallMode.SPRING_AI);
        record.setStatus(AiCallStatus.STREAMING);
        record.setInputSnapshot(write(request.input() == null ? Map.of() : request.input()));
        record.setResultJson(write(Map.of()));
        record.setWarningJson(write(rag.warnings()));
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("springAiBoundary", springAiBoundaryMetadata());
        metadata.put("rag", rag.metadata());
        metadata.put("ragHits", rag.hits());
        metadata.put("ragContext", ragContext);
        metadata.put("ragContextUsed", rag.hit());
        record.setMetadataJson(write(metadata));
        record.setRagHit(rag.hit());
        record.setRagSummary(rag.hit()
                ? "RAG_HIT: " + rag.hits().size() + " knowledge chunks matched active vector index"
                : "RAG_MISSED: active vector index returned no knowledge chunks");
        recordRepository.save(record);

        AiStreamSession session = new AiStreamSession();
        session.setSessionNo(nextNo("AIS"));
        session.setAiRecordId(record.getId());
        session.setScenario(request.scenario());
        session.setStatus(AiStreamStatus.OPEN);
        session.setStreamAccessToken(issueStreamAccessToken());
        session.setBusinessType(request.businessType());
        session.setBusinessId(request.businessId());
        session.setPatientId(request.patientId());
        session.setOperatorStaffId(request.operatorStaffId());
        streamSessionRepository.save(session);

        if (!"MANUAL".equalsIgnoreCase(request.streamMode())) {
            String sessionNo = session.getSessionNo();
            AiModelRequest modelRequest = new AiModelRequest(request.scenario(), template.getTemplateBody(),
                    template.getTemplateVersion(), request.input() == null ? Map.of() : request.input(),
                    ragContext);
            var ragWarnings = rag.warnings();
            var ragMetadata = rag.metadata();
            var ragHits = rag.hits();
            // The worker opens its own transaction and looks the session up by business key; starting
            // it before this transaction commits makes it miss the row and hang the session.
            AfterCommitExecutor.run(() -> startModelStream(sessionNo, modelRequest, ragWarnings, ragMetadata,
                    ragHits, ragContext));
        }

        return toStreamResponse(session);
    }

    private void validateStreamBusiness(AiStreamCreateRequest request) {
        if (request.scenario() != AiScenario.MEDICAL_RECORD_DRAFT) {
            return;
        }
        if (!"VISIT".equals(request.businessType()) || request.businessId() == null
                || request.businessId().isBlank() || request.patientId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "medical record AI stream requires VISIT business with numeric id and patientId");
        }
        try {
            Long.parseLong(request.businessId().trim());
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "medical record AI stream businessId must be numeric");
        }
    }

    private void startModelStream(String sessionNo, AiModelRequest modelRequest, List<String> ragWarnings,
            Map<String, Object> ragMetadata, Object ragHits, Map<String, Object> ragContext) {
        AtomicReference<Future<?>> self = new AtomicReference<>();
        AtomicBoolean finished = new AtomicBoolean(false);
        Future<?> future = streamExecutor.submit(() -> {
            try {
                if (isStreamCancelled(sessionNo, self)) {
                    return;
                }
                AiModelResult modelResult = aiModelAdapter.stream(modelRequest,
                        chunk -> {
                            if (isStreamCancelled(sessionNo, self)) {
                                throw new CancellationException("AI stream session cancelled: " + sessionNo);
                            }
                            transactionTemplate.executeWithoutResult(status ->
                                    appendChunkInTransaction(sessionNo, chunk, false, null, false));
                        });
                if (isStreamCancelled(sessionNo, self)) {
                    return;
                }
                transactionTemplate.executeWithoutResult(status ->
                        completeStreamFromModel(sessionNo, modelResult, ragWarnings, ragMetadata, ragHits, ragContext));
                aiMetricsRecorder.record(modelRequest.scenario(), modelResult.mode(), modelResult.status());
            } catch (RuntimeException ex) {
                if (isStreamCancellation(sessionNo, self, ex)) {
                    log.info("AI stream cancelled before completion session={}", sessionNo);
                    return;
                }
                log.warn("AI stream unavailable, completing degraded stream session={} scenario={}",
                        sessionNo, modelRequest.scenario(), ex);
                AiModelResult fallback = degradedModelResult(modelRequest, ex);
                transactionTemplate.executeWithoutResult(status -> {
                    appendChunkInTransaction(sessionNo, String.valueOf(fallback.result().get("streamFinal")),
                            false, null, false);
                    completeStreamFromModel(sessionNo, fallback, ragWarnings, ragMetadata, ragHits, ragContext);
                });
                aiMetricsRecorder.record(modelRequest.scenario(), fallback.mode(), fallback.status());
            } finally {
                finished.set(true);
                Future<?> current = self.get();
                if (current == null) {
                    activeStreams.remove(sessionNo);
                } else {
                    activeStreams.remove(sessionNo, current);
                }
            }
        });
        self.set(future);
        activeStreams.put(sessionNo, future);
        if (finished.get()) {
            activeStreams.remove(sessionNo, future);
        }
    }

    private boolean isStreamCancellation(String sessionNo, AtomicReference<Future<?>> self, RuntimeException ex) {
        if (ex instanceof CancellationException) {
            return true;
        }
        return isStreamCancelled(sessionNo, self);
    }

    private boolean isStreamCancelled(String sessionNo, AtomicReference<Future<?>> self) {
        Future<?> current = self.get();
        if (current != null && current.isCancelled()) {
            return true;
        }
        if (Thread.currentThread().isInterrupted()) {
            return true;
        }
        return streamSessionRepository.findBySessionNo(sessionNo)
                .map(session -> session.getStatus() == AiStreamStatus.CANCELLED)
                .orElse(false);
    }

    @Transactional
    public AiStreamSessionResponse appendChunk(String sessionNo, AiStreamChunkRequest request, String idempotencyKey) {
        return appendChunk(sessionNo, request, null, idempotencyKey);
    }

    @Transactional
    public AiStreamSessionResponse appendChunk(String sessionNo, AiStreamChunkRequest request, String traceId,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_STREAM_APPEND", "stream:" + sessionNo,
                Map.of("sessionNo", sessionNo, "request", request), AiStreamSessionResponse.class,
                () -> doAppendChunk(sessionNo, request, traceId));
    }

    @Transactional
    public AiStreamSessionResponse appendChunk(CurrentUserInfo currentUser, String sessionNo,
            AiStreamChunkRequest request, String traceId, String idempotencyKey) {
        requireStreamAccess(currentUser, requireSession(sessionNo));
        return appendChunk(sessionNo, request, traceId, idempotencyKey);
    }

    private AiStreamSessionResponse doAppendChunk(String sessionNo, AiStreamChunkRequest request, String traceId) {
        appendChunkInTransaction(sessionNo, request.content(), Boolean.TRUE.equals(request.finalChunk()), traceId, true);
        return toStreamResponse(requireSession(sessionNo));
    }

    private void appendChunkInTransaction(String sessionNo, String content, boolean finalChunk, String traceId,
            boolean publishOnFinal) {
        AiStreamSession session = requireSession(sessionNo);
        if (session.getStatus() != AiStreamStatus.OPEN) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "stream session is not open");
        }
        List<AiStreamFragment> existing = streamFragmentRepository.findByStreamSessionIdOrderBySequenceNoAsc(session.getId());
        AiStreamFragment fragment = new AiStreamFragment();
        fragment.setStreamSessionId(session.getId());
        fragment.setSequenceNo(existing.size() + 1);
        fragment.setContent(content);
        fragment.setFinalChunk(finalChunk);
        fragment.setEventType(fragment.isFinalChunk() ? "final" : "chunk");
        fragment.setChecksum(sha256(fragment.getSequenceNo() + ":" + fragment.getContent()));
        streamFragmentRepository.save(fragment);

        if (fragment.isFinalChunk() && publishOnFinal) {
            List<AiStreamFragment> all = new ArrayList<>(existing);
            all.add(fragment);
            String finalText = all.stream().map(AiStreamFragment::getContent).reduce("", String::concat);
            session.setStatus(AiStreamStatus.COMPLETED);
            session.setFinalResult(finalText);
            session.setCompletedAt(LocalDateTime.now());
            AiInteractionRecord record = requireRecord(session.getAiRecordId());
            record.setStatus(AiCallStatus.COMPLETED);
            record.setCompletedAt(LocalDateTime.now());
            Map<String, Object> finalResult = readMap(record.getResultJson());
            finalResult.put("streamFinal", finalText);
            finalResult.put("finalVersion", 1);
            finalResult.put("streamChecksum", sha256(finalText));
            record.setResultJson(write(finalResult));
            publishAiStreamCompleted(record, session, finalText, finalResult, traceId);
        }
    }

    private void completeStreamFromModel(String sessionNo, AiModelResult modelResult, List<String> ragWarnings,
            Map<String, Object> ragMetadata, Object ragHits, Map<String, Object> ragContext) {
        AiStreamSession session = requireSession(sessionNo);
        if (session.getStatus() != AiStreamStatus.OPEN) {
            return;
        }
        List<AiStreamFragment> existing = streamFragmentRepository.findByStreamSessionIdOrderBySequenceNoAsc(session.getId());
        String finalText = existing.stream().map(AiStreamFragment::getContent).reduce("", String::concat);
        if (existing.isEmpty() && modelResult.result().get("streamFinal") != null) {
            finalText = modelResult.result().get("streamFinal").toString();
            appendChunkInTransaction(sessionNo, finalText, false, null, false);
            existing = streamFragmentRepository.findByStreamSessionIdOrderBySequenceNoAsc(session.getId());
        }
        if (existing.stream().noneMatch(AiStreamFragment::isFinalChunk)) {
            appendChunkInTransaction(sessionNo, "", true, null, false);
        }

        session.setStatus(AiStreamStatus.COMPLETED);
        session.setFinalResult(finalText);
        session.setCompletedAt(LocalDateTime.now());
        AiInteractionRecord record = requireRecord(session.getAiRecordId());
        record.setMode(modelResult.mode());
        record.setStatus(modelResult.status() == AiCallStatus.DEGRADED ? AiCallStatus.DEGRADED : AiCallStatus.COMPLETED);
        record.setCompletedAt(LocalDateTime.now());
        Map<String, Object> finalResult = new LinkedHashMap<>(modelResult.result());
        finalResult.put("streamFinal", finalText);
        finalResult.put("finalVersion", 1);
        finalResult.put("streamChecksum", sha256(finalText));
        record.setResultJson(write(finalResult));
        List<String> warnings = new ArrayList<>(modelResult.warnings());
        warnings.addAll(ragWarnings.stream().filter(warning -> !warnings.contains(warning)).toList());
        record.setWarningJson(write(warnings));
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("rag", ragMetadata);
        metadata.put("ragHits", ragHits);
        metadata.put("ragContext", ragContext);
        metadata.put("ragContextUsed", Boolean.TRUE.equals(ragContext.get("hit")));
        record.setMetadataJson(write(metadata));
        publishAiStreamCompleted(record, session, finalText, finalResult, null);
    }

    private void failStream(String sessionNo, RuntimeException ex) {
        AiStreamSession session = requireSession(sessionNo);
        if (session.getStatus() != AiStreamStatus.OPEN) {
            return;
        }
        session.setStatus(AiStreamStatus.FAILED);
        session.setFailureReason(ex.getMessage());
        AiInteractionRecord record = requireRecord(session.getAiRecordId());
        record.setStatus(AiCallStatus.FAILED);
        Map<String, Object> result = new LinkedHashMap<>(readMap(record.getResultJson()));
        result.put("failureReason", ex.getMessage());
        record.setResultJson(write(result));
    }

    private AiModelResult degradedModelResult(AiModelRequest request, RuntimeException ex) {
        Map<String, Object> result = degradedResult(request);
        String safeReason = sanitizeModelFailure(ex);
        result.put("degraded", true);
        result.put("manualFallback", true);
        result.put("doctorReviewRequired", true);
        result.put("failureReason", safeReason);
        result.put("streamFinal", degradedStreamText(request.scenario(), result));

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", "fallback");
        metadata.put("model", "simulated-degraded-response");
        metadata.put("promptVersion", request.promptVersion());
        metadata.put("scenario", request.scenario().name());
        metadata.put("ragContextUsed", Boolean.TRUE.equals(request.ragContext().get("hit")));
        metadata.put("fallbackReason", safeReason);
        metadata.put("springAiBoundary", springAiBoundaryMetadata());

        return new AiModelResult(result, List.of("AI_PROVIDER_UNAVAILABLE: " + safeReason,
                "已启用本地降级结果，业务可继续，但必须由对应角色人工确认。"),
                metadata, AiCallMode.DEGRADED, AiCallStatus.DEGRADED);
    }

    private Map<String, Object> degradedResult(AiModelRequest request) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("promptVersion", request.promptVersion());
        result.put("ragEvidence", request.ragContext().getOrDefault("hits", List.of()));
        switch (request.scenario()) {
            case TRIAGE -> {
                result.put("recommendedDepartment", "呼吸内科");
                result.put("recommendedDepartmentName", "呼吸内科");
                result.put("departmentName", "呼吸内科");
                result.put("recommendedDoctors", List.of());
                result.put("urgency", "MEDIUM");
                result.put("urgencyLevel", "MEDIUM");
                result.put("reason", "AI 服务暂不可用，系统根据常见呼吸道症状规则给出保守分诊建议，患者可继续手动选择科室和医生。");
                result.put("reasons", List.of("降级规则仅用于挂号辅助，不替代医生诊断。"));
            }
            case PRE_CONSULTATION_CHAT -> {
                result.put("summary", "AI 预问诊服务暂不可用，请患者补充主诉、症状持续时间、既往史和过敏史，医生初诊时人工核对。");
                result.put("nextQuestions", List.of("症状从什么时候开始？", "是否发热、胸闷或呼吸困难？", "是否有药物过敏史？"));
            }
            case DIAGNOSTIC_ASSIST -> {
                String context = write(request.input());
                String diagnosisName = looksLikeUpperRespiratoryInfection(context) ? "急性上呼吸道感染" : "待医生确认诊断";
                result.put("diagnosticReferences", List.of(diagnosisName, "急性咽炎"));
                result.put("diagnosisCode", diagnosisCodeFor(diagnosisName));
                result.put("diagnosisName", diagnosisName);
                result.put("diagnosis", diagnosisName);
                result.put("diagnosticBasis", diagnosticBasisFor(diagnosisName));
                result.put("medicalRecordDiagnosis", medicalRecordDiagnosisFor(diagnosisName, context));
                result.put("treatmentAdvice", treatmentAdviceFor(diagnosisName));
                result.put("treatmentPlan", result.get("treatmentAdvice"));
                result.put("riskWarnings", List.of("若出现高热、胸痛、呼吸困难、咯血等红旗征象，应由医生升级评估。"));
            }
            case ORDER_SUGGESTION -> {
                result.put("diagnosticReferences", List.of("急性上呼吸道感染"));
                result.put("examSuggestions", List.of(Map.of("itemName", "胸片正侧位",
                        "reason", "存在咳嗽、低热等呼吸道症状时可作为基础影像筛查，需医生确认适应证。")));
                result.put("labSuggestions", List.of(Map.of("itemName", "血常规",
                        "reason", "评估感染线索，需结合临床表现判断。")));
                result.put("treatmentSuggestions", List.of(Map.of("itemName", "雾化吸入",
                        "reason", "咳嗽咽部不适明显时可作为对症处置，需医生确认。")));
                result.put("safetyWarnings", List.of("检查、检验、处置申请必须经医生审核确认后才能收费执行。"));
            }
            case PRESCRIPTION_REVIEW -> {
                result.put("riskLevel", "LOW");
                result.put("medicationSuggestions", "AI 审核暂不可用，系统未发现模板级明显禁忌；请医生人工核对诊断、过敏史、剂量、频次、疗程和相互作用。");
                result.put("interactionWarnings", "降级结果不能确认全部药物相互作用，若存在合并用药请人工复核。");
                result.put("checkItems", List.of("适应证与诊断匹配", "剂量/频次/疗程核对", "过敏史和禁忌证核对", "药物相互作用核对"));
                result.put("treatmentAdvice", "处方内容必须由医生最终确认后才能进入支付和发药流程。");
            }
            case MEDICAL_RECORD_DRAFT -> {
                result.put("chiefComplaint", textFromInput(request.input(), "chiefComplaint", ""));
                result.put("presentIllness", textFromInput(request.input(), "presentIllness", ""));
                result.put("pastHistory", textFromInput(request.input(), "pastHistory", ""));
                result.put("physicalExam", textFromInput(request.input(), "physicalExam", ""));
                result.put("auxiliaryExamSummary", textFromInput(request.input(), "auxiliaryExamSummary", ""));
                result.put("examSummary", textFromInput(request.input(), "auxiliaryExamSummary", ""));
                result.put("labSummary", textFromInput(request.input(), "auxiliaryExamSummary", ""));
                result.put("treatmentSummary", textFromInput(request.input(), "treatmentSummary", ""));
                result.put("diagnosis", textFromInput(request.input(), "diagnosis", ""));
                result.put("treatmentAdvice", textFromInput(request.input(), "treatmentAdvice", ""));
                result.put("treatmentPlan", textFromInput(request.input(), "treatmentAdvice", ""));
                result.put("doctorConfirmationRequired", true);
            }
            case EXAMINATION_REPORT_ASSIST -> {
                result.put("impression", "AI 初步检查报告暂不可用，请检查医生根据检查所见录入最终报告。");
                result.put("doctorReviewRequired", true);
            }
            case LAB_REPORT_ASSIST -> {
                result.put("summary", "AI 初步检验报告暂不可用，请检验医生结合参考范围和临床表现复核。");
                result.put("doctorReviewRequired", true);
            }
            case IMAGE_ANALYSIS -> {
                result.put("findingText", "影像 AI 暂不可用，请检查医生根据影像所见人工录入分析。");
                result.put("riskLevel", "UNKNOWN");
                result.put("doctorReviewRequired", true);
            }
            case SCHEDULE_SUGGESTION -> {
                result.put("suggestionType", "DEGRADED_BALANCED_DRAFT");
                result.put("recommendedSlots", List.of());
                result.put("conflicts", List.of());
                result.put("balanceReasons", List.of("AI 服务暂不可用，系统按可挂号医生、接诊容量和日期范围生成待管理员确认的保守排班草案。"));
                result.put("adminReviewRequired", true);
            }
            default -> result.put("summary", "AI 服务暂不可用，已生成降级结果，请人工复核后继续。");
        }
        return result;
    }

    private String degradedStreamText(AiScenario scenario, Map<String, Object> result) {
        Object summary = result.get("summary");
        if (summary != null && !summary.toString().isBlank()) {
            return summary.toString();
        }
        return switch (scenario) {
            case TRIAGE -> "AI 分诊暂不可用，已按规则给出保守科室建议，可继续手动选择挂号。";
            case PRESCRIPTION_REVIEW -> "AI 处方审核暂不可用，请医生人工核对后确认处方。";
            case MEDICAL_RECORD_DRAFT -> "AI 病历生成暂不可用，请医生按结构化字段人工整理并确认。";
            case SCHEDULE_SUGGESTION -> "AI 排班暂不可用，已生成需管理员确认的保守排班草案。";
            default -> "AI 服务暂不可用，已启用降级结果，请人工复核后继续。";
        };
    }

    private String textFromInput(Map<String, Object> input, String key, String defaultValue) {
        Object value = input == null ? null : input.get(key);
        if ((value == null || value.toString().isBlank()) && input != null && input.get("doctorProvidedContext") instanceof Map<?, ?> context) {
            value = context.get(key);
        }
        if ((value == null || value.toString().isBlank()) && input != null && input.get("doctorProvidedContent") instanceof Map<?, ?> content) {
            value = content.get(key);
        }
        if (value == null || value.toString().isBlank()) {
            return defaultValue;
        }
        return value.toString();
    }

    private boolean looksLikeUpperRespiratoryInfection(String context) {
        return context != null && (context.contains("上呼吸道感染") || context.contains("普通感冒")
                || context.contains("咳嗽") || context.contains("咽痛") || context.contains("低热"));
    }

    private String diagnosisCodeFor(String diagnosisName) {
        if (diagnosisName != null && (diagnosisName.contains("上呼吸道感染")
                || diagnosisName.contains("普通感冒") || diagnosisName.contains("急性咽炎"))) {
            return "J06.9";
        }
        return "";
    }

    private String diagnosticBasisFor(String diagnosisName) {
        if (diagnosisName != null && diagnosisName.contains("上呼吸道感染")) {
            return "结合咳嗽、咽痛、低热等主诉，以及已回流的检查/检验和处置记录，优先考虑急性上呼吸道感染；仍需医生结合查体最终确认。";
        }
        return "需医生结合主诉、现病史、体格检查、检查/检验结果和处置反应进行最终确认。";
    }

    private String medicalRecordDiagnosisFor(String diagnosisName, String context) {
        if (diagnosisName != null && diagnosisName.contains("上呼吸道感染")) {
            String infectionEvidence = context != null && context.contains("血常规") ? "血常规结果已回流，暂无明确细菌感染证据。" : "";
            return "急性上呼吸道感染。" + infectionEvidence + "建议结合当前检查/检验摘要、处置摘要和病程变化继续随访。";
        }
        return diagnosisName;
    }

    private String treatmentAdviceFor(String diagnosisName) {
        if (diagnosisName != null && (diagnosisName.contains("上呼吸道感染")
                || diagnosisName.contains("普通感冒") || diagnosisName.contains("急性咽炎"))) {
            return "建议休息、多饮水，继续观察体温和咳嗽咽痛变化；可给予对症治疗，暂不常规使用抗生素。如出现持续高热、胸闷气促、症状加重或数日不缓解，需及时复诊。";
        }
        return "请医生结合检查/检验结果、处置反应和患者个体情况制定处理意见，并告知复诊指征。";
    }

    private String sanitizeModelFailure(RuntimeException ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = ex.getClass().getSimpleName();
        }
        String normalized = message.replaceAll("(?i)sk-[a-z0-9_-]+", "sk-***");
        return normalized.length() > 240 ? normalized.substring(0, 240) : normalized;
    }

    @Transactional(readOnly = true)
    public AiStreamSessionResponse streamStatus(String sessionNo) {
        return toStreamResponse(requireSession(sessionNo));
    }

    @Transactional(readOnly = true)
    public AiStreamSessionResponse streamStatus(CurrentUserInfo currentUser, String sessionNo) {
        AiStreamSession session = requireSession(sessionNo);
        requireStreamAccess(currentUser, session);
        return toStreamResponse(session);
    }

    @Transactional(readOnly = true)
    public AiStreamSessionResponse streamStatusWithReadToken(String sessionNo, String streamAccessToken) {
        AiStreamSession session = requireStreamAccess(sessionNo, streamAccessToken);
        return toStreamResponse(session);
    }

    @Transactional(readOnly = true)
    public List<AiStreamChunkResponse> streamChunks(String sessionNo, Integer afterSequence) {
        AiStreamSession session = requireSession(sessionNo);
        int cursor = afterSequence == null ? 0 : Math.max(afterSequence, 0);
        return streamFragmentRepository
                .findByStreamSessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(session.getId(), cursor)
                .stream()
                .map(this::toStreamChunkResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AiStreamChunkResponse> streamChunks(CurrentUserInfo currentUser, String sessionNo, Integer afterSequence) {
        AiStreamSession session = requireSession(sessionNo);
        requireStreamAccess(currentUser, session);
        int cursor = afterSequence == null ? 0 : Math.max(afterSequence, 0);
        return streamFragmentRepository
                .findByStreamSessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(session.getId(), cursor)
                .stream()
                .map(this::toStreamChunkResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AiStreamChunkResponse> streamChunksWithReadToken(String sessionNo, String streamAccessToken,
            Integer afterSequence) {
        AiStreamSession session = requireStreamAccess(sessionNo, streamAccessToken);
        int cursor = afterSequence == null ? 0 : Math.max(afterSequence, 0);
        return streamFragmentRepository
                .findByStreamSessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(session.getId(), cursor)
                .stream()
                .map(this::toStreamChunkResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public AiStreamFragmentsResponse streamFragments(String sessionNo, Integer fromSequence, Integer toSequence) {
        AiStreamSession session = requireSession(sessionNo);
        int cursor = fromSequence == null ? 0 : Math.max(fromSequence - 1, 0);
        List<AiStreamChunkResponse> fragments = streamFragmentRepository
                .findByStreamSessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(session.getId(), cursor)
                .stream()
                .filter(fragment -> toSequence == null || fragment.getSequenceNo() <= toSequence)
                .map(this::toStreamChunkResponse)
                .toList();
        int nextSequence = fragments.stream().mapToInt(AiStreamChunkResponse::sequenceNo).max().orElse(cursor) + 1;
        AiStreamStatus terminalStatus = session.getStatus() == AiStreamStatus.OPEN ? null : session.getStatus();
        return new AiStreamFragmentsResponse(session.getId(), session.getSessionNo(), fragments, nextSequence,
                false, terminalStatus);
    }

    @Transactional(readOnly = true)
    public AiStreamFragmentsResponse streamFragments(CurrentUserInfo currentUser, String sessionNo, Integer fromSequence,
            Integer toSequence) {
        requireStreamAccess(currentUser, requireSession(sessionNo));
        return streamFragments(sessionNo, fromSequence, toSequence);
    }

    @Transactional(readOnly = true)
    public AiStreamFinalResultResponse streamFinalResult(String sessionNo) {
        AiStreamSession session = requireSession(sessionNo);
        AiInteractionRecord record = requireRecord(session.getAiRecordId());
        if (session.getStatus() != AiStreamStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "stream session has no final result");
        }
        Map<String, Object> result = readMap(record.getResultJson());
        Integer finalVersion = result.get("finalVersion") instanceof Number number ? number.intValue() : 1;
        return new AiStreamFinalResultResponse(record.getId(), record.getRecordNo(), session.getId(),
                session.getSessionNo(), session.getScenario(), session.getStatus(), finalVersion,
                session.getFinalResult(), result, sha256(session.getFinalResult()));
    }

    @Transactional(readOnly = true)
    public AiStreamFinalResultResponse streamFinalResult(CurrentUserInfo currentUser, String sessionNo) {
        requireStreamAccess(currentUser, requireSession(sessionNo));
        return streamFinalResult(sessionNo);
    }

    @Transactional
    public AiStreamSessionResponse renewReadToken(String sessionNo, AiStreamReadTokenRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_STREAM_READ_TOKEN", "stream:" + sessionNo + ":read-token",
                Map.of("sessionNo", sessionNo, "request", request == null ? Map.of() : request),
                AiStreamSessionResponse.class, () -> doRenewReadToken(sessionNo, request));
    }

    @Transactional
    public AiStreamSessionResponse renewReadToken(CurrentUserInfo currentUser, String sessionNo,
            AiStreamReadTokenRequest request, String idempotencyKey) {
        requireStreamAccess(currentUser, requireSession(sessionNo));
        return renewReadToken(sessionNo, request, idempotencyKey);
    }

    private AiStreamSessionResponse doRenewReadToken(String sessionNo, AiStreamReadTokenRequest request) {
        AiStreamSession session = requireSession(sessionNo);
        if (request != null) {
            if (request.scenario() != null && request.scenario() != session.getScenario()) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "stream session scene mismatch");
            }
            if (request.businessType() != null && session.getBusinessType() != null
                    && !request.businessType().equals(session.getBusinessType())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "stream session business type mismatch");
            }
            if (request.businessId() != null && session.getBusinessId() != null
                    && !request.businessId().equals(session.getBusinessId())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "stream session business id mismatch");
            }
        }
        session.setStreamAccessToken(issueStreamAccessToken());
        return toStreamResponse(session);
    }

    @Transactional
    public AiStreamSessionResponse cancelStreamSession(String sessionNo, AiStreamCancelRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AI_STREAM_CANCEL", "stream:" + sessionNo + ":cancel",
                Map.of("sessionNo", sessionNo, "reason", request == null ? "" : textOrDefault(request.reason(), "")),
                AiStreamSessionResponse.class, () -> doCancelStreamSession(sessionNo, request));
    }

    @Transactional
    public AiStreamSessionResponse cancelStreamSession(CurrentUserInfo currentUser, String sessionNo,
            AiStreamCancelRequest request, String idempotencyKey) {
        requireStreamAccess(currentUser, requireSession(sessionNo));
        return cancelStreamSession(sessionNo, request, idempotencyKey);
    }

    private AiStreamSessionResponse doCancelStreamSession(String sessionNo, AiStreamCancelRequest request) {
        AiStreamSession session = requireSession(sessionNo);
        if (session.getStatus() == AiStreamStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "completed stream cannot be cancelled");
        }
        Future<?> active = activeStreams.remove(sessionNo);
        if (active != null) {
            active.cancel(true);
        }
        if (session.getStatus() != AiStreamStatus.CANCELLED) {
            session.setStatus(AiStreamStatus.CANCELLED);
            session.setCancelledAt(LocalDateTime.now());
            session.setFailureReason(textOrDefault(request == null ? null : request.reason(), "cancelled"));
            AiInteractionRecord record = requireRecord(session.getAiRecordId());
            record.setStatus(AiCallStatus.FAILED);
            Map<String, Object> result = new LinkedHashMap<>(readMap(record.getResultJson()));
            result.put("cancelled", true);
            result.put("cancelReason", session.getFailureReason());
            record.setResultJson(write(result));
        }
        return toStreamResponse(session);
    }

    private PromptTemplateDefinition templateFor(AiScenario scenario) {
        return templateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(scenario)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt template not found"));
    }

    private PromptTemplateDefinition requireTemplate(Long templateId) {
        return templateRepository.findById(templateId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt template not found"));
    }

    private PromptTemplateVersion latestVersion(Long templateId) {
        return templateVersionRepository.findFirstByTemplateIdOrderByIdDesc(templateId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt version not found"));
    }

    private PromptTemplateVersion newVersion(PromptTemplateDefinition template, String version,
            PromptTemplateStatus status, String title, List<String> variables, Map<String, Object> outputSchema,
            List<String> safetyRules, String content, String note) {
        PromptTemplateVersion promptVersion = new PromptTemplateVersion();
        promptVersion.setTemplateId(template.getId());
        promptVersion.setScenario(template.getScenario());
        promptVersion.setTemplateVersion(version);
        promptVersion.setStatus(status);
        promptVersion.setTitle(title.trim());
        promptVersion.setVariableJson(write(variables == null ? List.of() : variables));
        promptVersion.setOutputSchemaJson(write(outputSchema == null ? Map.of() : outputSchema));
        promptVersion.setSafetyRulesJson(write(safetyRules == null ? List.of() : safetyRules));
        promptVersion.setTemplateBody(content.trim());
        promptVersion.setVersionNote(note);
        return promptVersion;
    }

    private String nextTemplateVersion(AiScenario scenario) {
        long next = templateVersionRepository.countByScenario(scenario) + 1L;
        return scenario.name().toLowerCase().replace('_', '-') + "-v" + next;
    }

    private PromptTemplateResponse toTemplateResponse(PromptTemplateDefinition template) {
        PromptTemplateVersion latest = templateVersionRepository.findFirstByTemplateIdOrderByIdDesc(template.getId())
                .orElse(null);
        PromptTemplateStatus status = template.isActive() ? PromptTemplateStatus.PUBLISHED
                : latest == null ? PromptTemplateStatus.DISABLED : latest.getStatus();
        return new PromptTemplateResponse(template.getId(), template.getScenario(), template.getTemplateVersion(),
                template.getTitle(), template.isActive(), status, template.isActive() ? template.getTemplateVersion() : null,
                latest == null ? template.getTemplateVersion() : latest.getTemplateVersion(), template.getOwner(),
                template.getUpdatedAt(), latest == null ? template.getVersionNote() : latest.getVersionNote());
    }

    private PromptTemplateVersionResponse toTemplateVersionResponse(PromptTemplateVersion version) {
        return new PromptTemplateVersionResponse(version.getId(), version.getTemplateVersion(), version.getStatus(),
                version.getTitle(), readList(version.getVariableJson()), readMap(version.getOutputSchemaJson()),
                readList(version.getSafetyRulesJson()), version.getTemplateBody(), version.getVersionNote(),
                readMap(version.getValidationReportJson()), version.getPublishedBy(), version.getPublishedAt(),
                version.getDisabledAt(), version.getRollbackFrom());
    }

    private void validateContent(String content) {
        if (content == null || content.isBlank() || content.length() < 8) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "prompt content is too short");
        }
    }

    private String textOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private void publishPromptTemplateEvent(PromptTemplateDefinition template, PromptTemplateVersion version,
            String action) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("templateId", template.getId());
        payload.put("scene", template.getScenario().name());
        payload.put("publishedVersion", version.getTemplateVersion());
        payload.put("publishedAt", LocalDateTime.now().toString());
        payload.put("publisherId", version.getPublishedBy());
        payload.put("action", action);
        outboxEventPublisher.publish("PromptTemplatePublishedEvent", "PromptTemplateDefinition", template.getId(),
                template.getVersion(), "ai.prompt-template.published.v1", "PROMPT_TEMPLATE",
                String.valueOf(template.getId()), version.getPublishedBy(), null,
                "prompt:" + template.getId() + ":" + version.getTemplateVersion() + ":" + action, payload);
    }

    private AiSceneResponse toSceneResponse(AiInteractionRecord record) {
        return new AiSceneResponse(record.getId(), record.getRecordNo(), record.getScenario(), record.getStatus(),
                record.getMode(), record.getPromptVersion(), record.isRagHit(), readMap(record.getResultJson()),
                readList(record.getWarningJson()), readMap(record.getMetadataJson()));
    }

    private Map<String, Object> springAiBoundaryMetadata() {
        // Report the target class: a proxied adapter would otherwise leak a CGLIB-generated name
        // into the persisted audit metadata.
        Class<?> targetClass = AopUtils.getTargetClass(aiModelAdapter);
        String adapterName = targetClass.getSimpleName();
        if (adapterName == null || adapterName.isBlank()) {
            adapterName = targetClass.getName();
        }
        return Map.of(
                "adapter", adapterName,
                "streamContract", "Spring AI adapter-backed stream session",
                "promptTemplate", org.springframework.ai.chat.prompt.PromptTemplate.class.getName());
    }

    private AiRecordSummaryResponse toRecordSummaryResponse(AiInteractionRecord record) {
        return new AiRecordSummaryResponse(record.getId(), record.getRecordNo(), record.getScenario(),
                record.getBusinessType(), record.getBusinessId(), record.getPromptVersion(), record.getMode(),
                record.getStatus(), record.isRagHit(), record.getCompletedAt());
    }

    private AiStreamSessionResponse toStreamResponse(AiStreamSession session) {
        List<AiStreamChunkResponse> chunks = streamFragmentRepository.findByStreamSessionIdOrderBySequenceNoAsc(session.getId())
                .stream()
                .map(this::toStreamChunkResponse)
                .toList();
        AiInteractionRecord record = requireRecord(session.getAiRecordId());
        String sseUrl = "/api/ai/stream-sessions/" + session.getSessionNo()
                + "/events?streamAccessToken=" + session.getStreamAccessToken();
        String streamStatusUrl = "/api/ai/stream-sessions/" + session.getSessionNo();
        String finalResultUrl = "/api/ai/stream-sessions/" + session.getSessionNo() + "/final-result";
        Map<String, Object> authClaims = new LinkedHashMap<>();
        authClaims.put("sessionId", session.getSessionNo());
        authClaims.put("ownerAccountId", session.getPatientId());
        authClaims.put("scene", session.getScenario().name());
        authClaims.put("businessObjectType", session.getBusinessType());
        authClaims.put("businessObjectId", session.getBusinessId());
        authClaims.put("scope", "ai.stream.read");
        authClaims.put("expiresAt", LocalDateTime.now().plus(STREAM_ACCESS_TOKEN_TTL).toString());
        return new AiStreamSessionResponse(record.getId(), record.getRecordNo(), session.getId(),
                session.getSessionNo(), session.getStatus(), sseUrl, session.getStreamAccessToken(),
                streamStatusUrl, finalResultUrl, session.getFinalResult(), chunks.size() + 1,
                session.getFailureReason(), authClaims, chunks);
    }

    private AiStreamChunkResponse toStreamChunkResponse(AiStreamFragment fragment) {
        return new AiStreamChunkResponse(fragment.getSequenceNo(), fragment.getEventType(), fragment.getContent(),
                fragment.isFinalChunk(), fragment.getChecksum());
    }

    private void publishAiStreamCompleted(AiInteractionRecord record, AiStreamSession session, String finalText,
            Map<String, Object> finalResult, String traceId) {
        String idempotencyKey = "ai-stream-completed:" + session.getSessionNo();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("aiRecordId", record.getId());
        payload.put("aiRecordNo", record.getRecordNo());
        payload.put("streamSessionId", session.getId());
        payload.put("streamSessionNo", session.getSessionNo());
        payload.put("scene", record.getScenario().name());
        payload.put("scenario", record.getScenario().name());
        payload.put("businessType", record.getBusinessType());
        payload.put("businessId", record.getBusinessId());
        payload.put("patientId", record.getPatientId());
        payload.put("operatorStaffId", record.getOperatorStaffId());
        payload.put("promptVersion", record.getPromptVersion());
        payload.put("mode", record.getMode().name());
        payload.put("status", record.getStatus().name());
        payload.put("finalText", finalText);
        payload.put("finalResult", finalResult);
        payload.put("finalVersion", finalResult.get("finalVersion"));
        payload.put("checksum", finalResult.get("streamChecksum"));
        payload.put("ragHit", record.isRagHit());
        payload.put("ragSummary", record.getRagSummary());
        payload.put("warnings", readList(record.getWarningJson()));
        payload.put("metadata", readMap(record.getMetadataJson()));
        payload.put("completedAt", session.getCompletedAt().toString());
        payload.put("traceId", traceId);
        payload.put("idempotencyKey", idempotencyKey);
        outboxEventPublisher.publish("AiStreamCompletedEvent", "AiStreamSession", session.getId(),
                session.getVersion(), "ai.stream.completed.v1", record.getBusinessType(), record.getBusinessId(),
                record.getOperatorStaffId() == null ? null : String.valueOf(record.getOperatorStaffId()),
                traceId, idempotencyKey, payload);
    }

    private AiInteractionRecord requireRecord(Long recordId) {
        return recordRepository.findById(recordId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private AiStreamSession requireSession(String sessionNo) {
        return streamSessionRepository.findBySessionNo(sessionNo)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private AiStreamSession requireStreamAccess(String sessionNo, String streamAccessToken) {
        AiStreamSession session = requireSession(sessionNo);
        if (streamAccessToken == null || streamAccessToken.isBlank()) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED, "streamAccessToken is required");
        }
        if (!streamAccessToken.equals(session.getStreamAccessToken())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "streamAccessToken mismatch");
        }
        if (isStreamAccessTokenExpired(session, streamAccessToken)) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED, "streamAccessToken expired");
        }
        return session;
    }

    private String issueStreamAccessToken() {
        String rawToken = UUID.randomUUID().toString().replace("-", "");
        long expiresAtEpochSeconds = Instant.now().plus(STREAM_ACCESS_TOKEN_TTL).getEpochSecond();
        return rawToken + "." + expiresAtEpochSeconds;
    }

    private boolean isStreamAccessTokenExpired(AiStreamSession session, String streamAccessToken) {
        int separator = streamAccessToken.lastIndexOf('.');
        if (separator > 0 && separator < streamAccessToken.length() - 1) {
            try {
                long expiresAtEpochSeconds = Long.parseLong(streamAccessToken.substring(separator + 1));
                return Instant.now().getEpochSecond() >= expiresAtEpochSeconds;
            } catch (NumberFormatException ex) {
                return isLegacyStreamAccessTokenExpired(session);
            }
        }
        return isLegacyStreamAccessTokenExpired(session);
    }

    private boolean isLegacyStreamAccessTokenExpired(AiStreamSession session) {
        LocalDateTime issuedAt = session.getUpdatedAt() != null ? session.getUpdatedAt() : session.getCreatedAt();
        return issuedAt != null && LocalDateTime.now().isAfter(issuedAt.plus(STREAM_ACCESS_TOKEN_TTL));
    }

    private void requireStreamAccess(CurrentUserInfo currentUser, AiStreamSession session) {
        requireAuthenticated(currentUser);
        AiInteractionRecord record = requireRecord(session.getAiRecordId());
        requireRecordAccess(currentUser, record);
    }

    private void requireRecordAccess(CurrentUserInfo currentUser, AiInteractionRecord record) {
        requireAuthenticated(currentUser);
        String role = currentUser.getActiveRole();
        if ("ADMIN".equals(role)) {
            return;
        }
        if ("PATIENT".equals(role) && currentUser.getPatientId() != null
                && currentUser.getPatientId().equals(record.getPatientId())) {
            return;
        }
        if (isStaffAiRole(role) && currentUser.getStaffId() != null
                && currentUser.getStaffId().equals(record.getOperatorStaffId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "AI record is outside current user scope");
    }

    private boolean canAccessRecordSummary(CurrentUserInfo currentUser, AiRecordSummaryResponse summary) {
        try {
            requireRecordAccess(currentUser, requireRecord(summary.aiRecordId()));
            return true;
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == ErrorCode.FORBIDDEN) {
                return false;
            }
            throw ex;
        }
    }

    private AiSceneRequest scopeSceneRequest(CurrentUserInfo currentUser, AiSceneRequest request) {
        requireAuthenticated(currentUser);
        if (isAdminRole(currentUser.getActiveRole())) {
            return request;
        }
        if ("PATIENT".equals(currentUser.getActiveRole())) {
            Long patientId = requirePatientId(currentUser);
            if (request.patientId() != null && !patientId.equals(request.patientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "patient can only create own AI records");
            }
            return new AiSceneRequest(request.scenario(), request.businessType(), request.businessId(), patientId,
                    null, request.input());
        }
        if (isStaffAiRole(currentUser.getActiveRole())) {
            Long staffId = requireStaffId(currentUser);
            if (request.operatorStaffId() != null && !staffId.equals(request.operatorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "staff can only create own AI records");
            }
            return new AiSceneRequest(request.scenario(), request.businessType(), request.businessId(),
                    request.patientId(), staffId, request.input());
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "current role cannot create AI records");
    }

    private AiStreamCreateRequest scopeStreamRequest(CurrentUserInfo currentUser, AiStreamCreateRequest request) {
        requireAuthenticated(currentUser);
        if (isAdminRole(currentUser.getActiveRole())) {
            return request;
        }
        if ("PATIENT".equals(currentUser.getActiveRole())) {
            Long patientId = requirePatientId(currentUser);
            if (request.patientId() != null && !patientId.equals(request.patientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "patient can only create own AI streams");
            }
            if (request.scenario() != AiScenario.PRE_CONSULTATION_CHAT
                    && request.scenario() != AiScenario.TRIAGE) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "patient can only create pre-consultation or triage AI streams");
            }
            return new AiStreamCreateRequest(request.scenario(), request.businessType(), request.businessId(),
                    patientId, null, request.input(), request.streamMode(), request.ragEnabled(),
                    request.promptVersion(), request.clientRequestId());
        }
        if (isStaffAiRole(currentUser.getActiveRole())) {
            Long staffId = requireStaffId(currentUser);
            if (request.operatorStaffId() != null && !staffId.equals(request.operatorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "staff can only create own AI streams");
            }
            return new AiStreamCreateRequest(request.scenario(), request.businessType(), request.businessId(),
                    request.patientId(), staffId, request.input(), request.streamMode(), request.ragEnabled(),
                    request.promptVersion(), request.clientRequestId());
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "current role cannot create AI streams");
    }

    private void requireAuthenticated(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
    }

    private Long requirePatientId(CurrentUserInfo currentUser) {
        if (currentUser.getPatientId() == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "patient id is required");
        }
        return currentUser.getPatientId();
    }

    private Long requireStaffId(CurrentUserInfo currentUser) {
        if (currentUser.getStaffId() == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "staff id is required");
        }
        return currentUser.getStaffId();
    }

    private boolean isStaffAiRole(String role) {
        return "DOCTOR".equals(role) || "EXAM_DOCTOR".equals(role) || "LAB_DOCTOR".equals(role)
                || "PHARMACY".equals(role) || "CASHIER".equals(role) || "TREATMENT".equals(role)
                || "PHARMACIST".equals(role) || "NURSE".equals(role)
                || "REGISTRATION_CLERK".equals(role) || "MEDICAL_TECH".equals(role);
    }

    private boolean isAdminRole(String role) {
        return "ADMIN".equals(role) || "ROOT".equals(role);
    }

    private String nextNo(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 29);
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((value == null ? "" : value)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "checksum failed");
        }
    }

    private String businessKey(AiSceneRequest request) {
        return request.businessType() + ":" + request.businessId() + ":scenario:" + request.scenario();
    }

    private String businessKey(AiStreamCreateRequest request) {
        return request.businessType() + ":" + request.businessId() + ":stream:" + request.scenario();
    }

    private String ragKeyword(AiSceneRequest request) {
        if (request.input() == null || request.input().isEmpty()) {
            return request.scenario().name();
        }
        List<String> parts = new ArrayList<>();
        Object explicit = request.input().get("keyword");
        addKeywordPart(parts, explicit);
        List<String> priorityKeys = List.of(
                "chiefComplaint",
                "symptomDescription",
                "symptoms",
                "summary",
                "medicalHistory",
                "visitPurpose",
                "initialDiagnosis",
                "diagnosis",
                "initialRecord",
                "doctorConfirmedScope",
                "request",
                "examItem",
                "labItem",
                "treatmentItems",
                "prescriptionItems",
                "templateSource",
                "imageFindings",
                "clinicalQuestion",
                "constraints",
                "historicalVisitVolume");
        priorityKeys.forEach(key -> addKeywordPart(parts, request.input().get(key)));
        if (parts.isEmpty()) {
            addKeywordPart(parts, request.input());
        }
        String keyword = String.join(" ", parts).trim();
        if (keyword.isBlank()) {
            return request.scenario().name();
        }
        return keyword.length() > 1000 ? keyword.substring(0, 1000) : keyword;
    }

    private void addKeywordPart(List<String> parts, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof String text) {
            String trimmed = text.trim();
            if (!trimmed.isBlank()) {
                parts.add(trimmed);
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                addKeywordPart(parts, item);
            }
            return;
        }
        if (value instanceof Map<?, ?> map) {
            for (Object item : map.values()) {
                addKeywordPart(parts, item);
            }
            return;
        }
        String text = value.toString().trim();
        if (!text.isBlank()) {
            parts.add(text);
        }
    }

    private Map<String, Object> ragContext(RagQueryResponse rag) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("scenario", rag.scenario() == null ? null : rag.scenario().name());
        context.put("keyword", rag.keyword());
        context.put("hit", rag.hit());
        context.put("warnings", rag.warnings());
        context.put("metadata", rag.metadata());
        context.put("hits", rag.hits().stream().map(this::ragHitContext).toList());
        context.put("instruction", rag.hit()
                ? "Use the matched knowledge chunks as grounding context for the generated result."
                : "No knowledge chunk matched; do not invent RAG evidence.");
        return context;
    }

    private Map<String, Object> ragHitContext(RagChunkHitResponse hit) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("chunkId", hit.chunkId());
        context.put("chunkNo", hit.chunkNo());
        context.put("documentId", hit.documentId());
        context.put("documentNo", hit.documentNo());
        context.put("documentTitle", hit.documentTitle());
        context.put("content", hit.content());
        context.put("score", hit.score());
        context.put("indexVersion", hit.indexVersion());
        return context;
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "json serialization failed");
        }
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "json parse failed");
        }
    }

    private List<String> readList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST_TYPE);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "json parse failed");
        }
    }
}
