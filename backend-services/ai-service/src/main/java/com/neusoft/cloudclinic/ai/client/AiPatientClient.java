package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * patient-service access for the triage assistant: read-model patient summaries, the pre-consultation
 * bind-ability pre-check, the pure-persistence {@code ai-turn} recorder and the per-visit
 * pre-consultation summary. The actor envelope is mandatory for {@code ai-turn}; the read paths
 * accept it for optional ownership checks.
 */
@Component
public class AiPatientClient extends AiDownstreamClient {

    public AiPatientClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        super(restClient, serviceTokenProvider, objectMapper, "patient-service");
    }

    public PatientSummary getPatientSummary(Long patientId, InternalActorEnvelope actor, String traceId) {
        JsonNode data = data(get("/api/internal/patient/" + patientId + "/summary", "patient.summary.read",
                actor, traceId));
        return toObject(data, PatientSummary.class);
    }

    public PreConsultationBindableCheck validatePreConsultationBindable(Long sessionId, Long patientId,
            String traceId) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("patientId", patientId);
        JsonNode data = data(get(uri("/api/internal/patient/pre-consultations/" + sessionId
                + "/validate-bindable", query), "patient.summary.read", null, traceId));
        return toObject(data, PreConsultationBindableCheck.class);
    }

    public AiAgentTurn recordAiAgentTurn(AiAgentTurnRequest request, String idempotencyKey, String traceId) {
        requireIdempotencyKey(idempotencyKey);
        JsonNode data = data(post("/api/internal/patient/pre-consultations/ai-turn",
                "patient.preconsultation.write", request == null ? null : request.actor(), traceId,
                idempotencyKey, request));
        return toObject(data, AiAgentTurn.class);
    }

    public VisitPreConsultationSummary getVisitPreConsultationSummary(Long visitCaseId,
            InternalActorEnvelope actor, String traceId) {
        JsonNode data = data(get("/api/internal/patient/pre-consultations/visit-cases/" + visitCaseId
                + "/summary", "patient.summary.read", actor, traceId));
        return toObject(data, VisitPreConsultationSummary.class);
    }

    /** Mirrors {@code InternalPatientSummaryResponse} incl. the Phase 1A allergy/past-history fields. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PatientSummary(Long patientId, String patientNo, String realName, String phone,
            String allergyHistory, String pastMedicalHistory) {
    }

    /** Mirrors {@code ValidatePreConsultationBindableResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PreConsultationBindableCheck(Long sessionId, Long patientId, boolean bindable, String reason,
            Long registrationId, String status) {
    }

    /** Mirrors {@code AiAgentTurnRequest}: the body carries the trusted actor envelope. */
    public record AiAgentTurnRequest(InternalActorEnvelope actor, Long sessionId, String chiefComplaint,
            String symptomDescription, String medicalHistory, String visitPurpose, String userMessage,
            String assistantMessage, String conversationSummary, String triageSummary, String promptVersion,
            String aiRecordId, String ragHitSummary) {
    }

    /** Mirrors {@code AiAgentTurnResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AiAgentTurn(Long sessionId, String sessionNo, Long patientId, String status,
            String conversationSummary, List<TurnMessage> messages) {
    }

    /** Mirrors {@code PreConsultationMessageResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TurnMessage(Long messageId, String role, String content, Integer turnNo, String promptVersion,
            String aiRecordId, String ragHitSummary) {
    }

    /** Mirrors {@code InternalDoctorInitialSummaryResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VisitPreConsultationSummary(Long sessionId, Long patientId, String patientName,
            String chiefComplaint, String symptomDescription, String medicalHistory,
            String conversationSummary, String triageSummary, String ragHitSummary, String urgency,
            LocalDateTime updatedAt) {
    }
}