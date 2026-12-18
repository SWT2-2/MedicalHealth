package com.neusoft.cloudclinic.outpatient.dto;

import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;
import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import java.util.List;

/**
 * Read-only clinical aggregate consumed by internal AI assistants. Only real stored fields are
 * exposed; allergy/past-history data is fetched from patient-service by the caller.
 */
public record ClinicalBundleResponse(Long visitCaseId, Long patientId, String patientName, Long doctorStaffId,
        Long departmentId, VisitCaseStatus status, InitialConsultationSummary initialConsultation,
        List<DiagnosisSummary> diagnoses, List<MedicalOrderSummary> medicalOrders) {

    public record InitialConsultationSummary(String chiefComplaint, String presentIllness, String physicalExam) {
    }

    public record DiagnosisSummary(String diagnosisCode, String diagnosisName, boolean primaryDiagnosis) {
    }

    public record MedicalOrderSummary(MedicalOrderType orderType, String itemName, Integer quantity,
            String instructions) {
    }
}
