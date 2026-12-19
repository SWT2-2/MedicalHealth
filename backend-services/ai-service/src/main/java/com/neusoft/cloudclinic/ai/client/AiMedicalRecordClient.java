package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * medical-record-service access for the medical record assistant: the pure read-only archive
 * readiness preview and the state-driven save-and-archive call.
 */
@Component
public class AiMedicalRecordClient extends AiDownstreamClient {

    public AiMedicalRecordClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        super(restClient, serviceTokenProvider, objectMapper, "medical-record-service");
    }

    public ArchiveReadinessPreview previewArchiveReadiness(Long visitCaseId, InternalActorEnvelope actor,
            String traceId) {
        JsonNode data = data(get("/api/internal/medical-record/visit-cases/" + visitCaseId
                + "/archive-readiness-preview", "medical-record.ai.archive", actor, traceId));
        return toObject(data, ArchiveReadinessPreview.class);
    }

    public SaveAndArchiveResult saveAndArchive(AiSaveAndArchiveRequest request, String idempotencyKey,
            String traceId) {
        requireIdempotencyKey(idempotencyKey);
        JsonNode data = data(post("/api/internal/medical-record/ai-save-and-archive",
                "medical-record.ai.archive", request == null ? null : request.actor(), traceId, idempotencyKey,
                request));
        return toObject(data, SaveAndArchiveResult.class);
    }

    /** Mirrors {@code AiSaveAndArchiveRequest}; the eight content fields stay nested. */
    public record AiSaveAndArchiveRequest(InternalActorEnvelope actor, Long visitCaseId,
            MedicalRecordContent content, String operation, Long expectedRecordId, Long expectedVersion) {
        public AiSaveAndArchiveRequest(InternalActorEnvelope actor, Long visitCaseId, MedicalRecordContent content) {
            this(actor, visitCaseId, content, "CREATE_AND_ARCHIVE", null, null);
        }
    }

    /** Mirrors {@code MedicalRecordContentRequest} exactly (eight real fields). */
    public record MedicalRecordContent(String chiefComplaint, String presentIllness, String pastHistory,
            String physicalExam, String auxiliaryExamSummary, String treatmentSummary, String diagnosis,
            String treatmentAdvice) {
    }

    /** Mirrors {@code ArchiveReadinessPreviewResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ArchiveReadinessPreview(Long visitCaseId, boolean recordConfirmed, Long recordId,
            String recordNo, String recordStatus, String archiveStatus, Long archiveId, String archiveNo,
            List<ArchiveIssue> externalBlocking, List<ArchiveIssue> warnings, Long recordVersion) {
    }

    /** Mirrors {@code AiSaveAndArchiveResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SaveAndArchiveResult(String status, Long visitCaseId, Long recordId, String recordNo,
            Long archiveId, String archiveNo, List<ArchiveIssue> blocking, List<ArchiveIssue> warnings,
            boolean savedNow, Long recordVersion) {
    }

    /** Mirrors {@code ArchiveIssueResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ArchiveIssue(String severity, String code, String message) {
    }
}
