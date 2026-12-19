package com.neusoft.cloudclinic.medicalrecord.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/**
 * Internal T4-3 save-and-archive request.
 *
 * <p>{@code patientId}/{@code patientName}/{@code doctorStaffId}/{@code departmentId} are never taken
 * from the caller: they are reverse looked up from {@code outpatient-service} server-side.</p>
 */
public record AiSaveAndArchiveRequest(
        InternalActorEnvelope actor,
        @NotNull Long visitCaseId,
        @Valid MedicalRecordContentRequest content,
        String operation,
        Long expectedRecordId,
        Long expectedVersion) {

    public static final String CREATE_AND_ARCHIVE = "CREATE_AND_ARCHIVE";
    public static final String ARCHIVE_EXISTING = "ARCHIVE_EXISTING";

    public AiSaveAndArchiveRequest(InternalActorEnvelope actor, Long visitCaseId, MedicalRecordContentRequest content) {
        this(actor, visitCaseId, content, null, null, null);
    }

    @JsonIgnore
    @AssertTrue(message = "病历操作类型与正文或预期记录不匹配")
    public boolean isOperationValid() {
        if (ARCHIVE_EXISTING.equals(operation)) {
            return content == null; // Missing or stale record identifiers are conflicts (409).
        }
        return (operation == null || CREATE_AND_ARCHIVE.equals(operation))
                && content != null && expectedRecordId == null && expectedVersion == null;
    }
}
