package com.neusoft.cloudclinic.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.NullNode;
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
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.repository.AiPendingActionRepository;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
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
 *       {@code MedicalRecordContentRequest} fields. Existing records can only be archived at the
 *       version reviewed by the doctor.</li>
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
    private static final int MAX_PERSISTED_JSON_BYTES = 60_000;
    private static final int MAX_CHIEF_COMPLAINT_LENGTH = 2000;
    private static final int MAX_DIAGNOSIS_LENGTH = 512;
    private static final int MAX_CONTENT_FIELD_LENGTH = 1500;
    private static final List<String> OPTIONAL_CONTENT_FIELDS = List.of("presentIllness", "pastHistory",
            "physicalExam", "auxiliaryExamSummary", "treatmentSummary", "treatmentAdvice");

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AiOutpatientClient outpatientClient;
    private final AiPrescriptionClient prescriptionClient;
    private final AiMedicalRecordClient medicalRecordClient;
    private final VisitClinicalBundleLoader clinicalBundleLoader;
    private final ClinicalRuleService clinicalRuleService;
    private final MedicalRecordEvidenceService evidenceService;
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
            AiPendingActionRepository pendingActionRepository, ObjectMapper objectMapper,
            MedicalRecordEvidenceService evidenceService) {
        this.outpatientClient = outpatientClient;
        this.prescriptionClient = prescriptionClient;
        this.medicalRecordClient = medicalRecordClient;
        this.clinicalBundleLoader = clinicalBundleLoader;
        this.clinicalRuleService = clinicalRuleService;
        this.evidenceService = evidenceService;
        this.knowledgeApplicationService = knowledgeApplicationService;
        this.toolFactory = toolFactory;
        this.toolOrchestrator = toolOrchestrator;
        this.recordSupport = recordSupport;
        this.pendingActionService = pendingActionService;
        this.pendingActionRepository = pendingActionRepository;
        this.objectMapper = objectMapper;
    }

    // --------------------------------------------------------------- assist

    public List<Map<String, Object>> listRules(CurrentUserInfo currentUser) {
        requireAuthenticated(currentUser);
        if (!AGENT_ROLES.contains(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅医生和管理员可查看病历规则");
        }
        return clinicalRuleService.listEnabledRules().stream().map(this::ruleView).toList();
    }

    public AiAgentResponse assist(CurrentUserInfo currentUser, MedicalRecordAssistRequest request,
            String traceId) {
        if (request == null || request.visitCaseId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        MedicalRecordScope scope = resolveScope(currentUser, request.visitCaseId(),
                request.targetDoctorStaffId(), effectiveTraceId);
        String clinicalRuleCode = firstNonBlank(request.clinicalRuleCode(), DEFAULT_CLINICAL_RULE_CODE);
        ClinicalRuleDefinition rule = clinicalRuleService.resolve(clinicalRuleCode);
        String suggested = MedicalRecordWorkflowPlanner.suggestRule(request.doctorIntent());
        if (suggested != null && !suggested.equals(clinicalRuleCode)
                && !(request.ruleConfirmed() && !isBlank(request.clinicalRuleCode()))
                && !isAlreadyArchived(scope, effectiveTraceId)) {
            return new AiAgentResponse(null, SCENARIO, "MEDICAL_RECORD_RULE_REVIEW",
                    "书写意图与当前规则不一致，请确认本次就诊适用的规则。",
                    Map.of("visitCaseId", scope.visitCaseId(), "suggestedRuleCode", suggested,
                            "selectedRuleCode", clinicalRuleCode), null, List.of(), List.of(), AiCallMode.DIRECT_TOOL);
        }
        PromptTemplateDefinition template = recordSupport.requireActiveTemplate(SCENARIO);
        RagQueryResponse rag = knowledgeApplicationService.query(SCENARIO,
                ragKeyword(request, clinicalRuleCode), 3);

        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                "agent:emr:assist:" + UUID.randomUUID(), null);
        RecordToolState toolState = new RecordToolState();
        List<ToolCallback> toolCallbacks = readOnlyTools(toolState, scope, effectiveTraceId, rule);

        String prompt = template.getTemplateBody() + "\n本阶段只读取资料。调用工具后，最终答复使用 JSON 对象，"
                + "在 medicalRecordContent 中按 contentFields 整理八字段。缺少依据的字段填 null，保留原文中的"
                + "否定词、数值、单位和医嘱状态。知识库只作书写参考，不可作为患者事实。";
        AiModelRequest modelRequest = new AiModelRequest(SCENARIO, prompt,
                template.getTemplateVersion(), assistModelInput(scope, request, clinicalRuleCode), ragContext(rag));
        List<DegradedAgentToolOrchestrator.ToolInvocation> degradedPlan = List.of(
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_RESOLVE_CLINICAL_RULE,
                        Map.of("ruleCode", clinicalRuleCode)),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_GET_VISIT_CLINICAL_BUNDLE, Map.of()),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_GET_VISIT_PRESCRIPTIONS, Map.of()),
                new DegradedAgentToolOrchestrator.ToolInvocation(TOOL_PREVIEW_ARCHIVE_READINESS, Map.of()));
        AiModelResult modelResult = toolOrchestrator.generateWithTools(modelRequest, toolCallbacks,
                executionContext, degradedPlan);

        if (!toolState.ruleRead) {
            invokeToolRequired(toolCallbacks, TOOL_RESOLVE_CLINICAL_RULE, Map.of("ruleCode", clinicalRuleCode), executionContext);
        }
        ensureClinicalBundle(toolCallbacks, toolState, executionContext);
        ensurePrescriptions(toolCallbacks, toolState, executionContext);
        ensureArchivePreview(toolCallbacks, toolState, executionContext);

        VisitClinicalBundleLoader.VisitClinicalContext clinical = toolState.clinicalContext.get();
        List<AiPrescriptionClient.PrescriptionView> prescriptions = toolState.prescriptions.get();
        var preview = toolState.preview.get();
        boolean existing = preview != null && preview.recordConfirmed();
        boolean archived = preview != null && STATUS_ARCHIVED.equals(preview.archiveStatus());
        var draft = evidenceService.evaluate(modelResult.result(), clinical, prescriptions);
        Map<String, String> content = draft.content();
        boolean degraded = modelResult.mode() == AiCallMode.DEGRADED;

        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("visitCaseId", scope.visitCaseId());
        putIfPresent(structuredData, "patientName", scope.patientName());
        putIfPresent(structuredData, "departmentName", scope.departmentName());
        structuredData.put("clinicalRule", ruleView(rule));
        structuredData.put("workflowTrace", MedicalRecordWorkflowPlanner.check(rule.ruleCode(), request.doctorIntent(),
                clinical, draft, prescriptions.size(), toolState.prescriptionsUnavailable, preview));
        structuredData.put("fieldEvidence", draft.fieldEvidence());
        structuredData.put("qualityIssues", draft.qualityIssues());
        structuredData.put("medicalRecordContent", contentView(content));
        structuredData.put("contentFields", CONTENT_FIELDS);
        structuredData.put("missingFields", missingFields(rule, content));
        structuredData.put("prescriptions", prescriptionViews(prescriptions));
        structuredData.put("archivePreview", archivePreviewView(toolState.preview.get()));
        structuredData.put("degraded", degraded);
        structuredData.put("ragHit", rag.hit());
        if (modelResult.result().containsKey("parseWarning")) {
            toolState.warnings.add("模型未返回结构化结果，已根据本次就诊资料整理草稿");
        }
        if (!toolState.warnings.isEmpty()) {
            structuredData.put("toolWarnings", List.copyOf(toolState.warnings));
        }

        String reply = archived ? "病案已归档，请查看正式病历。" : existing
                ? "本次就诊已有正式病历，请核对保存版本后继续归档。" : assistReply(rule, content);
        PendingActionView pendingActionView = null;
        String pendingActionId = null;
        AiInteractionRecord record;
        try {
            if (!archived) {
                Map<String, Object> payload = savePayload(scope, request, rule, content);
                payload.put("promptVersion", template.getTemplateVersion());
                if (existing) {
                    payload.remove("content");
                    payload.put("recordId", preview.recordId());
                    payload.put("recordVersion", preview.recordVersion());
                    payload.put("recordNo", preview.recordNo());
                }
                var type = existing ? AiPendingActionType.ARCHIVE_EXISTING_RECORD : AiPendingActionType.SAVE_AND_ARCHIVE_RECORD;
                payload = fitPendingPayload(payload);
                IssuedPendingAction issued = pendingActionService.createPendingAction(currentUser, type, null,
                        scope.patientId(), scope.visitCaseId(), scope.doctorStaffId(), payload);
                pendingActionId = issued.pendingActionId();
                String summary = existing ? summarizeArchivePayload(payload) : summarizeSavePayload(payload);
                pendingActionView = new PendingActionView(pendingActionId, issued.confirmationToken(), type,
                        issued.expiresAt(), summary);
                structuredData.put("pendingActionId", pendingActionId);
                structuredData.put("pendingActionType", type.name());
                structuredData.put("pendingActionExpiresAt", issued.expiresAt().toString());
                structuredData.put("pendingActionPayloadSummary", summary);
            }
            Map<String, Object> persistedStructuredData = fitAssistPersistedResult(structuredData);
            record = recordSupport.createRecord(assistDraft(currentUser, scope, request, template,
                    modelResult, persistedStructuredData, rag, executionContext, rule, pendingActionId));
        } catch (RuntimeException ex) {
            Map<String, Object> persistedStructuredData = fitAssistPersistedResult(structuredData);
            persistFailedRecord(assistDraft(currentUser, scope, request, template, modelResult,
                    persistedStructuredData, rag, executionContext, rule, pendingActionId), ex);
            throw ex;
        }

        log.info("AI medical record assist completed recordId={} recordNo={} role={} visitCaseId={} "
                        + "doctorStaffId={} ruleCode={} ruleVersion={} tools={} pendingActionId={} mode={}",
                record.getId(), record.getRecordNo(), currentUser.getActiveRole(), scope.visitCaseId(),
                scope.doctorStaffId(), rule.ruleCode(), rule.version(), executionContext.getTraces().size(), pendingActionId,
                modelResult.mode());
        return new AiAgentResponse(record.getId(), SCENARIO, STAGE_MEDICAL_RECORD_ASSIST, reply, structuredData,
                pendingActionView, readTraces(executionContext), rag.hits(), modelResult.mode());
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

        // Validate edits before taking the lease: a doctor can correct a 400 and use the same action.
        String token = request.confirmationToken().trim();
        pendingActionService.verifyConfirmationToken(pendingAction, token);
        String snapshot = pendingAction.getNormalizedPayloadJson();
        if (!sha256Hex(snapshot).equals(pendingAction.getPayloadSha256())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "pending action payload signature mismatch");
        }
        Map<String, Object> payload = readMap(snapshot);
        Map<String, String> finalContent = reviewedContent(pendingAction.getActionType(), payload, request);
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        ClaimedPendingAction claim = pendingActionService.claimForExecution(pendingAction.getPendingActionId(), token);
        Long visitCaseId = optionalLong(payload.get("visitCaseId"));
        if (visitCaseId == null || !visitCaseId.equals(claim.targetVisitCaseId())
                || !snapshot.equals(claim.normalizedPayloadJson()) || claim.actionType() != pendingAction.getActionType()) {
            pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(),
                    recordSupport.write(Map.of("code", "PAYLOAD_VISIT_CASE_MISMATCH")));
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action payload is missing the target visit case");
        }
        MedicalRecordScope scope = scopeFromClaim(claim, payload);
        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, effectiveTraceId,
                effectiveIdempotencyKey, claim.pendingActionId());
        try {
            return executeSaveAndArchive(currentUser, claim, payload, scope, finalContent, executionContext);
        } catch (RuntimeException ex) {
            Map<String, Object> failure = Map.of("failureReason", ex.getClass().getSimpleName());
            if (pendingActionService.failExecution(claim.pendingActionId(), claim.attemptId(), recordSupport.write(failure))) {
                persistFailedRecord(confirmDraft(currentUser, claim, scope, payload, failure, executionContext,
                        "MEDICAL_RECORD_CONFIRM_FAILED", AiCallStatus.FAILED), ex);
            }
            throw ex instanceof BusinessException businessException ? businessException
                    : new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                            "AI medical record confirmation failed: " + sanitize(ex));
        }
    }

    private AiAgentResponse executeSaveAndArchive(CurrentUserInfo currentUser, ClaimedPendingAction claim,
            Map<String, Object> payload, MedicalRecordScope scope, Map<String, String> finalContent,
            ToolExecutionContext executionContext) {
        String clinicalRuleCode = firstNonBlank(text(payload.get("clinicalRuleCode")),
                DEFAULT_CLINICAL_RULE_CODE);
        String clinicalRuleVersion = blankToNull(text(payload.get("clinicalRuleVersion")));
        String derivedKey = "agent:" + claim.pendingActionId() + ":emr";

        AtomicReference<AiMedicalRecordClient.SaveAndArchiveResult> resultRef = new AtomicReference<>();
        var writeRequest = claim.actionType() == AiPendingActionType.ARCHIVE_EXISTING_RECORD
                ? new AiMedicalRecordClient.AiSaveAndArchiveRequest(scope.actor(), scope.visitCaseId(), null,
                        "ARCHIVE_EXISTING", optionalLong(payload.get("recordId")), optionalLong(payload.get("recordVersion")))
                : new AiMedicalRecordClient.AiSaveAndArchiveRequest(scope.actor(), scope.visitCaseId(),
                        objectMapper.convertValue(finalContent, AiMedicalRecordClient.MedicalRecordContent.class));
        ToolCallback writeTool = saveAndArchiveTool(writeRequest, derivedKey, resultRef);
        invokeToolRequired(List.of(writeTool), TOOL_SAVE_AND_ARCHIVE, Map.of(), executionContext);
        AiMedicalRecordClient.SaveAndArchiveResult saveResult = resultRef.get();
        boolean archived = STATUS_ARCHIVED.equalsIgnoreCase(text(saveResult.status()));

        if (!scope.visitCaseId().equals(saveResult.visitCaseId()) || saveResult.recordId() == null
                || isBlank(saveResult.recordNo()) || (archived && isBlank(saveResult.archiveNo()))
                || (!archived && !STATUS_SAVED_PENDING_ARCHIVE.equals(saveResult.status()))) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "归档结果不完整，请刷新核实");
        }
        PendingActionView next = null;
        if (!archived) {
            Map<String, Object> followUpPayload = fitPendingPayload(archiveFollowUpPayload(scope, saveResult,
                    clinicalRuleCode, clinicalRuleVersion, text(payload.get("promptVersion"))));
            IssuedPendingAction followUp = pendingActionService.createPendingAction(currentUser,
                    AiPendingActionType.ARCHIVE_EXISTING_RECORD, claim.pendingActionId(), scope.patientId(),
                    scope.visitCaseId(), scope.doctorStaffId(), followUpPayload);
            next = new PendingActionView(followUp.pendingActionId(), followUp.confirmationToken(),
                    AiPendingActionType.ARCHIVE_EXISTING_RECORD, followUp.expiresAt(), summarizeArchivePayload(followUpPayload));
        }
        Map<String, Object> result = archiveResult(claim, saveResult, finalContent, clinicalRuleCode,
                clinicalRuleVersion, scope, next == null ? null : next.pendingActionId());
        String reply = archived ? archiveReply(saveResult) : pendingArchiveReply(saveResult);
        // Persist the exact same reply/pending fields before the pending action and the audit record
        // are written, so ai_pending_action.result_json, ai_interaction_record.result_json and the
        // HTTP response stay field-for-field consistent.
        result.put("reply", reply);
        if (next != null) {
            result.put("pendingActionId", next.pendingActionId());
            result.put("pendingActionType", next.actionType().name());
            result.put("pendingActionExpiresAt", next.expiresAt().toString());
        }
        Map<String, Object> persistedResult = fitConfirmPersistedResult(result);
        boolean finalized = pendingActionService.completeExecution(claim.pendingActionId(), claim.attemptId(),
                recordSupport.write(persistedResult));
        if (!finalized) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pending action was finalized by another execution attempt");
        }
        String stage = archived ? STAGE_MEDICAL_RECORD_ARCHIVED : STAGE_MEDICAL_RECORD_SAVED_PENDING_ARCHIVE;
        AiInteractionRecord record = recordSupport.createRecord(confirmDraft(currentUser, claim, scope, payload,
                persistedResult, executionContext, stage, AiCallStatus.SUCCEEDED));
        return new AiAgentResponse(record.getId(), SCENARIO, stage, reply, result, next,
                executionContext.getTraces(), List.of(), AiCallMode.DIRECT_TOOL);
    }

    // -------------------------------------------------------------- tooling

    private List<ToolCallback> readOnlyTools(RecordToolState toolState, MedicalRecordScope scope,
            String effectiveTraceId, ClinicalRuleDefinition rule) {
        return List.of(
                toolFactory.functionalTool(TOOL_RESOLVE_CLINICAL_RULE,
                        "解析已注册的诊疗规则（ClinicalRuleService），返回规则版本、必填字段与流程步骤。",
                        RULE_INPUT_SCHEMA,
                        (arguments, context) -> {
                            toolState.ruleRead = true;
                            Map<String, Object> view = ruleView(rule);
                            putIfPresent(view, "promptFragment", rule.promptFragment());
                            return toolFactory.toJson(view);
                        }),
                toolFactory.functionalTool(TOOL_GET_VISIT_CLINICAL_BUNDLE,
                        "读取本次就诊的真实临床资料聚合：门诊病历、诊断、医嘱、患者过敏史/既往史与检查检验最终结果。",
                        AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                        (arguments, context) -> {
                            VisitClinicalBundleLoader.VisitClinicalContext clinical = clinicalBundleLoader.load(
                                    scope.visitCaseId(), scope.actor(), scope.patientId(),
                                    traceIdOf(context, effectiveTraceId));
                            if (clinical.bundle() == null || !scope.visitCaseId().equals(clinical.bundle().visitCaseId())
                                    || !scope.patientId().equals(clinical.bundle().patientId())
                                    || (clinical.patient() != null && !scope.patientId().equals(clinical.patient().patientId()))) {
                                throw new BusinessException(ErrorCode.STATE_CONFLICT, "临床资料与当前就诊不匹配");
                            }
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
                            toolState.prescriptions.set(safeList(prescriptions).stream()
                                    .filter(rx -> scope.visitCaseId().equals(rx.visitCaseId())
                                            && scope.patientId().equals(rx.patientId())).toList());
                            if (toolState.prescriptions.get().size() != safeList(prescriptions).size()) {
                                toolState.warnings.add("已排除归属不符的处方，请核对本次用药");
                            }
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

    private ToolCallback saveAndArchiveTool(AiMedicalRecordClient.AiSaveAndArchiveRequest request, String derivedKey,
            AtomicReference<AiMedicalRecordClient.SaveAndArchiveResult> resultRef) {
        return toolFactory.functionalTool(TOOL_SAVE_AND_ARCHIVE,
                "保存并归档本次就诊病历（真实 ai-save-and-archive），接受 SAVED_PENDING_ARCHIVE 状态续接。",
                AgentToolFactory.EMPTY_OBJECT_SCHEMA,
                (arguments, toolContext) -> {
                    AiMedicalRecordClient.SaveAndArchiveResult result = medicalRecordClient.saveAndArchive(
                            request, derivedKey, toolContext.getTraceId());
                    if (result == null) {
                        throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                                "ai-save-and-archive returned no result");
                    }
                    resultRef.set(result);
                    return toolFactory.toJson(result);
                });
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
            toolState.prescriptionsUnavailable = true;
            toolState.warnings.add("处方读取失败，请人工核对用药信息");
            toolState.prescriptions.set(List.of());
        }
    }

    private void ensureArchivePreview(List<ToolCallback> tools, RecordToolState toolState,
            ToolExecutionContext executionContext) {
        if (toolState.preview.get() != null) {
            return;
        }
        if (!invokeTool(tools, TOOL_PREVIEW_ARCHIVE_READINESS, Map.of(), executionContext)) {
            toolState.warnings.add("归档预检暂不可用，请刷新核实");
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
        if (visitCase == null || !visitCaseId.equals(visitCase.id())) {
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

    // ----------------------------------------------------- persistence budget

    private boolean isAlreadyArchived(MedicalRecordScope scope, String traceId) {
        try {
            AiMedicalRecordClient.ArchiveReadinessPreview preview =
                    medicalRecordClient.previewArchiveReadiness(scope.visitCaseId(), scope.actor(), traceId);
            return preview != null && STATUS_ARCHIVED.equalsIgnoreCase(preview.archiveStatus());
        } catch (RuntimeException ex) {
            // The preflight is best-effort: existing single-tests and downstream failures keep the
            // original rule-conflict confirmation instead of blocking the visit.
            log.warn("AI medical record archive preflight failed before rule review visitCaseId={} reason={}",
                    scope.visitCaseId(), sanitize(ex));
            return false;
        }
    }

    /**
     * The HTTP response keeps the complete structuredData; only the audit copy written to
     * {@code ai_interaction_record.result_json} is bounded to 60,000 UTF-8 bytes.
     */
    private Map<String, Object> fitAssistPersistedResult(Map<String, Object> structuredData) {
        if (recordJsonBytes(structuredData) <= MAX_PERSISTED_JSON_BYTES) {
            return new LinkedHashMap<>(structuredData);
        }
        Map<String, Object> copy = new LinkedHashMap<>(structuredData);
        if (copy.get("prescriptions") instanceof List<?> prescriptions && !prescriptions.isEmpty()) {
            List<Object> trimmed = new ArrayList<>(prescriptions.size());
            for (Object prescription : prescriptions) {
                if (prescription instanceof Map<?, ?> details) {
                    Map<String, Object> view = new LinkedHashMap<>();
                    details.forEach((key, value) -> view.put(String.valueOf(key), value));
                    view.put("items", List.of());
                    trimmed.add(view);
                } else {
                    trimmed.add(prescription);
                }
            }
            copy.put("prescriptions", trimmed);
            if (recordJsonBytes(copy) <= MAX_PERSISTED_JSON_BYTES) {
                return copy;
            }
        }
        for (int[] caps : new int[][] {{512, 50}, {128, 10}, {32, 3}}) {
            Map<String, Object> candidate = new LinkedHashMap<>();
            copy.forEach((key, value) -> candidate.put(key,
                    "medicalRecordContent".equals(key) ? value : shrink(value, caps[0], caps[1])));
            if (recordJsonBytes(candidate) <= MAX_PERSISTED_JSON_BYTES) {
                return candidate;
            }
        }
        for (int[] caps : new int[][] {{512, 50}, {128, 10}, {32, 3}, {0, 0}}) {
            Map<String, Object> candidate = shrinkMap(copy, caps[0], caps[1]);
            if (recordJsonBytes(candidate) <= MAX_PERSISTED_JSON_BYTES) {
                return candidate;
            }
        }
        return shrinkMap(copy, 0, 0);
    }

    /**
     * Only the persisted confirm copies ({@code ai_pending_action.result_json} and the audit
     * record) are bounded; the HTTP response still carries the complete review result. Verbose
     * content copies are trimmed first while every contract key is preserved.
     */
    private Map<String, Object> fitConfirmPersistedResult(Map<String, Object> result) {
        if (recordJsonBytes(result) <= MAX_PERSISTED_JSON_BYTES) {
            return new LinkedHashMap<>(result);
        }
        Map<String, Object> copy = new LinkedHashMap<>(result);
        if (copy.get("content") instanceof Map<?, ?> content) {
            for (int limitChars : new int[] {1000, 512, 256, 128, 64, 0}) {
                Map<String, Object> trimmedContent = new LinkedHashMap<>();
                content.forEach((key, value) -> trimmedContent.put(String.valueOf(key),
                        value instanceof String text ? truncateText(text, limitChars) : value));
                copy.put("content", trimmedContent);
                if (recordJsonBytes(copy) <= MAX_PERSISTED_JSON_BYTES) {
                    return copy;
                }
            }
        }
        for (int[] caps : new int[][] {{512, 50}, {128, 10}, {32, 3}, {0, 0}}) {
            Map<String, Object> candidate = shrinkMap(copy, caps[0], caps[1]);
            if (recordJsonBytes(candidate) <= MAX_PERSISTED_JSON_BYTES) {
                return candidate;
            }
        }
        return shrinkMap(copy, 0, 0);
    }

    /**
     * Ensures the payload handed to {@code AiPendingActionService.createPendingAction} serializes to
     * at most 60,000 UTF-8 bytes, so the service hashes exactly the JSON it persists.
     */
    private Map<String, Object> fitPendingPayload(Map<String, Object> payload) {
        if (normalizedJsonBytes(payload) <= MAX_PERSISTED_JSON_BYTES) {
            return payload;
        }
        Map<String, Object> copy = new LinkedHashMap<>(payload);
        if (copy.get("content") instanceof Map<?, ?> content) {
            for (int limitChars : new int[] {1000, 512, 256, 128, 64, 0}) {
                Map<String, Object> trimmedContent = new LinkedHashMap<>();
                content.forEach((key, value) -> trimmedContent.put(String.valueOf(key),
                        value instanceof String text ? truncateText(text, limitChars) : value));
                copy.put("content", trimmedContent);
                if (normalizedJsonBytes(copy) <= MAX_PERSISTED_JSON_BYTES) {
                    return copy;
                }
            }
        }
        for (int[] caps : new int[][] {{512, 50}, {128, 10}, {32, 3}, {0, 0}}) {
            Map<String, Object> candidate = shrinkMap(copy, caps[0], caps[1]);
            if (normalizedJsonBytes(candidate) <= MAX_PERSISTED_JSON_BYTES) {
                return candidate;
            }
        }
        return shrinkMap(copy, 0, 0);
    }

    private int recordJsonBytes(Object value) {
        return recordSupport.write(value).getBytes(StandardCharsets.UTF_8).length;
    }

    private int normalizedJsonBytes(Map<String, Object> payload) {
        try {
            return objectMapper.copy()
                    .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                    .writeValueAsString(payload)
                    .getBytes(StandardCharsets.UTF_8).length;
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "pending action payload serialization failed");
        }
    }

    private Map<String, Object> shrinkMap(Map<?, ?> map, int maxString, int maxList) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> result.put(String.valueOf(key), shrink(value, maxString, maxList)));
        return result;
    }

    private Object shrink(Object value, int maxString, int maxList) {
        if (value instanceof String text) {
            return truncateText(text, maxString);
        }
        if (value instanceof Map<?, ?> map) {
            return shrinkMap(map, maxString, maxList);
        }
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>(Math.min(list.size(), maxList));
            for (int index = 0; index < list.size() && index < maxList; index++) {
                result.add(shrink(list.get(index), maxString, maxList));
            }
            return result;
        }
        return value;
    }

    private String truncateText(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value;
        }
        int end = 0;
        while (end < value.length()) {
            int codePoint = value.codePointAt(end);
            int next = end + Character.charCount(codePoint);
            if (next > maxChars) {
                break;
            }
            end = next;
        }
        return value.substring(0, end);
    }

    // ------------------------------------------------------------- payloads

    private Map<String, Object> savePayload(MedicalRecordScope scope, MedicalRecordAssistRequest request,
            ClinicalRuleDefinition rule, Map<String, String> content) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("visitCaseId", scope.visitCaseId());
        payload.put("patientId", scope.patientId());
        payload.put("doctorStaffId", scope.doctorStaffId());
        payload.put("clinicalRuleCode", rule.ruleCode());
        putIfPresent(payload, "clinicalRuleVersion", rule.version());
        putIfPresent(payload, "doctorIntent", blankToNull(request.doctorIntent()));
        payload.put("content", content);
        putIfPresent(payload, "patientName", scope.patientName());
        putIfPresent(payload, "departmentName", scope.departmentName());
        return payload;
    }

    private Map<String, Object> archiveFollowUpPayload(MedicalRecordScope scope,
            AiMedicalRecordClient.SaveAndArchiveResult saveResult, String clinicalRuleCode,
            String clinicalRuleVersion, String promptVersion) {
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
        payload.put("recordVersion", saveResult.recordVersion());
        payload.put("promptVersion", promptVersion);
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
        putIfPresent(result, "recordVersion", saveResult.recordVersion());
        result.put("blocking", issueViews(saveResult.blocking()));
        result.put("warnings", issueViews(saveResult.warnings()));
        result.put("clinicalRuleCode", clinicalRuleCode);
        putIfPresent(result, "clinicalRuleVersion", clinicalRuleVersion);
        if (content != null) result.put("content", contentView(content));
        putIfPresent(result, "followUpPendingActionId", followUpPendingActionId);
        result.put("archiveRequiresFollowUp", followUpPendingActionId != null);
        return result;
    }

    // ----------------------------------------------------- content extraction

    // The shared NON_NULL mapper would otherwise drop empty fields from the eight-key wire contract.
    private Map<String, Object> contentView(Map<String, String> content) {
        Map<String, Object> view = new LinkedHashMap<>();
        content.forEach((key, value) -> view.put(key, value == null ? NullNode.instance : value));
        return view;
    }

    private Map<String, String> reviewedContent(AiPendingActionType type, Map<String, Object> payload,
            MedicalRecordConfirmRequest request) {
        List<String> clear = safeList(request.clearFields());
        if (type == AiPendingActionType.ARCHIVE_EXISTING_RECORD) {
            if (request.content() != null || !clear.isEmpty()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "续接归档不能修改正式病历");
            }
            if (optionalLong(payload.get("recordId")) == null || optionalLong(payload.get("recordVersion")) == null) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "缺少正式病历版本，请刷新并重新核对");
            }
            return null;
        }
        Map<?, ?> base = payload.get("content") instanceof Map<?, ?> fields ? fields : Map.of();
        Map<String, String> merged = new LinkedHashMap<>();
        Map<String, Object> edits = request.content() == null ? Map.of() : objectMapper.convertValue(request.content(), MAP_TYPE);
        for (String field : clear) {
            if (!CONTENT_FIELDS.contains(field) || edits.get(field) != null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "清除字段无效或同时指定了修改内容");
            }
        }
        for (String field : CONTENT_FIELDS) {
            String value = firstNonBlank(text(edits.get(field)), text(base.get(field)));
            merged.put(field, clear.contains(field) ? null : blankToNull(value));
        }
        if (isBlank(merged.get("chiefComplaint")) || isBlank(merged.get("diagnosis"))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "主诉和诊断为必填项，不能清除");
        }
        if (merged.get("chiefComplaint").length() > MAX_CHIEF_COMPLAINT_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "主诉超过 2000 字符，请精简后再确认");
        }
        if (merged.get("diagnosis").length() > MAX_DIAGNOSIS_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "诊断超过 512 字符，请精简后再确认");
        }
        for (String field : OPTIONAL_CONTENT_FIELDS) {
            String value = merged.get(field);
            if (value != null && value.length() > MAX_CONTENT_FIELD_LENGTH) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "字段 " + field + " 超过 1500 字符，请精简后再确认");
            }
        }
        return merged;
    }

    private List<String> missingFields(ClinicalRuleDefinition rule, Map<String, String> content) {
        return rule.requiredFields().stream()
                .filter(field -> content.get(field) == null)
                .toList();
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    // ------------------------------------------------------------- records

    private List<ToolCallTrace> readTraces(ToolExecutionContext context) {
        // Keep the clinical text and internal rule prompt out of the diagnostic panel.
        return context.getTraces().stream().map(trace -> new ToolCallTrace(trace.toolName(), "{}",
                trace.success() ? "读取完成" : "读取失败", trace.success(), trace.durationMs())).toList();
    }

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
        putIfPresent(metadata, "clinicalRuleVersion", rule.version());
        putIfPresent(metadata, "clinicalRuleName", rule.name());
        if (structuredData.get("missingFields") instanceof List<?> missing) {
            metadata.put("missingFieldCount", missing.size());
        }
        return new AiAgentRecordSupport.AiAgentRecordDraft(SCENARIO, "MEDICAL_RECORD",
                String.valueOf(scope.visitCaseId()), scope.patientId(), currentUser.getStaffId(),
                template.getTemplateVersion(), modelResult.mode(), modelResult.status(),
                assistInputSnapshot(request), structuredData, modelResult.warnings(), metadata,
                readTraces(executionContext), pendingActionId, rule.ruleCode(), rag.hit(),
                ragHitSummary(rag));
    }

    private AiAgentRecordSupport.AiAgentRecordDraft confirmDraft(CurrentUserInfo currentUser,
            ClaimedPendingAction claim, MedicalRecordScope scope, Map<String, Object> payload,
            Map<String, Object> result, ToolExecutionContext executionContext, String stage, AiCallStatus status) {
        String clinicalRuleCode = text(payload.get("clinicalRuleCode"));
        String clinicalRuleVersion = text(payload.get("clinicalRuleVersion"));
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("agentStage", stage);
        metadata.put("actionType", claim.actionType().name());
        metadata.put("actorAccountId", claim.actorAccountId());
        metadata.put("doctorStaffId", scope.doctorStaffId());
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
                text(payload.get("promptVersion")), AiCallMode.DIRECT_TOOL, status, input, result, List.of(),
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
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("ruleCode", rule.ruleCode());
        putIfPresent(view, "version", rule.version());
        putIfPresent(view, "name", rule.name());
        view.put("requiredFields", rule.requiredFields());
        view.put("workflowSteps", rule.workflowSteps());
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
                putIfPresent(item, "usageMethod", line.usageMethod());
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
        putIfPresent(view, "recordVersion", preview.recordVersion());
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

    private String assistReply(ClinicalRuleDefinition rule, Map<String, String> content) {
        long filled = content.values().stream().filter(value -> value != null).count();
        return "已按「" + rule.name() + "」生成病历草案，共填写 " + filled + "/" + CONTENT_FIELDS.size()
                + " 个字段，请核对内容和归档条件后再确认。";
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

    private String ragHitSummary(RagQueryResponse rag) {
        return rag.hit()
                ? "RAG_HIT: " + rag.hits().size() + " knowledge chunks matched active vector index"
                : "RAG_MISSED: active vector index returned no knowledge chunks";
    }

    // -------------------------------------------------------------- payload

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
        input.put("contentFields", CONTENT_FIELDS);
        input.put("clinicalRuleCode", clinicalRuleCode);
        putIfPresent(input, "doctorIntent", request.doctorIntent());
        // No patientId, patient name or doctor id is ever placed in the model input.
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

        private boolean ruleRead;
        private boolean prescriptionsUnavailable;
        private final AtomicReference<VisitClinicalBundleLoader.VisitClinicalContext> clinicalContext =
                new AtomicReference<>();
        private final AtomicReference<List<AiPrescriptionClient.PrescriptionView>> prescriptions =
                new AtomicReference<>();
        private final AtomicReference<AiMedicalRecordClient.ArchiveReadinessPreview> preview =
                new AtomicReference<>();
        private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
    }
}
