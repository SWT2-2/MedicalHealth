package com.neusoft.cloudclinic.outpatient.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "ai_suggestion_draft")
public class AiSuggestionDraft extends BaseEntity {
    @Column(name = "visit_case_id", nullable = false)
    private Long visitCaseId;
    @Enumerated(EnumType.STRING)
    @Column(name = "suggestion_type", nullable = false, length = 32)
    private SuggestionType suggestionType;
    @Column(name = "content_json", nullable = false, columnDefinition = "TEXT")
    private String contentJson;
    @Column(name = "source", length = 64)
    private String source;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private AiSuggestionStatus status;

    public Long getVisitCaseId() { return visitCaseId; }
    public void setVisitCaseId(Long visitCaseId) { this.visitCaseId = visitCaseId; }
    public SuggestionType getSuggestionType() { return suggestionType; }
    public void setSuggestionType(SuggestionType suggestionType) { this.suggestionType = suggestionType; }
    public String getContentJson() { return contentJson; }
    public void setContentJson(String contentJson) { this.contentJson = contentJson; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public AiSuggestionStatus getStatus() { return status; }
    public void setStatus(AiSuggestionStatus status) { this.status = status; }
}
