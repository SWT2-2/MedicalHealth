package com.neusoft.cloudclinic.common.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

public class NotificationPublishClient {

    private static final String TARGET_SERVICE = "notification-service";
    private static final String SCOPE = "notification.publish";

    private final RestClient restClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final String callerService;

    public NotificationPublishClient(RestClient.Builder restClientBuilder,
            NotificationClientProperties properties,
            ServiceTokenProvider serviceTokenProvider,
            String callerService) {
        this.restClient = restClientBuilder.baseUrl(properties.getBaseUrl()).build();
        this.serviceTokenProvider = serviceTokenProvider;
        this.callerService = callerService;
    }

    public JsonNode publish(NotificationRequestedEventRequest request, String traceId, String idempotencyKey) {
        String safeTraceId = traceId == null || traceId.isBlank() ? request.sourceEventId() : traceId;
        String token = serviceTokenProvider.generateToken(callerService, TARGET_SERVICE, SCOPE, safeTraceId, null);
        return restClient.post()
                .uri("/api/internal/notifications/events/notification-requested")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-Trace-Id", safeTraceId)
                .header("Idempotency-Key", idempotencyKey)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
    }
}
