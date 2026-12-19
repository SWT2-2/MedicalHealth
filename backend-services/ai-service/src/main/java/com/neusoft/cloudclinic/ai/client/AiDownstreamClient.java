package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Shared plumbing for the seven internal downstream clients.
 *
 * <p>Every request carries a per-target ServiceToken, the propagated {@code X-Trace-Id} and the
 * {@code X-Actor-*} headers of the trusted {@link InternalActorEnvelope}. Write methods additionally
 * require an explicit (derived) idempotency key; {@code ai-service} derives them deterministically
 * per pending action step so replays stay safe downstream.</p>
 */
public abstract class AiDownstreamClient {

    static final String CALLER_SERVICE = "ai-service";
    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final RestClient restClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;
    private final String targetService;

    protected AiDownstreamClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper, String targetService) {
        this.restClient = restClient;
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
        this.targetService = targetService;
    }

    protected String targetService() {
        return targetService;
    }

    protected JsonNode get(String uri, String scope, InternalActorEnvelope actor, String traceId) {
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        try {
            return restClient.get()
                    .uri(uri)
                    .headers(headers -> applyHeaders(headers, scope, actor, effectiveTraceId, null))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException ex) {
            throw downstreamFailure("HTTP " + ex.getStatusCode().value(), ex);
        } catch (RestClientException ex) {
            throw downstreamFailure(ex.getClass().getSimpleName(), ex);
        }
    }

    protected JsonNode post(String uri, String scope, InternalActorEnvelope actor, String traceId,
            String idempotencyKey, Object body) {
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        try {
            return restClient.post()
                    .uri(uri)
                    .headers(headers -> applyHeaders(headers, scope, actor, effectiveTraceId, idempotencyKey))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 409 && "medical-record-service".equals(targetService)) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "病历状态或版本已变化，请刷新并重新核对");
            }
            throw downstreamFailure("HTTP " + ex.getStatusCode().value(), ex);
        } catch (RestClientException ex) {
            throw downstreamFailure(ex.getClass().getSimpleName(), ex);
        }
    }

    protected void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "idempotencyKey is required for " + targetService + " write calls");
        }
    }

    private void applyHeaders(HttpHeaders headers, String scope, InternalActorEnvelope actor, String traceId,
            String idempotencyKey) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, targetService, scope, traceId,
                actor == null ? null : actor.tenantId());
        headers.set(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token);
        headers.set(SecurityConstants.X_TRACE_ID, traceId);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            headers.set(IDEMPOTENCY_KEY_HEADER, idempotencyKey);
        }
        Map<String, String> actorHeaders = InternalActorHeaders.toHeaderMap(actor);
        if (!actorHeaders.isEmpty()) {
            headers.setAll(actorHeaders);
        }
    }

    private BusinessException downstreamFailure(String detail, Exception cause) {
        return new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                targetService + " 调用失败：" + detail);
    }

    protected JsonNode data(JsonNode response) {
        return response == null ? null : response.get("data");
    }

    protected <T> T toObject(JsonNode node, Class<T> type) {
        if (node == null || node.isNull()) {
            return null;
        }
        return objectMapper.convertValue(node, type);
    }

    protected <T> List<T> toList(JsonNode node, Class<T> type) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        return objectMapper.convertValue(node,
                objectMapper.getTypeFactory().constructCollectionType(List.class, type));
    }

    protected <K, V> Map<K, V> toMap(JsonNode node) {
        if (node == null || node.isNull()) {
            return Map.of();
        }
        return objectMapper.convertValue(node, new TypeReference<Map<K, V>>() {
        });
    }

    protected String uri(String path, Map<String, Object> queryParams) {
        StringBuilder uri = new StringBuilder(path);
        if (queryParams != null && !queryParams.isEmpty()) {
            StringBuilder query = new StringBuilder();
            queryParams.forEach((name, value) -> {
                if (value != null) {
                    if (query.length() > 0) {
                        query.append('&');
                    }
                    query.append(name).append('=')
                            .append(java.net.URLEncoder.encode(String.valueOf(value),
                                    java.nio.charset.StandardCharsets.UTF_8));
                }
            });
            if (query.length() > 0) {
                uri.append('?').append(query);
            }
        }
        return uri.toString();
    }
}
