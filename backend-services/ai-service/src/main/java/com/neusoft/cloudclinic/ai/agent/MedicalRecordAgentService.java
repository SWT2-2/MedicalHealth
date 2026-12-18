package com.neusoft.cloudclinic.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.agent.AiAgentResponse.PendingActionView;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.ClaimedPendingAction;
import com.neusoft.cloudclinic.ai.application.AiPendingActionService.IssuedPendingAction;
import com.neusoft.cloudclinic.ai.application.ClinicalRuleService;
import com.neusoft.cloudclinic.ai.application.ClinicalRuleService.ClinicalRuleDefinition;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.client.AiMedicalRecordClient;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordAssistRequest;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordConfirmRequest;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordContentRequest;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

/**
 * T4-3 AI medical record assistant.
 *
 * <p>Two strictly separated phases:</p>
 * <ol>
 *   <li>{@link #assist} resolves the selected clinical rule (default
 *       {@code OUTPATIENT_FIRST_VISIT}) and aggregates the real clinical data of the visit with the
 *       read-only tools {@code resolveClinicalRule}, {@code getVisitClinicalBundle},
 *       {@code getVisitPrescriptions} and the side-effect free {@code previewArchiveReadiness}; the
 *       semantic understanding / structured extraction strictly fills the eight real
 *       {@code MedicalRecordContentRequest} fields and issues a {@code SAVE_AND_ARCHIVE_RECORD}
 *       pending action whose metadata carries the rule code and version.</li>
 *   <li>{@link #confirm} consumes the one-time token, fences the pending action and executes the
 *       audited write tool {@code saveAndArchiveMedicalRecord} (derived key {@code agent:{id}:emr}).
 *       When {@code medical-record-service} answers {@code SAVED_PENDING_ARCHIVE} the original action
 *       is consumed with the recorded result and a {@code ARCHIVE_EXISTING_RECORD} follow-up pending
 *       action is issued, so the archive can be resumed without saving a second record.</li>
 * </ol>
 *
 * <p>As in T4-2 the model never receives a {@code patientId}: the patient, the visit case and the
 * attending doctor are always reverse looked up from the real {@code visitCaseId} and then frozen in
 * the signed pending action payload.</p>
 */
@Service
public class MedicalRecordAgentService {

    private static final Logger log = LoggerFactory.getLogger(MedicalRecordAgentService.class);

    public static final String STAGE_MEDICAL_RECORD_ASSIST = "MEDICAL_RECORD_ASSIST";
    public static final String STAGE_MEDICAL_RECORD_ARCHIVED = "MEDICAL_RECORD_ARCHIVED";
    public static final String STAGE_MEDICAL_RECORD_SAVED_PENDING_ARCHIVE = "MEDICAL_RECORD_SAVED_PENDING_ARCHIVE";

    public static final String TOOL_RESOLVE_CLINICAL_RULE = "resolveClinicalRule";
    public static final String TOOL_GET_VISIT_CLINICAL_BUNDLE = "getVisitClinicalBundle";
    public static final String TOOL_GET_VISIT_PRESCRIPTIONS = "getVisitPrescriptions";
    public static final String TOOL_PREVIEW_ARCHIVE_READINESS = "previewArchiveReadiness";
    public static final String TOOL_SAVE_AND_ARCHIVE = "saveAndArchiveMedicalRecord";

    public static final String DEFAULT_CLINICAL_RULE_CODE = "OUTPATIENT_FIRST_VISIT";
    public static final String STATUS_ARCHIVED = "ARCHIVED";
    public static final String STATUS_SAVED_PENDING_ARCHIVE = "SAVED_PENDING_ARCHIVE";

    private static final AiScenario SCENARIO = AiScenario.MEDICAL_RECORD_ASSISTANT;
    private static final Set<String> AGENT_ROLES = Set.of("DOCTOR", "ADMIN");
    private static final Set<AiPendingActionType> CONFIRM_TYPES = Set.of(
            AiPendingActionType.SAVE_AND_ARCHIVE_RECORD, AiPendingActionType.ARCHIVE_EXISTING_RECORD);

    static final List<String> CONTENT_FIELDS = List.of("chiefComplaint", "presentIllness", "pastHistory",
            "physicalExam", "auxiliaryExamSummary", "treatmentSummary", "diagnosis", "treatmentAdvice");

    private static final String RULE_INPUT_SCHEMA = "{\"type\":\"object\",\"properties\":{"
            + "\"ruleCode\":{\"type\":\"string\",\"description\":\"诊疗规则编码，默认 OUTPATIENT_FIRST_VISIT\"}"
            + "}}";
    private static final int MAX_RAG_KEYWORD_LENGTH = 1000;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    private static final int MAX_FAILURE_LENGTH = 240;
    private static final int MAX_CHIEF_COMPLAINT_LENGTH = 2000;

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AiOutpatientClient outpatientClient;
    private final AiPrescriptionClient prescriptionClient;
    private final AiMedicalRecordClient medicalRecordClient;
    private final VisitClinicalBundleLoader clinicalBundleLoader;
    private final ClinicalRuleService clinicalRuleService;
    private final KnowledgeApplicationService knowledgeApplicationService;
    private final AgentToolFactory toolFactory;
    private final DegradedAgentToolOrchestrator toolOrchestrator;
    private final AiAgentRecordSupport recordSupport;
    private final AiPendingActionService pendingActionService;
    private final AiPendingActionRepository pendingActionRepository;
    private final ObjectMapper objectMapper;

    public MedicalRecordAgentService(AiOutpatientClient outpatientClient, AiPrescriptionClient prescriptionClient,
            AiMedicalRecordClient medicalRecordClient, VisitClinicalBundleLoader clinicalBundleLoader,
            ClinicalRuleService clinicalRuleService, KnowledgeApplicationService knowledgeApplicationService,
            AgentToolFactory toolFactory, DegradedAgentToolOrchestrator toolOrchestrator,
            AiAgentRecordSupport recordSupport, AiPendingActionService pendingActionService,
            AiPendingActionRepository pendingActionRepository, ObjectMapper objectMapper) {
        this.outpatientClient = outpatientClient;
        this.prescriptionClient = prescriptionClient;
        this.medicalRecordClient = medicalRecordClient;
        this.clinicalBundleLoader = clinicalBundleLoader;
        this.clinicalRuleService = clinicalRuleService;
        this.knowledgeApplicationService = knowledgeApplicationService;
        this.toolFactory = toolFactory;
        this.toolOrchestrator = toolOrchestrator;
        this.recordSupport = recordSupport;
        this.pendingActionService = pendingActionService;
        this.pendingActionRepository = pendingActionRepository;
        this.objectMapper = objectMapper;
    }

    // --------------------------------------------------------------- assist

    public AiAgentResponse assist(CurrentUserInfo currentUser, MedicalRecordAssistRequest request,
            String traceId) {
        if (request == null || request.visitCaseId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        MedicalRecordScope scope = resolveScope(currentUser, request.visitCaseId(),
                request.targetDoctorStaffId(), effectiveTraceId);
        String clinicalRuleCode = firstNonBlank(request.clinicalRuleCode(), DEFAULT_CLINICAL_RULE_CODE);
        PromptTemplateDefinition template = recordSupport.requireActiveTemplate(SCENARIO);
        RagQueryResponse rag = knowledgeApplicationService.query(SCENARIO,
                ragKeyword(request, clinicalRuleCode), 3);

        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                "agent:emr:assist:" + UUID.randomUUID(), null);
        RecordToolState toolState = new RecordToolState();
        toolState.ruleCode.set(clinicalRuleCode);
        List<ToolCallback> toolCallbacks = readOnlyTools(toolState, scope, effectiveTraceId);

        AiModelRequest modelRequest = new AiModelRequest(SCENARIO, template.getTemplateBody(),
                template.getTemplateVersion(), assistModelInput(scope, request, clinicalRuleCode), ragContext(rag));
        List<DegradedAgentToolOrchestrator.ToolInvocation> degradedPlan = List.of(
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_RESOLVE_CLINICAL_RULE,
                        Map.of("ruleCode", clinicalRuleCode)),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_GET_VISIT_CLINICAL_BUNDLE, Map.of()),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_GET_VISIT_PRESCRIPTIONS, Map.of()),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_PREVIEW_ARCHIVE_READINESS, Map.of()));
        AiModelResult modelResult = toolOrchestrator.generateWithTools(modelRequest, toolCallbacks,
                executionContext, degradedPlan);

        ensureClinicalRule(toolCallbacks, toolState, executionContext);
        ensureClinicalBundle(toolCallbacks, toolState, executionContext);
        ensurePrescriptions(toolCallbacks, toolState, executionContext);
        ensureArchivePreview(toolCallbacks, toolState, executionContext);

        ClinicalRuleDefinition rule = toolState.rule.get();
        VisitClinicalBundleLoader.VisitClinicalContext clinical = toolState.clinicalContext.get();
        List<AiPrescriptionClient.PrescriptionView> prescriptions = toolState.prescriptions.get();
        Map<String, String> content = extractContent(modelResult.result(), clinical, prescriptions);
        boolean degraded = modelResult.mode() == AiCallMode.DEGRADED;

        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("visitCaseId", scope.visitCaseId());
        putIfPresent(structuredData, "patientName", scope.patientName());
        putIfPresent(structuredData, "departmentName", scope.departmentName());
        structuredData.put("clinicalRule", ruleView(rule));
        structuredData.put("medicalRecordContent", content);
        structuredData.put("contentFields", CONTENT_FIELDS);
        structuredData.put("missingFields", missingFields(rule, content));
        structuredData.put("prescriptions", prescriptionViews(prescriptions));
        structuredData.put("archivePreview", archivePreviewView(toolState.preview.get()));
        structuredData.put("degraded", degraded);
        structuredData.put("ragHit", rag.hit());
        if (!toolState.warnings.isEmpty()) {
            structuredData.put("toolWarnings", List.copyOf(toolState.warnings));
        }

        String reply = assistReply(modelResult, rule, content);
        PendingActionView pendingActionView = null;
        String pendingActionId = null;
        AiInteractionRecord record;
        try {
            record = recordSupport.createRecord(assistDraft(currentUser, scope, request, template, modelResult,
                    structuredData, rag, executionContext, rule, null));
            Map<String, Object> payload = savePayload(scope, request, rule, content);
            IssuedPendingAction issued = pendingActionService.createPendingAction(currentUser,
                    AiPendingActionType.SAVE_AND_ARCHIVE_RECORD, null, scope.patientId(), scope.visitCaseId(),
                    scope.doctorStaffId(), payload);
            pendingActionId = issued.pendingActionId();
            String payloadSummary = summarizeSavePayload(payload);
            pendingActionView = new PendingActionView(issued.pendingActionId(), issued.confirmationToken(),
                    AiPendingActionType.SAVE_AND_ARCHIVE_RECORD, issued.expiresAt(), payloadSummary);
            structuredData.put("pendingActionId", issued.pendingActionId());
            structuredData.put("pendingActionType", AiPendingActionType.SAVE_AND_ARCHIVE_RECORD.name());
            structuredData.put("pendingActionExpiresAt", issued.expiresAt().toString());
            structuredData.put("pendingActionPayloadSummary", payloadSummary);
            record = recordSupport.updateRecord(record, assistDraft(currentUser, scope, request, template,
                    modelResult, structuredData, rag, executionContext, rule, pendingActionId));
        } catch (RuntimeException ex) {
            persistFailedRecord(assistDraft(currentUser, scope, request, template, modelResult, structuredData,
                    rag, executionContext, rule, pendingActionId), ex);
            throw ex;
        }

        log.info("AI medical record assist completed recordId={} recordNo={} role={} visitCaseId={} "
                        + "doctorStaffId={} ruleCode={} ruleVersion={} tools={} pendingActionId={} mode={}",
                record.getId(), record.getRecordNo(), currentUser.getActiveRole(), scope.visitCaseId(),
                scope.doctorStaffId(), rule == null ? clinicalRuleCode : rule.ruleCode(),
                rule == null ? null : rule.version(), executionContext.getTraces().size(), pendingActionId,
                modelResult.mode());
        return new AiAgentResponse(record.getId(), SCENARIO, STAGE_MEDICAL_RECORD_ASSIST, reply, structuredData,
                pendingActionView, executionContext.getTraces(), rag.hits(), modelResult.mode());
    }

    // -------------------------------------------------------------- confirm

    public AiAgentResponse confirm(CurrentUserInfo currentUser, MedicalRecordConfirmRequest request,
            String idempotencyKey, String traceId) {
        requireAuthenticated(currentUser);
        String role = currentUser.getActiveRole();
        if (!AGENT_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "role " + role + " cannot confirm an AI medical record");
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
        MedicalRecordScope scope = scopeFromClaim(claim, payload);
        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                effectiveIdempotencyKey, claim.pendingActionId());
        PromptTemplateDefinition template = recordSupport.requireActiveTemplate(SCENARIO);
        try {
            return executeSaveAndArchive(currentUser, claim, payload, scope, request, template, executionContext);
        } catch (RuntimeException ex) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("failureReason", sanitize(ex))));
            throw ex instanceof BusinessException businessException ? businessException
                    : new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                            "AI medical record confirmation failed: " + sanitize(ex));
        }
    }

    /**
     * Both {@code SAVE_AND_ARCHIVE_RECORD} and {@code ARCHIVE_EXISTING_RECORD} execute exactly the same
     * state driven downstream call: the existing record is reused instead of being saved twice, so the
     * follow-up really only resumes the archive step.
     */
    private AiAgentResponse executeSaveAndArchive(CurrentUserInfo currentUser, ClaimedPendingAction claim,
            Map<String, Object> payload, MedicalRecordScope scope, MedicalRecordConfirmRequest request,
            PromptTemplateDefinition template, ToolExecutionContext executionContext) {
        String clinicalRuleCode = firstNonBlank(text(payload.get("clinicalRuleCode")),
                DEFAULT_CLINICAL_RULE_CODE);
        String clinicalRuleVersion = blankToNull(text(payload.get("clinicalRuleVersion")));
        Map<String, String> baseContent = contentOf(payload);
        Map<String, String> finalContent = mergeContent(baseContent, request.content());
        String derivedKey = "agent:" + claim.pendingActionId() + ":emr";

        AtomicReference<AiMedicalRecordClient.SaveAndArchiveResult> resultRef = new AtomicReference<>();
        List<ToolCallback> writeTools = List.of(saveAndArchiveTool(scope, claim, finalContent, derivedKey,
                resultRef));
        AiModelResult modelResult = toolOrchestrator.generateWithTools(
                new AiModelRequest(SCENARIO, template.getTemplateBody(), template.getTemplateVersion(),
                        confirmModelInput(claim, scope, finalContent, clinicalRuleCode), confirmationRagContext()),
                writeTools, executionContext,
                List.of(new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_SAVE_AND_ARCHIVE, Map.of())));
        if (resultRef.get() == null) {
            invokeToolRequired(writeTools, TOOL_SAVE_AND_ARCHIVE, Map.of(), executionContext);
        }
        AiMedicalRecordClient.SaveAndArchiveResult saveResult = resultRef.get();
        if (saveResult == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "saveAndArchiveMedicalRecord returned no result");
        }
        boolean archived = STATUS_ARCHIVED.equalsIgnoreCase(text(saveResult.status()));

        if (archived) {
            Map<String, Object> result = archiveResult(claim, saveResult, finalContent, clinicalRuleCode,
                    clinicalRuleVersion, scope, null);
            boolean finalized = pendingActionService.completeExecution(claim.pendingActionId(),
                    claim.attemptId(), recordSupport.write(result));
            if (!finalized) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "pending action was finalized by another execution attempt");
            }
            AiInteractionRecord record = recordSupport.createRecord(confirmDraft(currentUser, claim, scope,
                    template, modelResult, result, executionContext, clinicalRuleCode, clinicalRuleVersion,
                    STAGE_MEDICAL_RECORD_ARCHIVED, AiCallStatus.SUCCEEDED));
            log.info("AI medical record archived recordId={} recordNo={} pendingActionId={} recordIdDownstream={} "
                            + "recordNoDownstream={} archiveId={} archiveNo={} ruleCode={} savedNow={} mode={}",
                    record.getId(), record.getRecordNo(), claim.pendingActionId(), saveResult.recordId(),
                    saveResult.recordNo(), saveResult.archiveId(), saveResult.archiveNo(), clinicalRuleCode,
                    saveResult.savedNow(), modelResult.mode());
            return new AiAgentResponse(record.getId(), SCENARIO, STAGE_MEDICAL_RECORD_ARCHIVED,
                    archiveReply(saveResult), result, null, executionContext.getTraces(), List.of(),
                    modelResult.mode());
        }

        // SAVED_PENDING_ARCHIVE: consume the original action with the recorded result first, then chain a
        // follow-up that can only resume the archive of the already saved record.
        Map<String, Object> followUpPayload = archiveFollowUpPayload(scope, saveResult, clinicalRuleCode,
                clinicalRuleVersion, finalContent);
        IssuedPendingAction followUp = pendingActionService.createPendingAction(currentUser,
                AiPendingActionType.ARCHIVE_EXISTING_RECORD, claim.pendingActionId(), scope.patientId(),
                scope.visitCaseId(), scope.doctorStaffId(), followUpPayload);
        Map<String, Object> result = archiveResult(claim, saveResult, finalContent, clinicalRuleCode,
                clinicalRuleVersion, scope, followUp.pendingActionId());
        boolean finalized = pendingActionService.completeExecution(claim.pendingActionId(), claim.attemptId(),
                recordSupport.write(result));
        if (!finalized) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action was finalized by another execution attempt");
        }
        AiInteractionRecord record = recordSupport.createRecord(confirmDraft(currentUser, claim, scope, template,
                modelResult, result, executionContext, clinicalRuleCode, clinicalRuleVersion,
                STAGE_MEDICAL_RECORD_SAVED_PENDING_ARCHIVE, AiCallStatus.SUCCEEDED));
        PendingActionView pendingActionView = new PendingActionView(followUp.pendingActionId(),
                followUp.confirmationToken(), AiPendingActionType.ARCHIVE_EXISTING_RECORD, followUp.expiresAt(),
                summarizeArchivePayload(followUpPayload));
        log.info("AI medical record saved pending archive recordId={} recordNo={} pendingActionId={} "
                        + "recordIdDownstream={} recordNoDownstream={} blocking={} followUpPendingActionId={}",
                record.getId(), record.getRecordNo(), claim.pendingActionId(), saveResult.recordId(),
                saveResult.recordNo(), saveResult.blocking() == null ? 0 : saveResult.blocking().size(),
                followUp.pendingActionId());
        String reply = pendingArchiveReply(saveResult);
        Map<String, Object> structuredData = new LinkedHashMap<>(result);
        structuredData.put("reply", reply);
        structuredData.put("pendingActionId", followUp.pendingActionId());
        structuredData.put("pendingActionType", AiPendingActionType.ARCHIVE_EXISTING_RECORD.name());
        structuredData.put("pendingActionExpiresAt", followUp.expiresAt().toString());
        return new AiAgentResponse(record.getId(), SCENARIO, STAGE_MEDICAL_RECORD_SAVED_PENDING_ARCHIVE, reply,
                structuredData, pendingActionView, executionContext.getTraces(), List.of(), modelResult.mode());
    }

    // -------------------------------------------------------------- tooling

    private List<ToolCallback> readOnlyTools(RecordToolState toolState, MedicalRecordScope scope,
            String effectiveTraceId) {
        return List.of(
                toolFactory.functionalTool(TOOL_RESOLVE_CLINICAL_RULE,
                        "解析已注册的诊疗规则（ClinicalRuleService），返回规则版本、必填字段与流程步骤。",
                        RULE_INPUT_SCHEMA,
                        (arguments, context) -> {
                            String ruleCode = firstNonBlank(text(arguments.get("ruleCode")),
                                    toolState.ruleCode.get(), DEFAULT_CLINICAL_RULE_CODE);
                            ClinicalRuleDefinition rule = clinicalRuleService.resolve(ruleCode);
                            toolState.rule.set(rule);
                            toolState.ruleCode.set(rule.ruleCode());
                            return toolFactory.toJson(ruleView(rule));
                        }),
                toolFactory.functionalTool(TOOL_GET_VISIT_CLINICAL_BUNDLE,
                        "读取本次就诊的真实临床资料聚合：门诊病历、诊断、医嘱、患者过敏史/既往史与检查检验最终结果。",
                        AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                        (arguments, context) -> {
                            VisitClinicalBundleLoader.VisitClinicalContext clinical = clinicalBundleLoader.load(
                                    scope.visitCaseId(), scope.actor(), scope.patientId(),
                                    traceIdOf(context, effectiveTraceId));
                            toolState.clinicalContext.set(clinical);
                            return toolFactory.toJson(clinicalBundleView(scope, clinical));
                        }),
                toolFactory.functionalTool(TOOL_GET_VISIT_PRESCRIPTIONS,
                        "读取本次就诊的真实处方（prescription-service），用于生成治疗小结与用药医嘱。",
                        AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                        (arguments, context) -> {
                            List<AiPrescriptionClient.PrescriptionView> prescriptions =
                                    prescriptionClient.getPrescriptionsByVisit(scope.visitCaseId(), scope.actor(),
                                            traceIdOf(context, effectiveTraceId));
                            toolState.prescriptions.set(prescriptions == null ? List.of()
                                    : List.copyOf(prescriptions));
                            Map<String, Object> result = new LinkedHashMap<>();
                            result.put("count", toolState.prescriptions.get().size());
                            result.put("prescriptions", prescriptionViews(toolState.prescriptions.get()));
                            return toolFactory.toJson(result);
                        }),
                toolFactory.functionalTool(TOOL_PREVIEW_ARCHIVE_READINESS,
                        "纯只读预览本次就诊病历的归档就绪度（medical-record-service），不产生任何写入副作用。",
                        AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                        (arguments, context) -> {
                            AiMedicalRecordClient.ArchiveReadinessPreview preview = medicalRecordClient
                                    .previewArchiveReadiness(scope.visitCaseId(), scope.actor(),
                                            traceIdOf(context, effectiveTraceId));
                            toolState.preview.set(preview);
                            return toolFactory.toJson(archivePreviewView(preview));
                        }));
    }

    private ToolCallback saveAndArchiveTool(MedicalRecordScope scope, ClaimedPendingAction claim,
            Map<String, String> content, String derivedKey,
            AtomicReference<AiMedicalRecordClient.SaveAndArchiveResult> resultRef) {
        // The write arguments are ignored on purpose: the visit case, the patient, the doctor and the
        // eight record fields come exclusively from the signed payload plus the doctor adjustment.
        return toolFactory.functionalTool(TOOL_SAVE_AND_ARCHIVE,
                "保存并归档本次就诊病历（真实 ai-save-and-archive），接受 SAVED_PENDING_ARCHIVE 状态续接。",
                AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                (arguments, toolContext) -> {
                    AiMedicalRecordClient.SaveAndArchiveResult existing = resultRef.get();
                    if (existing != null) {
                        return toolFactory.toJson(existing);
                    }
                    AiMedicalRecordClient.SaveAndArchiveResult result = medicalRecordClient.saveAndArchive(
                            new AiMedicalRecordClient.AiSaveAndArchiveRequest(scope.actor(), scope.visitCaseId(),
                                    new AiMedicalRecordClient.MedicalRecordContent(content.get("chiefComplaint"),
                                            content.get("presentIllness"), content.get("pastHistory"),
                                            content.get("physicalExam"), content.get("auxiliaryExamSummary"),
                                            content.get("treatmentSummary"), content.get("diagnosis"),
                                            content.get("treatmentAdvice"))),
                            derivedKey, traceIdOf(toolContext, claim.pendingActionId()));
                    if (result == null) {
                        throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                                "ai-save-and-archive returned no result");
                    }
                    resultRef.set(result);
                    return toolFactory.toJson(result);
                });
    }

    private void ensureClinicalRule(List<ToolCallback> tools, RecordToolState toolState,
            ToolExecutionContext executionContext) {
        if (toolState.rule.get() != null) {
            return;
        }
        Map<String, Object> arguments = new LinkedHashMap<>();
        putIfPresent(arguments, "ruleCode", toolState.ruleCode.get());
        if (!invokeTool(tools, TOOL_RESOLVE_CLINICAL_RULE, arguments, executionContext)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "clinical rule cannot be resolved: " + toolState.ruleCode.get());
        }
    }

    private void ensureClinicalBundle(List<ToolCallback> tools, RecordToolState toolState,
            ToolExecutionContext executionContext) {
        if (toolState.clinicalContext.get() != null) {
            return;
        }
        if (!invokeTool(tools, TOOL_GET_VISIT_CLINICAL_BUNDLE, Map.of(), executionContext)) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "outpatient clinical bundle is required for the AI medical record assistant");
        }
    }

    private void ensurePrescriptions(List<ToolCallback> tools, RecordToolState toolState,
            ToolExecutionContext executionContext) {
        if (toolState.prescriptions.get() != null) {
            return;
        }
        if (!invokeTool(tools, TOOL_GET_VISIT_PRESCRIPTIONS, Map.of(), executionContext)) {
            toolState.warnings.add(TOOL_GET_VISIT_PRESCRIPTIONS + " unavailable during medical record assist");
            toolState.prescriptions.set(List.of());
        }
    }

    private void ensureArchivePreview(List<ToolCallback> tools, RecordToolState toolState,
            ToolExecutionContext executionContext) {
        if (toolState.preview.get() != null) {
            return;
        }
        if (!invokeTool(tools, TOOL_PREVIEW_ARCHIVE_READINESS, Map.of(), executionContext)) {
            toolState.warnings.add(TOOL_PREVIEW_ARCHIVE_READINESS + " unavailable during medical record assist");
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
            log.warn("AI medical record tool invocation failed tool={} reason={}", toolName, sanitize(ex));
            return false;
        }
    }

    private void invokeToolRequired(List<ToolCallback> tools, String toolName, Map<String, Object> arguments,
            ToolExecutionContext executionContext) {
        ToolCallback callback = findTool(tools, toolName);
        if (callback == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "agent tool is not registered: " + toolName);
        }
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

    // -------------------------------------------------------- scope & actor

    private MedicalRecordScope resolveScope(CurrentUserInfo currentUser, Long visitCaseId,
            Long targetDoctorStaffId, String traceId) {
        requireAuthenticated(currentUser);
        String role = currentUser.getActiveRole();
        if (!AGENT_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "role " + role + " cannot access the AI medical record assistant");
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
                        "doctor can only use the AI medical record assistant for their own visit case");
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
        return new MedicalRecordScope(visitCase.id(), visitCase.patientId(), visitCase.doctorStaffId(),
                visitCase.patientName(), visitCase.departmentName(), actor);
    }

    private MedicalRecordScope scopeFromClaim(ClaimedPendingAction claim, Map<String, Object> payload) {
        Long patientId = optionalLong(payload.get("patientId"));
        Long doctorStaffId = optionalLong(payload.get("doctorStaffId"));
        Long visitCaseId = optionalLong(payload.get("visitCaseId"));
        if (patientId == null || doctorStaffId == null || visitCaseId == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action payload is missing the resolved patient/doctor/visit case");
        }
        InternalActorEnvelope actor = new InternalActorEnvelope(claim.actorAccountId(), claim.actorRole(),
                claim.actorStaffId(), claim.actorPatientId(), patientId, doctorStaffId, claim.tenantId());
        return new MedicalRecordScope(visitCaseId, patientId, doctorStaffId, text(payload.get("patientName")),
                text(payload.get("departmentName")), actor);
    }

    private void requirePendingActionOwner(CurrentUserInfo currentUser, AiPendingAction pendingAction) {
        String actorRole = pendingAction.getActorRole();
        if (actorRole == null || !AGENT_ROLES.contains(actorRole)
                || !CONFIRM_TYPES.contains(pendingAction.getActionType())) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "pending action is not an AI medical record confirmation");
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

    private Map<String, Object> savePayload(MedicalRecordScope scope, MedicalRecordAssistRequest request,
            ClinicalRuleDefinition rule, Map<String, String> content) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("visitCaseId", scope.visitCaseId());
        payload.put("patientId", scope.patientId());
        payload.put("doctorStaffId", scope.doctorStaffId());
        payload.put("clinicalRuleCode", rule == null ? DEFAULT_CLINICAL_RULE_CODE : rule.ruleCode());
        putIfPresent(payload, "clinicalRuleVersion", rule == null ? null : rule.version());
        putIfPresent(payload, "doctorIntent", blankToNull(request.doctorIntent()));
        payload.put("content", content);
        putIfPresent(payload, "patientName", scope.patientName());
        putIfPresent(payload, "departmentName", scope.departmentName());
        return payload;
    }

    private Map<String, Object> archiveFollowUpPayload(MedicalRecordScope scope,
            AiMedicalRecordClient.SaveAndArchiveResult saveResult, String clinicalRuleCode,
            String clinicalRuleVersion, Map<String, String> content) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("visitCaseId", scope.visitCaseId());
        payload.put("patientId", scope.patientId());
        payload.put("doctorStaffId", scope.doctorStaffId());
        payload.put("clinicalRuleCode", clinicalRuleCode);
        putIfPresent(payload, "clinicalRuleVersion", clinicalRuleVersion);
        putIfPresent(payload, "recordId", saveResult.recordId());
        putIfPresent(payload, "recordNo", saveResult.recordNo());
        putIfPresent(payload, "archiveId", saveResult.archiveId());
        putIfPresent(payload, "archiveNo", saveResult.archiveNo());
        payload.put("blocking", issueViews(saveResult.blocking()));
        payload.put("content", content);
        putIfPresent(payload, "patientName", scope.patientName());
        putIfPresent(payload, "departmentName", scope.departmentName());
        return payload;
    }

    private Map<String, Object> archiveResult(ClaimedPendingAction claim,
            AiMedicalRecordClient.SaveAndArchiveResult saveResult, Map<String, String> content,
            String clinicalRuleCode, String clinicalRuleVersion, MedicalRecordScope scope,
            String followUpPendingActionId) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pendingActionId", claim.pendingActionId());
        result.put("actionType", claim.actionType().name());
        result.put("visitCaseId", scope.visitCaseId());
        result.put("patientId", scope.patientId());
        result.put("doctorStaffId", scope.doctorStaffId());
        result.put("status", text(saveResult.status()));
        result.put("archived", STATUS_ARCHIVED.equalsIgnoreCase(text(saveResult.status())));
        putIfPresent(result, "recordId", saveResult.recordId());
        putIfPresent(result, "recordNo", saveResult.recordNo());
        putIfPresent(result, "archiveId", saveResult.archiveId());
        putIfPresent(result, "archiveNo", saveResult.archiveNo());
        result.put("savedNow", saveResult.savedNow());
        result.put("blocking", issueViews(saveResult.blocking()));
        result.put("warnings", issueViews(saveResult.warnings()));
        result.put("clinicalRuleCode", clinicalRuleCode);
        putIfPresent(result, "clinicalRuleVersion", clinicalRuleVersion);
        result.put("content", content);
        putIfPresent(result, "followUpPendingActionId", followUpPendingActionId);
        result.put("archiveRequiresFollowUp", followUpPendingActionId != null);
        return result;
    }

    // ----------------------------------------------------- content extraction

    private Map<String, String> extractContent(Map<String, Object> modelResult,
            VisitClinicalBundleLoader.VisitClinicalContext clinical,
            List<AiPrescriptionClient.PrescriptionView> prescriptions) {
        Map<String, Object> candidate = firstMap(modelResult.get("medicalRecordContent"),
                modelResult.get("recordContent"), modelResult.get("content"));
        Map<String, String> deterministic = deterministicContent(clinical, prescriptions);
        Map<String, String> content = new LinkedHashMap<>();
        for (String field : CONTENT_FIELDS) {
            String value = candidate == null ? null : blankToNull(text(candidate.get(field)));
            if (value == null) {
                value = blankToNull(text(modelResult.get(field)));
            }
            if (value == null) {
                value = deterministic.get(field);
            }
            content.put(field, clampChiefComplaint(field, value));
        }
        return content;
    }

    private Map<String, String> deterministicContent(VisitClinicalBundleLoader.VisitClinicalContext clinical,
            List<AiPrescriptionClient.PrescriptionView> prescriptions) {
        Map<String, String> content = new LinkedHashMap<>();
        for (String field : CONTENT_FIELDS) {
            content.put(field, null);
        }
        if (clinical == null) {
            return content;
        }
        AiOutpatientClient.InitialConsultation consultation = clinical.initialConsultation();
        content.put("chiefComplaint", clampChiefComplaint("chiefComplaint",
                consultation == null ? null : blankToNull(consultation.chiefComplaint())));
        content.put("presentIllness", consultation == null ? null : blankToNull(consultation.presentIllness()));
        content.put("physicalExam", consultation == null ? null : blankToNull(consultation.physicalExam()));
        content.put("pastHistory", blankToNull(clinical.pastMedicalHistory()));
        List<String> finalResults = clinical.finalResultLines();
        content.put("auxiliaryExamSummary", finalResults.isEmpty() ? null : String.join("；", finalResults));
        content.put("diagnosis", diagnosisText(clinical));
        content.put("treatmentSummary", treatmentSummary(clinical, prescriptions));
        content.put("treatmentAdvice", treatmentAdvice(clinical, prescriptions));
        return content;
    }

    private String diagnosisText(VisitClinicalBundleLoader.VisitClinicalContext clinical) {
        List<String> names = new ArrayList<>();
        for (AiOutpatientClient.Diagnosis diagnosis : clinical.diagnoses()) {
            if (diagnosis != null && !isBlank(diagnosis.diagnosisName())) {
                String name = diagnosis.diagnosisName().trim();
                if (!isBlank(diagnosis.diagnosisCode())) {
                    name = name + "（" + diagnosis.diagnosisCode().trim() + "）";
                }
                names.add(name);
            }
        }
        return names.isEmpty() ? null : String.join("；", names);
    }

    private String treatmentSummary(VisitClinicalBundleLoader.VisitClinicalContext clinical,
            List<AiPrescriptionClient.PrescriptionView> prescriptions) {
        List<String> parts = new ArrayList<>();
        for (AiOutpatientClient.MedicalOrder order : clinical.medicalOrders()) {
            if (order == null || isBlank(order.itemName())) {
                continue;
            }
            StringBuilder line = new StringBuilder();
            if (!isBlank(order.orderType())) {
                line.append(order.orderType().trim()).append("：");
            }
            line.append(order.itemName().trim());
            if (order.quantity() != null && order.quantity() > 0) {
                line.append(" ×").append(order.quantity());
            }
            if (!isBlank(order.instructions())) {
                line.append("，").append(order.instructions().trim());
            }
            parts.add(line.toString());
        }
        for (AiPrescriptionClient.PrescriptionView prescription : safeList(prescriptions)) {
            if (prescription == null) {
                continue;
            }
            List<String> items = new ArrayList<>();
            for (AiPrescriptionClient.PrescriptionLine line : safeList(prescription.items())) {
                if (line != null && !isBlank(line.drugName())) {
                    items.add(line.drugName().trim()
                            + (line.quantity() == null ? "" : " ×" + line.quantity()));
                }
            }
            if (!items.isEmpty()) {
                parts.add("处方 " + text(prescription.prescriptionNo()) + "：" + String.join("、", items));
            }
        }
        return parts.isEmpty() ? null : String.join("；", parts);
    }

    private String treatmentAdvice(VisitClinicalBundleLoader.VisitClinicalContext clinical,
            List<AiPrescriptionClient.PrescriptionView> prescriptions) {
        List<String> parts = new ArrayList<>();
        for (AiOutpatientClient.MedicalOrder order : clinical.medicalOrders()) {
            if (order != null && !isBlank(order.instructions())) {
                parts.add(order.instructions().trim());
            }
        }
        for (AiPrescriptionClient.PrescriptionView prescription : safeList(prescriptions)) {
            if (prescription == null) {
                continue;
            }
            for (AiPrescriptionClient.PrescriptionLine line : safeList(prescription.items())) {
                if (line == null || isBlank(line.drugName())) {
                    continue;
                }
                StringBuilder advice = new StringBuilder(line.drugName().trim());
                if (!isBlank(line.dosage())) {
                    advice.append(' ').append(line.dosage().trim());
                }
                if (!isBlank(line.usageMethod())) {
                    advice.append(' ').append(line.usageMethod().trim());
                }
                if (!isBlank(line.frequency())) {
                    advice.append(' ').append(line.frequency().trim());
                }
                if (line.durationDays() != null && line.durationDays() > 0) {
                    advice.append(' ').append(line.durationDays()).append(" 天");
                }
                parts.add(advice.toString());
            }
        }
        return parts.isEmpty() ? null : String.join("；", parts);
    }

    private Map<String, String> contentOf(Map<String, Object> payload) {
        Map<String, String> content = new LinkedHashMap<>();
        Map<String, Object> raw = firstMap(payload.get("content"));
        for (String field : CONTENT_FIELDS) {
            content.put(field, clampChiefComplaint(field, raw == null ? null : blankToNull(text(raw.get(field)))));
        }
        return content;
    }

    private Map<String, String> mergeContent(Map<String, String> base, MedicalRecordContentRequest adjustment) {
        Map<String, String> merged = new LinkedHashMap<>(base);
        if (adjustment == null) {
            return merged;
        }
        putContent(merged, "chiefComplaint", adjustment.chiefComplaint());
        putContent(merged, "presentIllness", adjustment.presentIllness());
        putContent(merged, "pastHistory", adjustment.pastHistory());
        putContent(merged, "physicalExam", adjustment.physicalExam());
        putContent(merged, "auxiliaryExamSummary", adjustment.auxiliaryExamSummary());
        putContent(merged, "treatmentSummary", adjustment.treatmentSummary());
        putContent(merged, "diagnosis", adjustment.diagnosis());
        putContent(merged, "treatmentAdvice", adjustment.treatmentAdvice());
        return merged;
    }

    private void putContent(Map<String, String> content, String field, String value) {
        String trimmed = blankToNull(value);
        if (trimmed != null) {
            content.put(field, clampChiefComplaint(field, trimmed));
        }
    }

    private String clampChiefComplaint(String field, String value) {
        if (!"chiefComplaint".equals(field) || value == null || value.length() <= MAX_CHIEF_COMPLAINT_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_CHIEF_COMPLAINT_LENGTH);
    }

    private List<String> missingFields(ClinicalRuleDefinition rule, Map<String, String> content) {
        if (rule == null || rule.requiredFields() == null) {
            return List.of();
        }
        return rule.requiredFields().stream()
                .filter(field -> content.get(field) == null)
                .toList();
    }

    private Map<String, Object> firstMap(Object... candidates) {
        for (Object candidate : candidates) {
            if (candidate instanceof Map<?, ?> map) {
                Map<String, Object> copy = new LinkedHashMap<>();
                map.forEach((key, value) -> {
                    if (key != null && value != null) {
                        copy.put(String.valueOf(key), value);
                    }
                });
                return copy;
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    // ------------------------------------------------------------- records

    private AiAgentRecordSupport.AiAgentRecordDraft assistDraft(CurrentUserInfo currentUser,
            MedicalRecordScope scope, MedicalRecordAssistRequest request, PromptTemplateDefinition template,
            AiModelResult modelResult, Map<String, Object> structuredData, RagQueryResponse rag,
            ToolExecutionContext executionContext, ClinicalRuleDefinition rule, String pendingActionId) {
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("agentStage", STAGE_MEDICAL_RECORD_ASSIST);
        metadata.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        metadata.put("resolvedTargetPatientId", scope.patientId());
        metadata.put("resolvedTargetDoctorStaffId", scope.doctorStaffId());
        metadata.put("toolCount", executionContext.getTraces().size());
        putIfPresent(metadata, "clinicalRuleVersion", rule == null ? null : rule.version());
        putIfPresent(metadata, "clinicalRuleName", rule == null ? null : rule.name());
        if (structuredData.get("missingFields") instanceof List<?> missing) {
            metadata.put("missingFieldCount", missing.size());
        }
        return new AiAgentRecordSupport.AiAgentRecordDraft(SCENARIO, "MEDICAL_RECORD",
                String.valueOf(scope.visitCaseId()), scope.patientId(), currentUser.getStaffId(),
                template.getTemplateVersion(), modelResult.mode(), modelResult.status(),
                assistInputSnapshot(request), structuredData, modelResult.warnings(), metadata,
                executionContext.getTraces(), pendingActionId, rule == null ? null : rule.ruleCode(), rag.hit(),
                ragHitSummary(rag));
    }

    private AiAgentRecordSupport.AiAgentRecordDraft confirmDraft(CurrentUserInfo currentUser,
            ClaimedPendingAction claim, MedicalRecordScope scope, PromptTemplateDefinition template,
            AiModelResult modelResult, Map<String, Object> result, ToolExecutionContext executionContext,
            String clinicalRuleCode, String clinicalRuleVersion, String stage, AiCallStatus status) {
        Map<String, Object> metadata = new LinkedHashMap<>(modelResult.metadata());
        metadata.put("agentStage", stage);
        metadata.put("actionType", claim.actionType().name());
        metadata.put("degraded", modelResult.mode() == AiCallMode.DEGRADED);
        metadata.put("attemptId", claim.attemptId());
        putIfPresent(metadata, "pendingActionParentId", claim.parentPendingActionId());
        putIfPresent(metadata, "clinicalRuleVersion", clinicalRuleVersion);
        putIfPresent(metadata, "recordIdDownstream", result.get("recordId"));
        putIfPresent(metadata, "archiveIdDownstream", result.get("archiveId"));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("pendingActionId", claim.pendingActionId());
        input.put("actionType", claim.actionType().name());
        input.put("visitCaseId", scope.visitCaseId());
        input.put("clinicalRuleCode", clinicalRuleCode);
        return new AiAgentRecordSupport.AiAgentRecordDraft(SCENARIO, "MEDICAL_RECORD",
                text(result.get("recordId")), scope.patientId(), currentUser.getStaffId(),
                template.getTemplateVersion(), modelResult.mode(), status, input, result, modelResult.warnings(),
                metadata, executionContext.getTraces(), claim.pendingActionId(), clinicalRuleCode, false, null);
    }

    private Map<String, Object> assistInputSnapshot(MedicalRecordAssistRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("visitCaseId", request.visitCaseId());
        putIfPresent(input, "targetDoctorStaffId", request.targetDoctorStaffId());
        putIfPresent(input, "clinicalRuleCode", request.clinicalRuleCode());
        putIfPresent(input, "doctorIntent", request.doctorIntent());
        return input;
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
            log.warn("Failed to persist failed AI medical record record reason={}", sanitize(recordFailure));
        }
    }

    // ---------------------------------------------------------------- views

    private Map<String, Object> ruleView(ClinicalRuleDefinition rule) {
        if (rule == null) {
            return Map.of();
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("ruleCode", rule.ruleCode());
        putIfPresent(view, "version", rule.version());
        putIfPresent(view, "name", rule.name());
        view.put("requiredFields", rule.requiredFields());
        view.put("workflowSteps", rule.workflowSteps());
        putIfPresent(view, "promptFragment", rule.promptFragment());
        view.put("enabled", rule.enabled());
        return view;
    }

    private Map<String, Object> clinicalBundleView(MedicalRecordScope scope,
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

    private List<Map<String, Object>> prescriptionViews(List<AiPrescriptionClient.PrescriptionView> prescriptions) {
        List<Map<String, Object>> views = new ArrayList<>();
        for (AiPrescriptionClient.PrescriptionView prescription : safeList(prescriptions)) {
            if (prescription == null) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            putIfPresent(view, "prescriptionId", prescription.id());
            putIfPresent(view, "prescriptionNo", prescription.prescriptionNo());
            putIfPresent(view, "status", prescription.status());
            putIfPresent(view, "diagnosisSummary", prescription.diagnosisSummary());
            putIfPresent(view, "totalAmount", prescription.totalAmount());
            List<Map<String, Object>> items = new ArrayList<>();
            for (AiPrescriptionClient.PrescriptionLine line : safeList(prescription.items())) {
                if (line == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                putIfPresent(item, "drugId", line.drugId());
                putIfPresent(item, "drugName", line.drugName());
                putIfPresent(item, "dosage", line.dosage());
                putIfPresent(item, "frequency", line.frequency());
                putIfPresent(item, "durationDays", line.durationDays());
                putIfPresent(item, "quantity", line.quantity());
                items.add(item);
            }
            view.put("items", items);
            views.add(view);
        }
        return views;
    }

    private Map<String, Object> archivePreviewView(AiMedicalRecordClient.ArchiveReadinessPreview preview) {
        if (preview == null) {
            return Map.of("available", false);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("available", true);
        putIfPresent(view, "visitCaseId", preview.visitCaseId());
        view.put("recordConfirmed", preview.recordConfirmed());
        putIfPresent(view, "recordId", preview.recordId());
        putIfPresent(view, "recordNo", preview.recordNo());
        putIfPresent(view, "recordStatus", preview.recordStatus());
        putIfPresent(view, "archiveStatus", preview.archiveStatus());
        putIfPresent(view, "archiveId", preview.archiveId());
        putIfPresent(view, "archiveNo", preview.archiveNo());
        view.put("externalBlocking", issueViews(preview.externalBlocking()));
        view.put("warnings", issueViews(preview.warnings()));
        return view;
    }

    private List<Map<String, Object>> issueViews(List<AiMedicalRecordClient.ArchiveIssue> issues) {
        List<Map<String, Object>> views = new ArrayList<>();
        for (AiMedicalRecordClient.ArchiveIssue issue : safeList(issues)) {
            if (issue == null) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            putIfPresent(view, "severity", issue.severity());
            putIfPresent(view, "code", issue.code());
            putIfPresent(view, "message", issue.message());
            views.add(view);
        }
        return views;
    }

    // -------------------------------------------------------------- replies

    private String assistReply(AiModelResult modelResult, ClinicalRuleDefinition rule,
            Map<String, String> content) {
        if (modelResult.mode() != AiCallMode.DEGRADED) {
            String modelReply = firstNonBlank(text(modelResult.result().get("reply")),
                    text(modelResult.result().get("summary")));
            if (!modelReply.isBlank()) {
                return modelReply;
            }
        }
        long filled = content.values().stream().filter(value -> value != null).count();
        String ruleName = rule == null ? DEFAULT_CLINICAL_RULE_CODE : rule.name();
        return "已按「" + ruleName + "」生成病历草案，共填写 " + filled + "/" + CONTENT_FIELDS.size()
                + " 个字段；医生确认后将通过 Tool Calling 保存并归档。";
    }

    private String archiveReply(AiMedicalRecordClient.SaveAndArchiveResult result) {
        return "病历已保存并归档：病历号 " + text(result.recordNo()) + "，归档号 " + text(result.archiveNo())
                + "，状态 " + text(result.status()) + "。";
    }

    private String pendingArchiveReply(AiMedicalRecordClient.SaveAndArchiveResult result) {
        int blocking = result.blocking() == null ? 0 : result.blocking().size();
        return "病历已保存（病历号 " + text(result.recordNo()) + "），仍有 " + blocking
                + " 条归档阻断事实待解除；系统已生成续接归档的确认动作，不会重复保存病历。";
    }

    private String summarizeSavePayload(Map<String, Object> payload) {
        StringBuilder summary = new StringBuilder(AiPendingActionType.SAVE_AND_ARCHIVE_RECORD.name());
        appendSummaryPart(summary, "visitCaseId", payload.get("visitCaseId"));
        appendSummaryPart(summary, "rule", payload.get("clinicalRuleCode"));
        appendSummaryPart(summary, "ruleVersion", payload.get("clinicalRuleVersion"));
        if (payload.get("content") instanceof Map<?, ?> content) {
            summary.append(" fields=").append(content.size());
        }
        return summary.toString();
    }

    private String summarizeArchivePayload(Map<String, Object> payload) {
        StringBuilder summary = new StringBuilder(AiPendingActionType.ARCHIVE_EXISTING_RECORD.name());
        appendSummaryPart(summary, "visitCaseId", payload.get("visitCaseId"));
        appendSummaryPart(summary, "recordId", payload.get("recordId"));
        appendSummaryPart(summary, "recordNo", payload.get("recordNo"));
        appendSummaryPart(summary, "rule", payload.get("clinicalRuleCode"));
        if (payload.get("blocking") instanceof List<?> blocking) {
            summary.append(" blocking=").append(blocking.size());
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

    private String ragKeyword(MedicalRecordAssistRequest request, String clinicalRuleCode) {
        String keyword = firstNonBlank(request.doctorIntent(), "门诊病历 " + clinicalRuleCode
                + " 结构化病历 归档要求");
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
                ? "Use the matched medical record knowledge chunks as grounding for the structured draft."
                : "No knowledge chunk matched; do not invent RAG evidence.");
        return context;
    }

    private Map<String, Object> confirmationRagContext() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("hit", false);
        context.put("hits", List.of());
        context.put("instruction", "Medical record confirmation does not use knowledge retrieval; the write "
                + "result must come from the saveAndArchiveMedicalRecord tool only.");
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

    private Map<String, Object> assistModelInput(MedicalRecordScope scope, MedicalRecordAssistRequest request,
            String clinicalRuleCode) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("visitCaseId", scope.visitCaseId());
        input.put("userIntent", "MEDICAL_RECORD_ASSIST");
        input.put("clinicalRuleCode", clinicalRuleCode);
        putIfPresent(input, "doctorIntent", request.doctorIntent());
        // No patientId, patient name or doctor id is ever placed in the model input.
        return input;
    }

    private Map<String, Object> confirmModelInput(ClaimedPendingAction claim, MedicalRecordScope scope,
            Map<String, String> content, String clinicalRuleCode) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("pendingActionId", claim.pendingActionId());
        input.put("actionType", claim.actionType().name());
        input.put("visitCaseId", scope.visitCaseId());
        input.put("clinicalRuleCode", clinicalRuleCode);
        input.put("contentFields", CONTENT_FIELDS);
        input.put("filledFieldCount", content.values().stream().filter(value -> value != null).count());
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

    private record MedicalRecordScope(Long visitCaseId, Long patientId, Long doctorStaffId, String patientName,
                                      String departmentName, InternalActorEnvelope actor) {
    }

    private static final class RecordToolState {

        private final AtomicReference<String> ruleCode = new AtomicReference<>();
        private final AtomicReference<ClinicalRuleDefinition> rule = new AtomicReference<>();
        private final AtomicReference<VisitClinicalBundleLoader.VisitClinicalContext> clinicalContext =
                new AtomicReference<>();
        private final AtomicReference<List<AiPrescriptionClient.PrescriptionView>> prescriptions =
                new AtomicReference<>();
        private final AtomicReference<AiMedicalRecordClient.ArchiveReadinessPreview> preview =
                new AtomicReference<>();
        private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    }
}
