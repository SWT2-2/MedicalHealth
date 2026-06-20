package com.neusoft.cloudclinic.medicaltech.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "image_ai_analysis_record")
public class ImageAiAnalysisRecord extends BaseEntity {
    @Column(name = "task_id", nullable = false)
    private Long taskId;
    @Column(name = "image_id", nullable = false, length = 64)
    private String imageId;
    @Column(name = "finding_text", nullable = false, length = 4000)
    private String findingText;
    @Column(name = "risk_level", length = 32)
    private String riskLevel;
    @Column(name = "confidence", length = 64)
    private String confidence;
    @Column(name = "overlay_json", columnDefinition = "TEXT")
    private String overlayJson;
    @Column(name = "overlay_schema_version", length = 32)
    private String overlaySchemaVersion;
    @Column(name = "overlay_coordinate_system", length = 32)
    private String overlayCoordinateSystem;
    @Column(name = "source", length = 64)
    private String source;
    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 32)
    private AiReportStatus reviewStatus;
    @Column(name = "ai_record_id")
    private Long aiRecordId;
    @Column(name = "ai_record_no", length = 64)
    private String aiRecordNo;
    @Column(name = "structured_result_json", columnDefinition = "TEXT")
    private String structuredResultJson;
    @Column(name = "review_comment", length = 1000)
    private String reviewComment;
    @Column(name = "reviewed_by_staff_id")
    private Long reviewedByStaffId;
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getImageId() { return imageId; }
    public void setImageId(String imageId) { this.imageId = imageId; }
    public String getFindingText() { return findingText; }
    public void setFindingText(String findingText) { this.findingText = findingText; }
    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }
    public String getConfidence() { return confidence; }
    public void setConfidence(String confidence) { this.confidence = confidence; }
    public String getOverlayJson() { return overlayJson; }
    public void setOverlayJson(String overlayJson) { this.overlayJson = overlayJson; }
    public String getOverlaySchemaVersion() { return overlaySchemaVersion; }
    public void setOverlaySchemaVersion(String overlaySchemaVersion) { this.overlaySchemaVersion = overlaySchemaVersion; }
    public String getOverlayCoordinateSystem() { return overlayCoordinateSystem; }
    public void setOverlayCoordinateSystem(String overlayCoordinateSystem) { this.overlayCoordinateSystem = overlayCoordinateSystem; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public AiReportStatus getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(AiReportStatus reviewStatus) { this.reviewStatus = reviewStatus; }
    public Long getAiRecordId() { return aiRecordId; }
    public void setAiRecordId(Long aiRecordId) { this.aiRecordId = aiRecordId; }
    public String getAiRecordNo() { return aiRecordNo; }
    public void setAiRecordNo(String aiRecordNo) { this.aiRecordNo = aiRecordNo; }
    public String getStructuredResultJson() { return structuredResultJson; }
    public void setStructuredResultJson(String structuredResultJson) { this.structuredResultJson = structuredResultJson; }
    public String getReviewComment() { return reviewComment; }
    public void setReviewComment(String reviewComment) { this.reviewComment = reviewComment; }
    public Long getReviewedByStaffId() { return reviewedByStaffId; }
    public void setReviewedByStaffId(Long reviewedByStaffId) { this.reviewedByStaffId = reviewedByStaffId; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
