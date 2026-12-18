package com.neusoft.cloudclinic.prescription.dto;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Internal AI prescription draft request.
 *
 * <p>There is deliberately no {@code patientId}/{@code doctorStaffId}/{@code registrationId}
 * field: all of them are resolved server-side from {@code visitCaseId} so the model can never
 * prescribe for another patient or doctor. Unit prices supplied by the model are ignored and
 * always overwritten with the catalog price.</p>
 */
public record AiSavePrescriptionDraftRequest(
        InternalActorEnvelope actor,
        @NotNull Long visitCaseId,
        Long medicalOrderId,
        String diagnosisSummary,
        Long templateId,
        @Valid @NotEmpty List<PrescriptionItemRequest> items) {
}