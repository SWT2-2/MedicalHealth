package com.neusoft.cloudclinic.medicalrecord.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record SaveMedicalRecordRequest(
        Long draftId,
        @NotNull Long visitCaseId,
        @NotNull Long patientId,
        String patientName,
        Long doctorStaffId,
        Long departmentId,
        @Valid MedicalRecordContentRequest content) {
}
