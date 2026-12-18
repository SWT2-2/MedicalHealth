package com.neusoft.cloudclinic.medicalrecord.dto;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Internal T4-3 save-and-archive request.
 *
 * <p>Only the visit case, the trusted actor and the eight real medical record fields are accepted.
 * {@code patientId}/{@code patientName}/{@code doctorStaffId}/{@code departmentId} are never taken
 * from the caller: they are reverse looked up from {@code outpatient-service} server-side.</p>
 */
public record AiSaveAndArchiveRequest(
        InternalActorEnvelope actor,
        @NotNull Long visitCaseId,
        @Valid @NotNull MedicalRecordContentRequest content) {
}