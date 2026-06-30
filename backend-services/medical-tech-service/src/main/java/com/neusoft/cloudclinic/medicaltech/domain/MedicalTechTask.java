package com.neusoft.cloudclinic.medicaltech.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "medical_tech_task")
public class MedicalTechTask extends BaseEntity {
    @Column(name = "task_no", nullable = false, length = 32)
    private String taskNo;
    @Enumerated(EnumType.STRING)
    @Column(name = "task_type", nullable = false, length = 32)
    private MedicalTechTaskType taskType;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private MedicalTechTaskStatus status;
    @Column(name = "medical_order_id")
    private Long medicalOrderId;
    @Column(name = "visit_case_id")
    private Long visitCaseId;
    @Column(name = "registration_id")
    private Long registrationId;
    @Column(name = "patient_id", nullable = false)
    private Long patientId;
    @Column(name = "doctor_staff_id")
    private Long doctorStaffId;
    @Column(name = "doctor_profile_id")
    private Long doctorProfileId;
    @Column(name = "department_id")
    private Long departmentId;
    @Column(name = "department_name", length = 128)
    private String departmentName;
    @Column(name = "charge_bill_id", nullable = false)
    private Long chargeBillId;
    @Column(name = "payment_record_id", nullable = false)
    private Long paymentRecordId;
    @Column(name = "item_id")
    private Long itemId;
    @Column(name = "item_name", nullable = false, length = 256)
    private String itemName;
    @Column(name = "sample_collected_at")
    private LocalDateTime sampleCollectedAt;
    @Column(name = "sample_collector_staff_id")
    private Long sampleCollectorStaffId;
    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;
    @Column(name = "accepted_by_staff_id")
    private Long acceptedByStaffId;
    @Column(name = "started_at")
    private LocalDateTime startedAt;
    @Column(name = "started_by_staff_id")
    private Long startedByStaffId;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    @Column(name = "completed_by_staff_id")
    private Long completedByStaffId;
    @Column(name = "execution_summary", length = 2000)
    private String executionSummary;

    public boolean requiresSample() {
        return taskType == MedicalTechTaskType.LAB_TEST;
    }

    public String getTaskNo() { return taskNo; }
    public void setTaskNo(String taskNo) { this.taskNo = taskNo; }
    public MedicalTechTaskType getTaskType() { return taskType; }
    public void setTaskType(MedicalTechTaskType taskType) { this.taskType = taskType; }
    public MedicalTechTaskStatus getStatus() { return status; }
    public void setStatus(MedicalTechTaskStatus status) { this.status = status; }
    public Long getMedicalOrderId() { return medicalOrderId; }
    public void setMedicalOrderId(Long medicalOrderId) { this.medicalOrderId = medicalOrderId; }
    public Long getVisitCaseId() { return visitCaseId; }
    public void setVisitCaseId(Long visitCaseId) { this.visitCaseId = visitCaseId; }
    public Long getRegistrationId() { return registrationId; }
    public void setRegistrationId(Long registrationId) { this.registrationId = registrationId; }
    public Long getPatientId() { return patientId; }
    public void setPatientId(Long patientId) { this.patientId = patientId; }
    public Long getDoctorStaffId() { return doctorStaffId; }
    public void setDoctorStaffId(Long doctorStaffId) { this.doctorStaffId = doctorStaffId; }
    public Long getDoctorProfileId() { return doctorProfileId; }
    public void setDoctorProfileId(Long doctorProfileId) { this.doctorProfileId = doctorProfileId; }
    public Long getDepartmentId() { return departmentId; }
    public void setDepartmentId(Long departmentId) { this.departmentId = departmentId; }
    public String getDepartmentName() { return departmentName; }
    public void setDepartmentName(String departmentName) { this.departmentName = departmentName; }
    public Long getChargeBillId() { return chargeBillId; }
    public void setChargeBillId(Long chargeBillId) { this.chargeBillId = chargeBillId; }
    public Long getPaymentRecordId() { return paymentRecordId; }
    public void setPaymentRecordId(Long paymentRecordId) { this.paymentRecordId = paymentRecordId; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public LocalDateTime getSampleCollectedAt() { return sampleCollectedAt; }
    public void setSampleCollectedAt(LocalDateTime sampleCollectedAt) { this.sampleCollectedAt = sampleCollectedAt; }
    public Long getSampleCollectorStaffId() { return sampleCollectorStaffId; }
    public void setSampleCollectorStaffId(Long sampleCollectorStaffId) { this.sampleCollectorStaffId = sampleCollectorStaffId; }
    public LocalDateTime getAcceptedAt() { return acceptedAt; }
    public void setAcceptedAt(LocalDateTime acceptedAt) { this.acceptedAt = acceptedAt; }
    public Long getAcceptedByStaffId() { return acceptedByStaffId; }
    public void setAcceptedByStaffId(Long acceptedByStaffId) { this.acceptedByStaffId = acceptedByStaffId; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public Long getStartedByStaffId() { return startedByStaffId; }
    public void setStartedByStaffId(Long startedByStaffId) { this.startedByStaffId = startedByStaffId; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public Long getCompletedByStaffId() { return completedByStaffId; }
    public void setCompletedByStaffId(Long completedByStaffId) { this.completedByStaffId = completedByStaffId; }
    public String getExecutionSummary() { return executionSummary; }
    public void setExecutionSummary(String executionSummary) { this.executionSummary = executionSummary; }
}
