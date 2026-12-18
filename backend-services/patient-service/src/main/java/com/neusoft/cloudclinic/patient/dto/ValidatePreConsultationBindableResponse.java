package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.patient.domain.PreConsultationStatus;

/**
 * Read-only pre-check used before binding a pre-consultation session to a new registration.
 */
public record ValidatePreConsultationBindableResponse(Long sessionId, Long patientId, boolean bindable,
        String reason, Long registrationId, PreConsultationStatus status) {

    public static ValidatePreConsultationBindableResponse bindable(Long sessionId, Long patientId,
            PreConsultationStatus status) {
        return new ValidatePreConsultationBindableResponse(sessionId, patientId, true, null, null, status);
    }

    public static ValidatePreConsultationBindableResponse notBindable(Long sessionId, Long patientId,
            String reason, Long registrationId, PreConsultationStatus status) {
        return new ValidatePreConsultationBindableResponse(sessionId, patientId, false, reason, registrationId,
                status);
    }
}
