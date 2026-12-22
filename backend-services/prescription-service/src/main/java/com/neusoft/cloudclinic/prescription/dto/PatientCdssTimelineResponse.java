package com.neusoft.cloudclinic.prescription.dto;

import java.util.List;

/**
 * Patient-facing projection of the CDSS assessment.
 *
 * <p>This is a separate physical DTO on purpose: it has no fields for diagnosis, prescriber remarks,
 * radar scores, the safety graph or any internal rule warning, so serializing it for the patient's
 * own prescription can never leak clinician-only content. Only the medication timeline, the
 * unscheduled (PRN / topical) items, the plain-language summary and the advisory disclaimer are
 * exposed.</p>
 */
public record PatientCdssTimelineResponse(
        Long prescriptionId,
        String analysisSource,
        String ruleVersion,
        String asOf,
        boolean advisoryOnly,
        String overallRiskLevel,
        String scheduleStatus,
        String windowStart,
        String windowEnd,
        List<PatientSlot> timelineSlots,
        List<PatientUnscheduled> unscheduledItems,
        String patientSummaryText,
        String disclaimer) {

    public record PatientSlot(String slotLabel, int minuteOfDay, String displayTime, List<PatientSlotEntry> items) {
    }

    public record PatientSlotEntry(String drugName, String dosage, String usageMethod, String frequency) {
    }

    public record PatientUnscheduled(String drugName, String dosage, String frequency, String reason) {
    }
}
