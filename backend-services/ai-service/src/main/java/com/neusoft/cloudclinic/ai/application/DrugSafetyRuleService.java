package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DrugSafetyRuleService {

    public record MedicationItem(String medicineCode, String genericName) {
    }

    public record DrugSafetyFinding(
            String ruleCode,
            String ruleType,
            DrugRiskLevel riskLevel,
            String warningMessage,
            String clinicalAdvice,
            List<String> matchedMedicineCodes,
            List<String> matchedGenericNames
    ) {
    }

    private final AiDrugSafetyRuleRepository ruleRepository;

    public DrugSafetyRuleService(AiDrugSafetyRuleRepository ruleRepository) {
        this.ruleRepository = ruleRepository;
    }

    @Transactional(readOnly = true)
    public List<DrugSafetyFinding> checkMedications(List<MedicationItem> medications, String allergyHistory) {
        List<MedicationItem> items = (medications == null ? List.<MedicationItem>of() : medications).stream()
                .filter(this::usableItem)
                .toList();
        List<AiDrugSafetyRule> rules = ruleRepository.findByEnabledTrueOrderByRuleCodeAsc();
        List<DrugSafetyFinding> findings = new ArrayList<>();
        for (AiDrugSafetyRule rule : rules) {
            if (rule == null || !rule.isEnabled() || rule.getRiskLevel() == null) {
                continue;
            }
            if (isAllergyRule(rule)) {
                List<MedicationItem> matched = matchedAllergyItems(rule, items, allergyHistory);
                if (!matched.isEmpty()) {
                    findings.add(finding(rule, matched));
                }
            } else {
                List<MedicationItem> matched = matchedInteractionItems(rule, items);
                if (!matched.isEmpty()) {
                    findings.add(finding(rule, matched));
                }
            }
        }
        findings.sort(Comparator.comparingInt((DrugSafetyFinding finding) -> finding.riskLevel().rank())
                .reversed()
                .thenComparing(DrugSafetyFinding::ruleCode));
        return findings;
    }

    public DrugRiskLevel highestRisk(List<DrugSafetyFinding> findings) {
        if (findings == null || findings.isEmpty()) {
            return DrugRiskLevel.LOW;
        }
        return findings.stream()
                .map(DrugSafetyFinding::riskLevel)
                .filter(java.util.Objects::nonNull)
                .max(Comparator.comparingInt(DrugRiskLevel::rank))
                .orElse(DrugRiskLevel.LOW);
    }

    private boolean isAllergyRule(AiDrugSafetyRule rule) {
        return "ALLERGY".equalsIgnoreCase(rule.getRuleType());
    }

    private List<MedicationItem> matchedAllergyItems(AiDrugSafetyRule rule, List<MedicationItem> items,
            String allergyHistory) {
        String keyword = rule.getAllergyKeyword();
        if (keyword == null || keyword.isBlank() || allergyHistory == null || allergyHistory.isBlank()) {
            return List.of();
        }
        String normalizedHistory = allergyHistory.toLowerCase(Locale.ROOT);
        if (!normalizedHistory.contains(keyword.trim().toLowerCase(Locale.ROOT))) {
            return List.of();
        }
        return items.stream()
                .filter(item -> matchesSide(rule, true, item) || matchesSide(rule, false, item))
                .toList();
    }

    private List<MedicationItem> matchedInteractionItems(AiDrugSafetyRule rule, List<MedicationItem> items) {
        for (int i = 0; i < items.size(); i++) {
            for (int j = 0; j < items.size(); j++) {
                if (i == j) {
                    continue;
                }
                MedicationItem left = items.get(i);
                MedicationItem right = items.get(j);
                if (matchesSide(rule, true, left) && matchesSide(rule, false, right)) {
                    return List.of(left, right);
                }
                if (matchesSide(rule, true, right) && matchesSide(rule, false, left)) {
                    return List.of(right, left);
                }
            }
        }
        return List.of();
    }

    private boolean matchesSide(AiDrugSafetyRule rule, boolean sideA, MedicationItem item) {
        String expectedCode = sideA ? rule.getMedicineCodeA() : rule.getMedicineCodeB();
        String expectedGenericName = sideA ? rule.getGenericNameA() : rule.getGenericNameB();
        return matchesIdentifier(expectedCode, item.medicineCode())
                || matchesIdentifier(expectedGenericName, item.genericName());
    }

    private boolean matchesIdentifier(String expected, String actual) {
        if (expected == null || expected.isBlank() || actual == null || actual.isBlank()) {
            return false;
        }
        return expected.trim().equalsIgnoreCase(actual.trim());
    }

    private boolean usableItem(MedicationItem item) {
        return item != null && ((item.medicineCode() != null && !item.medicineCode().isBlank())
                || (item.genericName() != null && !item.genericName().isBlank()));
    }

    private DrugSafetyFinding finding(AiDrugSafetyRule rule, List<MedicationItem> matchedItems) {
        Set<String> codes = new LinkedHashSet<>();
        Set<String> genericNames = new LinkedHashSet<>();
        for (MedicationItem item : matchedItems) {
            if (item.medicineCode() != null && !item.medicineCode().isBlank()) {
                codes.add(item.medicineCode().trim());
            }
            if (item.genericName() != null && !item.genericName().isBlank()) {
                genericNames.add(item.genericName().trim());
            }
        }
        return new DrugSafetyFinding(rule.getRuleCode(), rule.getRuleType(), rule.getRiskLevel(),
                rule.getWarningMessage(), rule.getClinicalAdvice(), List.copyOf(codes), List.copyOf(genericNames));
    }
}
