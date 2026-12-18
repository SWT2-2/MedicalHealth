package com.neusoft.cloudclinic.ai.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "ai_drug_safety_rule",
        uniqueConstraints = @UniqueConstraint(name = "uk_ai_drug_safety_rule_code", columnNames = "rule_code"),
        indexes = {
                @Index(name = "idx_ai_drug_safety_rule_type", columnList = "rule_type,enabled"),
                @Index(name = "idx_ai_drug_safety_rule_medicine_a", columnList = "medicine_code_a"),
                @Index(name = "idx_ai_drug_safety_rule_medicine_b", columnList = "medicine_code_b")
        })
public class AiDrugSafetyRule extends BaseEntity {

    @Column(name = "rule_code", nullable = false, length = 64)
    private String ruleCode;

    @Column(name = "rule_type", nullable = false, length = 32)
    private String ruleType;

    @Column(name = "medicine_code_a", length = 64)
    private String medicineCodeA;

    @Column(name = "generic_name_a", length = 128)
    private String genericNameA;

    @Column(name = "medicine_code_b", length = 64)
    private String medicineCodeB;

    @Column(name = "generic_name_b", length = 128)
    private String genericNameB;

    @Column(name = "allergy_keyword", length = 128)
    private String allergyKeyword;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 32)
    private DrugRiskLevel riskLevel;

    @Column(name = "warning_message", nullable = false, columnDefinition = "TEXT")
    private String warningMessage;

    @Column(name = "clinical_advice", columnDefinition = "TEXT")
    private String clinicalAdvice;

    @Column(nullable = false)
    private boolean enabled = true;

    public String getRuleCode() {
        return ruleCode;
    }

    public void setRuleCode(String ruleCode) {
        this.ruleCode = ruleCode;
    }

    public String getRuleType() {
        return ruleType;
    }

    public void setRuleType(String ruleType) {
        this.ruleType = ruleType;
    }

    public String getMedicineCodeA() {
        return medicineCodeA;
    }

    public void setMedicineCodeA(String medicineCodeA) {
        this.medicineCodeA = medicineCodeA;
    }

    public String getGenericNameA() {
        return genericNameA;
    }

    public void setGenericNameA(String genericNameA) {
        this.genericNameA = genericNameA;
    }

    public String getMedicineCodeB() {
        return medicineCodeB;
    }

    public void setMedicineCodeB(String medicineCodeB) {
        this.medicineCodeB = medicineCodeB;
    }

    public String getGenericNameB() {
        return genericNameB;
    }

    public void setGenericNameB(String genericNameB) {
        this.genericNameB = genericNameB;
    }

    public String getAllergyKeyword() {
        return allergyKeyword;
    }

    public void setAllergyKeyword(String allergyKeyword) {
        this.allergyKeyword = allergyKeyword;
    }

    public DrugRiskLevel getRiskLevel() {
        return riskLevel;
    }

    public void setRiskLevel(DrugRiskLevel riskLevel) {
        this.riskLevel = riskLevel;
    }

    public String getWarningMessage() {
        return warningMessage;
    }

    public void setWarningMessage(String warningMessage) {
        this.warningMessage = warningMessage;
    }

    public String getClinicalAdvice() {
        return clinicalAdvice;
    }

    public void setClinicalAdvice(String clinicalAdvice) {
        this.clinicalAdvice = clinicalAdvice;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
