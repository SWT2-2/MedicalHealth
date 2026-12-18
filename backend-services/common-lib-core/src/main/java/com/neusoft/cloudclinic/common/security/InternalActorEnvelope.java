package com.neusoft.cloudclinic.common.security;

/**
 * Trusted internal caller identity envelope propagated between services.
 *
 * <p>{@code patientId} always identifies the operator's own patient id (only set for PATIENT),
 * while {@code targetPatientId} identifies the patient the current operation acts on. The two
 * values are deliberately separated so that a patient can never act on another patient via a
 * task/chaining parameter.</p>
 */
public record InternalActorEnvelope(Long accountId, String role, Long staffId, Long patientId,
        Long targetPatientId, Long targetDoctorStaffId, String tenantId) {
}
