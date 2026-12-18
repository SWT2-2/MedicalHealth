package com.neusoft.cloudclinic.gateway.auth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.cache.AccountAuthCacheSnapshot;
import com.neusoft.cloudclinic.common.cache.RedisCacheKeys;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.gateway.filter.TraceIdWebFilter;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

@Component
public class GatewayAuthVersionClient {

    private static final Logger log = LoggerFactory.getLogger(GatewayAuthVersionClient.class);
    private static final String CALLER_SERVICE = "api-gateway";
    private static final String TARGET_SERVICE = "auth-service";
    private static final String SCOPE = "auth.token-version.validate";
    private static final Duration VALIDATE_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REDIS_LOOKUP_TIMEOUT = Duration.ofMillis(300);

    private final WebClient webClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final RedisCacheProperties redisCacheProperties;

    public GatewayAuthVersionClient(WebClient.Builder webClientBuilder,
            ServiceTokenProvider serviceTokenProvider,
            @Value("${cloudclinic.gateway.auth.auth-service-base-url:http://127.0.0.1:8101}") String baseUrl) {
        this(webClientBuilder, serviceTokenProvider, baseUrl, null, new ObjectMapper(),
                new RedisCacheProperties());
    }

    @Autowired
    public GatewayAuthVersionClient(WebClient.Builder webClientBuilder,
            ServiceTokenProvider serviceTokenProvider,
            @Value("${cloudclinic.gateway.auth.auth-service-base-url:http://127.0.0.1:8101}") String baseUrl,
            ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            RedisCacheProperties redisCacheProperties) {
        this.webClient = webClientBuilder.baseUrl(baseUrl).build();
        this.serviceTokenProvider = serviceTokenProvider;
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
        this.redisCacheProperties = redisCacheProperties;
    }

    public Mono<Void> validate(GatewayJwtClaims claims, String traceId) {
        ReactiveStringRedisTemplate template = redisTemplate();
        if (template == null) {
            return validateViaHttp(claims, traceId);
        }
        return template.opsForValue()
                .get(RedisCacheKeys.authAccountVersion(claims.accountId()))
                .timeout(REDIS_LOOKUP_TIMEOUT)
                .onErrorResume(ex -> {
                    log.warn("Failed to read cached account auth snapshot for account [{}], "
                            + "falling back to auth-service", claims.accountId(), ex);
                    return Mono.empty();
                })
                .flatMap(this::parseSnapshotOrEmpty)
                .flatMap(snapshot -> {
                    validateSnapshotOrThrow(snapshot, claims);
                    return Mono.just(Boolean.TRUE);
                })
                .switchIfEmpty(Mono.defer(() -> validateViaHttp(claims, traceId).thenReturn(Boolean.TRUE)))
                .then();
    }

    private ReactiveStringRedisTemplate redisTemplate() {
        if (redisCacheProperties == null || !redisCacheProperties.isEnabled()
                || redisTemplateProvider == null) {
            return null;
        }
        try {
            return redisTemplateProvider.getIfAvailable();
        } catch (RuntimeException ex) {
            log.warn("Failed to resolve ReactiveStringRedisTemplate, falling back to auth-service", ex);
            return null;
        }
    }

    private Mono<AccountAuthCacheSnapshot> parseSnapshotOrEmpty(String payload) {
        if (payload == null || payload.isBlank()) {
            log.warn("Cached account auth snapshot payload is empty, falling back to auth-service");
            return Mono.empty();
        }
        try {
            AccountAuthCacheSnapshot snapshot = objectMapper.readValue(payload,
                    AccountAuthCacheSnapshot.class);
            if (snapshot == null) {
                log.warn("Cached account auth snapshot payload deserialized to null, "
                        + "falling back to auth-service");
                return Mono.empty();
            }
            return Mono.just(snapshot);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to deserialize cached account auth snapshot, falling back to auth-service",
                    ex);
            return Mono.empty();
        } catch (RuntimeException ex) {
            log.warn("Failed to parse cached account auth snapshot, falling back to auth-service", ex);
            return Mono.empty();
        }
    }

    private void validateSnapshotOrThrow(AccountAuthCacheSnapshot snapshot, GatewayJwtClaims claims) {
        if (!"ACTIVE".equals(snapshot.accountStatus())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        if (snapshot.roles() == null || !snapshot.roles().contains(claims.activeRole())
                || !Objects.equals(snapshot.tenant(), claims.tenant())) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if (claims.tokenVersion() < snapshot.tokenVersion()) {
            throw new BusinessException(ErrorCode.TOKEN_REVOKED);
        }
        if (claims.permissionsVersion() < snapshot.permissionsVersion()) {
            throw new BusinessException(ErrorCode.PERMISSION_VERSION_EXPIRED);
        }
    }

    private Mono<Void> validateViaHttp(GatewayJwtClaims claims, String traceId) {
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
