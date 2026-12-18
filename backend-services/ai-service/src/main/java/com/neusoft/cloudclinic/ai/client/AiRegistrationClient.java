package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * registration-service access for triage Tool Calling. The registration is created from the
 * server-side pending action, so the derived {@code agent:{pendingActionId}:reg} idempotency key is
 * always passed explicitly.
 */
@Component
public class AiRegistrationClient extends AiDownstreamClient {

    public AiRegistrationClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        super(restClient, serviceTokenProvider, objectMapper, "registration-service");
    }

    public AiRegistration createRegistration(AiCreateRegistrationRequest request, String idempotencyKey,
            String traceId) {
        requireIdempotencyKey(idempotencyKey);
        JsonNode data = data(post("/api/internal/registration/ai-create", "registration.ai.create",
                request == null ? null : request.actor(), traceId, idempotencyKey, request));
        return toObject(data, AiRegistration.class);
    }

    /** Mirrors {@code AiCreateRegistrationRequest}; the actor envelope travels in the body. */
    public record AiCreateRegistrationRequest(InternalActorEnvelope actor, Long scheduleId,
            Long preConsultationSessionId) {
    }

    /** Mirrors {@code AiRegistrationResult}: {@code registrationId} was {@code RegistrationResponse.id}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AiRegistration(Long registrationId, String registrationNo, String status,
            BigDecimal registrationFee, Long chargeBillId) {
    }
}