package com.neusoft.cloudclinic.patient.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.SensitiveDataMasker;
import com.neusoft.cloudclinic.patient.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.patient.domain.IdDocumentType;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.PreConsultationSession;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;
import com.neusoft.cloudclinic.patient.dto.InternalPatientSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.PatientInfoResponse;
import com.neusoft.cloudclinic.patient.dto.PatientMaskedProfileResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileUpdateRequest;
import com.neusoft.cloudclinic.patient.dto.PatientRegisterRequest;
import com.neusoft.cloudclinic.patient.dto.PatientRegisterResponse;
import com.neusoft.cloudclinic.patient.dto.PatientWindowProfileRequest;
import com.neusoft.cloudclinic.patient.dto.RecentPreConsultationHint;
import com.neusoft.cloudclinic.patient.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.common.validation.ChineseResidentIdCardUtils;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class PatientApplicationService {

    private final PatientProfileRepository patientProfileRepository;
    private final PreConsultationSessionRepository sessionRepository;
    private final PatientOutboxEventPublisher outboxEventPublisher;
    private final AuthServiceClient authServiceClient;

    public PatientApplicationService(PatientProfileRepository patientProfileRepository,
            PreConsultationSessionRepository sessionRepository,
            PatientOutboxEventPublisher outboxEventPublisher,
            AuthServiceClient authServiceClient) {
        this.patientProfileRepository = patientProfileRepository;
        this.sessionRepository = sessionRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.authServiceClient = authServiceClient;
    }

    @Transactional
    public PatientRegisterResponse register(PatientRegisterRequest request) {
        String normalizedIdDocumentNo = requireCurrentSupportedIdDocument(request.idDocumentType(),
                request.idDocumentNo(), true);
        authServiceClient.verifyCaptcha(new AuthServiceClient.VerifyCaptchaRequest(request.captchaId(), request.captcha()),
                java.util.UUID.randomUUID().toString());
        if (patientProfileRepository.existsByPhone(request.phone())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "患者手机号已存在");
        }
        if (request.idDocumentType() != null && normalizedIdDocumentNo != null
                && patientProfileRepository.existsByIdDocumentTypeAndIdDocumentNo(
                        request.idDocumentType(), normalizedIdDocumentNo)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "患者证件已存在");
        }
        PatientProfile profile = new PatientProfile();
        profile.setPatientNo(generatePatientNo());
        profile.setRealName(request.realName());
        profile.setPhone(request.phone());
        profile.setGender(request.gender());
        profile.setBirthDate(request.birthDate());
        profile.setIdDocumentType(request.idDocumentType());
        profile.setIdDocumentNo(normalizedIdDocumentNo);
        profile.setAddress(request.address());
        profile.setEmergencyContactName(request.emergencyContactName());
        profile.setEmergencyContactPhone(request.emergencyContactPhone());
        profile.setStatus(PatientStatus.ACTIVE);
        profile.setProfileStatus(resolveProfileStatus(profile));
        profile.setAccountBindingStatus(AccountBindingStatus.UNBOUND);
        patientProfileRepository.save(profile);
        AuthServiceClient.AuthPatientAccountResponse account = authServiceClient.createPatientAccount(
                new AuthServiceClient.AuthPatientAccountRequest(profile.getPhone(), request.password(),
                        profile.getId(), "default"),
                java.util.UUID.randomUUID().toString());
        if (account.accountId() == null || account.authUsername() == null || account.authUsername().isBlank()) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "患者账号创建失败");
        }
        profile.setAuthAccountId(account.accountId());
        profile.setAuthUsername(account.authUsername());
        profile.setAccountBindingStatus(AccountBindingStatus.BOUND);
        profile.setBindingFailureReason(null);
        outboxEventPublisher.publish("PatientRegistered", "PatientProfile", profile.getId(), profile.getVersion(),
                "patient.registered", payload(
                        "patientId", profile.getId(),
                        "patientNo", profile.getPatientNo(),
                        "phone", profile.getPhone(),
                        "accountBindingStatus", profile.getAccountBindingStatus().name()));
        return new PatientRegisterResponse(profile.getId(), profile.getPatientNo(), profile.getProfileStatus(),
                profile.getAccountBindingStatus(), profile.getBindingFailureReason());
    }

    @Transactional(readOnly = true)
    public PatientProfileResponse getProfile(CurrentUserInfo currentUser) {
        return toProfileResponse(loadCurrentProfile(currentUser));
    }

    /**
     * Returns only masked personal fields for the logged-in patient. Existing profile responses
     * (for staff and for the patient's own complete view) are intentionally left unchanged.
     */
    @Transactional(readOnly = true)
    public PatientMaskedProfileResponse getMaskedProfile(CurrentUserInfo currentUser) {
        PatientProfile profile = loadCurrentProfile(currentUser);
        return new PatientMaskedProfileResponse(profile.getId(), profile.getPatientNo(),
                SensitiveDataMasker.maskName(profile.getRealName()),
                SensitiveDataMasker.maskPhone(profile.getPhone()),
                SensitiveDataMasker.maskIdCard(profile.getIdDocumentNo()),
                profile.getIdDocumentType());
    }

    @Transactional(readOnly = true)
    public List<PatientProfileResponse> searchProfiles(CurrentUserInfo currentUser, String keyword) {
        requireStaffPatientLookup(currentUser);
        String trimmed = keyword == null ? "" : keyword.trim();
        if (trimmed.length() < 2) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "请输入至少 2 个字符用于检索患者");
        }
        return patientProfileRepository
                .findTop10ByRealNameContainingIgnoreCaseOrPhoneContainingOrPatientNoContainingOrderByUpdatedAtDesc(
                        trimmed, trimmed, trimmed)
                .stream()
                .map(this::toProfileResponse)
                .toList();
    }

    @Transactional
    public PatientProfileResponse createWindowProfile(CurrentUserInfo currentUser, PatientWindowProfileRequest request) {
        requireStaffPatientLookup(currentUser);
        String normalizedIdDocumentNo = requireCurrentSupportedIdDocument(request.idDocumentType(),
                request.idDocumentNo(), true);
        PatientProfile existingByPhone = patientProfileRepository.findByPhone(request.phone()).orElse(null);
        if (existingByPhone != null) {
            return reuseWindowProfile(existingByPhone, request, normalizedIdDocumentNo);
        }
        PatientProfile existingByDocument = patientProfileRepository
                .findByIdDocumentTypeAndIdDocumentNo(request.idDocumentType(), normalizedIdDocumentNo)
                .orElse(null);
        if (existingByDocument != null) {
            return reuseWindowProfile(existingByDocument, request, normalizedIdDocumentNo);
        }
        PatientProfile profile = new PatientProfile();
        profile.setPatientNo(generatePatientNo());
        profile.setRealName(request.realName());
        profile.setPhone(request.phone());
        profile.setGender(request.gender());
        profile.setBirthDate(request.birthDate());
        profile.setIdDocumentType(request.idDocumentType());
        profile.setIdDocumentNo(normalizedIdDocumentNo);
        profile.setAddress(request.address());
        profile.setEmergencyContactName(request.emergencyContactName());
        profile.setEmergencyContactPhone(request.emergencyContactPhone());
        profile.setStatus(PatientStatus.ACTIVE);
        profile.setProfileStatus(resolveProfileStatus(profile));
        profile.setAccountBindingStatus(AccountBindingStatus.UNBOUND);
        PatientProfile saved = patientProfileRepository.save(profile);
        outboxEventPublisher.publish("PatientWindowProfileCreated", "PatientProfile", saved.getId(),
                saved.getVersion(), "patient.window-profile-created", payload(
                        "patientId", saved.getId(),
                        "patientNo", saved.getPatientNo(),
                        "phone", saved.getPhone(),
                        "accountBindingStatus", saved.getAccountBindingStatus().name()));
        return toProfileResponse(saved);
    }

    private PatientProfileResponse reuseWindowProfile(PatientProfile existing, PatientWindowProfileRequest request,
            String normalizedIdDocumentNo) {
        boolean sameDocument = existing.getIdDocumentNo() != null && normalizedIdDocumentNo != null
                && existing.getIdDocumentType() == request.idDocumentType()
                && existing.getIdDocumentNo().equalsIgnoreCase(normalizedIdDocumentNo);
        boolean sameName = normalizeName(existing.getRealName()).equals(normalizeName(request.realName()));
        boolean sameBirthDate = request.birthDate() != null && existing.getBirthDate() != null
                && existing.getBirthDate().equals(request.birthDate());
        // Identity must be proven by the ID document whenever one exists; name + birth date is only
        // a fallback for profiles without a document. An unknown birth date is not "equal".
        if (!sameDocument && !(sameName && sameBirthDate)) {
            // Silently returning the existing record would bind the new visit to another person's
            // profile (串号). Force the operator to confirm the identity instead.
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "该手机号或证件号已存在其他患者档案，请先检索确认患者身份后再建档");
        }
        return toProfileResponse(existing);
    }

    private String normalizeName(String value) {
        return value == null ? "" : value.trim();
    }

    @Transactional
    public PatientProfileResponse updateProfile(CurrentUserInfo currentUser, PatientProfileUpdateRequest request) {
        PatientProfile profile = loadCurrentProfile(currentUser);
        String normalizedIdDocumentNo = requireCurrentSupportedIdDocument(request.idDocumentType(),
                request.idDocumentNo(), false);
        if (request.expectedProfileVersion() != null
                && !Objects.equals(request.expectedProfileVersion(), profile.getVersion())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        patientProfileRepository.findByPhone(request.phone())
                .filter(other -> !Objects.equals(other.getId(), profile.getId()))
                .ifPresent(other -> { throw new BusinessException(ErrorCode.STATE_CONFLICT, "患者手机号已存在"); });
        profile.setRealName(request.realName());
        profile.setGender(request.gender());
        profile.setBirthDate(request.birthDate());
        profile.setPhone(request.phone());
        profile.setEmail(request.email());
        profile.setIdDocumentType(request.idDocumentType());
        profile.setIdDocumentNo(normalizedIdDocumentNo);
        profile.setAddress(request.address());
        profile.setEmergencyContactName(request.emergencyContactName());
        profile.setEmergencyContactPhone(request.emergencyContactPhone());
        profile.setAllergyHistory(request.allergyHistory());
        profile.setPastMedicalHistory(request.pastMedicalHistory());
        profile.setProfileStatus(resolveProfileStatus(profile));
        return toProfileResponse(patientProfileRepository.save(profile));
    }

    @Transactional(readOnly = true)
    public PatientInfoResponse getInfo(CurrentUserInfo currentUser) {
        PatientProfile profile = loadCurrentProfile(currentUser);
        RecentPreConsultationHint hint = sessionRepository.findFirstByPatientIdOrderByCreatedAtDesc(profile.getId())
                .map(this::toHint)
                .orElse(null);
        return new PatientInfoResponse(profile.getId(), profile.getPatientNo(), profile.getRealName(),
                profile.getPhone(), profile.getStatus(), profile.getProfileStatus(), profile.getAccountBindingStatus(),
                profile.getVersion(), hint, hint == null ? null : "HAS_PRE_CONSULTATION");
    }

    @Transactional(readOnly = true)
    public InternalPatientSummaryResponse getInternalSummary(Long patientId) {
        return getInternalSummary(patientId, null);
    }

    @Transactional(readOnly = true)
    public InternalPatientSummaryResponse getInternalSummary(Long patientId, InternalActorEnvelope actor) {
        if (actor != null) {
            requireInternalSummaryAccess(patientId, actor);
        }
        PatientProfile profile = patientProfileRepository.findById(patientId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return new InternalPatientSummaryResponse(profile.getId(), profile.getPatientNo(), profile.getRealName(),
                profile.getPhone(), profile.getAllergyHistory(), profile.getPastMedicalHistory(),
                profile.getGender() == null ? null : profile.getGender().name(), profile.getBirthDate());
    }

    private void requireInternalSummaryAccess(Long patientId, InternalActorEnvelope actor) {
        String role = actor.role() == null ? null : actor.role().trim().toUpperCase(Locale.ROOT);
        if ("PATIENT".equals(role)) {
            if (actor.patientId() == null || !actor.patientId().equals(patientId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "患者只能读取本人摘要");
            }
            return;
        }
        if ("DOCTOR".equals(role) || "ADMIN".equals(role) || "PHARMACY".equals(role)) {
            // The caller (ai-service / prescription-service) has already verified visit-case or
            // prescription ownership through clinical-bundle / prescription RBAC before resolving this
            // patient id, so the internal summary scope itself is the trust boundary. PHARMACY is
            // read-only here: it must not mutate any patient profile through this path.
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色无权读取患者内部摘要");
    }

    PatientProfile loadCurrentProfile(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if (currentUser.getPatientId() == null || !"PATIENT".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only patients can access patient profile");
        }
        return patientProfileRepository.findById(currentUser.getPatientId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private void requireStaffPatientLookup(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        Set<String> allowedRoles = Set.of("CASHIER", "DOCTOR", "EXAM_DOCTOR", "LAB_DOCTOR", "PHARMACY",
                "TREATMENT", "ADMIN", "ROOT");
        if (!allowedRoles.contains(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色不能检索患者档案");
        }
    }

    PatientProfileResponse toProfileResponse(PatientProfile profile) {
        return new PatientProfileResponse(profile.getId(), profile.getPatientNo(), profile.getRealName(),
                profile.getGender(), profile.getBirthDate(), profile.getPhone(), profile.getEmail(),
                profile.getIdDocumentType(), profile.getIdDocumentNo(), profile.getAddress(),
                profile.getEmergencyContactName(), profile.getEmergencyContactPhone(), profile.getStatus(),
                profile.getProfileStatus(), profile.getAccountBindingStatus(), profile.getVersion(),
                profile.getAllergyHistory(), profile.getPastMedicalHistory());
    }

    private ProfileStatus resolveProfileStatus(PatientProfile profile) {
        return profile.getRealName() != null && !profile.getRealName().isBlank()
                && profile.getPhone() != null && !profile.getPhone().isBlank()
                && profile.getBirthDate() != null
                && profile.getIdDocumentType() != null
                && profile.getIdDocumentNo() != null && !profile.getIdDocumentNo().isBlank()
                ? ProfileStatus.COMPLETE : ProfileStatus.INCOMPLETE;
    }

    private String generatePatientNo() {
        String timestamp = java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        return "P" + timestamp + suffix;
    }

    private String requireCurrentSupportedIdDocument(IdDocumentType idDocumentType, String idDocumentNo,
            boolean required) {
        boolean noProvided = idDocumentNo != null && !idDocumentNo.isBlank();
        if (idDocumentType == null && !noProvided) {
            if (required) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "请选择居民身份证并填写身份证号");
            }
            return null;
        }
        if (idDocumentType == null || !noProvided) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "证件类型和证件号码必须同时填写");
        }
        if (idDocumentType != IdDocumentType.ID_CARD) {
            throw new BusinessException(ErrorCode.CAPABILITY_NOT_READY, "当前阶段仅支持居民身份证注册");
        }
        return ChineseResidentIdCardUtils.requireValid(idDocumentNo);
    }

    private RecentPreConsultationHint toHint(PreConsultationSession session) {
        return new RecentPreConsultationHint(session.getId(), session.getStatus(), session.getConversationSummary(),
                session.getRegistrationId(), session.getVisitCaseId());
    }

    private Map<String, Object> payload(Object... keyValues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            payload.put((String) keyValues[i], keyValues[i + 1]);
        }
        return payload;
    }
}
