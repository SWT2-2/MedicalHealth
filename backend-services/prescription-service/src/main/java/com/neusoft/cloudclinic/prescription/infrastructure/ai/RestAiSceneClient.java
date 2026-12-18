package com.neusoft.cloudclinic.prescription.infrastructure.ai;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class RestAiSceneClient implements AiSceneClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {
    };

    private final RestClient restClient;
    private final ServiceTokenProvider serviceTokenProvider;

    RestAiSceneClient(@Qualifier("aiRestClient") RestClient restClient, ServiceTokenProvider serviceTokenProvider) {
        this.restClient = restClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    @Override
    public AiSceneInvokeResponse invoke(String scenario, String businessType, String businessId, Long patientId,
            Long operatorStaffId, Map<String, Object> input, InternalActorEnvelope actor, String traceId) {
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        Map<String, String> actorHeaders = InternalActorHeaders.toHeaderMap(actor);
        String tenant = actor == null || actor.tenantId() == null || actor.tenantId().isBlank()
                ? "default" : actor.tenantId();
        String token = serviceTokenProvider.generateToken("prescription-service", "ai-service",
                "ai.scene.invoke", effectiveTraceId, tenant);
        Map<String, Object> body = restClient.post()
                .uri("/api/internal/ai/scenes/invoke")
                .header("Authorization", "Bearer " + token)
                .header("X-Trace-Id", effectiveTraceId)
                .header("X-Caller-Service", "prescription-service")
                .header("X-Service-Scope", "ai.scene.invoke")
                .headers(headers -> headers.setAll(actorHeaders))
                .header("Idempotency-Key", "prescription-ai:" + scenario + ":" + businessId + ":" + effectiveTraceId)
                .body(new AiSceneInvokeRequest(scenario, businessType, businessId, patientId, operatorStaffId,
                        input))
                .retrieve()
                .body(MAP_TYPE);
        Object data = body == null ? null : body.get("data");
        if (!(data instanceof Map<?, ?> dataMap)) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "ai-service returned empty result");
        }
        return mapResponse(dataMap);
    }

    @SuppressWarnings("unchecked")
    private AiSceneInvokeResponse mapResponse(Map<?, ?> data) {
        return new AiSceneInvokeResponse(asLong(data.get("aiRecordId")), (String) data.get("aiRecordNo"),
                String.valueOf(data.get("scenario")), String.valueOf(data.get("status")),
                String.valueOf(data.get("mode")), (String) data.get("promptVersion"),
                Boolean.TRUE.equals(data.get("ragHit")),
                data.get("result") instanceof Map<?, ?> result ? (Map<String, Object>) result : Map.of(),
                data.get("warnings") instanceof java.util.List<?> warnings
                        ? (java.util.List<String>) warnings : java.util.List.of(),
                data.get("metadata") instanceof Map<?, ?> metadata ? (Map<String, Object>) metadata : Map.of());
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return value == null ? null : Long.valueOf(value.toString());
    }

    private record AiSceneInvokeRequest(String scenario, String businessType, String businessId, Long patientId,
            Long operatorStaffId, Map<String, Object> input) {
    }
}
