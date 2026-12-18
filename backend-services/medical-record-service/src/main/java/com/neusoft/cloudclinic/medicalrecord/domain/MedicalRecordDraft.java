package com.neusoft.cloudclinic.medicalrecord.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "medical_record_draft")
public class MedicalRecordDraft extends BaseEntity {
    @Column(name = "draft_no", nullable = false, length = 32)
    private String draftNo;
    @Column(name = "visit_case_id", nullable = false)
    private Long visitCaseId;
    @Column(name = "patient_id", nullable = false)
    private Long patientId;
    @Column(name = "doctor_staff_id")
    private Long doctorStaffId;
    @Column(name = "department_id")
    private Long departmentId;
    @Column(name = "ai_record_id", length = 64)
    private String aiRecordId;
    @Column(name = "ai_stream_session_id", length = 64)
    private String aiStreamSessionId;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private MedicalRecordDraftStatus status;
    @Column(name = "chief_complaint", length = 2000)
    private String chiefComplaint;
    @Column(name = "present_illness")
    private String presentIllness;
    @Column(name = "past_history")
    private String pastHistory;
    @Column(name = "physical_exam")
    private String physicalExam;
    @Column(name = "auxiliary_exam_summary")
    private String auxiliaryExamSummary;
    @Column(name = "treatment_summary")
    private String treatmentSummary;
    @Column(name = "diagnosis", length = 512)
    private String diagnosis;
    @Column(name = "treatment_advice")
    private String treatmentAdvice;
    @Column(name = "source_snapshot")
    private String sourceSnapshot;
    @Column(name = "rag_hit")
    private Boolean ragHit;
    @Column(name = "ai_degraded")
    private Boolean aiDegraded;
    @Column(name = "final_written_at")
    private LocalDateTime finalWrittenAt;

    public String getDraftNo() { return draftNo; }
    public void setDraftNo(String draftNo) { this.draftNo = draftNo; }
    public Long getVisitCaseId() { return visitCaseId; }
    public void setVisitCaseId(Long visitCaseId) { this.visitCaseId = visitCaseId; }
    public Long getPatientId() { return patientId; }
    public void setPatientId(Long patientId) { this.patientId = patientId; }
    public Long getDoctorStaffId() { return doctorStaffId; }
    public void setDoctorStaffId(Long doctorStaffId) { this.doctorStaffId = doctorStaffId; }
    public Long getDepartmentId() { return departmentId; }
    public void setDepartmentId(Long departmentId) { this.departmentId = departmentId; }
    public String getAiRecordId() { return aiRecordId; }
    public void setAiRecordId(String aiRecordId) { this.aiRecordId = aiRecordId; }
    public String getAiStreamSessionId() { return aiStreamSessionId; }
    public void setAiStreamSessionId(String aiStreamSessionId) { this.aiStreamSessionId = aiStreamSessionId; }
    public MedicalRecordDraftStatus getStatus() { return status; }
    public void setStatus(MedicalRecordDraftStatus status) { this.status = status; }
    public String getChiefComplaint() { return chiefComplaint; }
    public void setChiefComplaint(String chiefComplaint) { this.chiefComplaint = chiefComplaint; }
    public String getPresentIllness() { return presentIllness; }
    public void setPresentIllness(String presentIllness) { this.presentIllness = presentIllness; }
    public String getPastHistory() { return pastHistory; }
    public void setPastHistory(String pastHistory) { this.pastHistory = pastHistory; }
    public String getPhysicalExam() { return physicalExam; }
    public void setPhysicalExam(String physicalExam) { this.physicalExam = physicalExam; }
    public String getAuxiliaryExamSummary() { return auxiliaryExamSummary; }
    public void setAuxiliaryExamSummary(String auxiliaryExamSummary) { this.auxiliaryExamSummary = auxiliaryExamSummary; }
    public String getTreatmentSummary() { return treatmentSummary; }
    public void setTreatmentSummary(String treatmentSummary) { this.treatmentSummary = treatmentSummary; }
    public String getDiagnosis() { return diagnosis; }
    public void setDiagnosis(String diagnosis) { this.diagnosis = diagnosis; }
    public String getTreatmentAdvice() { return treatmentAdvice; }
    public void setTreatmentAdvice(String treatmentAdvice) { this.treatmentAdvice = treatmentAdvice; }
    public String getSourceSnapshot() { return sourceSnapshot; }
    public void setSourceSnapshot(String sourceSnapshot) { this.sourceSnapshot = sourceSnapshot; }
    public Boolean getRagHit() { return ragHit; }
    public void setRagHit(Boolean ragHit) { this.ragHit = ragHit; }
    public Boolean getAiDegraded() { return aiDegraded; }
    public void setAiDegraded(Boolean aiDegraded) { this.aiDegraded = aiDegraded; }
    public LocalDateTime getFinalWrittenAt() { return finalWrittenAt; }
    public void setFinalWrittenAt(LocalDateTime finalWrittenAt) { this.finalWrittenAt = finalWrittenAt; }
}
