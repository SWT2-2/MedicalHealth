package com.neusoft.cloudclinic.patient.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.patient.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;
import com.neusoft.cloudclinic.patient.dto.PatientLoginRequest;
import com.neusoft.cloudclinic.patient.dto.PatientLoginResponse;
import com.neusoft.cloudclinic.patient.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class PatientLoginApplicationService {

    private final PatientProfileRepository patientProfileRepository;
    private final AuthServiceClient authServiceClient;

    public PatientLoginApplicationService(PatientProfileRepository patientProfileRepository,
            AuthServiceClient authServiceClient) {
        this.patientProfileRepository = patientProfileRepository;
        this.authServiceClient = authServiceClient;
    }

    @Transactional
    public PatientLoginResponse login(PatientLoginRequest request) {
        authServiceClient.verifyCaptcha(new AuthServiceClient.VerifyCaptchaRequest(request.captchaId(), request.captcha()),
                UUID.randomUUID().toString());
        PatientProfile profile = patientProfileRepository.findByPhone(request.username())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
        if (profile.getStatus() != PatientStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        if (profile.getAccountBindingStatus() != AccountBindingStatus.BOUND
                || profile.getAuthAccountId() == null
                || profile.getAuthUsername() == null
                || profile.getAuthUsername().isBlank()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "患者档案尚未绑定账号");
        }
        AuthServiceClient.AuthLoginResponse response = authServiceClient.loginPatient(
                new AuthServiceClient.AuthLoginRequest(profile.getAuthUsername(), request.password(), profile.getId(),
                        request.captchaId(), request.captcha()),
                UUID.randomUUID().toString());
        profile.setLastLoginAt(LocalDateTime.now());
        return new PatientLoginResponse(response.accessToken(), response.refreshToken(), response.tokenType(),
                response.expiresIn(), response.activeRole(), response.roles(), response.permissionsVersion(),
                response.tokenVersion(), profile.getId(), profile.getProfileStatus(), completionHints(profile));
    }

    private List<String> completionHints(PatientProfile profile) {
        List<String> hints = new ArrayList<>();
        if (profile.getProfileStatus() == ProfileStatus.COMPLETE) {
            return hints;
        }
        if (profile.getBirthDate() == null) {
            hints.add("BIRTH_DATE_REQUIRED");
        }
        if (profile.getIdDocumentNo() == null || profile.getIdDocumentNo().isBlank()) {
            hints.add("ID_DOCUMENT_REQUIRED");
        }
        return hints;
    }
}
