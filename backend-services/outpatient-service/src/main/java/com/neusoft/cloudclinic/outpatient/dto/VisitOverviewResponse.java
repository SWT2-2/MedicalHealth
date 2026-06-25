package com.neusoft.cloudclinic.outpatient.dto;

import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import java.time.LocalDate;

public record VisitOverviewResponse(Long visitCaseId, String visitNo, Long registrationId,
        Long patientId, String patientName, Long departmentId, String departmentName, Long doctorProfileId,
        String doctorName, LocalDate appointmentDate, VisitCaseStatus status,
        boolean hasInitialConsultation, int diagnosisCount, int orderCount) {
}
