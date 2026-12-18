package com.neusoft.cloudclinic.patient.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.patient.domain.AiCallStatus;
import com.neusoft.cloudclinic.patient.domain.BindingTargetType;
import com.neusoft.cloudclinic.patient.domain.MessageRole;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PreConsultationBinding;
import com.neusoft.cloudclinic.patient.domain.PreConsultationMessage;
import com.neusoft.cloudclinic.patient.domain.PreConsultationSession;
import com.neusoft.cloudclinic.patient.domain.PreConsultationStatus;
import com.neusoft.cloudclinic.patient.domain.TriageResult;
import com.neusoft.cloudclinic.patient.domain.TriageUrgency;
import com.neusoft.cloudclinic.patient.dto.AppendPreConsultationMessageRequest;
import com.neusoft.cloudclinic.patient.dto.AiAgentTurnRequest;
import com.neusoft.cloudclinic.patient.dto.AiAgentTurnResponse;
import com.neusoft.cloudclinic.patient.dto.BindPreConsultationRequest;
import com.neusoft.cloudclinic.patient.dto.CreatePreConsultationSessionRequest;
import com.neusoft.cloudclinic.patient.dto.InternalDoctorInitialSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.PreConsultationMessageResponse;
import com.neusoft.cloudclinic.patient.dto.PreConsultationSessionResponse;
import com.neusoft.cloudclinic.patient.dto.RecommendedDoctorSnapshot;
import com.neusoft.cloudclinic.patient.dto.TriageConsultRequest;
import com.neusoft.cloudclinic.patient.dto.TriageResultResponse;
import com.neusoft.cloudclinic.patient.dto.ValidatePreConsultationBindableResponse;
import com.neusoft.cloudclinic.patient.infrastructure.ai.PreConsultationAiClient;
import com.neusoft.cloudclinic.patient.infrastructure.catalog.CatalogClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationBindingRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationMessageRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import com.neusoft.cloudclinic.patient.repository.TriageResultRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class PreConsultationApplicationService {

    private final PatientProfileRepository patientProfileRepository;
    private final PreConsultationSessionRepository sessionRepository;
    private final PreConsultationMessageRepository messageRepository;
    private final TriageResultRepository triageResultRepository;
    private final PreConsultationBindingRepository bindingRepository;
    private final CatalogClient catalogClient;
    private final PreConsultationAiClient aiClient;
    private final ObjectMapper objectMapper;
    private final PatientOutboxEventPublisher outboxEventPublisher;
    private final IdempotencyService idempotencyService;

    public PreConsultationApplicationService(PatientProfileRepository patientProfileRepository,
            PreConsultationSessionRepository sessionRepository,
            PreConsultationMessageRepository messageRepository,
            TriageResultRepository triageResultRepository,
            PreConsultationBindingRepository bindingRepository,
            CatalogClient catalogClient,
            PreConsultationAiClient aiClient,
            ObjectMapper objectMapper,
            PatientOutboxEventPublisher outboxEventPublisher) {
        this(patientProfileRepository, sessionRepository, messageRepository, triageResultRepository,
                bindingRepository, catalogClient, aiClient, objectMapper, outboxEventPublisher, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PreConsultationApplicationService(PatientProfileRepository patientProfileRepository,
            PreConsultationSessionRepository sessionRepository,
            PreConsultationMessageRepository messageRepository,
            TriageResultRepository triageResultRepository,
            PreConsultationBindingRepository bindingRepository,
            CatalogClient catalogClient,
            PreConsultationAiClient aiClient,
            ObjectMapper objectMapper,
            PatientOutboxEventPublisher outboxEventPublisher,
            IdempotencyService idempotencyService) {
        this.patientProfileRepository = patientProfileRepository;
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.triageResultRepository = triageResultRepository;
        this.bindingRepository = bindingRepository;
        this.catalogClient = catalogClient;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
        this.outboxEventPublisher = outboxEventPublisher;
        this.idempotencyService = idempotencyService;
    }

    @Transactional
    public PreConsultationSessionResponse createSession(CurrentUserInfo currentUser,
            CreatePreConsultationSessionRequest request) {
        PatientProfile profile = requirePatient(currentUser);
        PreConsultationSession session = new PreConsultationSession();
        session.setPatientId(profile.getId());
        session.setSessionNo("PCS" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        session.setStatus(PreConsultationStatus.CREATED);
        session.setChiefComplaint(request.chiefComplaint());
        session.setSymptomDescription(request.symptomDescription());
        session.setMedicalHistory(request.medicalHistory());
        session.setVisitPurpose(request.visitPurpose());
        session.setAiCallStatus(AiCallStatus.NOT_CALLED);
        session.setPromptVersion("patient-preconsultation-v1");
        sessionRepository.save(session);
        saveMessage(session.getId(), MessageRole.PATIENT, request.chiefComplaint(), 1, session.getPromptVersion(),
                null, null);
        session.setStatus(PreConsultationStatus.COLLECTING);
        publishPreConsultationCreated(session);
        return toResponse(session, null, null);
    }

    @Transactional
    public PreConsultationSessionResponse appendMessage(CurrentUserInfo currentUser, Long sessionId,
            AppendPreConsultationMessageRequest request) {
        PatientProfile profile = requirePatient(currentUser);
        PreConsultationSession session = requireOwnedSession(profile.getId(), sessionId);
        if (session.getStatus() == PreConsultationStatus.CLOSED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        int turnNo = messageRepository.countBySessionId(session.getId()) + 1;
        saveMessage(session.getId(), MessageRole.PATIENT, request.content(), turnNo, session.getPromptVersion(), null,
                null);
        session.setStatus(PreConsultationStatus.AI_CHAT_RUNNING);
        var aiResponse = aiClient.askFollowUp(new PreConsultationAiClient.AiFollowUpRequest(session.getId(),
                profile.getId(), session.getPromptVersion(), loadMessages(session.getId())));
        saveMessage(session.getId(), MessageRole.AI, aiResponse.answer(), turnNo + 1, aiResponse.promptVersion(),
                aiResponse.aiRecordId(), aiResponse.ragHitSummary());
        session.setConversationSummary(aiResponse.conversationSummary());
        session.setAiRecordId(aiResponse.aiRecordId());
        session.setRagHitSummary(aiResponse.ragHitSummary());
        session.setAiCallStatus(aiResponse.aiCallStatus());
        session.setAiFailureReason(aiResponse.degradedReason());
        session.setStatus(aiResponse.aiCallStatus() == AiCallStatus.DEGRADED
                ? PreConsultationStatus.DEGRADED_COMPLETED : PreConsultationStatus.TRIAGE_READY);
        return toResponse(session, null, null);
    }

    @Transactional(readOnly = true)
    public PreConsultationSessionResponse getSession(CurrentUserInfo currentUser, Long sessionId) {
        PatientProfile profile = requirePatient(currentUser);
        PreConsultationSession session = requireOwnedSession(profile.getId(), sessionId);
        return toResponse(session, triageResultRepository.findFirstBySessionIdOrderByCreatedAtDesc(sessionId).orElse(null),
                messageRepository.findBySessionIdOrderByTurnNoAsc(sessionId));
    }

    @Transactional
    public TriageResultResponse triage(CurrentUserInfo currentUser, Long sessionId) {
        PatientProfile profile = requirePatient(currentUser);
        PreConsultationSession session = requireOwnedSession(profile.getId(), sessionId);
        session.setStatus(PreConsultationStatus.TRIAGE_RUNNING);
        ensureInitialPatientMessage(session);
        List<PreConsultationMessageResponse> messages = loadMessages(session.getId());
        var aiResponse = triageWithDegradedFallback(new PreConsultationAiClient.AiTriageRequest(session.getId(), profile.getId(),
                session.getChiefComplaint(), session.getSymptomDescription(), session.getMedicalHistory(),
                session.getVisitPurpose(), messages, catalogClient.listDepartments(null),
                catalogClient.listDoctors(null, null)));
        TriageResult result = new TriageResult();
        result.setSessionId(session.getId());
        result.setPatientId(profile.getId());
        result.setDepartmentId(aiResponse.departmentId());
        result.setDepartmentName(aiResponse.departmentName());
        result.setDoctorSnapshotsJson(writeDoctorSnapshots(aiResponse.recommendedDoctors()));
        result.setRecommendationReason(aiResponse.reason());
        result.setUrgency(aiResponse.urgency());
        result.setSuggestedVisitType(aiResponse.suggestedVisitType());
        result.setSummary(aiResponse.summary());
        result.setAiRecordId(aiResponse.aiRecordId());
        result.setAiCallStatus(aiResponse.aiCallStatus());
        result.setPromptVersion(aiResponse.promptVersion());
        result.setRagHitSummary(aiResponse.ragHitSummary());
        result.setDegradedReason(aiResponse.degradedReason());
        triageResultRepository.save(result);
        session.setRecommendedDepartmentId(aiResponse.departmentId());
        session.setRecommendedDepartmentName(aiResponse.departmentName());
        session.setRecommendedDoctorName(aiResponse.recommendedDoctors().isEmpty() ? null : aiResponse.recommendedDoctors().get(0).doctorName());
        session.setRecommendedDoctorProfileId(aiResponse.recommendedDoctors().isEmpty() ? null : aiResponse.recommendedDoctors().get(0).doctorProfileId());
        session.setRecommendedDoctorStaffId(aiResponse.recommendedDoctors().isEmpty() ? null : aiResponse.recommendedDoctors().get(0).staffId());
        session.setRecommendedDoctorTitle(aiResponse.recommendedDoctors().isEmpty() ? null : aiResponse.recommendedDoctors().get(0).title());
        session.setUrgency(aiResponse.urgency());
        session.setConversationSummary(aiResponse.summary());
        session.setAiRecordId(aiResponse.aiRecordId());
        session.setRagHitSummary(aiResponse.ragHitSummary());
        session.setAiCallStatus(aiResponse.aiCallStatus());
        session.setStatus(aiResponse.aiCallStatus() == AiCallStatus.DEGRADED
                ? PreConsultationStatus.DEGRADED_COMPLETED : PreConsultationStatus.TRIAGE_COMPLETED);
        saveTriageAiMessage(session, aiResponse);
        publishTriageCompleted(session, result);
        return toTriageResponse(result, aiResponse.recommendedDoctors());
    }

    @Transactional
    public TriageResultResponse compatConsult(CurrentUserInfo currentUser, TriageConsultRequest request) {
        Long patientId = currentUser == null ? null : currentUser.getPatientId();
        if (request.sessionId() == null) {
            PreConsultationSession created = createTempSession(patientId, request);
            return patientId == null ? triageAnonymous(created) : triage(currentUser, created.getId());
        }
        if (patientId == null) {
            // 匿名调用禁止按 sessionId 续聊/回读任何历史会话（含匿名会话），防止枚举窃取与覆写。
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        PreConsultationSession session = sessionRepository.findById(request.sessionId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (session.getPatientId() == null || !session.getPatientId().equals(patientId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return triage(currentUser, session.getId());
    }

    private TriageResultResponse triageAnonymous(PreConsultationSession session) {
        session.setStatus(PreConsultationStatus.TRIAGE_RUNNING);
        ensureInitialPatientMessage(session);
        var aiResponse = triageWithDegradedFallback(new PreConsultationAiClient.AiTriageRequest(session.getId(), null,
                session.getChiefComplaint(), session.getSymptomDescription(), session.getMedicalHistory(),
                session.getVisitPurpose(), loadMessages(session.getId()), catalogClient.listDepartments(null),
                catalogClient.listDoctors(null, null)));
        TriageResult result = new TriageResult();
        result.setSessionId(session.getId());
        result.setDepartmentId(aiResponse.departmentId());
        result.setDepartmentName(aiResponse.departmentName());
        result.setDoctorSnapshotsJson(writeDoctorSnapshots(aiResponse.recommendedDoctors()));
        result.setRecommendationReason(aiResponse.reason());
        result.setUrgency(aiResponse.urgency());
        result.setSuggestedVisitType(aiResponse.suggestedVisitType());
        result.setSummary(aiResponse.summary());
        result.setAiRecordId(aiResponse.aiRecordId());
        result.setAiCallStatus(aiResponse.aiCallStatus());
        result.setPromptVersion(aiResponse.promptVersion());
        result.setRagHitSummary(aiResponse.ragHitSummary());
        result.setDegradedReason(aiResponse.degradedReason());
        triageResultRepository.save(result);
        session.setStatus(PreConsultationStatus.DEGRADED_COMPLETED);
        session.setConversationSummary(aiResponse.summary());
        session.setAiRecordId(aiResponse.aiRecordId());
        session.setRagHitSummary(aiResponse.ragHitSummary());
        session.setAiCallStatus(aiResponse.aiCallStatus());
        saveTriageAiMessage(session, aiResponse);
        publishTriageCompleted(session, result);
        return toTriageResponse(result, aiResponse.recommendedDoctors());
    }

    private PreConsultationAiClient.AiTriageResponse triageWithDegradedFallback(
            PreConsultationAiClient.AiTriageRequest request) {
        try {
            return aiClient.triage(request);
        } catch (RuntimeException ex) {
            return degradedTriage(request, ex);
        }
    }

    private PreConsultationAiClient.AiTriageResponse degradedTriage(
            PreConsultationAiClient.AiTriageRequest request, RuntimeException ex) {
        List<CatalogClient.CatalogDepartmentSnapshot> departments = request.departments() == null
                ? List.of() : request.departments();
        List<CatalogClient.CatalogDoctorSnapshot> catalogDoctors = request.doctors() == null
                ? List.of() : request.doctors();
        CatalogClient.CatalogDepartmentSnapshot department = bestFallbackDepartment(request, departments);
        List<RecommendedDoctorSnapshot> doctors = catalogDoctors.stream()
                .filter(doctor -> doctor.departmentId() == null || doctor.departmentId().equals(department.departmentId())
                        || department.name().equals(doctor.departmentName()))
                .sorted(Comparator.comparing(doctor -> Boolean.FALSE.equals(doctor.canRegister())))
                .limit(3)
                .map(doctor -> new RecommendedDoctorSnapshot(doctor.doctorProfileId(), doctor.staffId(),
                        doctor.doctorName(), doctor.title(), doctor.specialty(),
                        doctor.registrationFee() == null ? BigDecimal.ZERO : doctor.registrationFee(),
                        doctor.canRegister()))
                .toList();
        String degradedReason = "AI_TRIAGE_DOWNSTREAM_UNAVAILABLE:" + ex.getClass().getSimpleName();
        String summary = department.name() + " 优先评估，AI 分诊暂时不可用，请医生复核。";
        return new PreConsultationAiClient.AiTriageResponse(department.departmentId(), department.name(), doctors,
                "AI 分诊服务暂时不可用，系统根据当前科室和可挂号医生生成保守建议。",
                TriageUrgency.MEDIUM, "普通门诊", summary, null, "RAG_UNAVAILABLE",
                "patient-preconsultation-degraded-v1", AiCallStatus.DEGRADED, degradedReason);
    }

    private CatalogClient.CatalogDepartmentSnapshot bestFallbackDepartment(
            PreConsultationAiClient.AiTriageRequest request,
            List<CatalogClient.CatalogDepartmentSnapshot> departments) {
        if (departments.isEmpty()) {
            return new CatalogClient.CatalogDepartmentSnapshot(1L, "全科门诊", "全科门诊", "");
        }
        String symptomText = String.join(" ",
                textOrEmpty(request.chiefComplaint()),
                textOrEmpty(request.symptomDescription()),
                textOrEmpty(request.medicalHistory()),
                textOrEmpty(request.visitPurpose()));
        String normalized = symptomText.toLowerCase(java.util.Locale.ROOT);
        return departments.stream()
                .max(Comparator.comparingInt(department -> triageKeywordScore(department, normalized)))
                .orElse(departments.get(0));
    }

    private int triageKeywordScore(CatalogClient.CatalogDepartmentSnapshot department, String normalizedSymptomText) {
        int score = 0;
        String keywords = textOrEmpty(department.triageKeywords());
        for (String keyword : keywords.split("[,，、;；\\s]+")) {
            String normalizedKeyword = keyword.trim().toLowerCase(java.util.Locale.ROOT);
            if (!normalizedKeyword.isBlank() && normalizedSymptomText.contains(normalizedKeyword)) {
                score += 10;
            }
        }
        String name = textOrEmpty(department.name());
        if (normalizedSymptomText.contains("咳") || normalizedSymptomText.contains("痰")
                || normalizedSymptomText.contains("气短") || normalizedSymptomText.contains("胸闷")
                || normalizedSymptomText.contains("喘")) {
            if (name.contains("呼吸")) {
                score += 30;
            } else if ("内科".equals(name)) {
                score += 3;
            }
        }
        if (normalizedSymptomText.contains("胸痛") || normalizedSymptomText.contains("心悸")
                || normalizedSymptomText.contains("高血压")) {
            if (name.contains("心血管")) {
                score += 30;
            }
        }
        if (normalizedSymptomText.contains("腹痛") || normalizedSymptomText.contains("腹泻")
                || normalizedSymptomText.contains("反酸") || normalizedSymptomText.contains("呕吐")) {
            if (name.contains("消化")) {
                score += 30;
            }
        }
        if (normalizedSymptomText.contains("儿童") || normalizedSymptomText.contains("小儿")) {
            if (name.contains("儿科")) {
                score += 30;
            }
        }
        return score;
    }

    private String textOrEmpty(String value) {
        return value == null ? "" : value;
    }

    @Transactional
    public PreConsultationSessionResponse bindRegistration(BindPreConsultationRequest request, String callerService) {
        if (request.registrationId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "registrationId不能为空");
        }
        PreConsultationSession session = sessionRepository.findById(request.sessionId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireSessionOwnership(session, request.patientId());
        if (session.getStatus() == PreConsultationStatus.CLOSED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "问诊会话已关闭，无法绑定挂号");
        }
        if (session.getRegistrationId() != null) {
            if (session.getRegistrationId().equals(request.registrationId())) {
                return toResponse(session, null, null);
            }
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "问诊会话已绑定其他挂号");
        }
        PreConsultationBinding binding = new PreConsultationBinding();
        binding.setSessionId(session.getId());
        binding.setPatientId(session.getPatientId());
        binding.setRegistrationId(request.registrationId());
        binding.setTargetType(BindingTargetType.REGISTRATION);
        binding.setBoundAt(LocalDateTime.now());
        binding.setBoundByService(callerService);
        bindingRepository.save(binding);
        session.setRegistrationId(request.registrationId());
        session.setBoundRegistrationAt(LocalDateTime.now());
        session.setStatus(PreConsultationStatus.BOUND_REGISTRATION);
        publishPreConsultationBound(session, BindingTargetType.REGISTRATION, request.registrationId());
        return toResponse(session, null, null);
    }

    @Transactional
    public PreConsultationSessionResponse bindVisit(BindPreConsultationRequest request, String callerService) {
        if (request.visitCaseId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId不能为空");
        }
        PreConsultationSession session = sessionRepository.findById(request.sessionId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireSessionOwnership(session, request.patientId());
        if (session.getVisitCaseId() != null) {
            if (session.getVisitCaseId().equals(request.visitCaseId())) {
                return toResponse(session, null, null);
            }
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "问诊会话已绑定其他就诊");
        }
        session.setVisitCaseId(request.visitCaseId());
        session.setBoundVisitAt(LocalDateTime.now());
        session.setStatus(PreConsultationStatus.BOUND_VISIT);
        PreConsultationBinding binding = new PreConsultationBinding();
        binding.setSessionId(session.getId());
        binding.setPatientId(session.getPatientId());
        binding.setVisitCaseId(request.visitCaseId());
        binding.setTargetType(BindingTargetType.VISIT);
        binding.setBoundAt(LocalDateTime.now());
        binding.setBoundByService(callerService);
        bindingRepository.save(binding);
        publishPreConsultationBound(session, BindingTargetType.VISIT, request.visitCaseId());
        return toResponse(session, null, null);
    }

    @Transactional(readOnly = true)
    public InternalDoctorInitialSummaryResponse getDoctorInitialSummaryByRegistration(Long registrationId) {
        PreConsultationSession session = sessionRepository.findByRegistrationId(registrationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return toInternalSummary(session);
    }

    @Transactional(readOnly = true)
    public InternalDoctorInitialSummaryResponse getDoctorInitialSummaryByVisitCase(Long visitCaseId) {
        return getDoctorInitialSummaryByVisitCase(visitCaseId, null);
    }

    @Transactional(readOnly = true)
    public InternalDoctorInitialSummaryResponse getDoctorInitialSummaryByVisitCase(Long visitCaseId,
            InternalActorEnvelope actor) {
        PreConsultationSession session = sessionRepository.findByVisitCaseId(visitCaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (actor != null) {
            requireSummaryAccess(session, actor);
        }
        return toInternalSummary(session);
    }

    @Transactional(readOnly = true)
    public ValidatePreConsultationBindableResponse validateBindable(Long sessionId, Long patientId) {
        if (sessionId == null || patientId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "sessionId 与 patientId 不能为空");
        }
        PreConsultationSession session = sessionRepository.findById(sessionId).orElse(null);
        if (session == null) {
            return ValidatePreConsultationBindableResponse.notBindable(sessionId, patientId,
                    "SESSION_NOT_FOUND", null, null);
        }
        if (session.getPatientId() == null || !session.getPatientId().equals(patientId)) {
            return ValidatePreConsultationBindableResponse.notBindable(sessionId, patientId,
                    "PATIENT_MISMATCH", session.getRegistrationId(), session.getStatus());
        }
        if (session.getRegistrationId() != null) {
            return ValidatePreConsultationBindableResponse.notBindable(sessionId, patientId,
                    "ALREADY_BOUND", session.getRegistrationId(), session.getStatus());
        }
        if (session.getStatus() == PreConsultationStatus.CLOSED) {
            return ValidatePreConsultationBindableResponse.notBindable(sessionId, patientId,
                    "SESSION_CLOSED", session.getRegistrationId(), session.getStatus());
        }
        return ValidatePreConsultationBindableResponse.bindable(sessionId, patientId, session.getStatus());
    }

    /**
     * Pure-persistence AI agent turn recorder. This method must never call
     * {@link PreConsultationAiClient} (or the catalog client) and never reuses
     * {@link #appendMessage(CurrentUserInfo, Long, AppendPreConsultationMessageRequest)}.
     */
    @Transactional
    public AiAgentTurnResponse recordAiAgentTurn(InternalActorEnvelope actor, AiAgentTurnRequest request,
            String idempotencyKey) {
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "请求体不能为空");
        }
        Long patientId = resolveAgentTurnPatientId(actor);
        if (idempotencyService == null) {
            return recordAiAgentTurnInternal(actor, request, patientId);
        }
        String businessKey = "patient:" + patientId + ":session:"
                + (request.sessionId() == null ? "new" : request.sessionId());
        return idempotencyService.execute(idempotencyKey, "PATIENT_PRECONSULTATION_AI_TURN", businessKey,
                request, AiAgentTurnResponse.class,
                () -> recordAiAgentTurnInternal(actor, request, patientId));
    }

    @Transactional
    public AiAgentTurnResponse recordAiAgentTurn(InternalActorEnvelope actor, AiAgentTurnRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "请求体不能为空");
        }
        Long patientId = resolveAgentTurnPatientId(actor);
        return recordAiAgentTurnInternal(actor, request, patientId);
    }

    private Long resolveAgentTurnPatientId(InternalActorEnvelope actor) {
        if (actor == null || actor.role() == null || actor.role().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少内部操作人身份信封");
        }
        String role = actor.role().trim().toUpperCase(Locale.ROOT);
        if ("PATIENT".equals(role)) {
            if (actor.patientId() == null || actor.targetPatientId() == null
                    || !actor.patientId().equals(actor.targetPatientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "患者只能为本人记录预问诊 AI 对话");
            }
            return actor.patientId();
        }
        if ("ADMIN".equals(role)) {
            if (actor.targetPatientId() == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "管理员必须指定已核验的目标患者");
            }
            return actor.targetPatientId();
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "仅患者或管理员可记录预问诊 AI 对话");
    }

    private AiAgentTurnResponse recordAiAgentTurnInternal(InternalActorEnvelope actor, AiAgentTurnRequest request,
            Long patientId) {
        PatientProfile profile = patientProfileRepository.findById(patientId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        String userMessage = trimToNull(request.userMessage());
        String assistantMessage = trimToNull(request.assistantMessage());
        String summary = firstNonBlank(request.conversationSummary(), request.triageSummary());
        if (userMessage == null && assistantMessage == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "userMessage 或 assistantMessage 至少提供一条");
        }
        PreConsultationSession session;
        if (request.sessionId() == null) {
            session = new PreConsultationSession();
            session.setPatientId(profile.getId());
            session.setSessionNo("PCS" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
            session.setStatus(PreConsultationStatus.COLLECTING);
            session.setChiefComplaint(firstNonBlank(request.chiefComplaint(), truncate(userMessage, 255)));
            session.setSymptomDescription(request.symptomDescription());
            session.setMedicalHistory(request.medicalHistory());
            session.setVisitPurpose(request.visitPurpose());
            session.setPromptVersion(firstNonBlank(request.promptVersion(), "patient-preconsultation-v1"));
            session.setAiCallStatus(AiCallStatus.NOT_CALLED);
            if (summary != null) {
                session.setConversationSummary(summary);
            }
            sessionRepository.save(session);
        } else {
            session = sessionRepository.findById(request.sessionId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
            if (session.getPatientId() == null || !session.getPatientId().equals(patientId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "预问诊会话不属于目标患者");
            }
            if (session.getStatus() == PreConsultationStatus.CLOSED) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "问诊会话已关闭，无法追加 AI 对话");
            }
            if (trimToNull(request.chiefComplaint()) != null) {
                session.setChiefComplaint(request.chiefComplaint().trim());
            }
            if (trimToNull(request.symptomDescription()) != null) {
                session.setSymptomDescription(request.symptomDescription());
            }
            if (trimToNull(request.medicalHistory()) != null) {
                session.setMedicalHistory(request.medicalHistory());
            }
            if (trimToNull(request.visitPurpose()) != null) {
                session.setVisitPurpose(request.visitPurpose().trim());
            }
            if (trimToNull(request.promptVersion()) != null) {
                session.setPromptVersion(request.promptVersion().trim());
            }
            if (summary != null) {
                session.setConversationSummary(summary);
            }
        }
        if (trimToNull(request.aiRecordId()) != null) {
            session.setAiRecordId(request.aiRecordId().trim());
        }
        if (trimToNull(request.ragHitSummary()) != null) {
            session.setRagHitSummary(request.ragHitSummary());
        }
        int turnNo = messageRepository.countBySessionId(session.getId()) + 1;
        if (userMessage != null) {
            saveMessage(session.getId(), MessageRole.PATIENT, userMessage, turnNo++, session.getPromptVersion(),
                    null, null);
        }
        if (assistantMessage != null) {
            saveMessage(session.getId(), MessageRole.AI, assistantMessage, turnNo, session.getPromptVersion(),
                    trimToNull(request.aiRecordId()), trimToNull(request.ragHitSummary()));
            if (session.getStatus() == PreConsultationStatus.CREATED
                    || session.getStatus() == PreConsultationStatus.COLLECTING
                    || session.getStatus() == PreConsultationStatus.AI_CHAT_RUNNING) {
                session.setStatus(PreConsultationStatus.TRIAGE_READY);
            }
        }
        sessionRepository.save(session);
        return new AiAgentTurnResponse(session.getId(), session.getSessionNo(), session.getPatientId(),
                session.getStatus(), session.getConversationSummary(), loadMessages(session.getId()));
    }

    private void requireSummaryAccess(PreConsultationSession session, InternalActorEnvelope actor) {
        String role = actor.role() == null ? null : actor.role().trim().toUpperCase(Locale.ROOT);
        if ("PATIENT".equals(role)) {
            if (actor.patientId() == null || session.getPatientId() == null
                    || !actor.patientId().equals(session.getPatientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "患者只能读取本人预问诊摘要");
            }
            return;
        }
        if ("DOCTOR".equals(role) || "ADMIN".equals(role)) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色无权读取预问诊内部摘要");
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String firstNonBlank(String first, String second) {
        String trimmedFirst = trimToNull(first);
        return trimmedFirst != null ? trimmedFirst : trimToNull(second);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private void requireSessionOwnership(PreConsultationSession session, Long expectedPatientId) {
        if (session.getPatientId() == null) {
            return;
        }
        if (expectedPatientId == null || !session.getPatientId().equals(expectedPatientId)) {
            // The caller (registration/medical-record) passes the patient it is binding for. Without
            // this check a patient could attach someone else's pre-consultation to their own visit.
            throw new BusinessException(ErrorCode.FORBIDDEN, "pre-consultation session belongs to another patient");
        }
    }

    private PatientProfile requirePatient(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getPatientId() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return patientProfileRepository.findById(currentUser.getPatientId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private PreConsultationSession requireOwnedSession(Long patientId, Long sessionId) {
        PreConsultationSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (patientId == null || session.getPatientId() == null || !session.getPatientId().equals(patientId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return session;
    }

    private void saveMessage(Long sessionId, MessageRole role, String content, Integer turnNo, String promptVersion,
            String aiRecordId, String ragHitSummary) {
        PreConsultationMessage message = new PreConsultationMessage();
        message.setSessionId(sessionId);
        message.setRole(role);
        message.setContent(content);
        message.setTurnNo(turnNo);
        message.setPromptVersion(promptVersion);
        message.setAiRecordId(aiRecordId);
        message.setRagHitSummary(ragHitSummary);
        messageRepository.save(message);
    }

    private void ensureInitialPatientMessage(PreConsultationSession session) {
        if (messageRepository.countBySessionId(session.getId()) > 0) {
            return;
        }
        saveMessage(session.getId(), MessageRole.PATIENT, preConsultationInputSummary(session), 1,
                session.getPromptVersion(), null, null);
    }

    private void saveTriageAiMessage(PreConsultationSession session,
            PreConsultationAiClient.AiTriageResponse aiResponse) {
        String content = String.join("\n",
                "推荐科室：" + textOrDefault(aiResponse.departmentName(), "待医生确认"),
                "推荐理由：" + textOrDefault(aiResponse.reason(), "AI 已生成分诊建议，请医生复核。"),
                "摘要：" + textOrDefault(aiResponse.summary(), "AI 分诊摘要暂缺。"),
                "建议就诊方式：" + textOrDefault(aiResponse.suggestedVisitType(), "普通门诊"));
        int turnNo = messageRepository.countBySessionId(session.getId()) + 1;
        saveMessage(session.getId(), MessageRole.AI, content, turnNo, aiResponse.promptVersion(),
                aiResponse.aiRecordId(), aiResponse.ragHitSummary());
    }

    private String preConsultationInputSummary(PreConsultationSession session) {
        return String.join("\n",
                "主诉：" + textOrDefault(session.getChiefComplaint(), "未填写"),
                "症状描述：" + textOrDefault(session.getSymptomDescription(), "未填写"),
                "既往史：" + textOrDefault(session.getMedicalHistory(), "未填写"),
                "就诊诉求：" + textOrDefault(session.getVisitPurpose(), "未填写"));
    }

    private String textOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private List<PreConsultationMessageResponse> loadMessages(Long sessionId) {
        return messageRepository.findBySessionIdOrderByTurnNoAsc(sessionId).stream()
                .map(message -> new PreConsultationMessageResponse(message.getId(), message.getRole(),
                        message.getContent(), message.getTurnNo(), message.getPromptVersion(),
                        message.getAiRecordId(), message.getRagHitSummary()))
                .toList();
    }

    private PreConsultationSession createTempSession(Long patientId, TriageConsultRequest request) {
        PreConsultationSession session = new PreConsultationSession();
        session.setPatientId(patientId);
        session.setSessionNo("PCS" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        session.setStatus(PreConsultationStatus.CREATED);
        session.setChiefComplaint(request.chiefComplaint());
        session.setSymptomDescription(request.symptomDescription());
        session.setMedicalHistory(request.medicalHistory());
        session.setVisitPurpose(request.visitPurpose());
        session.setAiCallStatus(AiCallStatus.NOT_CALLED);
        session.setPromptVersion("patient-preconsultation-v1");
        PreConsultationSession saved = sessionRepository.save(session);
        publishPreConsultationCreated(saved);
        return saved;
    }

    private void publishPreConsultationCreated(PreConsultationSession session) {
        outboxEventPublisher.publish("PatientPreConsultationCreated", "PreConsultationSession", session.getId(),
                session.getVersion(), "patient.preconsultation.created", payload(
                        "sessionId", session.getId(),
                        "sessionNo", session.getSessionNo(),
                        "patientId", session.getPatientId(),
                        "status", session.getStatus().name()));
    }

    private void publishTriageCompleted(PreConsultationSession session, TriageResult result) {
        outboxEventPublisher.publish("PatientTriageCompleted", "PreConsultationSession", session.getId(),
                session.getVersion(), "patient.triage.completed", payload(
                        "sessionId", session.getId(),
                        "patientId", session.getPatientId(),
                        "triageResultId", result.getId(),
                        "status", session.getStatus().name(),
                        "aiCallStatus", result.getAiCallStatus().name()));
    }

    private void publishPreConsultationBound(PreConsultationSession session, BindingTargetType targetType,
            Long targetId) {
        outboxEventPublisher.publish("PatientPreConsultationBound", "PreConsultationSession", session.getId(),
                session.getVersion(), "patient.preconsultation.bound", payload(
                        "sessionId", session.getId(),
                        "patientId", session.getPatientId(),
                        "targetType", targetType.name(),
                        "targetId", targetId,
                        "registrationId", session.getRegistrationId(),
                        "visitCaseId", session.getVisitCaseId()));
    }

    private Map<String, Object> payload(Object... keyValues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            payload.put((String) keyValues[i], keyValues[i + 1]);
        }
        return payload;
    }

    private PreConsultationSessionResponse toResponse(PreConsultationSession session, TriageResult triageResult,
            List<PreConsultationMessage> messages) {
        List<PreConsultationMessageResponse> messageResponses = messages == null
                ? loadMessages(session.getId()) : messages.stream()
                .map(message -> new PreConsultationMessageResponse(message.getId(), message.getRole(),
                        message.getContent(), message.getTurnNo(), message.getPromptVersion(),
                        message.getAiRecordId(), message.getRagHitSummary()))
                .toList();
        return new PreConsultationSessionResponse(session.getId(), session.getSessionNo(), session.getPatientId(),
                session.getStatus(), session.getChiefComplaint(), session.getSymptomDescription(),
                session.getMedicalHistory(), session.getVisitPurpose(), session.getConversationSummary(),
                session.getPromptVersion(), session.getAiCallStatus(), session.getAiRecordId(),
                session.getRagHitSummary(), session.getRegistrationId(), session.getVisitCaseId(),
                messageResponses, triageResult == null ? null : toTriageResponse(triageResult, recommendedDoctors(triageResult)));
    }

    private List<RecommendedDoctorSnapshot> recommendedDoctors(TriageResult triageResult) {
        List<RecommendedDoctorSnapshot> snapshots = readDoctorSnapshots(triageResult);
        if (!snapshots.isEmpty() || triageResult.getDepartmentId() == null) {
            return snapshots;
        }
        return catalogClient.listDoctors(triageResult.getDepartmentId(), null).stream()
                .map(doctor -> new RecommendedDoctorSnapshot(doctor.doctorProfileId(), doctor.staffId(),
                        doctor.doctorName(), doctor.title(), doctor.specialty(),
                        doctor.registrationFee() == null ? BigDecimal.ZERO : doctor.registrationFee(),
                        doctor.canRegister()))
                .limit(3)
                .toList();
    }

    private TriageResultResponse toTriageResponse(TriageResult triageResult, List<RecommendedDoctorSnapshot> recommendedDoctors) {
        return new TriageResultResponse(triageResult.getSessionId(), triageResult.getDepartmentId(),
                triageResult.getDepartmentName(), recommendedDoctors, triageResult.getRecommendationReason(),
                triageResult.getUrgency(), triageResult.getSuggestedVisitType(), triageResult.getSummary(),
                triageResult.getAiRecordId(), triageResult.getAiCallStatus(), triageResult.getPromptVersion(),
                triageResult.getRagHitSummary());
    }

    private List<RecommendedDoctorSnapshot> readDoctorSnapshots(TriageResult triageResult) {
        if (triageResult == null || triageResult.getDoctorSnapshotsJson() == null
                || triageResult.getDoctorSnapshotsJson().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(triageResult.getDoctorSnapshotsJson(),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, RecommendedDoctorSnapshot.class));
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private String writeDoctorSnapshots(List<RecommendedDoctorSnapshot> snapshots) {
        try {
            return objectMapper.writeValueAsString(snapshots);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR);
        }
    }

    private InternalDoctorInitialSummaryResponse toInternalSummary(PreConsultationSession session) {
        String patientName = patientProfileRepository.findById(session.getPatientId())
                .map(PatientProfile::getRealName)
                .orElse(null);
        return new InternalDoctorInitialSummaryResponse(session.getId(), session.getPatientId(), patientName,
                session.getChiefComplaint(), session.getSymptomDescription(), session.getMedicalHistory(),
                session.getConversationSummary(), session.getConversationSummary(), session.getRagHitSummary(),
                session.getUrgency(), session.getUpdatedAt());
    }
}
