package com.neusoft.cloudclinic.prescription.application.cdss;

/**
 * Four-state assessment model used by every CDSS dimension and finding.
 *
 * <p>{@code PASS} means the rule was evaluated and no risk was detected. {@code WARN} means a
 * non-blocking risk was detected. {@code FAIL} means a clinically relevant risk was detected and
 * the prescriber must act. {@code UNASSESSABLE} means the engine deliberately refused to guess
 * because the required data (catalog entry, dose strength, demographics, allergy history, ...) is
 * missing; an unassessable dimension never contributes a radar score.</p>
 */
public enum AssessmentStatus {
    PASS,
    WARN,
    FAIL,
    UNASSESSABLE
}
