package com.neusoft.cloudclinic.treatment.dto;

import java.util.Map;

public record UpdateArchiveReadinessRequest(
        Long visitCaseId,
        Boolean paymentCompleted,
        Boolean refundInProgress,
        Boolean medicalTechResultCompleted,
        Boolean treatmentCompleted,
        Boolean dispenseCompleted,
        Map<String, Object> sourceSnapshot) {
}
