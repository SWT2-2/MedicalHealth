package com.neusoft.cloudclinic.medicalrecord.application.graph;

import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import com.neusoft.cloudclinic.medicalrecord.dto.ClinicalGraphPreviewRequest;

/**
 * Normalized, immutable view of the eight medical record fields plus the response source. It is
 * the single input contract of {@link ClinicalKnowledgeGraphService#analyze(ClinicalGraphInput)}.
 */
public record ClinicalGraphInput(
        String source,
        Long recordId,
        String recordNo,
        String chiefComplaint,
        String presentIllness,
        String pastHistory,
        String physicalExam,
        String auxiliaryExamSummary,
        String treatmentSummary,
        String diagnosis,
        String treatmentAdvice) {

    public static final String SOURCE_SAVED_RECORD = "SAVED_RECORD";
    public static final String SOURCE_DRAFT_PREVIEW = "DRAFT_PREVIEW";

    public static ClinicalGraphInput fromRecord(MedicalRecord record) {
        if (record == null) {
            return empty(SOURCE_SAVED_RECORD, null, null);
        }
        return new ClinicalGraphInput(SOURCE_SAVED_RECORD, record.getId(), record.getRecordNo(),
                record.getChiefComplaint(), record.getPresentIllness(), record.getPastHistory(),
                record.getPhysicalExam(), record.getAuxiliaryExamSummary(), record.getTreatmentSummary(),
                record.getDiagnosis(), record.getTreatmentAdvice());
    }

    public static ClinicalGraphInput fromPreviewRequest(ClinicalGraphPreviewRequest request) {
        if (request == null) {
            return empty(SOURCE_DRAFT_PREVIEW, null, null);
        }
        return new ClinicalGraphInput(SOURCE_DRAFT_PREVIEW, null, null,
                request.chiefComplaint(), request.presentIllness(), request.pastHistory(),
                request.physicalExam(), request.auxiliaryExamSummary(), request.treatmentSummary(),
                request.diagnosis(), request.treatmentAdvice());
    }

    private static ClinicalGraphInput empty(String source, Long recordId, String recordNo) {
        return new ClinicalGraphInput(source, recordId, recordNo, null, null, null, null, null, null, null, null);
    }
}
