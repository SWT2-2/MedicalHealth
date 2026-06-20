package com.neusoft.cloudclinic.catalog.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "schedule_suggestion_item")
public class ScheduleSuggestionItem extends BaseEntity {
    @Column(name = "draft_id", nullable = false)
    private Long draftId;
    @Column(name = "doctor_profile_id", nullable = false)
    private Long doctorProfileId;
    @Column(name = "staff_id", nullable = false)
    private Long staffId;
    @Column(name = "doctor_name", nullable = false, length = 128)
    private String doctorName;
    @Column(name = "department_id", nullable = false)
    private Long departmentId;
    @Column(name = "department_name", nullable = false, length = 128)
    private String departmentName;
    @Column(name = "schedule_date", nullable = false)
    private LocalDate scheduleDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "time_slot", nullable = false, length = 32)
    private ScheduleTimeSlot timeSlot;
    @Column(name = "total_quota", nullable = false)
    private Integer totalQuota;
    @Column(name = "registration_fee", precision = 10, scale = 2)
    private BigDecimal registrationFee;
    @Enumerated(EnumType.STRING)
    @Column(name = "item_status", nullable = false, length = 32)
    private ScheduleSuggestionItemStatus itemStatus = ScheduleSuggestionItemStatus.PENDING;
    @Column(name = "conflict_reason", length = 512)
    private String conflictReason;
    @Column(name = "ai_reason", length = 512)
    private String aiReason;
    @Column(name = "applied_schedule_id")
    private Long appliedScheduleId;

    public Long getDraftId() { return draftId; }
    public void setDraftId(Long draftId) { this.draftId = draftId; }
    public Long getDoctorProfileId() { return doctorProfileId; }
    public void setDoctorProfileId(Long doctorProfileId) { this.doctorProfileId = doctorProfileId; }
    public Long getStaffId() { return staffId; }
    public void setStaffId(Long staffId) { this.staffId = staffId; }
    public String getDoctorName() { return doctorName; }
    public void setDoctorName(String doctorName) { this.doctorName = doctorName; }
    public Long getDepartmentId() { return departmentId; }
    public void setDepartmentId(Long departmentId) { this.departmentId = departmentId; }
    public String getDepartmentName() { return departmentName; }
    public void setDepartmentName(String departmentName) { this.departmentName = departmentName; }
    public LocalDate getScheduleDate() { return scheduleDate; }
    public void setScheduleDate(LocalDate scheduleDate) { this.scheduleDate = scheduleDate; }
    public ScheduleTimeSlot getTimeSlot() { return timeSlot; }
    public void setTimeSlot(ScheduleTimeSlot timeSlot) { this.timeSlot = timeSlot; }
    public Integer getTotalQuota() { return totalQuota; }
    public void setTotalQuota(Integer totalQuota) { this.totalQuota = totalQuota; }
    public BigDecimal getRegistrationFee() { return registrationFee; }
    public void setRegistrationFee(BigDecimal registrationFee) { this.registrationFee = registrationFee; }
    public ScheduleSuggestionItemStatus getItemStatus() { return itemStatus; }
    public void setItemStatus(ScheduleSuggestionItemStatus itemStatus) { this.itemStatus = itemStatus; }
    public String getConflictReason() { return conflictReason; }
    public void setConflictReason(String conflictReason) { this.conflictReason = conflictReason; }
    public String getAiReason() { return aiReason; }
    public void setAiReason(String aiReason) { this.aiReason = aiReason; }
    public Long getAppliedScheduleId() { return appliedScheduleId; }
    public void setAppliedScheduleId(Long appliedScheduleId) { this.appliedScheduleId = appliedScheduleId; }
}
