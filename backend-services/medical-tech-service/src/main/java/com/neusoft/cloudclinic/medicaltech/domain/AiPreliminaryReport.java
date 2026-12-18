package com.neusoft.cloudclinic.medicaltech.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "ai_preliminary_report")
public class AiPreliminaryReport extends BaseEntity {
    @Column(name = "task_id", nullable = false)
    private Long taskId;
    @Column(name = "report_content", nullable = false, columnDefinition = "TEXT")
    private String reportContent;
    @Column(name = "source", length = 64)
    private String source;
    @Column(name = "ai_record_id")
    private Long aiRecordId;
    @Column(name = "ai_record_no", length = 64)
    private String aiRecordNo;
    @Column(name = "ai_scenario", length = 64)
    private String aiScenario;
    @Column(name = "structured_result_json", length = 4000)
    private String structuredResultJson;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private AiReportStatus status;
    @Column(name = "review_comment", length = 1000)
    private String reviewComment;
    @Column(name = "reviewed_by_staff_id")
    private Long reviewedByStaffId;
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getReportContent() { return reportContent; }
    public void setReportContent(String reportContent) { this.reportContent = reportContent; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Long getAiRecordId() { return aiRecordId; }
    public void setAiRecordId(Long aiRecordId) { this.aiRecordId = aiRecordId; }
    public String getAiRecordNo() { return aiRecordNo; }
    public void setAiRecordNo(String aiRecordNo) { this.aiRecordNo = aiRecordNo; }
    public String getAiScenario() { return aiScenario; }
    public void setAiScenario(String aiScenario) { this.aiScenario = aiScenario; }
    public String getStructuredResultJson() { return structuredResultJson; }
    public void setStructuredResultJson(String structuredResultJson) { this.structuredResultJson = structuredResultJson; }
    public AiReportStatus getStatus() { return status; }
    public void setStatus(AiReportStatus status) { this.status = status; }
    public String getReviewComment() { return reviewComment; }
    public void setReviewComment(String reviewComment) { this.reviewComment = reviewComment; }
    public Long getReviewedByStaffId() { return reviewedByStaffId; }
    public void setReviewedByStaffId(Long reviewedByStaffId) { this.reviewedByStaffId = reviewedByStaffId; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
