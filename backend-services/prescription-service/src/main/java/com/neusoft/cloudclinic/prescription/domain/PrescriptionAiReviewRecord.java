package com.neusoft.cloudclinic.prescription.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "prescription_ai_review_record")
public class PrescriptionAiReviewRecord extends BaseEntity {
    @Column(name = "prescription_id", nullable = false)
    private Long prescriptionId;
    @Column(name = "prescription_version", nullable = false)
    private Long prescriptionVersion;
    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 32)
    private PrescriptionAiReviewStatus reviewStatus;
    @Column(name = "risk_level", length = 32)
    private String riskLevel;
    @Column(name = "medication_suggestions", length = 2000)
    private String medicationSuggestions;
    @Column(name = "interaction_warnings", length = 2000)
    private String interactionWarnings;
    @Lob
    @Column(name = "raw_result", columnDefinition = "LONGTEXT")
    private String rawResult;
    @Column(name = "reviewed_at", nullable = false)
    private LocalDateTime reviewedAt;
    @Column(name = "bound_at")
    private LocalDateTime boundAt;

    public Long getPrescriptionId() { return prescriptionId; }
    public void setPrescriptionId(Long prescriptionId) { this.prescriptionId = prescriptionId; }
    public Long getPrescriptionVersion() { return prescriptionVersion; }
    public void setPrescriptionVersion(Long prescriptionVersion) { this.prescriptionVersion = prescriptionVersion; }
    public PrescriptionAiReviewStatus getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(PrescriptionAiReviewStatus reviewStatus) { this.reviewStatus = reviewStatus; }
    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }
    public String getMedicationSuggestions() { return medicationSuggestions; }
    public void setMedicationSuggestions(String medicationSuggestions) { this.medicationSuggestions = medicationSuggestions; }
    public String getInteractionWarnings() { return interactionWarnings; }
    public void setInteractionWarnings(String interactionWarnings) { this.interactionWarnings = interactionWarnings; }
    public String getRawResult() { return rawResult; }
    public void setRawResult(String rawResult) { this.rawResult = rawResult; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public LocalDateTime getBoundAt() { return boundAt; }
    public void setBoundAt(LocalDateTime boundAt) { this.boundAt = boundAt; }
}
