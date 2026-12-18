package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * prescription-service access for the prescription assistant: read the visit prescriptions, then the
 * three independently idempotent write steps (draft, review, confirm).
 *
 * <p>Each step receives its own derived idempotency key from the caller
 * ({@code agent:{pendingActionId}:rx:draft|review|confirm}) so a retry never duplicates a step.</p>
 */
@Component
public class AiPrescriptionClient extends AiDownstreamClient {

    public AiPrescriptionClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        super(restClient, serviceTokenProvider, objectMapper, "prescription-service");
    }

    public List<PrescriptionView> getPrescriptionsByVisit(Long visitCaseId, InternalActorEnvelope actor,
            String traceId) {
        JsonNode data = data(get("/api/internal/prescription/by-visit/" + visitCaseId, "prescription.read",
                actor, traceId));
        return toList(data, PrescriptionView.class);
    }

    public DraftResult saveDraft(AiSaveDraftRequest request, String idempotencyKey, String traceId) {
        requireIdempotencyKey(idempotencyKey);
        JsonNode data = data(post("/api/internal/prescription/ai-save-draft", "prescription.ai.save",
                request == null ? null : request.actor(), traceId, idempotencyKey, request));
        return toObject(data, DraftResult.class);
    }

    public ReviewView saveReview(AiSaveReviewRequest request, String idempotencyKey, String traceId) {
        requireIdempotencyKey(idempotencyKey);
        JsonNode data = data(post("/api/internal/prescription/ai-save-review", "prescription.ai.save",
                request == null ? null : request.actor(), traceId, idempotencyKey, request));
        return toObject(data, ReviewView.class);
    }

    public PrescriptionView confirm(AiConfirmRequest request, String idempotencyKey, String traceId) {
        requireIdempotencyKey(idempotencyKey);
        JsonNode data = data(post("/api/internal/prescription/ai-confirm", "prescription.ai.save",
                request == null ? null : request.actor(), traceId, idempotencyKey, request));
        return toObject(data, PrescriptionView.class);
    }

    /** Mirrors {@code AiSavePrescriptionDraftRequest}; prices are ignored downstream. */
    public record AiSaveDraftRequest(InternalActorEnvelope actor, Long visitCaseId, Long medicalOrderId,
            String diagnosisSummary, Long templateId, List<DraftItem> items) {
    }

    public record DraftItem(Long drugId, String drugName, String dosage, String usageMethod, String frequency,
            Integer durationDays, Integer quantity, BigDecimal unitPrice, String remarks) {
    }

    /** Mirrors {@code AiPrescriptionDraftResult}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DraftResult(Long prescriptionId, String prescriptionNo, Long version, String status) {
    }

    /** Mirrors {@code AiSavePrescriptionReviewRequest}. */
    public record AiSaveReviewRequest(InternalActorEnvelope actor, Long prescriptionId,
            Long prescriptionVersion, String aiRecordId, String riskLevel, String deterministicDdiRisk,
            boolean degraded, String medicationSuggestions, String interactionWarnings, String rawResult) {
    }

    /** Mirrors {@code AiConfirmPrescriptionRequest}. */
    public record AiConfirmRequest(InternalActorEnvelope actor, Long prescriptionId, Long aiReviewRecordId,
            String manualOverrideReason) {
    }

    /** Mirrors {@code PrescriptionAiReviewResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReviewView(Long id, Long prescriptionId, Long prescriptionVersion, String reviewStatus,
            String riskLevel, String medicationSuggestions, String interactionWarnings, String rawResult,
            LocalDateTime reviewedAt, LocalDateTime boundAt, Long version) {
    }

    /** Mirrors {@code PrescriptionResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PrescriptionView(Long id, String prescriptionNo, String status, Long medicalOrderId,
            Long visitCaseId, Long registrationId, Long patientId, Long doctorStaffId, Long departmentId,
            String diagnosisSummary, Long templateId, BigDecimal totalAmount, Long confirmedAiReviewId,
            String manualOverrideReason, String approvalReference, Long chargeBillId, Long version,
            List<PrescriptionLine> items, ReviewView aiReview) {
    }

    /** Mirrors {@code PrescriptionItemResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PrescriptionLine(Long id, Long drugId, String drugName, String dosage, String usageMethod,
            String frequency, Integer durationDays, Integer quantity, BigDecimal unitPrice, BigDecimal amount,
            String remarks) {
    }
}