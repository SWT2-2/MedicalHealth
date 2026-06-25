package com.neusoft.cloudclinic.patient.infrastructure.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Set;

@Component
public class AuthServiceClient {

    private static final String CALLER_SERVICE = "patient-service";
    private static final String TARGET_SERVICE = "auth-service";
    private final RestClient authRestClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;

    public AuthServiceClient(@Qualifier("authRestClient") RestClient authRestClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        this.authRestClient = authRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
    }

    public AuthLoginResponse loginPatient(AuthLoginRequest request, String traceId) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "auth.patient.login",
                traceId, null);
        try {
            JsonNode response = authRestClient.post()
                    .uri("/api/auth/internal/patient/login")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId == null ? "" : traceId)
                    .body(request)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || response.get("data") == null || response.get("data").isNull()) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
            }
            return objectMapper.convertValue(response.get("data"), AuthLoginResponse.class);
        } catch (BusinessException e) {
            throw e;
        } catch (RestClientResponseException e) {
            throw mapAuthError(e);
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        }
    }

    public void verifyCaptcha(VerifyCaptchaRequest request, String traceId) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "auth.captcha.verify",
                traceId, null);
        try {
            authRestClient.post()
                    .uri("/api/internal/auth/captcha/verify")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId == null ? "" : traceId)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw mapAuthError(e);
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        }
    }

    public AuthPatientAccountResponse createPatientAccount(AuthPatientAccountRequest request, String traceId) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "auth.patient.account.create", traceId, null);
        try {
            JsonNode response = authRestClient.post()
                    .uri("/api/auth/internal/patient/accounts")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId == null ? "" : traceId)
                    .body(request)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || response.get("data") == null || response.get("data").isNull()) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
            }
            return objectMapper.convertValue(response.get("data"), AuthPatientAccountResponse.class);
        } catch (BusinessException e) {
            throw e;
        } catch (RestClientResponseException e) {
            throw mapAuthError(e);
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        }
    }

    private BusinessException mapAuthError(RestClientResponseException e) {
        ErrorCode errorCode = parseErrorCode(e.getResponseBodyAsString());
        if (errorCode == ErrorCode.SERVICE_AUTH_REQUIRED || errorCode == ErrorCode.SERVICE_TOKEN_EXPIRED
                || errorCode == ErrorCode.SERVICE_SCOPE_DENIED) {
            return new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED);
        }
        if (errorCode == ErrorCode.AUTH_REQUIRED || errorCode == ErrorCode.INVALID_CREDENTIALS
                || errorCode == ErrorCode.CAPTCHA_INVALID || errorCode == ErrorCode.FORBIDDEN
                || errorCode == ErrorCode.STATE_CONFLICT) {
            return new BusinessException(errorCode);
        }
        if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403) {
            return new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
    }

    private ErrorCode parseErrorCode(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            JsonNode codeNode = objectMapper.readTree(responseBody).get("code");
            if (codeNode == null || codeNode.isNull()) {
                return null;
            }
            return ErrorCode.valueOf(codeNode.asText());
        } catch (Exception e) {
            return null;
        }
    }

    public record AuthLoginRequest(String authUsername, String password, Long patientId, String captchaId,
            String captcha) {
    }

    public record VerifyCaptchaRequest(String captchaId, String captcha) {
    }

    public record AuthLoginResponse(String accessToken, String refreshToken, String tokenType, long expiresIn,
            String activeRole, Set<String> roles, long permissionsVersion, long tokenVersion) {
    }

    public record AuthPatientAccountRequest(String authUsername, String password, Long patientId, String tenant) {
    }

    public record AuthPatientAccountResponse(Long accountId, String authUsername, Long patientId, String activeRole,
            String tenant) {
    }
}
