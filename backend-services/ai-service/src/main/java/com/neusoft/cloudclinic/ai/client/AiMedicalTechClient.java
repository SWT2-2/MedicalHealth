package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * medical-tech-service access: confirmed examination/lab final results of one visit.
 */
@Component
public class AiMedicalTechClient extends AiDownstreamClient {

    public AiMedicalTechClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        super(restClient, serviceTokenProvider, objectMapper, "medical-tech-service");
    }

    public List<VisitFinalResult> getVisitFinalResults(Long visitCaseId, InternalActorEnvelope actor,
            String traceId) {
        JsonNode data = data(get("/api/internal/medical-tech/visit-cases/" + visitCaseId + "/final-results",
                "medical-tech.result.read", actor, traceId));
        return toList(data, VisitFinalResult.class);
    }

    /** Mirrors {@code VisitFinalResultResponse}; deliberately has no fabricated abnormal flag. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VisitFinalResult(Long taskId, String taskNo, String itemName, String taskType,
            String resultContent, String conclusion, LocalDateTime confirmedAt) {
    }
}