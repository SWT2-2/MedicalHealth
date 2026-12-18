package com.neusoft.cloudclinic.medicalrecord.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "medical_record")
public class MedicalRecord extends BaseEntity {
    @Column(name = "record_no", nullable = false, length = 32)
    private String recordNo;
    @Column(name = "draft_id")
    private Long draftId;
    @Column(name = "visit_case_id", nullable = false)
    private Long visitCaseId;
    @Column(name = "patient_id", nullable = false)
    private Long patientId;
    @Column(name = "patient_name", length = 64)
    private String patientName;
    @Column(name = "doctor_staff_id")
    private Long doctorStaffId;
    @Column(name = "department_id")
    private Long departmentId;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private MedicalRecordStatus status;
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
    @Column(name = "confirmed_by_staff_id")
    private Long confirmedByStaffId;
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    public String getRecordNo() { return recordNo; }
    public void setRecordNo(String recordNo) { this.recordNo = recordNo; }
    public Long getDraftId() { return draftId; }
    public void setDraftId(Long draftId) { this.draftId = draftId; }
    public Long getVisitCaseId() { return visitCaseId; }
    public void setVisitCaseId(Long visitCaseId) { this.visitCaseId = visitCaseId; }
    public Long getPatientId() { return patientId; }
    public void setPatientId(Long patientId) { this.patientId = patientId; }
    public String getPatientName() { return patientName; }
    public void setPatientName(String patientName) { this.patientName = patientName; }
    public Long getDoctorStaffId() { return doctorStaffId; }
    public void setDoctorStaffId(Long doctorStaffId) { this.doctorStaffId = doctorStaffId; }
    public Long getDepartmentId() { return departmentId; }
    public void setDepartmentId(Long departmentId) { this.departmentId = departmentId; }
    public MedicalRecordStatus getStatus() { return status; }
    public void setStatus(MedicalRecordStatus status) { this.status = status; }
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
    public Long getConfirmedByStaffId() { return confirmedByStaffId; }
    public void setConfirmedByStaffId(Long confirmedByStaffId) { this.confirmedByStaffId = confirmedByStaffId; }
    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(LocalDateTime confirmedAt) { this.confirmedAt = confirmedAt; }
}
