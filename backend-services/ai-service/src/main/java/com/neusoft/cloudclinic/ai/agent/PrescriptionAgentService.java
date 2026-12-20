package com.neusoft.cloudclinic.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.agent.AiAgentResponse.PendingActionView;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.ClaimedPendingAction;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.IssuedPendingAction;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.DrugSafetyFinding;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.MedicationItem;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient;
import com.neusoft.cloudclinic.ai.client.LangChainPrescriptionRequest;
import com.neusoft.cloudclinic.ai.client.LangChainPrescriptionResult;
import com.neusoft.cloudclinic.ai.client.LangChainSidecarClient;
import com.neusoft.cloudclinic.ai.client.LangChainTriageResult;
import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.TcmCatalogMappingRegistry;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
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
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

/**
 * T4-2 AI prescription assistant.
 *
 * <p>Two strictly separated phases, exactly like the T4-1 triage agent:</p>
 * <ol>
 *   <li>{@link #assist} runs the read-only tool round ({@code getVisitClinicalBundle},
 *       {@code searchMedicines}, {@code checkDrugInteractions}) through real Spring AI tool calling
 *       plus the {@code PRESCRIPTION_ASSISTANT} RAG knowledge, produces the preliminary diagnosis
 *       reasoning, the real catalog medicine selection, the deterministic DDI / allergy analysis and
 *       the personalised draft, and issues a {@code SAVE_PRESCRIPTION} pending action. Nothing is
 *       written downstream in this phase.</li>
 *   <li>{@link #confirm} consumes the one-time confirmation token, fences the pending action
 *       ({@code PENDING -> EXECUTING -> CONSUMED}) and executes the audited write tools
 *       {@code ai-save-draft} -> {@code ai-save-review} -> {@code ai-confirm} with the derived keys
 *       {@code agent:{id}:rx:draft|review|confirm}. The deterministic DDI rules are always re-run on
 *       the final (doctor adjusted) items; a high/critical risk or a degraded model round without a
 *       {@code manualOverrideReason} of at least 4 characters stops at the saved draft and chains a
 *       {@code CONFIRM_PRESCRIPTION_OVERRIDE} pending action instead, so a replayed token can never
 *       create a second draft.</li>
 * </ol>
 *
 * <p>The model never sees or supplies a {@code patientId}: the patient, the visit case and the
 * attending doctor all come from the server-side reverse lookup of the real {@code visitCaseId} and
 * are then frozen in the signed pending action payload.</p>
 */
@Service
public class PrescriptionAgentService {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionAgentService.class);

    public static final String STAGE_PRESCRIPTION_ASSIST = "PRESCRIPTION_ASSIST";
    public static final String STAGE_PRESCRIPTION_CONFIRMED = "PRESCRIPTION_CONFIRMED";
    public static final String STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE = "PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE";

    public static final String TOOL_GET_VISIT_CLINICAL_BUNDLE = "getVisitClinicalBundle";
    public static final String TOOL_SEARCH_MEDICINES = "searchMedicines";
    public static final String TOOL_CHECK_DRUG_INTERACTIONS = "checkDrugInteractions";
    public static final String TOOL_SAVE_DRAFT = "ai-save-draft";
    public static final String TOOL_SAVE_REVIEW = "ai-save-review";
    public static final String TOOL_CONFIRM = "ai-confirm";

    /** Machine-readable result code persisted when a saved draft waits for a doctor override. */
    public static final String RESULT_DRAFT_REQUIRES_OVERRIDE = "DRAFT_REQUIRES_OVERRIDE";

    /** Orchestration marker written when the LangGraph prescription sidecar contributed. */
    public static final String ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR = "SPRING_AI+LANGGRAPH_SIDECAR";

    private static final AiScenario SCENARIO = AiScenario.PRESCRIPTION_ASSISTANT;
    private static final Set<String> AGENT_ROLES = Set.of("DOCTOR", "ADMIN");
    private static final Set<AiPendingActionType> CONFIRM_TYPES = Set.of(
            AiPendingActionType.SAVE_PRESCRIPTION, AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE);
    private static final String SEARCH_MEDICINES_INPUT_SCHEMA = "{\"type\":\"object\",\"properties\":{"
            + "\"keyword\":{\"type\":\"string\",\"description\":\"药品通用名/商品名/编码关键词\"},"
            + "\"dosageForm\":{\"type\":\"string\",\"description\":\"剂型，可选\"},"
            + "\"limit\":{\"type\":\"integer\",\"description\":\"返回条数上限\"}"
            + "}}";
    private static final String CHECK_INTERACTIONS_INPUT_SCHEMA = "{\"type\":\"object\",\"properties\":{"
            + "\"medicineCodes\":{\"type\":\"array\",\"items\":{\"type\":\"string\"},"
            + "\"description\":\"本次草案药品编码\"},"
            + "\"genericNames\":{\"type\":\"array\",\"items\":{\"type\":\"string\"},"
            + "\"description\":\"本次草案药品通用名\"}"
            + "}}";
    private static final int MAX_RAG_KEYWORD_LENGTH = 1000;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    private static final int MAX_FAILURE_LENGTH = 240;
    private static final int MIN_OVERRIDE_REASON_LENGTH = 4;
    private static final int DEFAULT_SEARCH_LIMIT = 5;
    private static final int TCM_SEARCH_LIMIT = 20;
    private static final int FALLBACK_CATALOG_LIMIT = 20;
    private static final int MAX_DRAFT_LINES = 5;
    private static final int DEGRADED_DRAFT_LINES = 3;
    private static final String TCM_MEDICINE_CODE_PREFIX = "MED-TCM-";
    private static final Set<Long> TCM_TEMPLATE_IDS = Set.of(3101L, 3102L);
    private static final List<String> TCM_INTENT_KEYWORDS = List.of(
            "中医", "中药", "中草药", "草药", "饮片", "药典", "汤剂", "煎剂", "方剂", "辨证", "丸散膏丹");

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AiOutpatientClient outpatientClient;
    private final AiCatalogClient catalogClient;
    private final AiPrescriptionClient prescriptionClient;
    private final VisitClinicalBundleLoader clinicalBundleLoader;
    private final DrugSafetyRuleService drugSafetyRuleService;
    private final KnowledgeApplicationService knowledgeApplicationService;
    private final AgentToolFactory toolFactory;
    private final DegradedAgentToolOrchestrator toolOrchestrator;
    private final AiAgentRecordSupport recordSupport;
    private final AiPendingActionService pendingActionService;
    private final AiPendingActionRepository pendingActionRepository;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<LangChainSidecarClient> langChainSidecarClientProvider;
    private final ObjectProvider<RagSidecarClient> ragSidecarClientProvider;
    private final ObjectProvider<TcmCatalogMappingRegistry> tcmCatalogMappingRegistryProvider;

    public PrescriptionAgentService(AiOutpatientClient outpatientClient, AiCatalogClient catalogClient,
            AiPrescriptionClient prescriptionClient, VisitClinicalBundleLoader clinicalBundleLoader,
            DrugSafetyRuleService drugSafetyRuleService,
            KnowledgeApplicationService knowledgeApplicationService, AgentToolFactory toolFactory,
            DegradedAgentToolOrchestrator toolOrchestrator, AiAgentRecordSupport recordSupport,
            AiPendingActionService pendingActionService, AiPendingActionRepository pendingActionRepository,
            ObjectMapper objectMapper,
            ObjectProvider<LangChainSidecarClient> langChainSidecarClientProvider) {
        this(outpatientClient, catalogClient, prescriptionClient, clinicalBundleLoader, drugSafetyRuleService,
                knowledgeApplicationService, toolFactory, toolOrchestrator, recordSupport, pendingActionService,
                pendingActionRepository, objectMapper, langChainSidecarClientProvider, null, null);
    }

    @Autowired
    public PrescriptionAgentService(AiOutpatientClient outpatientClient, AiCatalogClient catalogClient,
            AiPrescriptionClient prescriptionClient, VisitClinicalBundleLoader clinicalBundleLoader,
            DrugSafetyRuleService drugSafetyRuleService,
            KnowledgeApplicationService knowledgeApplicationService, AgentToolFactory toolFactory,
            DegradedAgentToolOrchestrator toolOrchestrator, AiAgentRecordSupport recordSupport,
            AiPendingActionService pendingActionService, AiPendingActionRepository pendingActionRepository,
            ObjectMapper objectMapper,
            ObjectProvider<LangChainSidecarClient> langChainSidecarClientProvider,
            ObjectProvider<RagSidecarClient> ragSidecarClientProvider,
            ObjectProvider<TcmCatalogMappingRegistry> tcmCatalogMappingRegistryProvider) {
        this.outpatientClient = outpatientClient;
        this.catalogClient = catalogClient;
        this.prescriptionClient = prescriptionClient;
        this.clinicalBundleLoader = clinicalBundleLoader;
        this.drugSafetyRuleService = drugSafetyRuleService;
        this.knowledgeApplicationService = knowledgeApplicationService;
        this.toolFactory = toolFactory;
        this.toolOrchestrator = toolOrchestrator;
        this.recordSupport = recordSupport;
        this.pendingActionService = pendingActionService;
        this.pendingActionRepository = pendingActionRepository;
        this.objectMapper = objectMapper;
        this.langChainSidecarClientProvider = langChainSidecarClientProvider;
        this.ragSidecarClientProvider = ragSidecarClientProvider;
        this.tcmCatalogMappingRegistryProvider = tcmCatalogMappingRegistryProvider;
    }

    // --------------------------------------------------------------- assist

    public AiAgentResponse assist(CurrentUserInfo currentUser, PrescriptionAssistRequest request,
            String traceId) {
        if (request == null || request.visitCaseId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        PrescriptionScope scope = resolveScope(currentUser, request.visitCaseId(),
                request.targetDoctorStaffId(), effectiveTraceId);
        PromptTemplateDefinition template = recordSupport.requireActiveTemplate(SCENARIO);
        PrescriptionToolState toolState = new PrescriptionToolState();
        toolState.doctorIntent.set(request.doctorIntent());
        // Phase 2 (T4-2): prefetch the clinical bundle without the auditing tool callback. The single
        // audited `getVisitClinicalBundle` trace is still emitted by the model / degraded plan, but its
        // handler now short-circuits on this cached context so the downstream HTTP calls happen once
        // and the ordered three-tool trajectory is preserved.
        prefetchClinicalContext(scope, effectiveTraceId, toolState);

        RagQueryResponse rag = knowledgeApplicationService.query(SCENARIO, ragKeyword(request), 3);

        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                "agent:rx:assist:" + UUID.randomUUID(), null);
        List<ToolCallback> toolCallbacks = readOnlyTools(toolState, scope, effectiveTraceId);

        AiModelRequest modelRequest = new AiModelRequest(SCENARIO, template.getTemplateBody(),
                template.getTemplateVersion(), assistModelInput(scope, request), ragContext(rag));
        List<DegradedAgentToolOrchestrator.ToolInvocation> degradedPlan = List.of(
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_GET_VISIT_CLINICAL_BUNDLE, Map.of()),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_SEARCH_MEDICINES, Map.of()),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_CHECK_DRUG_INTERACTIONS, Map.of()));
        AiModelResult modelResult = toolOrchestrator.generateWithTools(modelRequest, toolCallbacks,
                executionContext, degradedPlan);

        ensureClinicalBundle(toolCallbacks, toolState, executionContext);
        ensureMedicines(toolCallbacks, toolState, executionContext);
        ensureDrugSafetyCheck(toolCallbacks, toolState, executionContext);

        VisitClinicalBundleLoader.VisitClinicalContext clinical = toolState.clinicalContext.get();
        boolean degraded = modelResult.mode() == AiCallMode.DEGRADED;
        List<Map<String, Object>> findings = findingViews(toolState.findings.get());
        String finalRiskLevel = riskLevelName(resolveRisk(toolState.findings.get(),
                parseRisk(text(modelResult.result().get("riskLevel"))), degraded));
        List<DraftLine> draftLines = resolveDraftLines(modelResult.result(), toolState);
        String diagnosisSummary = resolveDiagnosisSummary(modelResult.result(), clinical);
        String medicationSuggestions = firstNonBlank(
                text(modelResult.result().get("medicationSuggestions")),
                text(modelResult.result().get("treatmentPlan")),
                defaultMedicationSuggestions(draftLines));
        String interactionWarnings = firstNonBlank(
                text(modelResult.result().get("interactionWarnings")),
                defaultInteractionWarnings(toolState.findings.get()));

        // Phase 2 (T4-2): TCM pharmacopoeia consultation. Pure western prescriptions skip the sidecar
        // completely; a mapped herbal piece / TCM intent / herb template triggers compatibility
        // evidence and monograph citations, which become part of the fail-closed risk floor.
        TcmRagEnrichment tcmRag = enrichTcmPharmacopoeia(request, toolState, draftLines, diagnosisSummary,
                effectiveTraceId);
        if (tcmRag != null) {
            finalRiskLevel = riskLevelName(elevateRisk(parseRisk(finalRiskLevel),
                    parseRisk(tcmRag.highestRisk())));
        }

        // Phase 2: the LangGraph prescription sidecar is always invoked, including an empty draft
        // (the Python risk_gate still returns the generic counselling points in that case). Its
        // risk level is a fail-closed floor: CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW.
        String allergyHistory = clinical == null ? null : clinical.allergyHistory();
        String pastMedicalHistory = clinical == null ? null : clinical.pastMedicalHistory();
        PrescriptionSidecarSnapshot sidecar = invokePrescriptionSidecar(request.doctorIntent(),
                diagnosisSummary, allergyHistory, pastMedicalHistory, draftLines, effectiveTraceId);
        if (sidecar != null) {
            finalRiskLevel = riskLevelName(elevateRisk(parseRisk(finalRiskLevel), parseRisk(sidecar.riskLevel())));
        }

        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("visitCaseId", scope.visitCaseId());
        putIfPresent(structuredData, "patientName", scope.patientName());
        putIfPresent(structuredData, "departmentName", scope.departmentName());
        putIfPresent(structuredData, "diagnosisSummary", diagnosisSummary);
        structuredData.put("diagnosisSuggestions", diagnosisSuggestions(modelResult.result(), clinical));
        structuredData.put("recommendedMedicines", medicineViews(toolState.medicines.get()));
        structuredData.put("draftItems", draftLineViews(draftLines));
        structuredData.put("drugSafetyFindings", findings);
        structuredData.put("ddiFindings", filterFindings(findings, false));
        structuredData.put("allergyFindings", filterFindings(findings, true));
        structuredData.put("riskLevel", finalRiskLevel);
        structuredData.put("highRisk", isHighRisk(finalRiskLevel));
        structuredData.put("degraded", degraded);
        structuredData.put("medicationSuggestions", medicationSuggestions);
        structuredData.put("interactionWarnings", interactionWarnings);
        putIfPresent(structuredData, "allergyHistory", allergyHistory);
        putIfPresent(structuredData, "pastMedicalHistory", pastMedicalHistory);
        structuredData.put("ragHit", rag.hit());
        if (tcmRag != null) {
            structuredData.put("externalCitations", tcmRag.externalCitations());
            structuredData.put("itemReasons", tcmRag.itemReasons());
            structuredData.put("compatibilityEvidences", tcmRag.compatibilityEvidences());
        }
        applySidecarView(structuredData, sidecar);
        if (!toolState.warnings.isEmpty()) {
            structuredData.put("toolWarnings", List.copyOf(toolState.warnings));
        }
        if (draftLines.isEmpty()) {
            // Never fabricate a prescription line: without a real catalog medicine the doctor gets the
            // analysis only plus a machine-readable reason instead of a bogus confirmation.
            structuredData.put("draftUnavailableReason", "NO_CATALOG_MEDICINE_MATCHED");
        }

        String reply = assistReply(modelResult, finalRiskLevel, draftLines, findings);
        PendingActionView pendingActionView = null;
        String pendingActionId = null;
        AiAgentRecordSupport.AiAgentRecordDraft draft = assistDraft(currentUser, scope, request, template,
                modelResult, structuredData, rag, executionContext, null);
        AiInteractionRecord record;
        try {
            record = recordSupport.createRecord(draft);
            if (!draftLines.isEmpty()) {
                Map<String, Object> payload = prescriptionPayload(scope, request, diagnosisSummary, draftLines,
                        toolState.findings.get(), finalRiskLevel, degraded, medicationSuggestions,
                        interactionWarnings, clinical, sidecar);
                IssuedPendingAction issued = pendingActionService.createPendingAction(currentUser,
                        AiPendingActionType.SAVE_PRESCRIPTION, null, scope.patientId(), scope.visitCaseId(),
                        scope.doctorStaffId(), payload);
                pendingActionId = issued.pendingActionId();
                String payloadSummary = summarizeSavePayload(payload);
                pendingActionView = new PendingActionView(issued.pendingActionId(), issued.confirmationToken(),
                        AiPendingActionType.SAVE_PRESCRIPTION, issued.expiresAt(), payloadSummary);
                structuredData.put("pendingActionId", issued.pendingActionId());
                structuredData.put("pendingActionType", AiPendingActionType.SAVE_PRESCRIPTION.name());
                structuredData.put("pendingActionExpiresAt", issued.expiresAt().toString());
                structuredData.put("pendingActionPayloadSummary", payloadSummary);
            }
            record = recordSupport.updateRecord(record, assistDraft(currentUser, scope, request, template,
                    modelResult, structuredData, rag, executionContext, pendingActionId));
        } catch (RuntimeException ex) {
            persistFailedRecord(assistDraft(currentUser, scope, request, template, modelResult, structuredData,
                    rag, executionContext, pendingActionId), ex);
            throw ex;
        }

        log.info("AI prescription assist completed recordId={} recordNo={} role={} visitCaseId={} doctorStaffId={} "
                        + "tools={} riskLevel={} pendingActionId={} mode={}", record.getId(), record.getRecordNo(),
                currentUser.getActiveRole(), scope.visitCaseId(), scope.doctorStaffId(),
                executionContext.getTraces().size(), finalRiskLevel, pendingActionId, modelResult.mode());
        return new AiAgentResponse(record.getId(), SCENARIO, STAGE_PRESCRIPTION_ASSIST, reply, structuredData,
                pendingActionView, executionContext.getTraces(), rag.hits(), modelResult.mode());
    }

    // -------------------------------------------------------------- confirm

    public AiAgentResponse confirm(CurrentUserInfo currentUser, PrescriptionConfirmRequest request,
            String idempotencyKey, String traceId) {
        requireAuthenticated(currentUser);
        String role = currentUser.getActiveRole();
        if (!AGENT_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "role " + role + " cannot confirm an AI prescription");
        }
        String effectiveIdempotencyKey = requireIdempotencyKey(idempotencyKey);
        if (request == null || isBlank(request.pendingActionId()) || isBlank(request.confirmationToken())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "pendingActionId and confirmationToken are required");
        }
        AiPendingAction pendingAction = pendingActionRepository
                .findByPendingActionId(request.pendingActionId().trim())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "pending action not found"));
        requirePendingActionOwner(currentUser, pendingAction);
        if (pendingAction.getActionType() == AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE) {
            // Validated before claiming so a too short reason never burns the one-time token.
            requireOverrideReason(request.manualOverrideReason());
        }

        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        ClaimedPendingAction claim = pendingActionService.claimForExecution(pendingAction.getPendingActionId(),
                request.confirmationToken().trim());
        Map<String, Object> payload = verifyPayload(claim);
        Long visitCaseId = optionalLong(payload.get("visitCaseId"));
        if (visitCaseId == null || !visitCaseId.equals(claim.targetVisitCaseId())) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("code", "PAYLOAD_VISIT_CASE_MISMATCH")));
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action payload is missing the target visit case");
        }
        PrescriptionScope scope = scopeFromClaim(claim, payload);
        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                effectiveIdempotencyKey, claim.pendingActionId());
        PromptTemplateDefinition template = recordSupport.requireActiveTemplate(SCENARIO);
        try {
            return claim.actionType() == AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE
                    ? confirmOverride(claim, payload, scope, request, template, executionContext)
                    : saveDraftAndConfirm(currentUser, claim, payload, scope, request, template,
                            executionContext);
        } catch (RuntimeException ex) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("failureReason", sanitize(ex))));
            throw ex instanceof BusinessException businessException ? businessException
                    : new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                            "AI prescription confirmation failed: " + sanitize(ex));
        }
    }

    /** {@code SAVE_PRESCRIPTION}: draft -> review -> (confirm | override follow-up). */
    private AiAgentResponse saveDraftAndConfirm(CurrentUserInfo currentUser, ClaimedPendingAction claim,
            Map<String, Object> payload, PrescriptionScope scope, PrescriptionConfirmRequest request,
            PromptTemplateDefinition template, ToolExecutionContext executionContext) {
        List<DraftLine> payloadLines = linesOf(payload);
        List<DraftLine> finalLines = resolveConfirmationLines(request.items(), payloadLines);
        boolean itemsChanged = !canonicalLines(payloadLines).equals(canonicalLines(finalLines));
        // The deterministic DDI / allergy analysis is always recomputed on the final items: a stale
        // risk level from Phase A is never carried into the review write.
        String allergyHistory = text(payload.get("allergyHistory"));
        List<DrugSafetyFinding> findings = checkMedications(finalLines, allergyHistory);
        WriteContext writeContext = new WriteContext(claim, scope, payload, finalLines, findings,
                firstNonBlank(text(payload.get("medicationSuggestions")),
                        defaultMedicationSuggestions(finalLines)),
                firstNonBlank(text(payload.get("interactionWarnings")), interactionWarnings(findings)),
                request.manualOverrideReason(), optionalLong(payload.get("templateId")), itemsChanged,
                text(payload.get("diagnosisSummary")));

        ConfirmToolState toolState = new ConfirmToolState();
        List<ToolCallback> draftTools = List.of(saveDraftTool(writeContext, toolState));
        AiModelResult draftRound = toolOrchestrator.generateWithTools(
                new AiModelRequest(SCENARIO, template.getTemplateBody(), template.getTemplateVersion(),
                        confirmModelInput(writeContext, AiPendingActionType.SAVE_PRESCRIPTION),
                        confirmationRagContext()),
                draftTools, executionContext,
                List.of(new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_SAVE_DRAFT, Map.of())));
        if (toolState.draft.get() == null) {
            invokeToolRequired(draftTools, TOOL_SAVE_DRAFT, Map.of(), executionContext);
        }
        AiPrescriptionClient.DraftResult draft = requireDraft(toolState);

        boolean degraded = draftRound.mode() == AiCallMode.DEGRADED;
        String riskLevel = riskLevelName(resolveRisk(findings, parseRisk(
                firstNonBlank(text(draftRound.result().get("riskLevel")), text(payload.get("riskLevel")))), degraded));
        // Phase 2: an unchanged draft reuses the signed sidecar snapshot as the hard, non
        // downgradable floor (a model LOW in this round must never bypass the override gate);
        // a doctor adjusted draft re-runs the sidecar on the final lines instead of trusting a
        // stale snapshot, because the changed items are exactly what the Python double check saw.
        PrescriptionSidecarSnapshot sidecar = itemsChanged
                ? invokePrescriptionSidecar(text(payload.get("doctorIntent")),
                        text(payload.get("diagnosisSummary")), text(payload.get("allergyHistory")),
                        text(payload.get("pastMedicalHistory")), finalLines,
                        executionContext.getTraceId())
                : sidecarFromPayload(payload);
        if (sidecar != null) {
            riskLevel = riskLevelName(elevateRisk(parseRisk(riskLevel), parseRisk(sidecar.riskLevel())));
        }
        writeContext.riskLevel = riskLevel;
        writeContext.degraded = degraded;
        writeContext.rawReviewJson = recordSupport.write(reviewRawResult(writeContext, draftRound, draft,
                executionContext));

        // The review write must bind a persisted ai-service interaction record, so the confirmation
        // record is created right here (before ai-save-review) and finalised after ai-confirm.
        Map<String, Object> provisional = new LinkedHashMap<>();
        provisional.put("pendingActionId", claim.pendingActionId());
        provisional.put("prescriptionId", draft.prescriptionId());
        putIfPresent(provisional, "prescriptionNo", draft.prescriptionNo());
        putIfPresent(provisional, "prescriptionVersion", draft.version());
        provisional.put("riskLevel", riskLevel);
        provisional.put("itemsChanged", itemsChanged);
        AiInteractionRecord record = recordSupport.createRecord(confirmDraft(template, claim, scope,
                writeContext, draftRound, provisional, executionContext, AiCallStatus.CREATED));
        toolState.aiRecordId.set(String.valueOf(record.getId()));

        List<ToolCallback> reviewTools = List.of(saveReviewTool(writeContext, toolState));
        invokeToolRequired(reviewTools, TOOL_SAVE_REVIEW, Map.of(), executionContext);
        AiPrescriptionClient.ReviewView review = requireReview(toolState);

        boolean confirmAllowed = !isHighRisk(riskLevel) || hasOverrideReason(request.manualOverrideReason());
        if (confirmAllowed) {
            List<ToolCallback> confirmTools = List.of(confirmTool(writeContext, toolState));
            invokeToolRequired(confirmTools, TOOL_CONFIRM, Map.of(), executionContext);
            AiPrescriptionClient.PrescriptionView prescription = requirePrescription(toolState);
            Map<String, Object> result = confirmedResult(claim, prescription, finalLines, riskLevel,
                    request.manualOverrideReason(), itemsChanged, scope, sidecar);
            boolean finalized = pendingActionService.completeExecution(claim.pendingActionId(),
                    claim.attemptId(), recordSupport.write(result));
            if (!finalized) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "pending action was finalized by another execution attempt");
            }
            record = recordSupport.updateRecord(record, confirmDraft(template, claim, scope, writeContext,
                    draftRound, result, executionContext, AiCallStatus.SUCCEEDED));
            log.info("AI prescription confirmed recordId={} recordNo={} pendingActionId={} prescriptionId={} "
                            + "prescriptionNo={} riskLevel={} itemsChanged={} mode={}", record.getId(),
                    record.getRecordNo(), claim.pendingActionId(), prescription.id(), prescription.prescriptionNo(),
                    riskLevel, itemsChanged, draftRound.mode());
            return new AiAgentResponse(record.getId(), SCENARIO, STAGE_PRESCRIPTION_CONFIRMED,
                    confirmReply(prescription, riskLevel), result, null, executionContext.getTraces(), List.of(),
                    draftRound.mode());
        }

        // Draft saved but blocked: the original action is consumed before the follow-up exists, so a
        // replayed token can never create a second draft.
        Map<String, Object> followUpPayload = overridePayload(scope, draft, review, finalLines, riskLevel,
                writeContext, sidecar);
        IssuedPendingAction followUp = pendingActionService.createPendingAction(currentUser,
                AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE, claim.pendingActionId(), scope.patientId(),
                scope.visitCaseId(), scope.doctorStaffId(), followUpPayload);
        Map<String, Object> result = overrideRequiredResult(claim, draft, review, finalLines, riskLevel,
                followUp.pendingActionId(), itemsChanged, degraded, sidecar);
        boolean finalized = pendingActionService.completeExecution(claim.pendingActionId(), claim.attemptId(),
                recordSupport.write(result));
        if (!finalized) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action was finalized by another execution attempt");
        }
        record = recordSupport.updateRecord(record, confirmDraft(template, claim, scope, writeContext, draftRound,
                result, executionContext, AiCallStatus.SUCCEEDED));
        PendingActionView pendingActionView = new PendingActionView(followUp.pendingActionId(),
                followUp.confirmationToken(), AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE,
                followUp.expiresAt(), summarizeOverridePayload(followUpPayload));
        log.info("AI prescription draft requires override recordId={} recordNo={} pendingActionId={} "
                        + "prescriptionId={} reviewId={} riskLevel={} followUpPendingActionId={}", record.getId(),
                record.getRecordNo(), claim.pendingActionId(), draft.prescriptionId(), review.id(), riskLevel,
                followUp.pendingActionId());
        String reply = overrideRequiredReply(draft, riskLevel);
        Map<String, Object> structuredData = new LinkedHashMap<>(result);
        structuredData.put("reply", reply);
        structuredData.put("pendingActionId", followUp.pendingActionId());
        structuredData.put("pendingActionType", AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE.name());
        structuredData.put("pendingActionExpiresAt", followUp.expiresAt().toString());
        return new AiAgentResponse(record.getId(), SCENARIO, STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE, reply,
                structuredData, pendingActionView, executionContext.getTraces(), List.of(), draftRound.mode());
    }

    /** {@code CONFIRM_PRESCRIPTION_OVERRIDE}: only {@code ai-confirm}, never a second draft. */
    private AiAgentResponse confirmOverride(ClaimedPendingAction claim, Map<String, Object> payload,
            PrescriptionScope scope, PrescriptionConfirmRequest request, PromptTemplateDefinition template,
            ToolExecutionContext executionContext) {
        Long prescriptionId = optionalLong(payload.get("prescriptionId"));
        Long reviewRecordId = optionalLong(payload.get("aiReviewRecordId"));
        if (prescriptionId == null || reviewRecordId == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action payload is missing prescriptionId or aiReviewRecordId");
        }
        List<DraftLine> lines = linesOf(payload);
        List<DrugSafetyFinding> findings = checkMedications(lines, text(payload.get("allergyHistory")));
        // Phase 2: the override confirmation keeps the same non downgradable sidecar floor that the
        // blocked draft carried in its signed payload.
        PrescriptionSidecarSnapshot sidecar = sidecarFromPayload(payload);
        String riskLevel = riskLevelName(elevateRisk(
                resolveRisk(findings, parseRisk(text(payload.get("riskLevel"))), false),
                parseRisk(sidecar == null ? null : sidecar.riskLevel())));
        WriteContext writeContext = new WriteContext(claim, scope, payload, lines, findings,
                text(payload.get("medicationSuggestions")), text(payload.get("interactionWarnings")),
                request.manualOverrideReason(), optionalLong(payload.get("templateId")), false,
                text(payload.get("diagnosisSummary")));
        writeContext.riskLevel = riskLevel;

        AtomicReference<AiPrescriptionClient.PrescriptionView> prescriptionRef = new AtomicReference<>();
        List<ToolCallback> confirmTools = List.of(overrideConfirmTool(writeContext, prescriptionId,
                reviewRecordId, prescriptionRef));
        AiModelResult modelResult = toolOrchestrator.generateWithTools(
                new AiModelRequest(SCENARIO, template.getTemplateBody(), template.getTemplateVersion(),
                        confirmModelInput(writeContext, AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE),
                        confirmationRagContext()),
                confirmTools, executionContext,
                List.of(new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_CONFIRM, Map.of())));
        if (prescriptionRef.get() == null) {
            invokeToolRequired(confirmTools, TOOL_CONFIRM, Map.of(), executionContext);
        }
        AiPrescriptionClient.PrescriptionView prescription = prescriptionRef.get();
        if (prescription == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "ai-confirm returned no prescription");
        }
        Map<String, Object> result = confirmedResult(claim, prescription, lines, riskLevel,
                request.manualOverrideReason(), false, scope, sidecar);
        boolean finalized = pendingActionService.completeExecution(claim.pendingActionId(), claim.attemptId(),
                recordSupport.write(result));
        if (!finalized) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action was finalized by another execution attempt");
        }
        AiInteractionRecord record = recordSupport.createRecord(confirmDraft(template, claim, scope,
                writeContext, modelResult, result, executionContext, AiCallStatus.SUCCEEDED));
        log.info("AI prescription override confirmed recordId={} recordNo={} pendingActionId={} prescriptionId={} "
                        + "prescriptionNo={} riskLevel={} manualOverrideReasonLength={}", record.getId(),
                record.getRecordNo(), claim.pendingActionId(), prescription.id(), prescription.prescriptionNo(),
                riskLevel, request.manualOverrideReason() == null ? 0
                        : request.manualOverrideReason().trim().length());
        return new AiAgentResponse(record.getId(), SCENARIO, STAGE_PRESCRIPTION_CONFIRMED,
                confirmReply(prescription, riskLevel), result, null, executionContext.getTraces(), List.of(),
                modelResult.mode());
    }

    // -------------------------------------------------------------- tooling

    // --------------------------------------- optional LangGraph prescription sidecar

    /**
     * Calls the LangGraph prescription sidecar through the optional client provider.
     *
     * <p>The sidecar is pure enrichment, never a dependency: the {@link ObjectProvider} resolves to
     * {@code null} when the client bean is absent, {@link LangChainSidecarClient} already folds
     * provider failures, timeouts and an open breaker into {@link Optional#empty()}, and the guard
     * below keeps even an unexpected runtime failure from breaking the prescription flow.</p>
     *
     * @return the sidecar snapshot, or {@code null} when the sidecar is absent or degraded
     */
    private PrescriptionSidecarSnapshot invokePrescriptionSidecar(String doctorIntent, String diagnosisSummary,
            String allergyHistory, String pastMedicalHistory, List<DraftLine> lines, String traceId) {
        LangChainSidecarClient sidecarClient = langChainSidecarClientProvider == null ? null
                : langChainSidecarClientProvider.getIfAvailable();
        if (sidecarClient == null) {
            return null;
        }
        try {
            LangChainPrescriptionRequest sidecarRequest = new LangChainPrescriptionRequest(
                    blankToNull(diagnosisSummary), blankToNull(doctorIntent), blankToNull(allergyHistory),
                    blankToNull(pastMedicalHistory), sidecarItems(lines));
            Optional<LangChainPrescriptionResult> result = sidecarClient.prescriptionGraph(sidecarRequest, traceId);
            return result.map(this::sidecarSnapshot).orElse(null);
        } catch (RuntimeException ex) {
            log.warn("LangGraph sidecar prescription skipped traceId={} reason={}",
                    ServiceTokenProvider.resolveTraceId(traceId), sanitize(ex));
            return null;
        }
    }

    /** Projects the AI draft lines onto the sidecar contract: no patient id, no invented fields. */
    private List<LangChainPrescriptionRequest.DraftItem> sidecarItems(List<DraftLine> lines) {
        List<LangChainPrescriptionRequest.DraftItem> items = new ArrayList<>();
        for (DraftLine line : lines) {
            items.add(new LangChainPrescriptionRequest.DraftItem(line.drugName(), null, null, line.dosage(),
                    line.frequency(), line.durationDays(), line.quantity()));
        }
        return items;
    }

    private PrescriptionSidecarSnapshot sidecarSnapshot(LangChainPrescriptionResult result) {
        List<String> alerts = new ArrayList<>(result.ddiAlerts());
        alerts.addAll(result.allergyAlerts());
        return new PrescriptionSidecarSnapshot(ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR, result.mode(),
                result.riskLevel(), result.riskFlags(), result.graphTrace(), blankToNull(result.summary()),
                result.counselingPoints(), List.copyOf(alerts));
    }

    /**
     * Rehydrates the sidecar snapshot that was frozen in the signed pending action payload.
     *
     * @return the snapshot, or {@code null} when no sidecar contributed to the assist phase
     */
    private PrescriptionSidecarSnapshot sidecarFromPayload(Map<String, Object> payload) {
        if (payload == null) {
            return null;
        }
        String riskLevel = blankToNull(text(payload.get("sidecarRiskLevel")));
        String mode = blankToNull(text(payload.get("langGraphMode")));
        if (riskLevel == null && mode == null) {
            return null;
        }
        return new PrescriptionSidecarSnapshot(
                firstNonBlank(text(payload.get("orchestrationEngine")),
                        ORCHESTRATION_ENGINE_LANGGRAPH_SIDECAR),
                mode, riskLevel, stringList(payload.get("langGraphRiskFlags")),
                nodeTraces(payload.get("langGraphTrace")),
                blankToNull(text(payload.get("langGraphSummary"))), stringList(payload.get("counselingPoints")),
                stringList(payload.get("langGraphAlerts")));
    }

    /** Rebuilds the typed node trace out of the signed payload JSON so the view type never varies. */
    private List<LangChainTriageResult.NodeTrace> nodeTraces(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<LangChainTriageResult.NodeTrace> traces = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof LangChainTriageResult.NodeTrace trace) {
                traces.add(trace);
            } else if (item instanceof Map<?, ?> map) {
                traces.add(new LangChainTriageResult.NodeTrace(text(map.get("node")), text(map.get("status")),
                        text(map.get("detail")), optionalInt(map.get("elapsedMs"))));
            }
        }
        return List.copyOf(traces);
    }

    /**
     * Publishes the sidecar snapshot into a structured data / signed payload / confirm result map.
     * A {@code null} snapshot leaves the map completely untouched (the pure Spring AI path).
     */
    private void applySidecarView(Map<String, Object> target, PrescriptionSidecarSnapshot sidecar) {
        if (sidecar == null) {
            return;
        }
        target.put("orchestrationEngine", sidecar.orchestrationEngine());
        putIfPresent(target, "langGraphMode", sidecar.mode());
        putIfPresent(target, "langGraphRiskLevel", sidecar.riskLevel());
        target.put("langGraphRiskFlags", sidecar.riskFlags());
        putIfPresent(target, "langGraphTrace", sidecar.graphTrace());
        putIfPresent(target, "langGraphSummary", sidecar.summary());
        target.put("counselingPoints", sidecar.counselingPoints());
        target.put("langGraphAlerts", sidecar.alerts());
    }

    private List<ToolCallback> readOnlyTools(PrescriptionToolState toolState, PrescriptionScope scope,
            String effectiveTraceId) {
        return List.of(
                toolFactory.functionalTool(TOOL_GET_VISIT_CLINICAL_BUNDLE,
                        "读取本次就诊的真实临床资料聚合：门诊病历、诊断、医嘱、患者过敏史/既往史与检查检验最终结果。",
                        AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                        (arguments, context) -> {
                            VisitClinicalBundleLoader.VisitClinicalContext clinical = toolState.clinicalContext.get();
                            if (clinical == null) {
                                clinical = clinicalBundleLoader.load(scope.visitCaseId(), scope.actor(),
                                        scope.patientId(), traceIdOf(context, effectiveTraceId));
                                toolState.clinicalContext.set(clinical);
                            }
                            return toolFactory.toJson(clinicalBundleView(scope, clinical));
                        }),
                toolFactory.functionalTool(TOOL_SEARCH_MEDICINES,
                        "按关键词检索真实药品目录（catalog-service），返回可用于处方草案的真实药品。",
                        SEARCH_MEDICINES_INPUT_SCHEMA,
                        (arguments, context) -> {
                            String keyword = firstNonBlank(text(arguments.get("keyword")),
                                    defaultSearchKeyword(toolState));
                            String dosageForm = blankToNull(text(arguments.get("dosageForm")));
                            Integer limit = optionalInt(arguments.get("limit"));
                            int effectiveLimit = limit == null || limit <= 0 ? DEFAULT_SEARCH_LIMIT
                                    : Math.min(limit, 20);
                            List<AiCatalogClient.Medicine> medicines = searchCatalogMedicines(keyword, dosageForm,
                                    effectiveLimit, traceIdOf(context, effectiveTraceId), toolState);
                            toolState.medicines.set(medicines);
                            Map<String, Object> result = new LinkedHashMap<>();
                            result.put("count", toolState.medicines.get().size());
                            result.put("keyword", keyword);
                            result.put("medicines", medicineViews(toolState.medicines.get()));
                            return toolFactory.toJson(result);
                        }),
                toolFactory.functionalTool(TOOL_CHECK_DRUG_INTERACTIONS,
                        "使用真实 DDI/过敏规则库（DrugSafetyRuleService）复核草案药品的相互作用与患者过敏风险。",
                        CHECK_INTERACTIONS_INPUT_SCHEMA,
                        (arguments, context) -> checkInteractions(toolState, arguments)));
    }

    private String checkInteractions(PrescriptionToolState toolState, Map<String, Object> arguments) {
        List<MedicationItem> items = requestedMedicationItems(arguments);
        if (items.isEmpty()) {
            items = defaultMedicationItems(toolState);
        }
        VisitClinicalBundleLoader.VisitClinicalContext clinical = toolState.clinicalContext.get();
        // The allergy history always comes from the server-side patient record, never from the model.
        String allergyHistory = clinical == null ? null : clinical.allergyHistory();
        List<DrugSafetyFinding> findings = drugSafetyRuleService.checkMedications(items, allergyHistory);
        toolState.findings.set(findings);
        String riskLevel = riskLevelName(drugSafetyRuleService.highestRisk(findings));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("riskLevel", riskLevel);
        result.put("highRisk", isHighRisk(riskLevel));
        result.put("count", findings.size());
        result.put("findings", findingViews(findings));
        result.put("checkedMedicines", items.stream()
                .map(item -> firstNonBlank(text(item.medicineCode()), text(item.genericName())))
                .toList());
        result.put("allergyHistoryChecked", !isBlank(allergyHistory));
        return toolFactory.toJson(result);
    }

    // ------------------------------------------- TCM pharmacopoeia enrichment

    /**
     * Prefetches the clinical bundle through the non-auditing loader before any RAG query.
     *
     * <p>The auditing tool callback only records the one ordered `getVisitClinicalBundle` trace; it
     * must not trigger a second downstream HTTP round. A prefetch failure is logged and left to the
     * audited tool / fail-closed {@code ensureClinicalBundle} path.</p>
     */
    private void prefetchClinicalContext(PrescriptionScope scope, String traceId, PrescriptionToolState toolState) {
        try {
            VisitClinicalBundleLoader.VisitClinicalContext clinical = clinicalBundleLoader.load(
                    scope.visitCaseId(), scope.actor(), scope.patientId(), traceId);
            if (clinical != null) {
                toolState.clinicalContext.set(clinical);
            }
        } catch (RuntimeException ex) {
            log.warn("AI prescription clinical prefetch failed visitCaseId={} reason={}",
                    scope.visitCaseId(), sanitize(ex));
        }
    }

    /**
     * Runs the TCM pharmacopoeia sidecar only for a TCM-intent / herb-template / herbal-piece
     * prescription. Pure western prescriptions return {@code null} before any sidecar interaction.
     */
    private TcmRagEnrichment enrichTcmPharmacopoeia(PrescriptionAssistRequest request,
            PrescriptionToolState toolState, List<DraftLine> lines, String diagnosisSummary, String traceId) {
        RagSidecarClient client = ragSidecarClientProvider == null ? null
                : ragSidecarClientProvider.getIfAvailable();
        if (client == null) {
            return null;
        }
        TcmCatalogMappingRegistry registry = tcmMappingRegistry();
        if (!shouldUseTcmRag(request, toolState, lines, registry)) {
            return null;
        }

        Map<Integer, TcmCatalogMappingRegistry.Entry> lineEntries = new LinkedHashMap<>();
        Set<String> herbNames = new LinkedHashSet<>();
        for (int index = 0; index < lines.size(); index++) {
            TcmCatalogMappingRegistry.Entry entry = resolveTcmEntry(registry, lines.get(index));
            if (entry != null) {
                lineEntries.put(index, entry);
                addHerbName(herbNames, herbalName(entry));
            }
        }
        for (AiCatalogClient.Medicine medicine : toolState.medicines.get()) {
            if (medicine == null) {
                continue;
            }
            TcmCatalogMappingRegistry.Entry entry = resolveTcmEntry(registry, medicine);
            if (entry != null) {
                addHerbName(herbNames, herbalName(entry));
            } else if (isTcmMedicine(medicine, registry)) {
                addHerbName(herbNames, firstNonBlank(medicine.genericName(), medicine.tradeName(),
                        medicine.medicineCode()));
            }
        }

        List<String> herbs = List.copyOf(herbNames);
        List<RagSidecarClient.CompatibilityPair> pairs = List.of();
        if (!herbs.isEmpty()) {
            try {
                List<RagSidecarClient.CompatibilityPair> sidecarPairs = client.compatibilityEvidence(herbs, traceId);
                pairs = sidecarPairs == null ? List.of() : sidecarPairs;
            } catch (RuntimeException ex) {
                log.warn("TCM pharmacopoeia compatibility evidence degraded traceId={} reason={}",
                        ServiceTokenProvider.resolveTraceId(traceId), sanitize(ex));
            }
        }
        List<RagSidecarClient.SearchHit> hits = List.of();
        String query = firstNonBlank(request == null ? null : request.doctorIntent(), diagnosisSummary,
                herbs.isEmpty() ? null : String.join(" ", herbs), "中药饮片");
        List<String> searchSections = herbs.isEmpty() ? List.of("功能与主治") : null;
        List<String> herbFilter = herbs.isEmpty() ? null : herbs;
        try {
            Optional<RagSidecarClient.SearchResponse> search = client.search(query, searchSections, 3, herbFilter, traceId);
            if (search != null && search.isPresent() && search.get().hits() != null) {
                hits = search.get().hits().stream().filter(java.util.Objects::nonNull).toList();
            }
        } catch (RuntimeException ex) {
            log.warn("TCM pharmacopoeia search degraded traceId={} reason={}",
                    ServiceTokenProvider.resolveTraceId(traceId), sanitize(ex));
        }

        List<Map<String, Object>> compatibilityViews = new ArrayList<>();
        Set<String> externalCitations = new LinkedHashSet<>();
        Map<String, List<String>> citationsByHerb = new LinkedHashMap<>();
        Map<String, String> snippetByHerb = new LinkedHashMap<>();
        DrugRiskLevel highestRisk = null;
        for (RagSidecarClient.CompatibilityPair pair : pairs) {
            if (pair == null) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            putIfPresent(view, "herbA", pair.herbA());
            putIfPresent(view, "herbB", pair.herbB());
            putIfPresent(view, "severity", pair.severity());
            putIfPresent(view, "citationId", pair.citationId());
            putIfPresent(view, "source", pair.source());
            putIfPresent(view, "section", pair.section());
            putIfPresent(view, "page", pair.page());
            putIfPresent(view, "snippet", pair.snippet());
            compatibilityViews.add(view);
            if (!isBlank(pair.citationId())) {
                externalCitations.add(pair.citationId().trim());
            }
            addHerbCitation(citationsByHerb, pair.herbA(), pair.citationId());
            addHerbCitation(citationsByHerb, pair.herbB(), pair.citationId());
            if (!isBlank(pair.snippet())) {
                snippetByHerb.putIfAbsent(text(pair.herbA()), pair.snippet().trim());
                snippetByHerb.putIfAbsent(text(pair.herbB()), pair.snippet().trim());
            }
            highestRisk = elevateRisk(highestRisk, parseRisk(pair.severity()));
        }
        for (RagSidecarClient.SearchHit hit : hits) {
            if (!isBlank(hit.citationId())) {
                externalCitations.add(hit.citationId().trim());
            }
            addHerbCitation(citationsByHerb, hit.herbName(), hit.citationId());
            if (!isBlank(hit.snippet())) {
                snippetByHerb.putIfAbsent(text(hit.herbName()), hit.snippet().trim());
            }
        }

        List<Map<String, Object>> itemReasons = new ArrayList<>();
        for (Map.Entry<Integer, TcmCatalogMappingRegistry.Entry> lineEntry : lineEntries.entrySet()) {
            DraftLine line = lines.get(lineEntry.getKey());
            TcmCatalogMappingRegistry.Entry entry = lineEntry.getValue();
            String herbName = herbalName(entry);
            Map<String, Object> reason = new LinkedHashMap<>();
            putIfPresent(reason, "drugId", line.drugId());
            putIfPresent(reason, "drugName", line.drugName());
            putIfPresent(reason, "herbName", herbName);
            putIfPresent(reason, "variant", entry.variant());
            List<String> citations = citationsByHerb.getOrDefault(herbName, List.of());
            if (citations.isEmpty() && entry.variant() != null) {
                citations = citationsByHerb.getOrDefault(entry.variant(), List.of());
            }
            List<String> snippetCandidates = new ArrayList<>();
            if (!isBlank(snippetByHerb.get(herbName))) {
                snippetCandidates.add(snippetByHerb.get(herbName));
            }
            String snippet = snippetCandidates.isEmpty() ? null : snippetCandidates.get(0);
            reason.put("reason", snippet != null ? snippet
                    : "药典检索暂不可用，请人工核对《中国药典》2025年版一部原文");
            reason.put("citationIds", List.copyOf(citations));
            itemReasons.add(reason);
        }

        return new TcmRagEnrichment(List.copyOf(externalCitations), List.copyOf(itemReasons),
                List.copyOf(compatibilityViews),
                highestRisk == null ? null : highestRisk.name());
    }

    private boolean shouldUseTcmRag(PrescriptionAssistRequest request, PrescriptionToolState toolState,
            List<DraftLine> lines, TcmCatalogMappingRegistry registry) {
        if (request != null) {
            if (containsTcmKeyword(request.doctorIntent())) {
                return true;
            }
            if (request.templateId() != null && TCM_TEMPLATE_IDS.contains(request.templateId())) {
                return true;
            }
        }
        for (AiCatalogClient.Medicine medicine : toolState.medicines.get()) {
            if (isTcmMedicine(medicine, registry)) {
                return true;
            }
        }
        for (DraftLine line : lines) {
            if (resolveTcmEntry(registry, line) != null) {
                return true;
            }
        }
        return false;
    }

    private boolean containsTcmKeyword(String intent) {
        if (isBlank(intent)) {
            return false;
        }
        for (String keyword : TCM_INTENT_KEYWORDS) {
            if (intent.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private boolean isTcmMedicine(AiCatalogClient.Medicine medicine, TcmCatalogMappingRegistry registry) {
        if (medicine == null) {
            return false;
        }
        if (registry != null && registry.isTcmDosageForm(medicine.dosageForm())) {
            return true;
        }
        if (medicine.medicineCode() != null
                && medicine.medicineCode().trim().toUpperCase(Locale.ROOT).startsWith("MED-TCM-")) {
            return true;
        }
        return registry != null && registry.findByMedicineId(medicine.id()).isPresent();
    }

    private TcmCatalogMappingRegistry.Entry resolveTcmEntry(TcmCatalogMappingRegistry registry, DraftLine line) {
        if (registry == null || line == null) {
            return null;
        }
        Optional<TcmCatalogMappingRegistry.Entry> byId = registry.findByMedicineId(line.drugId());
        if (byId.isPresent()) {
            return byId.get();
        }
        return registry.findByName(line.drugName()).orElse(null);
    }

    private TcmCatalogMappingRegistry.Entry resolveTcmEntry(TcmCatalogMappingRegistry registry,
            AiCatalogClient.Medicine medicine) {
        if (registry == null || medicine == null) {
            return null;
        }
        return registry.resolve(medicine.id(), medicine.medicineCode(), medicine.genericName(),
                medicine.tradeName()).orElse(null);
    }

    private String herbalName(TcmCatalogMappingRegistry.Entry entry) {
        return firstNonBlank(entry.herbName(), entry.genericName(), entry.tradeName());
    }

    private void addHerbName(Set<String> target, String value) {
        if (!isBlank(value)) {
            target.add(value.trim());
        }
    }

    private void addHerbCitation(Map<String, List<String>> target, String herb, String citationId) {
        if (isBlank(herb) || isBlank(citationId)) {
            return;
        }
        List<String> citations = target.computeIfAbsent(herb.trim(), ignored -> new ArrayList<>());
        if (!citations.contains(citationId.trim())) {
            citations.add(citationId.trim());
        }
    }

    private TcmCatalogMappingRegistry tcmMappingRegistry() {
        return tcmCatalogMappingRegistryProvider == null ? null
                : tcmCatalogMappingRegistryProvider.getIfAvailable();
    }

    private ToolCallback saveDraftTool(WriteContext context, ConfirmToolState toolState) {
        // The draft arguments are ignored on purpose: the visit case, the patient, the doctor and the
        // final items come exclusively from the signed pending action payload plus the doctor request.
        return toolFactory.functionalTool(TOOL_SAVE_DRAFT,
                "将已验签的处方草案写入 prescription-service（真实 ai-save-draft），不接受参数覆盖。",
                AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                (arguments, toolContext) -> {
                    AiPrescriptionClient.DraftResult existing = toolState.draft.get();
                    if (existing != null) {
                        return toolFactory.toJson(existing);
                    }
                    AiPrescriptionClient.DraftResult draft = prescriptionClient.saveDraft(
                            new AiPrescriptionClient.AiSaveDraftRequest(context.scope.actor(),
                                    context.scope.visitCaseId(), context.medicalOrderId(),
                                    context.diagnosisSummary, context.templateId,
                                    draftItems(context.lines)),
                            "agent:" + context.claim.pendingActionId() + ":rx:draft",
                            traceIdOf(toolContext, context.claim.pendingActionId()));
                    if (draft == null || draft.prescriptionId() == null) {
                        throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                                "ai-save-draft returned no prescription");
                    }
                    toolState.draft.set(draft);
                    return toolFactory.toJson(draft);
                });
    }

    private ToolCallback saveReviewTool(WriteContext context, ConfirmToolState toolState) {
        return toolFactory.functionalTool(TOOL_SAVE_REVIEW,
                "写入 AI 处方审核记录（真实 ai-save-review），aiRecordId 与 rawResult 由服务端绑定。",
                AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                (arguments, toolContext) -> {
                    AiPrescriptionClient.ReviewView existing = toolState.review.get();
                    if (existing != null) {
                        return toolFactory.toJson(existing);
                    }
                    AiPrescriptionClient.DraftResult draft = requireDraft(toolState);
                    String aiRecordId = blankToNull(toolState.aiRecordId.get());
                    if (aiRecordId == null) {
                        throw new BusinessException(ErrorCode.INTERNAL_ERROR,
                                "ai-save-review requires a persisted aiRecordId");
                    }
                    AiPrescriptionClient.ReviewView review = prescriptionClient.saveReview(
                            new AiPrescriptionClient.AiSaveReviewRequest(context.scope.actor(),
                                    draft.prescriptionId(), draft.version(), aiRecordId, context.riskLevel,
                                    deterministicRiskName(context.findings), context.degraded,
                                    context.medicationSuggestions, context.interactionWarnings,
                                    context.rawReviewJson),
                            "agent:" + context.claim.pendingActionId() + ":rx:review",
                            traceIdOf(toolContext, context.claim.pendingActionId()));
                    if (review == null || review.id() == null) {
                        throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                                "ai-save-review returned no review record");
                    }
                    toolState.review.set(review);
                    return toolFactory.toJson(review);
                });
    }

    private ToolCallback confirmTool(WriteContext context, ConfirmToolState toolState) {
        return toolFactory.functionalTool(TOOL_CONFIRM,
                "确认已审核的电子处方（真实 ai-confirm），绑定审核记录与医生手工放行理由。",
                AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                (arguments, toolContext) -> {
                    AiPrescriptionClient.PrescriptionView existing = toolState.prescription.get();
                    if (existing != null) {
                        return toolFactory.toJson(existing);
                    }
                    AiPrescriptionClient.DraftResult draft = requireDraft(toolState);
                    AiPrescriptionClient.ReviewView review = requireReview(toolState);
                    return confirmPrescription(context, draft.prescriptionId(), review.id(), toolContext,
                            toolState.prescription);
                });
    }

    private ToolCallback overrideConfirmTool(WriteContext context, Long prescriptionId, Long reviewRecordId,
            AtomicReference<AiPrescriptionClient.PrescriptionView> prescriptionRef) {
        return toolFactory.functionalTool(TOOL_CONFIRM,
                "使用服务端已验签的续接快照确认电子处方（真实 ai-confirm），不接受参数覆盖。",
                AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                (arguments, toolContext) -> {
                    AiPrescriptionClient.PrescriptionView existing = prescriptionRef.get();
                    if (existing != null) {
                        return toolFactory.toJson(existing);
                    }
                    return confirmPrescription(context, prescriptionId, reviewRecordId, toolContext,
                            prescriptionRef);
                });
    }

    private String confirmPrescription(WriteContext context, Long prescriptionId, Long reviewRecordId,
            ToolExecutionContext toolContext, AtomicReference<AiPrescriptionClient.PrescriptionView> ref) {
        AiPrescriptionClient.PrescriptionView prescription = prescriptionClient.confirm(
                new AiPrescriptionClient.AiConfirmRequest(context.scope.actor(), prescriptionId, reviewRecordId,
                        context.manualOverrideReason),
                "agent:" + context.claim.pendingActionId() + ":rx:confirm",
                traceIdOf(toolContext, context.claim.pendingActionId()));
        if (prescription == null || prescription.id() == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "ai-confirm returned no prescription");
        }
        ref.set(prescription);
        return toolFactory.toJson(prescription);
    }

    private void ensureClinicalBundle(List<ToolCallback> tools, PrescriptionToolState toolState,
            ToolExecutionContext executionContext) {
        if (toolState.clinicalContext.get() != null) {
            return;
        }
        if (!invokeTool(tools, TOOL_GET_VISIT_CLINICAL_BUNDLE, Map.of(), executionContext)) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "outpatient clinical bundle is required for the AI prescription assistant");
        }
    }

    private void ensureMedicines(List<ToolCallback> tools, PrescriptionToolState toolState,
            ToolExecutionContext executionContext) {
        if (!toolState.medicines.get().isEmpty()) {
            return;
        }
        Map<String, Object> arguments = new LinkedHashMap<>();
        putIfPresent(arguments, "keyword", defaultSearchKeyword(toolState));
        if (!invokeTool(tools, TOOL_SEARCH_MEDICINES, arguments, executionContext)) {
            toolState.warnings.add(TOOL_SEARCH_MEDICINES + " unavailable during prescription assist");
        }
        if (toolState.medicines.get().isEmpty()) {
            toolState.warnings.add("NO_CATALOG_MEDICINE_MATCHED");
        }
    }

    private void ensureDrugSafetyCheck(List<ToolCallback> tools, PrescriptionToolState toolState,
            ToolExecutionContext executionContext) {
        if (toolState.findings.get() != null) {
            return;
        }
        if (!invokeTool(tools, TOOL_CHECK_DRUG_INTERACTIONS, Map.of(), executionContext)) {
            toolState.warnings.add(TOOL_CHECK_DRUG_INTERACTIONS + " unavailable during prescription assist");
            toolState.findings.set(List.of());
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
            log.warn("AI prescription tool invocation failed tool={} reason={}", toolName, sanitize(ex));
            return false;
        }
    }

    private void invokeToolRequired(List<ToolCallback> tools, String toolName, Map<String, Object> arguments,
            ToolExecutionContext executionContext) {
        ToolCallback callback = findTool(tools, toolName);
        if (callback == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "agent tool is not registered: " + toolName);
        }
        // Deliberately does not swallow failures: the pending action must be marked FAILED and the real
        // downstream business error must reach the doctor untouched.
        callback.call(toolFactory.toJson(arguments), new ToolContext(executionContext.asToolContextMap()));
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

    private AiPrescriptionClient.DraftResult requireDraft(ConfirmToolState toolState) {
        AiPrescriptionClient.DraftResult draft = toolState.draft.get();
        if (draft == null || draft.prescriptionId() == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR,
                    "ai-save-draft must run before ai-save-review or ai-confirm");
        }
        return draft;
    }

    private AiPrescriptionClient.ReviewView requireReview(ConfirmToolState toolState) {
        AiPrescriptionClient.ReviewView review = toolState.review.get();
        if (review == null || review.id() == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR,
                    "ai-save-review must run before ai-confirm");
        }
        return review;
    }

    private AiPrescriptionClient.PrescriptionView requirePrescription(ConfirmToolState toolState) {
        AiPrescriptionClient.PrescriptionView prescription = toolState.prescription.get();
        if (prescription == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "ai-confirm returned no prescription");
        }
        return prescription;
    }

    // -------------------------------------------------------- scope & actor

    private PrescriptionScope resolveScope(CurrentUserInfo currentUser, Long visitCaseId,
            Long targetDoctorStaffId, String traceId) {
        requireAuthenticated(currentUser);
        String role = currentUser.getActiveRole();
        if (!AGENT_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "role " + role + " cannot access the AI prescription assistant");
        }
        AiOutpatientClient.VisitCase visitCase = outpatientClient.getVisitCase(visitCaseId, traceId);
        if (visitCase == null || visitCase.id() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        if (visitCase.patientId() == null || visitCase.doctorStaffId() == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "visit case has no bound patient or attending doctor");
        }
        if ("DOCTOR".equals(role)) {
            if (currentUser.getStaffId() == null
                    || !currentUser.getStaffId().equals(visitCase.doctorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "doctor can only use the AI prescription assistant for their own visit case");
            }
        } else {
            if (targetDoctorStaffId == null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "targetDoctorStaffId is required for ADMIN actors");
            }
            if (!targetDoctorStaffId.equals(visitCase.doctorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "administrator must target the doctor who actually owns the visit case");
            }
        }
        InternalActorEnvelope actor = new InternalActorEnvelope(currentUser.getAccountId(), role,
                currentUser.getStaffId(), currentUser.getPatientId(), visitCase.patientId(),
                visitCase.doctorStaffId(), currentUser.getTenant());
        return new PrescriptionScope(visitCase.id(), visitCase.patientId(), visitCase.doctorStaffId(),
                visitCase.patientName(), visitCase.departmentName(), actor);
    }

    private PrescriptionScope scopeFromClaim(ClaimedPendingAction claim, Map<String, Object> payload) {
        Long patientId = optionalLong(payload.get("patientId"));
        Long doctorStaffId = optionalLong(payload.get("doctorStaffId"));
        Long visitCaseId = optionalLong(payload.get("visitCaseId"));
        if (patientId == null || doctorStaffId == null || visitCaseId == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action payload is missing the resolved patient/doctor/visit case");
        }
        InternalActorEnvelope actor = new InternalActorEnvelope(claim.actorAccountId(), claim.actorRole(),
                claim.actorStaffId(), claim.actorPatientId(), patientId, doctorStaffId, claim.tenantId());
        return new PrescriptionScope(visitCaseId, patientId, doctorStaffId, text(payload.get("patientName")),
                text(payload.get("departmentName")), actor);
    }

    private void requirePendingActionOwner(CurrentUserInfo currentUser, AiPendingAction pendingAction) {
        String actorRole = pendingAction.getActorRole();
        if (actorRole == null || !AGENT_ROLES.contains(actorRole)
                || !CONFIRM_TYPES.contains(pendingAction.getActionType())) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "pending action is not an AI prescription confirmation");
        }
        if (!currentUser.getActiveRole().equals(actorRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "pending action was issued to another role");
        }
        if (currentUser.getAccountId() == null || pendingAction.getActorAccountId() == null
                || !currentUser.getAccountId().equals(pendingAction.getActorAccountId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "pending action was issued to another account");
        }
        if ("DOCTOR".equals(actorRole) && (currentUser.getStaffId() == null
                || !currentUser.getStaffId().equals(pendingAction.getActorStaffId()))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "pending action was issued to another doctor");
        }
        if (pendingAction.getStatus() == AiPendingActionStatus.CONSUMED
                || pendingAction.getStatus() == AiPendingActionStatus.FAILED
                || pendingAction.getStatus() == AiPendingActionStatus.EXPIRED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action already finalized: " + pendingAction.getStatus().name());
        }
    }

    // ------------------------------------------------------------- payloads

    private Map<String, Object> prescriptionPayload(PrescriptionScope scope, PrescriptionAssistRequest request,
            String diagnosisSummary, List<DraftLine> lines, List<DrugSafetyFinding> findings, String riskLevel,
            boolean degraded, String medicationSuggestions, String interactionWarnings,
            VisitClinicalBundleLoader.VisitClinicalContext clinical, PrescriptionSidecarSnapshot sidecar) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("visitCaseId", scope.visitCaseId());
        payload.put("patientId", scope.patientId());
        payload.put("doctorStaffId", scope.doctorStaffId());
        putIfPresent(payload, "templateId", request.templateId());
        putIfPresent(payload, "diagnosisSummary", diagnosisSummary);
        payload.put("items", draftLineViews(lines));
        payload.put("riskLevel", riskLevel);
        payload.put("degraded", degraded);
        payload.put("medicationSuggestions", medicationSuggestions);
        payload.put("interactionWarnings", interactionWarnings);
        payload.put("ddiFindings", findingViews(findings));
        putIfPresent(payload, "allergyHistory", clinical == null ? null : clinical.allergyHistory());
        putIfPresent(payload, "pastMedicalHistory", clinical == null ? null : clinical.pastMedicalHistory());
        putIfPresent(payload, "patientName", scope.patientName());
        putIfPresent(payload, "departmentName", scope.departmentName());
        // Phase 2: the signed payload freezes the sidecar snapshot under the SHA-256 signature so
        // the confirmation phase can honour it as a non-downgradable risk floor.
        applySidecarView(payload, sidecar);
        putIfPresent(payload, "sidecarRiskLevel", sidecar == null ? null : sidecar.riskLevel());
        return payload;
    }

    private Map<String, Object> overridePayload(PrescriptionScope scope, AiPrescriptionClient.DraftResult draft,
            AiPrescriptionClient.ReviewView review, List<DraftLine> lines, String riskLevel,
            WriteContext writeContext, PrescriptionSidecarSnapshot sidecar) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("visitCaseId", scope.visitCaseId());
        payload.put("patientId", scope.patientId());
        payload.put("doctorStaffId", scope.doctorStaffId());
        putIfPresent(payload, "templateId", writeContext.templateId);
        payload.put("prescriptionId", draft.prescriptionId());
        putIfPresent(payload, "prescriptionNo", draft.prescriptionNo());
        putIfPresent(payload, "prescriptionVersion", draft.version());
        putIfPresent(payload, "prescriptionStatus", draft.status());
        payload.put("aiReviewRecordId", review.id());
        payload.put("riskLevel", riskLevel);
        payload.put("items", draftLineViews(lines));
        payload.put("medicationSuggestions", writeContext.medicationSuggestions);
        payload.put("interactionWarnings", writeContext.interactionWarnings);
        putIfPresent(payload, "diagnosisSummary", writeContext.diagnosisSummary);
        putIfPresent(payload, "allergyHistory", text(writeContext.payload.get("allergyHistory")));
        putIfPresent(payload, "pastMedicalHistory", text(writeContext.payload.get("pastMedicalHistory")));
        // The follow-up confirmation must keep showing the same four node trace and counselling
        // points, so the sidecar snapshot travels inside the signed follow-up payload as well.
        applySidecarView(payload, sidecar);
        putIfPresent(payload, "sidecarRiskLevel", sidecar == null ? null : sidecar.riskLevel());
        return payload;
    }

    private Map<String, Object> confirmedResult(ClaimedPendingAction claim,
            AiPrescriptionClient.PrescriptionView prescription, List<DraftLine> lines, String riskLevel,
            String manualOverrideReason, boolean itemsChanged, PrescriptionScope scope,
            PrescriptionSidecarSnapshot sidecar) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pendingActionId", claim.pendingActionId());
        result.put("actionType", claim.actionType().name());
        result.put("visitCaseId", scope.visitCaseId());
        result.put("patientId", scope.patientId());
        result.put("doctorStaffId", scope.doctorStaffId());
        result.put("prescriptionId", prescription.id());
        putIfPresent(result, "prescriptionNo", prescription.prescriptionNo());
        putIfPresent(result, "status", prescription.status());
        putIfPresent(result, "confirmedAiReviewId", prescription.confirmedAiReviewId());
        putIfPresent(result, "totalAmount", prescription.totalAmount());
        putIfPresent(result, "chargeBillId", prescription.chargeBillId());
        putIfPresent(result, "prescriptionVersion", prescription.version());
        result.put("riskLevel", riskLevel);
        result.put("itemsChanged", itemsChanged);
        putIfPresent(result, "manualOverrideReason", blankToNull(manualOverrideReason));
        result.put("itemCount", lines.size());
        result.put("items", draftLineViews(lines));
        result.put("saved", true);
        applySidecarView(result, sidecar);
        putIfPresent(result, "sidecarRiskLevel", sidecar == null ? null : sidecar.riskLevel());
        return result;
    }

    private Map<String, Object> overrideRequiredResult(ClaimedPendingAction claim,
            AiPrescriptionClient.DraftResult draft, AiPrescriptionClient.ReviewView review, List<DraftLine> lines,
            String riskLevel, String followUpPendingActionId, boolean itemsChanged, boolean degraded,
            PrescriptionSidecarSnapshot sidecar) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pendingActionId", claim.pendingActionId());
        result.put("actionType", claim.actionType().name());
        result.put("code", RESULT_DRAFT_REQUIRES_OVERRIDE);
        result.put("status", RESULT_DRAFT_REQUIRES_OVERRIDE);
        result.put("prescriptionId", draft.prescriptionId());
        putIfPresent(result, "prescriptionNo", draft.prescriptionNo());
        putIfPresent(result, "prescriptionVersion", draft.version());
        result.put("aiReviewRecordId", review.id());
        result.put("riskLevel", riskLevel);
        result.put("degraded", degraded);
        result.put("itemsChanged", itemsChanged);
        result.put("itemCount", lines.size());
        result.put("items", draftLineViews(lines));
        result.put("followUpPendingActionId", followUpPendingActionId);
        result.put("overrideReasonRequired", true);
        result.put("saved", false);
        applySidecarView(result, sidecar);
        putIfPresent(result, "sidecarRiskLevel", sidecar == null ? null : sidecar.riskLevel());
        return result;
    }

    private List<DraftLine> resolveConfirmationLines(List<PrescriptionItemRequest> adjustment,
            List<DraftLine> payloadLines) {
        if (adjustment == null || adjustment.isEmpty()) {
            return payloadLines;
        }
        List<DraftLine> lines = new ArrayList<>();
        for (PrescriptionItemRequest item : adjustment) {
            if (item == null) {
                continue;
            }
            String drugName = blankToNull(item.drugName());
            if (drugName == null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "prescription item drugName is required");
            }
            Integer quantity = item.quantity();
            if (quantity == null || quantity <= 0) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "prescription item quantity must be positive");
            }
            lines.add(new DraftLine(item.drugId(), drugName, item.dosage(), item.usageMethod(), item.frequency(),
                    item.durationDays(), quantity, item.remarks()));
        }
        if (lines.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "doctor adjusted prescription items must not be empty");
        }
        return lines;
    }

    private List<DraftLine> linesOf(Map<String, Object> payload) {
        List<DraftLine> lines = new ArrayList<>();
        for (Map<String, Object> item : mapList(payload.get("items"))) {
            String drugName = blankToNull(text(item.get("drugName")));
            if (drugName == null) {
                continue;
            }
            Integer quantity = optionalInt(item.get("quantity"));
            lines.add(new DraftLine(optionalLong(item.get("drugId")), drugName,
                    blankToNull(text(item.get("dosage"))), blankToNull(text(item.get("usageMethod"))),
                    blankToNull(text(item.get("frequency"))), optionalInt(item.get("durationDays")),
                    quantity == null || quantity <= 0 ? 1 : quantity, blankToNull(text(item.get("remarks")))));
        }
        return lines;
    }

    private List<DrugSafetyFinding> checkMedications(List<DraftLine> lines, String allergyHistory) {
        List<MedicationItem> items = new ArrayList<>();
        TcmCatalogMappingRegistry registry = tcmMappingRegistry();
        for (DraftLine line : lines) {
            TcmCatalogMappingRegistry.Entry entry = resolveTcmEntry(registry, line);
            String medicineCode = entry != null ? entry.medicineCode()
                    : (line.drugId() == null ? null : String.valueOf(line.drugId()));
            String genericName = entry != null ? entry.genericName() : line.drugName();
            items.add(new MedicationItem(medicineCode, genericName));
        }
        return drugSafetyRuleService.checkMedications(items, allergyHistory);
    }

    private List<MedicationItem> requestedMedicationItems(Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return List.of();
        }
        List<MedicationItem> items = new ArrayList<>();
        TcmCatalogMappingRegistry registry = tcmMappingRegistry();
        for (String code : stringList(arguments.get("medicineCodes"))) {
            TcmCatalogMappingRegistry.Entry entry = registry == null ? null
                    : registry.findByMedicineCode(code).orElse(null);
            items.add(new MedicationItem(code, entry == null ? null : entry.genericName()));
        }
        for (String name : stringList(arguments.get("genericNames"))) {
            TcmCatalogMappingRegistry.Entry entry = registry == null ? null
                    : registry.findByName(name).orElse(null);
            items.add(new MedicationItem(entry == null ? null : entry.medicineCode(),
                    entry == null ? name : entry.genericName()));
        }
        return items;
    }

    private List<MedicationItem> defaultMedicationItems(PrescriptionToolState toolState) {
        List<MedicationItem> items = new ArrayList<>();
        List<AiCatalogClient.Medicine> medicines = toolState.medicines.get();
        TcmCatalogMappingRegistry registry = tcmMappingRegistry();
        int limit = Math.min(medicines.size(), DEGRADED_DRAFT_LINES);
        for (int index = 0; index < limit; index++) {
            AiCatalogClient.Medicine medicine = medicines.get(index);
            if (medicine != null) {
                TcmCatalogMappingRegistry.Entry entry = resolveTcmEntry(registry, medicine);
                String medicineCode = entry != null ? entry.medicineCode()
                        : firstNonBlank(blankToNull(medicine.medicineCode()),
                                medicine.id() == null ? null : String.valueOf(medicine.id()));
                String genericName = entry != null ? entry.genericName()
                        : firstNonBlank(medicine.genericName(), medicine.tradeName(), medicine.medicineCode());
                items.add(new MedicationItem(medicineCode, genericName));
            }
        }
        return items;
    }

    // ------------------------------------------------------ draft derivation

    private List<DraftLine> resolveDraftLines(Map<String, Object> modelResult, PrescriptionToolState toolState) {
        List<Map<String, Object>> candidates = new ArrayList<>();
        candidates.addAll(mapList(modelResult.get("prescriptionItems")));
        candidates.addAll(mapList(modelResult.get("draftItems")));
        candidates.addAll(mapList(modelResult.get("items")));
        candidates.addAll(mapList(modelResult.get("recommendedMedicines")));
        candidates.addAll(mapList(modelResult.get("recommendedDrugs")));
        List<DraftLine> lines = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> candidate : candidates) {
            if (lines.size() >= MAX_DRAFT_LINES) {
                break;
            }
            AiCatalogClient.Medicine medicine = matchMedicine(candidate, toolState.medicines.get());
            if (medicine == null) {
                continue;
            }
            String key = medicineKey(medicine);
            if (!seen.add(key)) {
                continue;
            }
            Integer quantity = optionalInt(candidate.get("quantity"));
            lines.add(new DraftLine(medicine.id(),
                    firstNonBlank(medicine.genericName(), medicine.tradeName(), medicine.medicineCode()),
                    blankToNull(firstNonBlank(text(candidate.get("dosage")), medicine.specification())),
                    blankToNull(firstNonBlank(text(candidate.get("usageMethod")), text(candidate.get("usage")))),
                    blankToNull(text(candidate.get("frequency"))),
                    optionalInt(candidate.get("durationDays")),
                    quantity == null || quantity <= 0 ? 1 : quantity,
                    blankToNull(text(candidate.get("remarks")))));
        }
        if (!lines.isEmpty()) {
            return lines;
        }
        // Deterministic fallback: the real catalog data returned by the search tool is the only
        // acceptable source when the model produced no resolvable medicine.
        List<AiCatalogClient.Medicine> medicines = toolState.medicines.get();
        int limit = Math.min(medicines.size(), DEGRADED_DRAFT_LINES);
        for (int index = 0; index < limit; index++) {
            AiCatalogClient.Medicine medicine = medicines.get(index);
            if (medicine == null || !seen.add(medicineKey(medicine))) {
                continue;
            }
            lines.add(new DraftLine(medicine.id(),
                    firstNonBlank(medicine.genericName(), medicine.tradeName(), medicine.medicineCode()),
                    blankToNull(medicine.specification()), null, null, null, 1, null));
        }
        return lines;
    }

    private String medicineKey(AiCatalogClient.Medicine medicine) {
        return medicine.id() != null ? "id:" + medicine.id()
                : "name:" + firstNonBlank(medicine.genericName(), medicine.tradeName(), medicine.medicineCode());
    }

    private AiCatalogClient.Medicine matchMedicine(Map<String, Object> candidate,
            List<AiCatalogClient.Medicine> medicines) {
        Long drugId = optionalLong(candidate.get("drugId"));
        if (drugId == null) {
            drugId = optionalLong(candidate.get("medicineId"));
        }
        if (drugId == null) {
            drugId = optionalLong(candidate.get("id"));
        }
        String name = firstNonBlank(text(candidate.get("drugName")), text(candidate.get("genericName")),
                text(candidate.get("medicineCode")), text(candidate.get("name")));
        for (AiCatalogClient.Medicine medicine : medicines) {
            if (medicine == null) {
                continue;
            }
            if (drugId != null && drugId.equals(medicine.id())) {
                return medicine;
            }
            if (isBlank(name)) {
                continue;
            }
            String normalized = name.toLowerCase(Locale.ROOT);
            if (normalized.equals(lower(medicine.genericName())) || normalized.equals(lower(medicine.tradeName()))
                    || normalized.equals(lower(medicine.medicineCode()))) {
                return medicine;
            }
        }
        return null;
    }

    private String defaultSearchKeyword(PrescriptionToolState toolState) {
        if (containsTcmKeyword(toolState.doctorIntent.get())) {
            return TCM_MEDICINE_CODE_PREFIX;
        }
        VisitClinicalBundleLoader.VisitClinicalContext clinical = toolState.clinicalContext.get();
        return firstNonBlank(clinical == null ? null : clinical.primaryDiagnosisName(),
                clinical == null ? null : clinical.chiefComplaint(), toolState.doctorIntent.get(),
                "门诊常用药品");
    }

    /**
     * Natural-language intents rarely equal a catalog medicine name. When the requested keyword
     * yields nothing, retry with tokens extracted from the intent and finally fall back to the first
     * enabled catalog entries instead of leaving the assistant with zero draftable medicines.
     */
    private List<AiCatalogClient.Medicine> searchCatalogMedicines(String keyword, String dosageForm, int limit,
            String traceId, PrescriptionToolState toolState) {
        boolean tcmIntent = containsTcmKeyword(toolState.doctorIntent.get());
        if (tcmIntent && !isTcmCatalogKeyword(keyword)) {
            List<AiCatalogClient.Medicine> tcmMedicines = safeSearchMedicines(TCM_MEDICINE_CODE_PREFIX,
                    dosageForm, TCM_SEARCH_LIMIT, traceId);
            if (!tcmMedicines.isEmpty()) {
                return prioritizeTcmMedicines(tcmMedicines, true);
            }
        }
        List<AiCatalogClient.Medicine> direct = safeSearchMedicines(keyword, dosageForm, limit, traceId);
        if (!direct.isEmpty()) {
            return prioritizeTcmMedicines(direct, tcmIntent);
        }
        for (String candidate : fallbackSearchKeywords(keyword, defaultSearchKeyword(toolState),
                toolState.doctorIntent.get())) {
            if (tcmIntent && isTcmCatalogKeyword(candidate)) {
                continue;
            }
            List<AiCatalogClient.Medicine> fallback = safeSearchMedicines(candidate, dosageForm, limit, traceId);
            if (!fallback.isEmpty()) {
                return prioritizeTcmMedicines(fallback, tcmIntent);
            }
        }
        List<AiCatalogClient.Medicine> broad = safeSearchMedicines(null, dosageForm,
                Math.max(limit, FALLBACK_CATALOG_LIMIT), traceId);
        return prioritizeTcmMedicines(broad, tcmIntent);
    }

    private List<AiCatalogClient.Medicine> safeSearchMedicines(String keyword, String dosageForm, int limit,
            String traceId) {
        try {
            List<AiCatalogClient.Medicine> medicines = catalogClient.searchMedicines(keyword, dosageForm, limit,
                    traceId);
            return medicines == null ? List.of() : List.copyOf(medicines);
        } catch (RuntimeException ex) {
            log.warn("AI prescription medicine search failed keyword={} reason={}", keyword, sanitize(ex));
            return List.of();
        }
    }

    private List<AiCatalogClient.Medicine> prioritizeTcmMedicines(List<AiCatalogClient.Medicine> medicines,
            boolean tcmIntent) {
        if (!tcmIntent || medicines.size() < 2) {
            return medicines;
        }
        List<AiCatalogClient.Medicine> ordered = new ArrayList<>(medicines.size());
        for (AiCatalogClient.Medicine medicine : medicines) {
            if (medicine != null && isTcmCatalogKeyword(medicine.medicineCode())) {
                ordered.add(medicine);
            }
        }
        if (ordered.isEmpty()) {
            return medicines;
        }
        for (AiCatalogClient.Medicine medicine : medicines) {
            if (medicine != null && !isTcmCatalogKeyword(medicine.medicineCode())) {
                ordered.add(medicine);
            }
        }
        return List.copyOf(ordered);
    }

    private boolean isTcmCatalogKeyword(String keyword) {
        return keyword != null
                && keyword.trim().toUpperCase(Locale.ROOT).startsWith(TCM_MEDICINE_CODE_PREFIX);
    }

    private List<String> fallbackSearchKeywords(String keyword, String defaultKeyword, String doctorIntent) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        addSearchKeywordCandidates(candidates, keyword);
        addSearchKeywordCandidates(candidates, defaultKeyword);
        addSearchKeywordCandidates(candidates, doctorIntent);
        candidates.removeIf(candidate -> candidate.length() > 64);
        return List.copyOf(candidates);
    }

    private void addSearchKeywordCandidates(Set<String> target, String raw) {
        if (isBlank(raw)) {
            return;
        }
        String trimmed = raw.trim();
        target.add(trimmed);
        for (String token : trimmed.split("[\\s,，。；;、/|()（）]+")) {
            String value = token.trim();
            if (value.length() >= 2) {
                target.add(value);
            }
        }
    }

    private String resolveDiagnosisSummary(Map<String, Object> modelResult,
            VisitClinicalBundleLoader.VisitClinicalContext clinical) {
        return firstNonBlank(text(modelResult.get("diagnosisSummary")),
                text(modelResult.get("preliminaryDiagnosis")), joinNames(diagnosisList(modelResult, clinical)));
    }

    private List<Map<String, Object>> diagnosisSuggestions(Map<String, Object> modelResult,
            VisitClinicalBundleLoader.VisitClinicalContext clinical) {
        List<Map<String, Object>> suggestions = new ArrayList<>(mapList(modelResult.get("diagnosisSuggestions")));
        if (suggestions.isEmpty()) {
            suggestions.addAll(mapList(modelResult.get("diagnoses")));
        }
        if (!suggestions.isEmpty() || clinical == null) {
            return suggestions;
        }
        for (AiOutpatientClient.Diagnosis diagnosis : clinical.diagnoses()) {
            if (diagnosis == null) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            putIfPresent(entry, "diagnosisCode", diagnosis.diagnosisCode());
            putIfPresent(entry, "diagnosisName", diagnosis.diagnosisName());
            entry.put("primaryDiagnosis", diagnosis.primaryDiagnosis());
            entry.put("source", "OUTPATIENT_VISIT_CASE");
            suggestions.add(entry);
        }
        return suggestions;
    }

    private List<String> diagnosisList(Map<String, Object> modelResult,
            VisitClinicalBundleLoader.VisitClinicalContext clinical) {
        List<String> names = new ArrayList<>();
        for (Map<String, Object> item : mapList(modelResult.get("diagnosisSuggestions"))) {
            addIfPresent(names, firstNonBlank(text(item.get("diagnosisName")), text(item.get("name"))));
        }
        if (!names.isEmpty()) {
            return names;
        }
        if (clinical != null) {
            for (AiOutpatientClient.Diagnosis diagnosis : clinical.diagnoses()) {
                if (diagnosis != null) {
                    addIfPresent(names, diagnosis.diagnosisName());
                }
            }
        }
        return names;
    }

    private String joinNames(List<String> names) {
        List<String> filtered = names.stream().filter(name -> !isBlank(name)).toList();
        return filtered.isEmpty() ? "" : String.join("；", filtered);
    }

    private void addIfPresent(List<String> target, String value) {
        if (!isBlank(value)) {
            target.add(value.trim());
        }
    }

    // ------------------------------------------------------------- records

    private AiAgentRecordSupport.AiAgentRecordDraft assistDraft(CurrentUserInfo currentUser,
            PrescriptionScope scope, PrescriptionAssistRequest request, PromptTemplateDefinition template,
            AiModelResult modelResult, Map<String, Object> structuredData, RagQueryResponse rag,
            ToolExecutionContext executionContext, String pendingActionId) {
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("agentStage", STAGE_PRESCRIPTION_ASSIST);
        metadata.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        metadata.put("resolvedTargetPatientId", scope.patientId());
        metadata.put("resolvedTargetDoctorStaffId", scope.doctorStaffId());
        metadata.put("toolCount", executionContext.getTraces().size());
        putIfPresent(metadata, "riskLevel", structuredData.get("riskLevel"));
        if (structuredData.get("draftItems") instanceof List<?> draftItems) {
            metadata.put("draftItemCount", draftItems.size());
        }
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("visitCaseId", request.visitCaseId());
        putIfPresent(input, "targetDoctorStaffId", request.targetDoctorStaffId());
        putIfPresent(input, "doctorIntent", request.doctorIntent());
        putIfPresent(input, "templateId", request.templateId());
        return new AiAgentRecordSupport.AiAgentRecordDraft(SCENARIO, "VISIT_CASE",
                String.valueOf(scope.visitCaseId()), scope.patientId(), currentUser.getStaffId(),
                template.getTemplateVersion(), modelResult.mode(), modelResult.status(), input, structuredData,
                modelResult.warnings(), metadata, executionContext.getTraces(), pendingActionId, null, rag.hit(),
                ragHitSummary(rag));
    }

    private AiAgentRecordSupport.AiAgentRecordDraft confirmDraft(PromptTemplateDefinition template,
            ClaimedPendingAction claim, PrescriptionScope scope, WriteContext context, AiModelResult modelResult,
            Map<String, Object> result, ToolExecutionContext executionContext, AiCallStatus status) {
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("agentStage", claim.actionType() == AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE
                ? STAGE_PRESCRIPTION_CONFIRMED : STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE);
        metadata.put("actionType", claim.actionType().name());
        metadata.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        metadata.put("attemptId", claim.attemptId());
        putIfPresent(metadata, "pendingActionParentId", claim.parentPendingActionId());
        metadata.put("itemsChanged", context.itemsChanged);
        metadata.put("riskLevel", context.riskLevel);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("pendingActionId", claim.pendingActionId());
        input.put("actionType", claim.actionType().name());
        input.put("visitCaseId", scope.visitCaseId());
        input.put("itemCount", context.lines.size());
        putIfPresent(input, "manualOverrideReason", blankToNull(context.manualOverrideReason));
        return new AiAgentRecordSupport.AiAgentRecordDraft(SCENARIO, "PRESCRIPTION",
                text(result.get("prescriptionId")), scope.patientId(), scope.doctorStaffId(),
                template.getTemplateVersion(), modelResult.mode(), status, input, result, modelResult.warnings(),
                metadata, executionContext.getTraces(), claim.pendingActionId(), null, false, null);
    }

    private Map<String, Object> reviewRawResult(WriteContext context, AiModelResult modelResult,
            AiPrescriptionClient.DraftResult draft, ToolExecutionContext executionContext) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("scenario", SCENARIO.name());
        raw.put("mode", modelResult.mode().name());
        raw.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        raw.put("pendingActionId", context.claim.pendingActionId());
        raw.put("prescriptionId", draft.prescriptionId());
        putIfPresent(raw, "prescriptionNo", draft.prescriptionNo());
        putIfPresent(raw, "prescriptionVersion", draft.version());
        raw.put("riskLevel", context.riskLevel);
        raw.put("deterministicRiskLevel", deterministicRiskName(context.findings));
        raw.put("itemsChanged", context.itemsChanged);
        raw.put("items", draftLineViews(context.lines));
        raw.put("findings", findingViews(context.findings));
        raw.put("medicationSuggestions", context.medicationSuggestions);
        raw.put("interactionWarnings", context.interactionWarnings);
        raw.put("toolCalls", executionContext.getTraces());
        putIfPresent(raw, "modelSummary", blankToNull(text(modelResult.result().get("reply"))));
        return raw;
    }

    private void persistFailedRecord(AiAgentRecordSupport.AiAgentRecordDraft draft, RuntimeException ex) {
        try {
            Map<String, Object> metadata = new LinkedHashMap<>(draft.metadata());
            metadata.put("failureReason", sanitize(ex));
            recordSupport.createRecord(new AiAgentRecordSupport.AiAgentRecordDraft(draft.scenario(),
                    draft.businessType(), draft.businessId(), draft.patientId(), draft.operatorStaffId(),
                    draft.promptVersion(), draft.mode(), AiCallStatus.FAILED, draft.inputSnapshot(), draft.result(),
                    draft.warnings(), metadata, draft.toolCalls(), draft.pendingActionId(),
                    draft.clinicalRuleCode(), draft.ragHit(), draft.ragSummary()));
        } catch (RuntimeException recordFailure) {
            log.warn("Failed to persist failed AI prescription record reason={}", sanitize(recordFailure));
        }
    }

    // ---------------------------------------------------------------- views

    private Map<String, Object> clinicalBundleView(PrescriptionScope scope,
            VisitClinicalBundleLoader.VisitClinicalContext clinical) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("visitCaseId", scope.visitCaseId());
        putIfPresent(view, "departmentName", scope.departmentName());
        AiOutpatientClient.ClinicalBundle bundle = clinical == null ? null : clinical.bundle();
        if (bundle != null) {
            putIfPresent(view, "status", bundle.status());
            AiOutpatientClient.InitialConsultation consultation = bundle.initialConsultation();
            if (consultation != null) {
                putIfPresent(view, "chiefComplaint", consultation.chiefComplaint());
                putIfPresent(view, "presentIllness", consultation.presentIllness());
                putIfPresent(view, "physicalExam", consultation.physicalExam());
            }
            view.put("diagnoses", clinical.diagnoses());
            view.put("medicalOrders", clinical.medicalOrders());
        }
        view.put("allergyHistory", clinical == null ? null : clinical.allergyHistory());
        view.put("pastMedicalHistory", clinical == null ? null : clinical.pastMedicalHistory());
        view.put("finalResults", clinical == null ? List.of() : clinical.finalResults());
        return view;
    }

    private List<Map<String, Object>> medicineViews(List<AiCatalogClient.Medicine> medicines) {
        List<Map<String, Object>> views = new ArrayList<>();
        for (AiCatalogClient.Medicine medicine : medicines) {
            if (medicine == null) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("drugId", medicine.id());
            putIfPresent(view, "medicineCode", medicine.medicineCode());
            putIfPresent(view, "genericName", medicine.genericName());
            putIfPresent(view, "tradeName", medicine.tradeName());
            putIfPresent(view, "specification", medicine.specification());
            putIfPresent(view, "dosageForm", medicine.dosageForm());
            putIfPresent(view, "unit", medicine.unit());
            putIfPresent(view, "price", medicine.price());
            views.add(view);
        }
        return views;
    }

    private List<Map<String, Object>> draftLineViews(List<DraftLine> lines) {
        List<Map<String, Object>> views = new ArrayList<>();
        for (DraftLine line : lines) {
            Map<String, Object> view = new LinkedHashMap<>();
            putIfPresent(view, "drugId", line.drugId());
            view.put("drugName", line.drugName());
            putIfPresent(view, "dosage", line.dosage());
            putIfPresent(view, "usageMethod", line.usageMethod());
            putIfPresent(view, "frequency", line.frequency());
            putIfPresent(view, "durationDays", line.durationDays());
            view.put("quantity", line.quantity());
            putIfPresent(view, "remarks", line.remarks());
            views.add(view);
        }
        return views;
    }

    private List<String> canonicalLines(List<DraftLine> lines) {
        List<String> canonical = new ArrayList<>();
        for (DraftLine line : lines) {
            canonical.add(String.join("|", part(line.drugId()), part(line.drugName()), part(line.dosage()),
                    part(line.usageMethod()), part(line.frequency()), part(line.durationDays()),
                    part(line.quantity()), part(line.remarks())));
        }
        return canonical;
    }

    private String part(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private List<Map<String, Object>> findingViews(List<DrugSafetyFinding> findings) {
        List<Map<String, Object>> views = new ArrayList<>();
        if (findings == null) {
            return views;
        }
        for (DrugSafetyFinding finding : findings) {
            if (finding == null) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            putIfPresent(view, "ruleCode", finding.ruleCode());
            putIfPresent(view, "ruleType", finding.ruleType());
            view.put("riskLevel", finding.riskLevel() == null ? null : finding.riskLevel().name());
            putIfPresent(view, "warningMessage", finding.warningMessage());
            putIfPresent(view, "clinicalAdvice", finding.clinicalAdvice());
            view.put("matchedMedicineCodes", finding.matchedMedicineCodes());
            view.put("matchedGenericNames", finding.matchedGenericNames());
            views.add(view);
        }
        return views;
    }

    private List<Map<String, Object>> filterFindings(List<Map<String, Object>> findings, boolean allergy) {
        return findings.stream()
                .filter(finding -> allergy == "ALLERGY".equalsIgnoreCase(text(finding.get("ruleType"))))
                .toList();
    }

    private List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> maps = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> copy = new LinkedHashMap<>();
                map.forEach((key, entryValue) -> {
                    if (key != null && entryValue != null) {
                        copy.put(String.valueOf(key), entryValue);
                    }
                });
                maps.add(copy);
            } else if (item instanceof String text && !text.isBlank()) {
                Map<String, Object> copy = new LinkedHashMap<>();
                copy.put("drugName", text.trim());
                maps.add(copy);
            }
        }
        return maps;
    }

    // ----------------------------------------------------------- risk utils

    private DrugRiskLevel resolveRisk(List<DrugSafetyFinding> findings, DrugRiskLevel aiRisk, boolean degraded) {
        DrugRiskLevel risk = maxRisk(drugSafetyRuleService.highestRisk(findings), aiRisk);
        if (degraded) {
            // A degraded provider round always forces at least HIGH: the doctor must explicitly
            // override with a written reason before anything can be confirmed.
            risk = maxRisk(risk, DrugRiskLevel.HIGH);
        }
        return risk;
    }

    private DrugRiskLevel maxRisk(DrugRiskLevel first, DrugRiskLevel second) {
        if (first == null) {
            return second == null ? DrugRiskLevel.LOW : second;
        }
        if (second == null) {
            return first;
        }
        return first.rank() >= second.rank() ? first : second;
    }

    /**
     * Explicit fail-closed severity order: {@code CRITICAL(5) > UNKNOWN(4) > HIGH(3) > MEDIUM(2) >
     * LOW(1) > null(0)}.
     *
     * <p>{@link DrugRiskLevel#rank()} deliberately collapses CRITICAL/HIGH/UNKNOWN to the same
     * rank for the deterministic rule engine. The sidecar merge needs the finer order: an
     * {@code UNKNOWN} Java verdict must survive a sidecar {@code LOW}, and a {@code CRITICAL}
     * allergy block must survive a sidecar {@code HIGH}.</p>
     */
    private int severityOrder(DrugRiskLevel risk) {
        if (risk == null) {
            return 0;
        }
        return switch (risk) {
            case CRITICAL -> 5;
            case UNKNOWN -> 4;
            case HIGH -> 3;
            case MEDIUM -> 2;
            case LOW -> 1;
        };
    }

    /**
     * Sidecar risk can only ever raise the Java risk level, never lower it: the Python double check
     * is an additive safety net, so a returned {@code LOW} must not bypass the fail-closed gate.
     */
    private DrugRiskLevel elevateRisk(DrugRiskLevel base, DrugRiskLevel candidate) {
        if (base == null) {
            return candidate;
        }
        if (candidate == null) {
            return base;
        }
        return severityOrder(base) >= severityOrder(candidate) ? base : candidate;
    }

    private String riskLevelName(DrugRiskLevel risk) {
        return risk == null ? DrugRiskLevel.LOW.name() : risk.name();
    }

    private String deterministicRiskName(List<DrugSafetyFinding> findings) {
        return riskLevelName(drugSafetyRuleService.highestRisk(findings));
    }

    private DrugRiskLevel parseRisk(String value) {
        if (isBlank(value)) {
            return null;
        }
        try {
            return DrugRiskLevel.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private boolean isHighRisk(String riskLevel) {
        if (isBlank(riskLevel)) {
            return true;
        }
        String normalized = riskLevel.trim().toUpperCase(Locale.ROOT);
        return normalized.contains("HIGH") || normalized.contains("CRITICAL") || normalized.contains("UNKNOWN");
    }

    private boolean hasOverrideReason(String manualOverrideReason) {
        return manualOverrideReason != null
                && manualOverrideReason.trim().length() >= MIN_OVERRIDE_REASON_LENGTH;
    }

    private void requireOverrideReason(String manualOverrideReason) {
        if (!hasOverrideReason(manualOverrideReason)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "manualOverrideReason of at least " + MIN_OVERRIDE_REASON_LENGTH
                            + " characters is required for this confirmation");
        }
    }

    // -------------------------------------------------------------- replies

    private String assistReply(AiModelResult modelResult, String riskLevel, List<DraftLine> lines,
            List<Map<String, Object>> findings) {
        if (modelResult.mode() != AiCallMode.DEGRADED) {
            String modelReply = firstNonBlank(text(modelResult.result().get("reply")),
                    text(modelResult.result().get("summary")));
            if (!modelReply.isBlank()) {
                return modelReply;
            }
        }
        StringBuilder reply = new StringBuilder("已生成处方草案：共 ").append(lines.size())
                .append(" 条药品，DDI/过敏风险等级 ").append(riskLevel).append("。");
        if (!findings.isEmpty()) {
            reply.append("发现 ").append(findings.size()).append(" 条用药安全提示，请逐条核对。");
        }
        reply.append("确认后将通过 Tool Calling 保存并确认电子处方。");
        return reply.toString();
    }

    private String defaultMedicationSuggestions(List<DraftLine> lines) {
        if (lines.isEmpty()) {
            return "未匹配到可用的目录药品，请医生手工开具处方。";
        }
        return "AI 建议处方：" + String.join("、", lines.stream().map(DraftLine::drugName).toList());
    }

    private String defaultInteractionWarnings(List<DrugSafetyFinding> findings) {
        String warnings = interactionWarnings(findings);
        return warnings == null ? "未发现明确药物相互作用或过敏风险。" : warnings;
    }

    private String interactionWarnings(List<DrugSafetyFinding> findings) {
        if (findings == null || findings.isEmpty()) {
            return null;
        }
        List<String> warnings = findings.stream().map(DrugSafetyFinding::warningMessage)
                .filter(warning -> !isBlank(warning)).toList();
        return warnings.isEmpty() ? null : String.join("；", warnings);
    }

    private String confirmReply(AiPrescriptionClient.PrescriptionView prescription, String riskLevel) {
        return "电子处方已确认：单号 " + prescription.prescriptionNo() + "，状态 " + prescription.status()
                + "，风险等级 " + riskLevel + "，已由 Tool Calling 完成保存与确认。";
    }

    private String overrideRequiredReply(AiPrescriptionClient.DraftResult draft, String riskLevel) {
        return "处方草案已保存（单号 " + draft.prescriptionNo() + "），风险等级 " + riskLevel
                + "。请填写不少于 4 个字符的手工放行理由后确认，系统不会重复创建草稿。";
    }

    private String summarizeSavePayload(Map<String, Object> payload) {
        StringBuilder summary = new StringBuilder(AiPendingActionType.SAVE_PRESCRIPTION.name());
        appendSummaryPart(summary, "visitCaseId", payload.get("visitCaseId"));
        appendSummaryPart(summary, "risk", payload.get("riskLevel"));
        if (payload.get("items") instanceof List<?> list) {
            summary.append(" items=").append(list.size());
        }
        appendSummaryPart(summary, "degraded", payload.get("degraded"));
        return summary.toString();
    }

    private String summarizeOverridePayload(Map<String, Object> payload) {
        StringBuilder summary = new StringBuilder(AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE.name());
        appendSummaryPart(summary, "prescriptionId", payload.get("prescriptionId"));
        appendSummaryPart(summary, "reviewId", payload.get("aiReviewRecordId"));
        appendSummaryPart(summary, "risk", payload.get("riskLevel"));
        if (payload.get("items") instanceof List<?> list) {
            summary.append(" items=").append(list.size());
        }
        return summary.toString();
    }

    private void appendSummaryPart(StringBuilder summary, String name, Object value) {
        if (value == null || value.toString().isBlank()) {
            return;
        }
        summary.append(' ').append(name).append('=').append(value);
    }

    // ----------------------------------------------------------------- rag

    private String ragKeyword(PrescriptionAssistRequest request) {
        String keyword = firstNonBlank(request.doctorIntent(), "门诊处方 用药安全 药物相互作用 过敏史");
        return keyword.length() > MAX_RAG_KEYWORD_LENGTH ? keyword.substring(0, MAX_RAG_KEYWORD_LENGTH) : keyword;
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
                ? "Use the matched medicine knowledge chunks as grounding for the prescription draft."
                : "No knowledge chunk matched; do not invent RAG evidence.");
        return context;
    }

    private Map<String, Object> confirmationRagContext() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("hit", false);
        context.put("hits", List.of());
        context.put("instruction", "Prescription confirmation does not use knowledge retrieval; the write "
                + "results must come from the ai-save-draft / ai-save-review / ai-confirm tools only.");
        return context;
    }

    private String ragHitSummary(RagQueryResponse rag) {
        return rag.hit()
                ? "RAG_HIT: " + rag.hits().size() + " knowledge chunks matched active vector index"
                : "RAG_MISSED: active vector index returned no knowledge chunks";
    }

    // -------------------------------------------------------------- payload

    private Map<String, Object> verifyPayload(ClaimedPendingAction claim) {
        if (!sha256Hex(claim.normalizedPayloadJson()).equals(claim.payloadSha256())) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("code", "PAYLOAD_SIGNATURE_MISMATCH")));
            throw new BusinessException(ErrorCode.FORBIDDEN, "pending action payload signature mismatch");
        }
        return readMap(claim.normalizedPayloadJson());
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

    private List<AiPrescriptionClient.DraftItem> draftItems(List<DraftLine> lines) {
        List<AiPrescriptionClient.DraftItem> items = new ArrayList<>();
        for (DraftLine line : lines) {
            items.add(new AiPrescriptionClient.DraftItem(line.drugId(), line.drugName(), line.dosage(),
                    line.usageMethod(), line.frequency(), line.durationDays(), line.quantity(),
                    java.math.BigDecimal.ZERO, line.remarks()));
        }
        return items;
    }

    private Map<String, Object> assistModelInput(PrescriptionScope scope, PrescriptionAssistRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("visitCaseId", scope.visitCaseId());
        input.put("userIntent", "PRESCRIPTION_ASSIST");
        putIfPresent(input, "doctorIntent", request.doctorIntent());
        putIfPresent(input, "templateId", request.templateId());
        // No patientId, patient name or doctor id is ever placed in the model input: the model can
        // only reason about the visit case and must use the tools for every clinical fact.
        return input;
    }

    private Map<String, Object> confirmModelInput(WriteContext context, AiPendingActionType actionType) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("pendingActionId", context.claim.pendingActionId());
        input.put("actionType", actionType.name());
        input.put("visitCaseId", context.scope.visitCaseId());
        input.put("riskLevel", context.riskLevel);
        input.put("itemCount", context.lines.size());
        putIfPresent(input, "diagnosisSummary", context.diagnosisSummary);
        putIfPresent(input, "manualOverrideReason", blankToNull(context.manualOverrideReason));
        return input;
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

    private Integer optionalInt(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private List<String> stringList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> list) {
            List<String> values = new ArrayList<>();
            for (Object item : list) {
                if (item != null && !item.toString().isBlank()) {
                    values.add(item.toString().trim());
                }
            }
            return values;
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String part : text.split("[,，;；]")) {
            if (!part.isBlank()) {
                values.add(part.trim());
            }
        }
        return values;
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

    private String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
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
        return sanitized.length() > MAX_FAILURE_LENGTH ? sanitized.substring(0, MAX_FAILURE_LENGTH) : sanitized;
    }

    private record PrescriptionScope(Long visitCaseId, Long patientId, Long doctorStaffId, String patientName,
                                     String departmentName, InternalActorEnvelope actor) {
    }

    private record DraftLine(Long drugId, String drugName, String dosage, String usageMethod, String frequency,
                             Integer durationDays, Integer quantity, String remarks) {
    }

    /**
     * Read-only LangGraph prescription snapshot shared by {@code structuredData}, the signed
     * pending action payload and every confirm response builder.
     */
    private record PrescriptionSidecarSnapshot(String orchestrationEngine, String mode, String riskLevel,
                                               List<String> riskFlags,
                                               List<LangChainTriageResult.NodeTrace> graphTrace, String summary,
                                               List<String> counselingPoints, List<String> alerts) {
    }

    /** Read-only TCM pharmacopoeia enrichment surfaced in {@code structuredData}. */
    private record TcmRagEnrichment(List<String> externalCitations, List<Map<String, Object>> itemReasons,
                                    List<Map<String, Object>> compatibilityEvidences, String highestRisk) {
    }

    private static final class WriteContext {

        private final ClaimedPendingAction claim;
        private final PrescriptionScope scope;
        private final Map<String, Object> payload;
        private final List<DraftLine> lines;
        private final List<DrugSafetyFinding> findings;
        private final String medicationSuggestions;
        private final String interactionWarnings;
        private final String manualOverrideReason;
        private final Long templateId;
        private final boolean itemsChanged;
        private final String diagnosisSummary;
        private String riskLevel = DrugRiskLevel.LOW.name();
        private boolean degraded;
        private String rawReviewJson = "{}";

        private WriteContext(ClaimedPendingAction claim, PrescriptionScope scope, Map<String, Object> payload,
                List<DraftLine> lines, List<DrugSafetyFinding> findings, String medicationSuggestions,
                String interactionWarnings, String manualOverrideReason, Long templateId, boolean itemsChanged,
                String diagnosisSummary) {
            this.claim = claim;
            this.scope = scope;
            this.payload = payload;
            this.lines = lines;
            this.findings = findings;
            this.medicationSuggestions = medicationSuggestions;
            this.interactionWarnings = interactionWarnings;
            this.manualOverrideReason = manualOverrideReason;
            this.templateId = templateId;
            this.itemsChanged = itemsChanged;
            this.diagnosisSummary = diagnosisSummary;
        }

        private Long medicalOrderId() {
            return payload.get("medicalOrderId") == null ? null
                    : Long.valueOf(payload.get("medicalOrderId").toString());
        }
    }

    private static final class PrescriptionToolState {

        private final AtomicReference<VisitClinicalBundleLoader.VisitClinicalContext> clinicalContext =
                new AtomicReference<>();
        private final AtomicReference<List<AiCatalogClient.Medicine>> medicines =
                new AtomicReference<>(List.of());
        private final AtomicReference<List<DrugSafetyFinding>> findings = new AtomicReference<>();
        private final AtomicReference<String> doctorIntent = new AtomicReference<>();
        private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    }

    private static final class ConfirmToolState {

        private final AtomicReference<AiPrescriptionClient.DraftResult> draft = new AtomicReference<>();
        private final AtomicReference<AiPrescriptionClient.ReviewView> review = new AtomicReference<>();
        private final AtomicReference<AiPrescriptionClient.PrescriptionView> prescription = new AtomicReference<>();
        private final AtomicReference<String> aiRecordId = new AtomicReference<>();
    }
}
