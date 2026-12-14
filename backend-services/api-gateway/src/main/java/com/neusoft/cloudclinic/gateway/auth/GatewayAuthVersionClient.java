package com.neusoft.cloudclinic.gateway.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.gateway.filter.TraceIdWebFilter;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

@Component
public class GatewayAuthVersionClient {

    private static final String CALLER_SERVICE = "api-gateway";
    private static final String TARGET_SERVICE = "auth-service";
    private static final String SCOPE = "auth.token-version.validate";
    private static final Duration VALIDATE_TIMEOUT = Duration.ofSeconds(5);

    private final WebClient webClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public GatewayAuthVersionClient(WebClient.Builder webClientBuilder,
            ServiceTokenProvider serviceTokenProvider,
            @Value("${cloudclinic.gateway.auth.auth-service-base-url:http://127.0.0.1:8101}") String baseUrl) {
        this.webClient = webClientBuilder.baseUrl(baseUrl).build();
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public Mono<Void> validate(GatewayJwtClaims claims, String traceId) {
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, SCOPE,
                effectiveTraceId, claims.tenant());
        ValidateTokenVersionRequest request = new ValidateTokenVersionRequest(claims.accountId(),
                claims.activeRole(), claims.tenant(), claims.permissionsVersion(), claims.tokenVersion());
        return webClient.post()
                .uri("/api/internal/auth/token-version/validate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(TraceIdWebFilter.TRACE_ID_HEADER, effectiveTraceId)
                .bodyValue(request)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .timeout(VALIDATE_TIMEOUT)
                .map(this::requireSuccess)
                .onErrorMap(WebClientResponseException.class, this::mapHttpFailure)
                .onErrorMap(WebClientRequestException.class,
                        ex -> new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "认证服务暂不可用"))
                .onErrorMap(TimeoutException.class,
                        ex -> new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "认证服务校验超时"))
                .then();
    }

    private JsonNode requireSuccess(JsonNode result) {
        if (result == null || result.path("code").isMissingNode()) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String code = result.path("code").asText();
        if (!"SUCCESS".equals(code)) {
            throw new BusinessException(resolveErrorCode(code));
        }
        return result;
    }

    private Throwable mapHttpFailure(WebClientResponseException ex) {
        ErrorCode code = resolveErrorCode(extractCode(ex.getResponseBodyAsString()));
        return new BusinessException(code);
    }

    private ErrorCode resolveErrorCode(String code) {
        if (code == null || code.isBlank()) {
            return ErrorCode.AUTH_REQUIRED;
        }
        try {
            return ErrorCode.valueOf(code);
        } catch (IllegalArgumentException ignored) {
            return ErrorCode.AUTH_REQUIRED;
        }
    }

    private String extractCode(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        for (ErrorCode code : ErrorCode.values()) {
            if (responseBody.contains("\"code\":\"" + code.name() + "\"")) {
                return code.name();
            }
        }
        return null;
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }

    private record ValidateTokenVersionRequest(Long accountId, String activeRole, String tenant,
            long permissionsVersion, long tokenVersion) {
    }

}
