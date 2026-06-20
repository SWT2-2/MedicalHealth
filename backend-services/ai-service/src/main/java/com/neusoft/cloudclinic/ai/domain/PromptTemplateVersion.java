package com.neusoft.cloudclinic.ai.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

@Entity
@Table(name = "prompt_template_version",
        uniqueConstraints = @UniqueConstraint(name = "uk_prompt_template_version",
                columnNames = {"template_id", "template_version"}))
public class PromptTemplateVersion extends BaseEntity {

    @Column(name = "template_id", nullable = false)
    private Long templateId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    private AiScenario scenario;

    @Column(name = "template_version", nullable = false, length = 32)
    private String templateVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private PromptTemplateStatus status;

    @Column(nullable = false, length = 128)
    private String title;

    @Column(name = "variable_json", columnDefinition = "TEXT")
    private String variableJson;

    @Column(name = "output_schema_json", columnDefinition = "TEXT")
    private String outputSchemaJson;

    @Column(name = "safety_rules_json", columnDefinition = "TEXT")
    private String safetyRulesJson;

    @Column(name = "template_body", nullable = false, columnDefinition = "TEXT")
    private String templateBody;

    @Column(name = "version_note", length = 512)
    private String versionNote;

    @Column(name = "validation_report_json", columnDefinition = "TEXT")
    private String validationReportJson;

    @Column(name = "published_by", length = 64)
    private String publishedBy;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "disabled_at")
    private LocalDateTime disabledAt;

    @Column(name = "rollback_from")
    private String rollbackFrom;

    public Long getTemplateId() {
        return templateId;
    }

    public void setTemplateId(Long templateId) {
        this.templateId = templateId;
    }

    public AiScenario getScenario() {
        return scenario;
    }

    public void setScenario(AiScenario scenario) {
        this.scenario = scenario;
    }

    public String getTemplateVersion() {
        return templateVersion;
    }

    public void setTemplateVersion(String templateVersion) {
        this.templateVersion = templateVersion;
    }

    public PromptTemplateStatus getStatus() {
        return status;
    }

    public void setStatus(PromptTemplateStatus status) {
        this.status = status;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getVariableJson() {
        return variableJson;
    }

    public void setVariableJson(String variableJson) {
        this.variableJson = variableJson;
    }

    public String getOutputSchemaJson() {
        return outputSchemaJson;
    }

    public void setOutputSchemaJson(String outputSchemaJson) {
        this.outputSchemaJson = outputSchemaJson;
    }

    public String getSafetyRulesJson() {
        return safetyRulesJson;
    }

    public void setSafetyRulesJson(String safetyRulesJson) {
        this.safetyRulesJson = safetyRulesJson;
    }

    public String getTemplateBody() {
        return templateBody;
    }

    public void setTemplateBody(String templateBody) {
        this.templateBody = templateBody;
    }

    public String getVersionNote() {
        return versionNote;
    }

    public void setVersionNote(String versionNote) {
        this.versionNote = versionNote;
    }

    public String getValidationReportJson() {
        return validationReportJson;
    }

    public void setValidationReportJson(String validationReportJson) {
        this.validationReportJson = validationReportJson;
    }

    public String getPublishedBy() {
        return publishedBy;
    }

    public void setPublishedBy(String publishedBy) {
        this.publishedBy = publishedBy;
    }

    public LocalDateTime getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(LocalDateTime publishedAt) {
        this.publishedAt = publishedAt;
    }

    public LocalDateTime getDisabledAt() {
        return disabledAt;
    }

    public void setDisabledAt(LocalDateTime disabledAt) {
        this.disabledAt = disabledAt;
    }

    public String getRollbackFrom() {
        return rollbackFrom;
    }

    public void setRollbackFrom(String rollbackFrom) {
        this.rollbackFrom = rollbackFrom;
    }
}
