package com.neusoft.cloudclinic.medicalrecord.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record GenerateMedicalRecordRequest(
        @NotNull Long visitCaseId,
        @NotNull Long patientId,
        String patientName,
        Long doctorStaffId,
        Long departmentId,
        String aiRecordId,
        String aiStreamSessionId,
        String sourceSnapshot,
        Boolean ragHit,
        Boolean aiDegraded,
        @Valid MedicalRecordContentRequest content) {
}
