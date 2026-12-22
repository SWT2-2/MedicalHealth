package com.neusoft.cloudclinic.prescription.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Preview request for the deterministic 5-dimension CDSS engine.
 *
 * <p>{@code visitCaseId} is optional; when present the server verifies the visit case through
 * outpatient-service (and, for doctors, its ownership) to resolve the patient and the clinical
 * reference date. The request never carries patient demographics or allergy text.</p>
 */
public record PrescriptionCdssPreviewRequest(
        Long visitCaseId,
        @Size(max = 500) String diagnosisSummary,
        @NotEmpty @Size(max = 50) List<@Valid CdssDrugItemRequest> items) {
}
