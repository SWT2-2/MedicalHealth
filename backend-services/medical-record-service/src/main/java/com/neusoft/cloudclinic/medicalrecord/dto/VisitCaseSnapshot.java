package com.neusoft.cloudclinic.medicalrecord.dto;

import java.time.LocalDate;

public record VisitCaseSnapshot(
        Long id,
        String visitNo,
        Long registrationId,
        Long patientId,
        String patientName,
        Long departmentId,
        String departmentName,
        Long doctorProfileId,
        Long doctorStaffId,
        String doctorName,
        LocalDate appointmentDate,
        Long chargeBillId,
        String status,
        Long version) {
}
