package com.neusoft.cloudclinic.outpatient.dto;

public record MedicalRecordHomeStatusResponse(boolean hasInitialConsultation, boolean hasDiagnosis,
        boolean hasMedicalOrder, boolean archived, boolean registrationFeeLinked, boolean orderChargeLinked,
        Long registrationChargeBillId, int pendingChargeLinkCount) {
}
