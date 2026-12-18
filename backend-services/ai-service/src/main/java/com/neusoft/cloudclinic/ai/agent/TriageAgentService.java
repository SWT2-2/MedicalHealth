package com.neusoft.cloudclinic.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.agent.AiAgentResponse.PendingActionView;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.ClaimedPendingAction;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.IssuedPendingAction;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.AiRegistrationClient;
import com.neusoft.cloudclinic.ai.client.LangChainSidecarClient;
import com.neusoft.cloudclinic.ai.client.LangChainTriageResult;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.ai.dto.TriageConfirmRequest;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

/**
 * T4-1 AI triage agent.
 *
 * <p>Two strictly separated phases:</p>
 * <ol>
 *   <li>{@link #chat} runs the read-only tool round ({@code listDepartments},
 *       {@code listAvailableDoctorSchedules}) through real Spring AI tool calling. Only
 *       {@code PATIENT} actors and {@code ADMIN} actors with an already verified
 *       {@code targetPatientId} persist a pre-consultation turn and may issue a
 *       {@code CREATE_REGISTRATION} pending action; every other staff role stays stateless and
 *       read-only.</li>
 *   <li>{@link #confirm} consumes the one-time confirmation token, fences the pending action with
 *       {@code PENDING -> EXECUTING -> CONSUMED} and exposes exactly one controlled write tool
 *       ({@code createRegistration}) that reads the server-side signed payload snapshot. The
 *       registration idempotency key is derived as {@code agent:{pendingActionId}:reg}.</li>
 * </ol>
 */
@Service
public class TriageAgentService {

    private static final Logger log = LoggerFactory.getLogger(TriageAgentService.class);

    public static final String STAGE_TRIAGE_CHAT = "TRIAGE_CHAT";
    public static final String STAGE_TRIAGE_CONFIRMED = "TRIAGE_CONFIRMED";

    public static final String TOOL_LIST_DEPARTMENTS = "listDepartments";
    public static final String TOOL_LIST_SCHEDULES = "listAvailableDoctorSchedules";
    public static final String TOOL_CREATE_REGISTRATION = "createRegistration";

    /** Orchestration marker written when the LangGraph sidecar contributed to the turn. */
    public static final String ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR = "SPRING_AI+LANGGRAPH_SIDECAR";

    private static final AiScenario SCENARIO = AiScenario.TRIAGE_AGENT;
    private static final Set<String> CHAT_ROLES = Set.of(
            "PATIENT", "DOCTOR", "NURSE", "REGISTRATION_CLERK", "ADMIN");
    private static final Set<String> CONFIRM_ROLES = Set.of("PATIENT", "ADMIN");
    private static final String SCHEDULE_INPUT_SCHEMA = "{\"type\":\"object\",\"properties\":{"
            + "\"departmentId\":{\"type\":\"integer\",\"description\":\"科室ID\"},"
            + "\"doctorProfileId\":{\"type\":\"integer\",\"description\":\"医生档案ID\"},"
            + "\"startDate\":{\"type\":\"string\",\"description\":\"开始日期 yyyy-MM-dd\"},"
            + "\"endDate\":{\"type\":\"string\",\"description\":\"结束日期 yyyy-MM-dd\"}"
            + "}}";
    private static final int MAX_RAG_KEYWORD_LENGTH = 1000;
    private static final int MAX_CHIEF_COMPLAINT_LENGTH = 255;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    private static final int MAX_FAILURE_LENGTH = 240;

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AiCatalogClient catalogClient;
    private final AiPatientClient patientClient;
    private final AiRegistrationClient registrationClient;
    private final KnowledgeApplicationService knowledgeApplicationService;
    private final AgentToolFactory toolFactory;
    private final DegradedAgentToolOrchestrator toolOrchestrator;
    private final AiAgentRecordSupport recordSupport;
    private final AiPendingActionService pendingActionService;
    private final AiPendingActionRepository pendingActionRepository;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<LangChainSidecarClient> langChainSidecarClientProvider;

    public TriageAgentService(AiCatalogClient catalogClient, AiPatientClient patientClient,
            AiRegistrationClient registrationClient, KnowledgeApplicationService knowledgeApplicationService,
            AgentToolFactory toolFactory, DegradedAgentToolOrchestrator toolOrchestrator,
            AiAgentRecordSupport recordSupport, AiPendingActionService pendingActionService,
            AiPendingActionRepository pendingActionRepository, ObjectMapper objectMapper,
            ObjectProvider<LangChainSidecarClient> langChainSidecarClientProvider) {
        this.catalogClient = catalogClient;
        this.patientClient = patientClient;
        this.registrationClient = registrationClient;
        this.knowledgeApplicationService = knowledgeApplicationService;
        this.toolFactory = toolFactory;
        this.toolOrchestrator = toolOrchestrator;
        this.recordSupport = recordSupport;
        this.pendingActionService = pendingActionService;
        this.pendingActionRepository = pendingActionRepository;
        this.objectMapper = objectMapper;
        this.langChainSidecarClientProvider = langChainSidecarClientProvider;
    }

    // ------------------------------------------------------------------ chat

    public AiAgentResponse chat(CurrentUserInfo currentUser, TriageChatRequest request, String traceId) {
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "triage chat request is required");
        }
        if (isBlank(request.message())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "message is required");
        }
        TriageScope scope = resolveChatScope(currentUser, request);
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        PromptTemplateDefinition template = recordSupport.requireActiveTemplate(SCENARIO);
        RagQueryResponse rag = knowledgeApplicationService.query(SCENARIO, ragKeyword(request), 3);
        Map<String, Object> ragContext = ragContext(rag);

        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                "agent:triage:chat:" + UUID.randomUUID(), null);
        TriageToolState toolState = new TriageToolState();
        List<ToolCallback> toolCallbacks = readOnlyTools(toolState, effectiveTraceId);

        AiModelRequest modelRequest = new AiModelRequest(SCENARIO, template.getTemplateBody(),
                template.getTemplateVersion(), chatModelInput(request), ragContext);
        List<DegradedAgentToolOrchestrator.ToolInvocation> degradedPlan = List.of(
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_LIST_DEPARTMENTS, Map.of()),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_LIST_SCHEDULES, Map.of()));
        AiModelResult modelResult = toolOrchestrator.generateWithTools(modelRequest, toolCallbacks, executionContext,
                degradedPlan);

        Map<String, Object> extractedInfo = extractInfo(modelResult.result(), request);
        List<String> followUpQuestions = followUpQuestions(modelResult.result(), extractedInfo);
        List<Map<String, Object>> recommendedDepartments = recommendedDepartments(modelResult.result(),
                toolState.departments.get());
        ensureDepartments(toolCallbacks, toolState, executionContext);
        recommendedDepartments = enrichDepartmentIds(recommendedDepartments, toolState.departments.get());
        ensureSchedules(toolCallbacks, toolState, executionContext, request, recommendedDepartments);
        List<Map<String, Object>> availableSchedules = scheduleViews(toolState.schedules.get(),
                recommendedDepartments);
        AiCatalogClient.AvailableSchedule selectedSchedule = resolveSelectedSchedule(modelResult.result(),
                request, toolState.schedules.get());

        String reply = chatReply(modelResult, recommendedDepartments, availableSchedules);
        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("extractedInfo", extractedInfo);
        structuredData.put("followUpQuestions", followUpQuestions);
        structuredData.put("recommendedDepartments", recommendedDepartments);
        structuredData.put("availableSchedules", availableSchedules);
        structuredData.put("ragHit", rag.hit());
        structuredData.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        if (!toolState.warnings.isEmpty()) {
            structuredData.put("toolWarnings", List.copyOf(toolState.warnings));
        }
        applyLangGraphSidecar(structuredData, request, effectiveTraceId);

        AiAgentRecordSupport.AiAgentRecordDraft initialDraft = chatDraft(currentUser, scope, request, template,
                modelResult, structuredData, rag, executionContext, request.sessionId(), null);
        AiInteractionRecord record = recordSupport.createRecord(initialDraft);

        PendingActionView pendingActionView = null;
        Long sessionId = request.sessionId();
        String pendingActionId = null;
        try {
            if (scope.writeAllowed()) {
                AiPatientClient.AiAgentTurn turn = patientClient.recordAiAgentTurn(
                        aiTurnRequest(currentUser, scope, request, reply, template, record, rag,
                                recommendedDepartments, selectedSchedule),
                        aiTurnIdempotencyKey(record), effectiveTraceId);
                sessionId = turn == null ? sessionId : turn.sessionId();
                if (turn != null) {
                    applySession(structuredData, turn);
                }
                if (selectedSchedule != null || request.selectedScheduleId() != null) {
                    Map<String, Object> payload = registrationPayload(request.selectedScheduleId(),
                            selectedSchedule, sessionId);
                    Long doctorStaffId = selectedSchedule == null ? null : selectedSchedule.staffId();
                    IssuedPendingAction issued = pendingActionService.createPendingAction(currentUser,
                            AiPendingActionType.CREATE_REGISTRATION, null, scope.patientId(), null, doctorStaffId,
                            payload);
                    pendingActionId = issued.pendingActionId();
                    String payloadSummary = summarizeRegistrationPayload(payload);
                    pendingActionView = new PendingActionView(issued.pendingActionId(),
                            issued.confirmationToken(), AiPendingActionType.CREATE_REGISTRATION,
                            issued.expiresAt(), payloadSummary);
                    structuredData.put("pendingActionId", issued.pendingActionId());
                    structuredData.put("pendingActionType", AiPendingActionType.CREATE_REGISTRATION.name());
                    structuredData.put("pendingActionExpiresAt", issued.expiresAt().toString());
                    structuredData.put("pendingActionPayloadSummary", payloadSummary);
                }
            }
            recordSupport.updateRecord(record, chatDraft(currentUser, scope, request, template, modelResult,
                    structuredData, rag, executionContext, sessionId, pendingActionId));
        } catch (RuntimeException ex) {
            try {
                markRecordFailed(record, chatDraft(currentUser, scope, request, template, modelResult,
                        structuredData, rag, executionContext, sessionId, pendingActionId), ex);
            } catch (RuntimeException recordFailure) {
                log.warn("Failed to mark AI triage record as failed recordId={} reason={}", record.getId(),
                        sanitize(recordFailure));
            }
            throw ex;
        }

        log.info("AI triage chat completed recordId={} recordNo={} role={} writeAllowed={} toolCalls={} mode={}",
                record.getId(), record.getRecordNo(), currentUser.getActiveRole(), scope.writeAllowed(),
                executionContext.getTraces().size(), modelResult.mode());
        return new AiAgentResponse(record.getId(), SCENARIO, STAGE_TRIAGE_CHAT, reply, structuredData,
                pendingActionView, executionContext.getTraces(), rag.hits(), modelResult.mode());
    }

    // ------------------------------------------- optional LangGraph sidecar

    /**
     * Enriches the chat turn with the optional Phase 2 LangGraph sidecar.
     *
     * <p>The sidecar is pure enrichment, never a dependency: the {@link ObjectProvider} resolves to
     * {@code null} when the client bean is absent, {@link LangChainSidecarClient} already folds
     * provider failures and an open breaker into {@link Optional#empty()}, and the guard below keeps
     * even an unexpected runtime failure from breaking the primary Spring AI triage answer.</p>
     */
    private void applyLangGraphSidecar(Map<String, Object> structuredData, TriageChatRequest request,
            String traceId) {
        LangChainSidecarClient sidecarClient = langChainSidecarClientProvider.getIfAvailable();
        if (sidecarClient == null) {
            return;
        }
        try {
            Optional<LangChainTriageResult> sidecarResult = sidecarClient.triageGraph(request, traceId);
            if (sidecarResult.isEmpty()) {
                return;
            }
            LangChainTriageResult triage = sidecarResult.get();
            structuredData.put("langGraphTrace", triage.graphTrace());
            structuredData.put("langGraphRiskFlags", triage.riskFlags());
            structuredData.put("orchestrationEngine", ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR);
        } catch (RuntimeException ex) {
            log.warn("LangGraph sidecar orchestration skipped traceId={} reason={}",
                    ServiceTokenProvider.resolveTraceId(traceId), sanitize(ex));
        }
    }

    // --------------------------------------------------------------- confirm

    public AiAgentResponse confirm(CurrentUserInfo currentUser, TriageConfirmRequest request,
            String idempotencyKey, String traceId) {
        requireAuthenticated(currentUser);
        String effectiveIdempotencyKey = requireIdempotencyKey(idempotencyKey);
        String role = currentUser.getActiveRole();
        if (!CONFIRM_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "role " + role + " cannot confirm AI triage registration");
        }
        if (request == null || isBlank(request.pendingActionId()) || isBlank(request.confirmationToken())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "pendingActionId and confirmationToken are required");
        }
        AiPendingAction pendingAction = pendingActionRepository
                .findByPendingActionId(request.pendingActionId().trim())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "pending action not found"));
        requirePendingActionOwner(currentUser, pendingAction);

        ClaimedPendingAction claim = pendingActionService.claimForExecution(pendingAction.getPendingActionId(),
                request.confirmationToken().trim());
        String payloadJson = claim.normalizedPayloadJson();
        if (!sha256Hex(payloadJson).equals(claim.payloadSha256())) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("code", "PAYLOAD_SIGNATURE_MISMATCH")));
            throw new BusinessException(ErrorCode.FORBIDDEN, "pending action payload signature mismatch");
        }
        Map<String, Object> payload = readMap(payloadJson);
        Long scheduleId = optionalLong(payload.get("scheduleId"));
        if (scheduleId == null) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("code", "PAYLOAD_SCHEDULE_MISSING")));
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "pending action payload is missing scheduleId");
        }
        Long preConsultationSessionId = optionalLong(payload.get("preConsultationSessionId"));

        PromptTemplateDefinition template = recordSupport.requireActiveTemplate(SCENARIO);
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                effectiveIdempotencyKey, claim.pendingActionId());
        AtomicReference<AiRegistrationClient.AiRegistration> registrationRef = new AtomicReference<>();
        List<ToolCallback> writeTools = List.of(createRegistrationTool(claim, scheduleId,
                preConsultationSessionId, registrationRef, effectiveTraceId));

        Map<String, Object> modelInput = new LinkedHashMap<>();
        modelInput.put("pendingActionId", claim.pendingActionId());
        modelInput.put("actionType", claim.actionType().name());
        modelInput.put("scheduleId", scheduleId);
        putIfPresent(modelInput, "preConsultationSessionId", preConsultationSessionId);
        modelInput.put("userIntent", "CONFIRM_REGISTRATION");
        AiModelRequest modelRequest = new AiModelRequest(SCENARIO, template.getTemplateBody(),
                template.getTemplateVersion(), modelInput, confirmationRagContext());

        AiAgentRecordSupport.AiAgentRecordDraft draft = null;
        try {
            AiModelResult modelResult = toolOrchestrator.generateWithTools(modelRequest, writeTools,
                    executionContext, List.of(new DegradedAgentToolOrchestrator.ToolInvocation(
                            TOOL_CREATE_REGISTRATION, Map.of())));
            if (registrationRef.get() == null) {
                // The model round finished without invoking the controlled write tool; the
                // confirmation must still be executed exactly once through the same audited tool.
                invokeToolRequired(writeTools, TOOL_CREATE_REGISTRATION, executionContext);
            }
            AiRegistrationClient.AiRegistration registration = registrationRef.get();
            if (registration == null) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                        "createRegistration tool returned no registration");
            }
            Map<String, Object> structuredData = registrationResult(registration, claim, scheduleId,
                    preConsultationSessionId);
            String reply = confirmReply(modelResult, registration);
            Map<String, Object> recordResult = new LinkedHashMap<>(structuredData);
            recordResult.put("reply", reply);
            draft = confirmDraft(claim, template, modelResult, modelInput, recordResult, executionContext);
            boolean finalized = pendingActionService.completeExecution(claim.pendingActionId(),
                    claim.attemptId(), recordSupport.write(recordResult));
            if (!finalized) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "pending action was finalized by another execution attempt");
            }
            AiInteractionRecord record = recordSupport.createRecord(draft);
            log.info("AI triage registration confirmed recordId={} recordNo={} pendingActionId={} registrationId={} "
                            + "registrationNo={} mode={}", record.getId(), record.getRecordNo(),
                    claim.pendingActionId(), registration.registrationId(), registration.registrationNo(),
                    modelResult.mode());
            return new AiAgentResponse(record.getId(), SCENARIO, STAGE_TRIAGE_CONFIRMED, reply, structuredData,
                    null, executionContext.getTraces(), List.of(), modelResult.mode());
        } catch (RuntimeException ex) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("failureReason", sanitize(ex))));
            if (draft != null) {
                try {
                    Map<String, Object> metadata = new LinkedHashMap<>(draft.metadata());
                    metadata.put("failureReason", sanitize(ex));
                    recordSupport.createRecord(new AiAgentRecordSupport.AiAgentRecordDraft(draft.scenario(),
                            draft.businessType(), draft.businessId(), draft.patientId(), draft.operatorStaffId(),
                            draft.promptVersion(), draft.mode(), AiCallStatus.FAILED, draft.inputSnapshot(),
                            draft.result(), draft.warnings(), metadata, draft.toolCalls(),
                            draft.pendingActionId(), draft.clinicalRuleCode(), draft.ragHit(),
                            draft.ragSummary()));
                } catch (RuntimeException recordFailure) {
                    log.warn("Failed to persist failed AI confirmation record pendingActionId={} reason={}",
                            claim.pendingActionId(), sanitize(recordFailure));
                }
            }
            throw ex instanceof BusinessException businessException ? businessException
                    : new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                            "AI registration confirmation failed: " + sanitize(ex));
        }
    }

    // --------------------------------------------------------------- tooling

    private List<ToolCallback> readOnlyTools(TriageToolState toolState, String effectiveTraceId) {
        return List.of(
                toolFactory.functionalTool(TOOL_LIST_DEPARTMENTS,
                        "列表返回当前可挂号的科室（真实 catalog-service 数据），用于导诊推荐。",
                        AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                        (arguments, context) -> {
                            List<AiCatalogClient.Department> departments = catalogClient.listDepartments(
                                    traceIdOf(context, effectiveTraceId));
                            toolState.departments.set(departments == null ? List.of() : departments);
                            Map<String, Object> result = new LinkedHashMap<>();
                            result.put("count", toolState.departments.get().size());
                            result.put("departments", toolState.departments.get());
                            return toolFactory.toJson(result);
                        }),
                toolFactory.functionalTool(TOOL_LIST_SCHEDULES,
                        "查询指定科室或医生的真实可挂号出诊排班（真实 catalog-service 数据）。",
                        SCHEDULE_INPUT_SCHEMA,
                        (arguments, context) -> {
                            Long departmentId = optionalLong(arguments.get("departmentId"));
                            Long doctorProfileId = optionalLong(arguments.get("doctorProfileId"));
                            LocalDate startDate = dateArgument(arguments.get("startDate"));
                            LocalDate endDate = dateArgument(arguments.get("endDate"));
                            List<AiCatalogClient.AvailableSchedule> schedules =
                                    catalogClient.findAvailableSchedules(departmentId, doctorProfileId, startDate,
                                            endDate, traceIdOf(context, effectiveTraceId));
                            toolState.schedules.set(schedules == null ? List.of() : schedules);
                            toolState.schedulesDepartmentId.set(departmentId);
                            Map<String, Object> result = new LinkedHashMap<>();
                            result.put("count", toolState.schedules.get().size());
                            result.put("departmentId", departmentId);
                            result.put("schedules", toolState.schedules.get());
                            return toolFactory.toJson(result);
                        }));
    }

    private ToolCallback createRegistrationTool(ClaimedPendingAction claim, Long scheduleId,
            Long preConsultationSessionId, AtomicReference<AiRegistrationClient.AiRegistration> registrationRef,
            String effectiveTraceId) {
        // Only this single controlled write tool is exposed to the confirmation round. Its
        // arguments are ignored on purpose: the schedule and the patient come exclusively from the
        // server-side signed pending action snapshot.
        return toolFactory.functionalTool(TOOL_CREATE_REGISTRATION,
                "使用服务端已验签的待确认动作快照创建挂号，无需也不接受参数覆盖。",
                AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                (arguments, context) -> {
                    AiRegistrationClient.AiRegistration existing = registrationRef.get();
                    if (existing != null) {
                        return toolFactory.toJson(existing);
                    }
                    AiRegistrationClient.AiRegistration registration = registrationClient.createRegistration(
                            new AiRegistrationClient.AiCreateRegistrationRequest(actorFromClaim(claim), scheduleId,
                                    preConsultationSessionId),
                            "agent:" + claim.pendingActionId() + ":reg",
                            traceIdOf(context, effectiveTraceId));
                    registrationRef.set(registration);
                    return toolFactory.toJson(registration);
                });
    }

    private void ensureDepartments(List<ToolCallback> tools, TriageToolState toolState,
            ToolExecutionContext executionContext) {
        if (!toolState.departments.get().isEmpty()) {
            return;
        }
        if (!invokeTool(tools, TOOL_LIST_DEPARTMENTS, Map.of(), executionContext)) {
            toolState.warnings.add(TOOL_LIST_DEPARTMENTS + " unavailable during triage recommendation");
        }
    }

    private void ensureSchedules(List<ToolCallback> tools, TriageToolState toolState,
            ToolExecutionContext executionContext, TriageChatRequest request,
            List<Map<String, Object>> recommendedDepartments) {
        if (!toolState.schedules.get().isEmpty()) {
            return;
        }
        Long departmentId = request.departmentId() != null ? request.departmentId()
                : firstDepartmentId(recommendedDepartments);
        if (departmentId == null) {
            return;
        }
        Map<String, Object> arguments = Map.of("departmentId", departmentId);
        if (!invokeTool(tools, TOOL_LIST_SCHEDULES, arguments, executionContext)) {
            toolState.warnings.add(TOOL_LIST_SCHEDULES + " unavailable during triage recommendation");
        }
    }

    private boolean invokeTool(List<ToolCallback> tools, String toolName, Map<String, Object> arguments,
            ToolExecutionContext executionContext) {
        ToolCallback callback = findTool(tools, toolName);
        if (callback == null) {
            return false;
        }
        try {
            callback.call(toolFactory.toJson(arguments), new ToolContext(executionContext.asToolContextMap()));
            return true;
        } catch (RuntimeException ex) {
            log.warn("AI agent tool invocation failed tool={} reason={}", toolName, sanitize(ex));
            return false;
        }
    }

    private void invokeToolRequired(List<ToolCallback> tools, String toolName,
            ToolExecutionContext executionContext) {
        ToolCallback callback = findTool(tools, toolName);
        if (callback == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR,
                    "agent tool is not registered: " + toolName);
        }
        // Deliberately does not swallow failures so the pending action is marked FAILED and the
        // real downstream business error (state conflict, validation failure, ...) is preserved.
        callback.call(toolFactory.toJson(Map.of()), new ToolContext(executionContext.asToolContextMap()));
    }

    private ToolCallback findTool(List<ToolCallback> tools, String toolName) {
        for (ToolCallback callback : tools) {
            if (callback != null && callback.getToolDefinition() != null
                    && toolName.equals(callback.getToolDefinition().name())) {
                return callback;
            }
        }
        return null;
    }

    // ----------------------------------------------------------- scope/actors

    private TriageScope resolveChatScope(CurrentUserInfo currentUser, TriageChatRequest request) {
        requireAuthenticated(currentUser);
        String role = currentUser.getActiveRole();
        if (!CHAT_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "role " + role + " cannot access the AI triage agent");
        }
        if ("PATIENT".equals(role)) {
            Long patientId = currentUser.getPatientId();
            if (patientId == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "patient id is required");
            }
            if (request.targetPatientId() != null && !patientId.equals(request.targetPatientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "patient can only start triage for self");
            }
            return new TriageScope(patientId, true);
        }
        if ("ADMIN".equals(role) && request.targetPatientId() != null) {
            return new TriageScope(request.targetPatientId(), true);
        }
        return new TriageScope(request.targetPatientId(), false);
    }

    private void requirePendingActionOwner(CurrentUserInfo currentUser, AiPendingAction pendingAction) {
        String actorRole = pendingAction.getActorRole();
        if (actorRole == null || !CONFIRM_ROLES.contains(actorRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "pending action actor role cannot confirm an AI registration");
        }
        if ("PATIENT".equals(actorRole)) {
            if (!"PATIENT".equals(currentUser.getActiveRole()) || currentUser.getPatientId() == null
                    || pendingAction.getActorPatientId() == null
                    || !currentUser.getPatientId().equals(pendingAction.getActorPatientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "pending action belongs to another patient");
            }
            if (pendingAction.getActorAccountId() != null && currentUser.getAccountId() != null
                    && !currentUser.getAccountId().equals(pendingAction.getActorAccountId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "pending action was issued to another account");
            }
        } else {
            if (!"ADMIN".equals(currentUser.getActiveRole())) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "pending action was issued to an administrator");
            }
            if (currentUser.getAccountId() == null || pendingAction.getActorAccountId() == null
                    || !currentUser.getAccountId().equals(pendingAction.getActorAccountId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "pending action was issued to another administrator");
            }
        }
        if (pendingAction.getActionType() != AiPendingActionType.CREATE_REGISTRATION) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action is not a registration confirmation");
        }
        if (pendingAction.getStatus() == AiPendingActionStatus.CONSUMED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "pending action already consumed");
        }
    }

    private InternalActorEnvelope actorEnvelope(CurrentUserInfo currentUser, TriageScope scope,
            Long targetDoctorStaffId) {
        return new InternalActorEnvelope(currentUser.getAccountId(), currentUser.getActiveRole(),
                currentUser.getStaffId(), currentUser.getPatientId(), scope.patientId(), targetDoctorStaffId,
                currentUser.getTenant());
    }

    private InternalActorEnvelope actorFromClaim(ClaimedPendingAction claim) {
        return new InternalActorEnvelope(claim.actorAccountId(), claim.actorRole(), claim.actorStaffId(),
                claim.actorPatientId(), claim.targetPatientId(), claim.actorTargetDoctorStaffId(),
                claim.tenantId());
    }

    // ------------------------------------------------------------- ai-turn

    private AiPatientClient.AiAgentTurnRequest aiTurnRequest(CurrentUserInfo currentUser, TriageScope scope,
            TriageChatRequest request, String reply, PromptTemplateDefinition template,
            AiInteractionRecord record, RagQueryResponse rag, List<Map<String, Object>> recommendedDepartments,
            AiCatalogClient.AvailableSchedule selectedSchedule) {
        String chiefComplaint = firstNonBlank(request.chiefComplaint(),
                truncate(request.message(), MAX_CHIEF_COMPLAINT_LENGTH));
        String conversationSummary = "患者主诉：" + chiefComplaint + "；AI 导诊回复：" + reply;
        String triageSummary = triageSummary(recommendedDepartments);
        return new AiPatientClient.AiAgentTurnRequest(
                actorEnvelope(currentUser, scope, selectedSchedule == null ? null : selectedSchedule.staffId()),
                request.sessionId(), chiefComplaint,
                firstNonBlank(request.symptomDescription(), request.message()), request.medicalHistory(),
                request.visitPurpose(), request.message(), reply, conversationSummary, triageSummary,
                template.getTemplateVersion(), String.valueOf(record.getId()), ragHitSummary(rag));
    }

    private String aiTurnIdempotencyKey(AiInteractionRecord record) {
        return "agent:" + record.getRecordNo() + ":triage:turn";
    }

    private void applySession(Map<String, Object> structuredData, AiPatientClient.AiAgentTurn turn) {
        structuredData.put("preConsultationSessionId", turn.sessionId());
        structuredData.put("preConsultationSessionNo", turn.sessionNo());
        structuredData.put("preConsultationStatus", turn.status());
        if (!isBlank(turn.conversationSummary())) {
            structuredData.put("conversationSummary", turn.conversationSummary());
        }
    }

    private String triageSummary(List<Map<String, Object>> recommendedDepartments) {
        List<String> names = recommendedDepartments.stream()
                .map(department -> text(department.get("departmentName")))
                .filter(name -> !name.isBlank())
                .toList();
        if (names.isEmpty()) {
            return "AI 导诊未生成明确科室推荐，请结合主诉人工选择科室。";
        }
        return "AI 导诊推荐科室：" + String.join("、", names);
    }

    // ------------------------------------------------------- pending action

    private Map<String, Object> registrationPayload(Long requestedScheduleId,
            AiCatalogClient.AvailableSchedule selectedSchedule, Long preConsultationSessionId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        Long scheduleId = requestedScheduleId != null ? requestedScheduleId
                : selectedSchedule == null ? null : selectedSchedule.scheduleId();
        putIfPresent(payload, "scheduleId", scheduleId);
        putIfPresent(payload, "preConsultationSessionId", preConsultationSessionId);
        if (selectedSchedule != null) {
            putIfPresent(payload, "departmentId", selectedSchedule.departmentId());
            putIfPresent(payload, "departmentName", selectedSchedule.departmentName());
            putIfPresent(payload, "doctorStaffId", selectedSchedule.staffId());
            putIfPresent(payload, "doctorName", selectedSchedule.doctorName());
            putIfPresent(payload, "scheduleDate",
                    selectedSchedule.scheduleDate() == null ? null : selectedSchedule.scheduleDate().toString());
            putIfPresent(payload, "timeSlot", selectedSchedule.timeSlot());
            putIfPresent(payload, "registrationFee", selectedSchedule.registrationFee());
        }
        return payload;
    }

    private String summarizeRegistrationPayload(Map<String, Object> payload) {
        StringBuilder summary = new StringBuilder(AiPendingActionType.CREATE_REGISTRATION.name());
        appendSummaryPart(summary, "scheduleId", payload.get("scheduleId"));
        appendSummaryPart(summary, "department", payload.get("departmentName"));
        appendSummaryPart(summary, "doctor", payload.get("doctorName"));
        appendSummaryPart(summary, "date", payload.get("scheduleDate"));
        appendSummaryPart(summary, "timeSlot", payload.get("timeSlot"));
        appendSummaryPart(summary, "fee", payload.get("registrationFee"));
        appendSummaryPart(summary, "sessionId", payload.get("preConsultationSessionId"));
        return summary.toString();
    }

    private void appendSummaryPart(StringBuilder summary, String name, Object value) {
        if (value == null || value.toString().isBlank()) {
            return;
        }
        summary.append(' ').append(name).append('=').append(value);
    }

    // -------------------------------------------------------------- records

    private AiAgentRecordSupport.AiAgentRecordDraft chatDraft(CurrentUserInfo currentUser, TriageScope scope,
            TriageChatRequest request, PromptTemplateDefinition template, AiModelResult modelResult,
            Map<String, Object> structuredData, RagQueryResponse rag, ToolExecutionContext executionContext,
            Long sessionId, String pendingActionId) {
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("agentStage", STAGE_TRIAGE_CHAT);
        metadata.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        metadata.put("writeAllowed", scope.writeAllowed());
        metadata.put("resolvedTargetPatientId", scope.patientId());
        return new AiAgentRecordSupport.AiAgentRecordDraft(SCENARIO, "PRE_CONSULTATION",
                sessionId == null ? null : String.valueOf(sessionId), scope.patientId(),
                currentUser.getStaffId(), template.getTemplateVersion(), modelResult.mode(),
                modelResult.status(), chatInputSnapshot(scope, request), structuredData, modelResult.warnings(),
                metadata, executionContext.getTraces(), pendingActionId, null, rag.hit(), ragHitSummary(rag));
    }

    private AiAgentRecordSupport.AiAgentRecordDraft confirmDraft(ClaimedPendingAction claim,
            PromptTemplateDefinition template, AiModelResult modelResult, Map<String, Object> modelInput,
            Map<String, Object> result, ToolExecutionContext executionContext) {
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("agentStage", STAGE_TRIAGE_CONFIRMED);
        metadata.put("actionType", claim.actionType().name());
        metadata.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        metadata.put("attemptId", claim.attemptId());
        return new AiAgentRecordSupport.AiAgentRecordDraft(SCENARIO, "REGISTRATION",
                text(result.get("registrationId")), claim.targetPatientId(), claim.actorStaffId(),
                template.getTemplateVersion(), modelResult.mode(), modelResult.status(), modelInput, result,
                modelResult.warnings(), metadata, executionContext.getTraces(), claim.pendingActionId(), null,
                false, null);
    }

    private void markRecordFailed(AiInteractionRecord record, AiAgentRecordSupport.AiAgentRecordDraft draft,
            RuntimeException ex) {
        Map<String, Object> metadata = new LinkedHashMap<>(draft.metadata());
        metadata.put("failureReason", sanitize(ex));
        recordSupport.updateRecord(record, new AiAgentRecordSupport.AiAgentRecordDraft(draft.scenario(),
                draft.businessType(), draft.businessId(), draft.patientId(), draft.operatorStaffId(),
                draft.promptVersion(), draft.mode(), AiCallStatus.FAILED, draft.inputSnapshot(), draft.result(),
                draft.warnings(), metadata, draft.toolCalls(), draft.pendingActionId(), draft.clinicalRuleCode(),
                draft.ragHit(), draft.ragSummary()));
    }

    private Map<String, Object> chatInputSnapshot(TriageScope scope, TriageChatRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        putIfPresent(input, "sessionId", request.sessionId());
        putIfPresent(input, "targetPatientId", scope.patientId());
        input.put("message", request.message());
        putIfPresent(input, "chiefComplaint", request.chiefComplaint());
        putIfPresent(input, "symptomDescription", request.symptomDescription());
        putIfPresent(input, "medicalHistory", request.medicalHistory());
        putIfPresent(input, "visitPurpose", request.visitPurpose());
        putIfPresent(input, "departmentId", request.departmentId());
        putIfPresent(input, "selectedScheduleId", request.selectedScheduleId());
        return input;
    }

    private Map<String, Object> chatModelInput(TriageChatRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("userMessage", request.message());
        putIfPresent(input, "chiefComplaint", request.chiefComplaint());
        putIfPresent(input, "symptomDescription", request.symptomDescription());
        putIfPresent(input, "medicalHistory", request.medicalHistory());
        putIfPresent(input, "visitPurpose", request.visitPurpose());
        putIfPresent(input, "departmentId", request.departmentId());
        putIfPresent(input, "selectedScheduleId", request.selectedScheduleId());
        return input;
    }

    // ------------------------------- structured data / reply normalization

    private Map<String, Object> extractInfo(Map<String, Object> result, TriageChatRequest request) {
        Map<String, Object> info = new LinkedHashMap<>();
        putIfPresent(info, "chiefComplaint", request.chiefComplaint());
        putIfPresent(info, "symptomDescription", request.symptomDescription());
        putIfPresent(info, "medicalHistory", request.medicalHistory());
        putIfPresent(info, "visitPurpose", request.visitPurpose());
        putIfPresent(info, "departmentId", request.departmentId());
        Object modelInfo = result.get("extractedInfo");
        if (modelInfo instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                if (key != null && value != null) {
                    info.put(String.valueOf(key), value);
                }
            });
        }
        return info;
    }

    private List<String> followUpQuestions(Map<String, Object> result, Map<String, Object> extractedInfo) {
        List<String> modelQuestions = stringList(result.get("followUpQuestions"));
        if (!modelQuestions.isEmpty()) {
            return modelQuestions;
        }
        String known = String.valueOf(extractedInfo).toLowerCase();
        List<String> defaults = new ArrayList<>();
        if (!known.contains("duration") && !known.contains("持续时间") && !known.contains("天")) {
            defaults.add("症状从什么时候开始的？");
        }
        if (!known.contains("发热") && !known.contains("呼吸")) {
            defaults.add("是否伴有发热、胸闷或呼吸困难？");
        }
        if (!known.contains("allergy") && !known.contains("过敏")) {
            defaults.add("是否有药物或食物过敏史？");
        }
        if (defaults.isEmpty()) {
            defaults.add("是否还有其他症状或用药情况需要补充？");
        }
        return defaults;
    }

    private List<Map<String, Object>> recommendedDepartments(Map<String, Object> result,
            List<AiCatalogClient.Department> departments) {
        List<Map<String, Object>> recommended = new ArrayList<>();
        Object raw = result.get("recommendedDepartments");
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                Map<String, Object> entry = new LinkedHashMap<>();
                if (item instanceof Map<?, ?> map) {
                    Map<String, Object> rawMap = new LinkedHashMap<>();
                    map.forEach((key, value) -> {
                        if (key != null) {
                            rawMap.put(String.valueOf(key), value);
                        }
                    });
                    String departmentName = firstNonBlank(text(rawMap.get("departmentName")),
                            text(rawMap.get("department")), text(rawMap.get("name")));
                    Long departmentId = optionalLong(rawMap.get("departmentId"));
                    if (departmentId == null) {
                        departmentId = optionalLong(rawMap.get("id"));
                    }
                    String reason = firstNonBlank(text(rawMap.get("reason")),
                            text(rawMap.get("recommendReason")), text(rawMap.get("explanation")));
                    rawMap.remove("department");
                    rawMap.remove("name");
                    rawMap.remove("id");
                    rawMap.remove("recommendReason");
                    rawMap.remove("explanation");
                    if (!departmentName.isBlank()) {
                        rawMap.put("departmentName", departmentName);
                    }
                    if (departmentId != null) {
                        rawMap.put("departmentId", departmentId);
                    }
                    if (reason.isBlank()) {
                        rawMap.remove("reason");
                    } else {
                        rawMap.put("reason", reason);
                    }
                    entry.putAll(rawMap);
                } else if (item != null && !String.valueOf(item).isBlank()) {
                    entry.put("departmentName", String.valueOf(item).trim());
                } else {
                    continue;
                }
                enrichDepartmentId(entry, departments);
                recommended.add(entry);
            }
        }
        return recommended;
    }

    private List<Map<String, Object>> enrichDepartmentIds(List<Map<String, Object>> recommended,
            List<AiCatalogClient.Department> departments) {
        for (Map<String, Object> entry : recommended) {
            enrichDepartmentId(entry, departments);
        }
        return recommended;
    }

    private void enrichDepartmentId(Map<String, Object> entry, List<AiCatalogClient.Department> departments) {
        if (entry == null || optionalLong(entry.get("departmentId")) != null) {
            return;
        }
        String departmentName = text(entry.get("departmentName"));
        if (departmentName.isBlank() || departments == null) {
            return;
        }
        for (AiCatalogClient.Department department : departments) {
            if (department != null && department.name() != null && department.name().equals(departmentName)) {
                entry.put("departmentId", department.id());
                if (department.triageKeywords() != null && !department.triageKeywords().isBlank()) {
                    entry.put("triageKeywords", department.triageKeywords());
                }
                return;
            }
        }
    }

    private Long firstDepartmentId(List<Map<String, Object>> recommendedDepartments) {
        for (Map<String, Object> entry : recommendedDepartments) {
            Long departmentId = optionalLong(entry.get("departmentId"));
            if (departmentId != null) {
                return departmentId;
            }
        }
        return null;
    }

    private List<Map<String, Object>> scheduleViews(List<AiCatalogClient.AvailableSchedule> schedules,
            List<Map<String, Object>> recommendedDepartments) {
        List<Map<String, Object>> views = new ArrayList<>();
        for (AiCatalogClient.AvailableSchedule schedule : schedules) {
            if (schedule != null) {
                views.add(scheduleView(schedule));
            }
        }
        Set<Long> recommendedDepartmentIds = new LinkedHashSet<>();
        for (Map<String, Object> entry : recommendedDepartments) {
            Long departmentId = optionalLong(entry.get("departmentId"));
            if (departmentId != null) {
                recommendedDepartmentIds.add(departmentId);
            }
        }
        if (recommendedDepartmentIds.isEmpty()) {
            return views;
        }
        List<Map<String, Object>> filtered = views.stream().filter(view -> {
            Long departmentId = optionalLong(view.get("departmentId"));
            return departmentId != null && recommendedDepartmentIds.contains(departmentId);
        }).toList();
        return filtered.isEmpty() ? views : filtered;
    }

    private Map<String, Object> scheduleView(AiCatalogClient.AvailableSchedule schedule) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("scheduleId", schedule.scheduleId());
        view.put("doctorProfileId", schedule.doctorProfileId());
        view.put("staffId", schedule.staffId());
        view.put("doctorName", schedule.doctorName());
        view.put("departmentId", schedule.departmentId());
        view.put("departmentName", schedule.departmentName());
        view.put("scheduleDate", schedule.scheduleDate() == null ? null : schedule.scheduleDate().toString());
        view.put("timeSlot", schedule.timeSlot());
        view.put("remainingQuota", schedule.remainingQuota());
        view.put("registrationFee", schedule.registrationFee());
        view.put("status", schedule.status());
        return view;
    }

    private AiCatalogClient.AvailableSchedule resolveSelectedSchedule(Map<String, Object> modelResult,
            TriageChatRequest request, List<AiCatalogClient.AvailableSchedule> schedules) {
        if (request.selectedScheduleId() != null) {
            return findSchedule(schedules, request.selectedScheduleId());
        }
        Long modelSelectedScheduleId = optionalLong(modelResult.get("selectedScheduleId"));
        if (modelSelectedScheduleId == null) {
            return null;
        }
        AiCatalogClient.AvailableSchedule selected = findSchedule(schedules, modelSelectedScheduleId);
        if (selected == null) {
            log.warn("AI triage model selected scheduleId={} which is not an available schedule; ignoring",
                    modelSelectedScheduleId);
        }
        return selected;
    }

    private AiCatalogClient.AvailableSchedule findSchedule(List<AiCatalogClient.AvailableSchedule> schedules,
            Long scheduleId) {
        if (scheduleId == null) {
            return null;
        }
        for (AiCatalogClient.AvailableSchedule schedule : schedules) {
            if (schedule != null && scheduleId.equals(schedule.scheduleId())) {
                return schedule;
            }
        }
        return null;
    }

    private String chatReply(AiModelResult modelResult, List<Map<String, Object>> recommendedDepartments,
            List<Map<String, Object>> availableSchedules) {
        if (modelResult.mode() != AiCallMode.DEGRADED) {
            String modelReply = firstNonBlank(text(modelResult.result().get("reply")),
                    text(modelResult.result().get("assistantReply")), text(modelResult.result().get("summary")));
            if (!modelReply.isBlank()) {
                return modelReply;
            }
        }
        List<String> names = recommendedDepartments.stream()
                .map(department -> text(department.get("departmentName")))
                .filter(name -> !name.isBlank())
                .toList();
        if (!names.isEmpty()) {
            return "建议就诊科室：" + String.join("、", names) + "；当前可挂号排班 "
                    + availableSchedules.size() + " 个，请在确认后提交挂号。";
        }
        return "请补充主诉、症状持续时间和伴随症状，我将为您推荐科室与可挂号医生。";
    }

    private String confirmReply(AiModelResult modelResult, AiRegistrationClient.AiRegistration registration) {
        String defaultReply = "挂号已确认：单号 " + registration.registrationNo() + "，状态 "
                + registration.status() + "，应付挂号费 " + registration.registrationFee() + "，请及时支付。";
        if (modelResult.mode() == AiCallMode.DEGRADED) {
            return defaultReply;
        }
        String modelReply = firstNonBlank(text(modelResult.result().get("reply")),
                text(modelResult.result().get("summary")));
        return modelReply.isBlank() ? defaultReply : modelReply;
    }

    private Map<String, Object> registrationResult(AiRegistrationClient.AiRegistration registration,
            ClaimedPendingAction claim, Long scheduleId, Long preConsultationSessionId) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pendingActionId", claim.pendingActionId());
        result.put("actionType", claim.actionType().name());
        result.put("scheduleId", scheduleId);
        putIfPresent(result, "preConsultationSessionId", preConsultationSessionId);
        putIfPresent(result, "registrationId", registration.registrationId());
        putIfPresent(result, "registrationNo", registration.registrationNo());
        putIfPresent(result, "status", registration.status());
        putIfPresent(result, "registrationFee", registration.registrationFee());
        putIfPresent(result, "chargeBillId", registration.chargeBillId());
        return result;
    }

    // ----------------------------------------------------------------- rag

    private String ragKeyword(TriageChatRequest request) {
        List<String> parts = new ArrayList<>();
        addKeywordPart(parts, request.message());
        addKeywordPart(parts, request.chiefComplaint());
        addKeywordPart(parts, request.symptomDescription());
        addKeywordPart(parts, request.medicalHistory());
        addKeywordPart(parts, request.visitPurpose());
        String keyword = String.join(" ", parts).trim();
        if (keyword.isBlank()) {
            return SCENARIO.name();
        }
        return keyword.length() > MAX_RAG_KEYWORD_LENGTH ? keyword.substring(0, MAX_RAG_KEYWORD_LENGTH) : keyword;
    }

    private void addKeywordPart(List<String> parts, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        parts.add(value.trim());
    }

    private Map<String, Object> ragContext(RagQueryResponse rag) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("scenario", rag.scenario() == null ? null : rag.scenario().name());
        context.put("keyword", rag.keyword());
        context.put("hit", rag.hit());
        context.put("warnings", rag.warnings());
        context.put("metadata", rag.metadata());
        context.put("hits", rag.hits());
        context.put("instruction", rag.hit()
                ? "Use the matched knowledge chunks as grounding context for the triage recommendation."
                : "No knowledge chunk matched; do not invent RAG evidence.");
        return context;
    }

    private Map<String, Object> confirmationRagContext() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("hit", false);
        context.put("hits", List.of());
        context.put("instruction", "Registration confirmation does not use knowledge retrieval; the write "
                + "result must come from the createRegistration tool only.");
        return context;
    }

    private String ragHitSummary(RagQueryResponse rag) {
        return rag.hit()
                ? "RAG_HIT: " + rag.hits().size() + " knowledge chunks matched active vector index"
                : "RAG_MISSED: active vector index returned no knowledge chunks";
    }

    // ---------------------------------------------------------------- utils

    private String requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key is required");
        }
        String trimmed = idempotencyKey.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key is too long");
        }
        return trimmed;
    }

    private void requireAuthenticated(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
    }

    private String traceIdOf(ToolExecutionContext executionContext, String fallbackTraceId) {
        if (executionContext != null && !isBlank(executionContext.getTraceId())) {
            return executionContext.getTraceId();
        }
        return fallbackTraceId;
    }

    private LocalDate dateArgument(Object value) {
        if (value == null || value.toString().isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.toString().trim());
        } catch (DateTimeParseException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "invalid date argument for AI triage tool: " + value);
        }
    }

    private Long optionalLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                String question = firstNonBlank(text(map.get("question")), text(map.get("text")));
                if (!question.isBlank()) {
                    values.add(question);
                }
                continue;
            }
            if (item != null && !item.toString().isBlank()) {
                values.add(item.toString().trim());
            }
        }
        return values;
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "pending action payload parsing failed");
        }
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((value == null ? "" : value)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "pending action payload digest failed");
        }
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof String text && text.isBlank()) {
            return;
        }
        target.put(key, value);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private String sanitize(RuntimeException ex) {
        if (ex == null) {
            return "unknown";
        }
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = ex.getClass().getSimpleName();
        }
        String sanitized = message.replaceAll("(?i)sk-[a-z0-9_-]+", "sk-***");
        return sanitized.length() > MAX_FAILURE_LENGTH
                ? sanitized.substring(0, MAX_FAILURE_LENGTH)
                : sanitized;
    }

    private record TriageScope(Long patientId, boolean writeAllowed) {
    }

    private static final class TriageToolState {

        private final AtomicReference<List<AiCatalogClient.Department>> departments =
                new AtomicReference<>(List.of());
        private final AtomicReference<Long> schedulesDepartmentId = new AtomicReference<>();
        private final AtomicReference<List<AiCatalogClient.AvailableSchedule>> schedules =
                new AtomicReference<>(List.of());
        private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    }
}
