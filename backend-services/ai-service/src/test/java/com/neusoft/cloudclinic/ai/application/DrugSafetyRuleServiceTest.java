package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.DrugSafetyFinding;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.MedicationItem;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class DrugSafetyRuleServiceTest {

    private static final Pattern CATALOG_MEDICINE_PATTERN = Pattern.compile(
            "'(MED-[A-Z0-9-]+)'(?:\\s+AS\\s+medicine_code)?\\s*,\\s*'([^']+)'");
    private static final Pattern MIGRATION_MEDICINE_PATTERN = Pattern.compile(
            "'(MED-[A-Z0-9-]+)'(?:\\s+AS\\s+medicine_code_[ab])?\\s*,\\s*'([^']+)'(?:\\s+AS\\s+generic_name_[ab])?");
    private static final Pattern RULE_CODE_PATTERN = Pattern.compile("'(DS-[A-Z0-9-]+)'");

    private final AiDrugSafetyRuleRepository ruleRepository = mock(AiDrugSafetyRuleRepository.class);
    private final DrugSafetyRuleService service = new DrugSafetyRuleService(ruleRepository);
    private final List<AiDrugSafetyRule> seedRules = seedRules();

    @BeforeEach
    void repositoryReturnsEnabledSeedRules() {
        when(ruleRepository.findByEnabledTrueOrderByRuleCodeAsc()).thenReturn(seedRules);
    }

    @Test
    void everySeededRuleHitsByMedicineCodeAndByGenericName() {
        for (AiDrugSafetyRule rule : seedRules) {
            if ("ALLERGY".equals(rule.getRuleType())) {
                List<DrugSafetyFinding> byCode = service.checkMedications(
                        List.of(new MedicationItem(rule.getMedicineCodeA(), null)), rule.getAllergyKeyword());
                List<DrugSafetyFinding> byGenericName = service.checkMedications(
                        List.of(new MedicationItem(null, rule.getGenericNameA())), rule.getAllergyKeyword());
                assertThat(byCode).extracting(DrugSafetyFinding::ruleCode).contains(rule.getRuleCode());
                assertThat(byGenericName).extracting(DrugSafetyFinding::ruleCode).contains(rule.getRuleCode());
                DrugSafetyFinding finding = byCode.stream()
                        .filter(item -> item.ruleCode().equals(rule.getRuleCode())).findFirst().orElseThrow();
                assertThat(finding.riskLevel()).isEqualTo(rule.getRiskLevel());
                assertThat(finding.matchedMedicineCodes()).containsExactly(rule.getMedicineCodeA());
            } else {
                List<MedicationItem> byCodes = List.of(
                        new MedicationItem(rule.getMedicineCodeA(), null),
                        new MedicationItem(rule.getMedicineCodeB(), null));
                List<MedicationItem> byGenericNames = List.of(
                        new MedicationItem(null, rule.getGenericNameA()),
                        new MedicationItem(null, rule.getGenericNameB()));
                List<MedicationItem> mixedReversed = List.of(
                        new MedicationItem(null, rule.getGenericNameB()),
                        new MedicationItem(rule.getMedicineCodeA(), null));
                assertThat(service.checkMedications(byCodes, null))
                        .extracting(DrugSafetyFinding::ruleCode).contains(rule.getRuleCode());
                assertThat(service.checkMedications(byGenericNames, null))
                        .extracting(DrugSafetyFinding::ruleCode).contains(rule.getRuleCode());
                assertThat(service.checkMedications(mixedReversed, null))
                        .extracting(DrugSafetyFinding::ruleCode).contains(rule.getRuleCode());
            }
        }
    }

    @Test
    void findingsAreSortedByRiskTierUnknownCriticalHighThenMediumThenLow() {
        List<MedicationItem> medications = List.of(
                new MedicationItem("MED-001", "阿莫西林胶囊"),
                new MedicationItem("MED-002", "布洛芬片"),
                new MedicationItem("MED-COM-002", "布洛芬缓释胶囊"),
                new MedicationItem("MED-PEDS-001", "对乙酰氨基酚混悬滴剂"),
                new MedicationItem("MED-DIG-001", "奥美拉唑肠溶胶囊"),
                new MedicationItem("MED-DIG-002", "蒙脱石散"),
                new MedicationItem("MED-COM-001", "头孢呋辛酯片"),
                new MedicationItem("MED-RESP-003", "沙丁胺醇气雾剂"),
                new MedicationItem("MED-CARD-002", "酒石酸美托洛尔片"));
        String allergyHistory = "青霉素过敏，头孢过敏，布洛芬过敏，对乙酰氨基酚过敏";

        List<DrugSafetyFinding> findings = service.checkMedications(medications, allergyHistory);

        assertThat(findings).extracting(DrugSafetyFinding::ruleCode)
                .contains("DS-ALLERGY-001", "DS-ALLERGY-002", "DS-ALLERGY-003", "DS-ALLERGY-004",
                        "DS-ALLERGY-005", "DS-DDI-001", "DS-DDI-002", "DS-DDI-003", "DS-DDI-004",
                        "DS-DDI-007", "DS-DDI-008", "DS-DDI-009", "DS-DDI-010");
        List<Integer> ranks = findings.stream().map(finding -> finding.riskLevel().rank()).toList();
        assertThat(ranks).isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(ranks).contains(3, 2, 1);
        assertThat(findings.get(0).ruleCode()).isEqualTo("DS-ALLERGY-001");
        assertThat(findings.get(0).riskLevel()).isEqualTo(DrugRiskLevel.CRITICAL);
        assertThat(findings.get(findings.size() - 1).riskLevel()).isEqualTo(DrugRiskLevel.LOW);
        assertThat(service.highestRisk(findings)).isEqualTo(DrugRiskLevel.CRITICAL);
        assertThat(DrugRiskLevel.UNKNOWN.rank()).isEqualTo(3);
        assertThat(DrugRiskLevel.HIGH.rank()).isEqualTo(3);
        assertThat(DrugRiskLevel.CRITICAL.rank()).isEqualTo(3);
        assertThat(DrugRiskLevel.MEDIUM.rank()).isEqualTo(2);
        assertThat(DrugRiskLevel.LOW.rank()).isEqualTo(1);
    }

    @Test
    void disabledRuleIsNeverReported() {
        AiDrugSafetyRule disabled = rule("DS-ALLERGY-001", "ALLERGY", "MED-001", "阿莫西林胶囊", null, null,
                "青霉素", DrugRiskLevel.CRITICAL);
        disabled.setEnabled(false);
        when(ruleRepository.findByEnabledTrueOrderByRuleCodeAsc()).thenReturn(List.of(disabled));

        List<DrugSafetyFinding> findings = service.checkMedications(
                List.of(new MedicationItem("MED-001", "阿莫西林胶囊")), "青霉素过敏");

        assertThat(findings).isEmpty();
    }

    @Test
    void migrationsSeedOnlyRealCatalogMedicinesAndAllTwentyRules() throws IOException {
        String aiMigration = readClasspath("db/migration/V9_2_0__ai_agent_tool_calling_foundation.sql");
        String catalogSql = readCatalogMigration("V1_1_0__catalog_seed_demo.sql")
                + readCatalogMigration("V1_4_0__catalog_initial_data_expansion.sql");

        Map<String, String> catalogMedicines = new LinkedHashMap<>();
        Matcher catalogMatcher = CATALOG_MEDICINE_PATTERN.matcher(catalogSql);
        while (catalogMatcher.find()) {
            catalogMedicines.put(catalogMatcher.group(1), catalogMatcher.group(2));
        }
        assertThat(catalogMedicines).isNotEmpty();

        List<String> migrationMedicinePairs = new ArrayList<>();
        Matcher migrationMatcher = MIGRATION_MEDICINE_PATTERN.matcher(aiMigration);
        while (migrationMatcher.find()) {
            migrationMedicinePairs.add(migrationMatcher.group(1) + "|" + migrationMatcher.group(2));
            assertThat(catalogMedicines)
                    .as("medicine pair %s|%s must exist in catalog seeds",
                            migrationMatcher.group(1), migrationMatcher.group(2))
                    .containsEntry(migrationMatcher.group(1), migrationMatcher.group(2));
        }
        assertThat(migrationMedicinePairs).hasSize(30);

        Set<String> migrationRuleCodes = new LinkedHashSet<>();
        Matcher ruleMatcher = RULE_CODE_PATTERN.matcher(aiMigration);
        while (ruleMatcher.find()) {
            migrationRuleCodes.add(ruleMatcher.group(1));
        }
        assertThat(migrationRuleCodes).hasSize(20)
                .containsExactlyInAnyOrderElementsOf(seedRules.stream().map(AiDrugSafetyRule::getRuleCode).toList());
    }

    private String readClasspath(String path) throws IOException {
        ClassPathResource resource = new ClassPathResource(path);
        try (InputStream stream = resource.getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String readCatalogMigration(String fileName) throws IOException {
        Path path = Path.of("..", "catalog-service", "src", "main", "resources", "db", "migration", fileName);
        if (!Files.exists(path)) {
            path = Path.of("backend-services", "catalog-service", "src", "main", "resources", "db", "migration",
                    fileName);
        }
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private List<AiDrugSafetyRule> seedRules() {
        return List.of(
                rule("DS-ALLERGY-001", "ALLERGY", "MED-001", "阿莫西林胶囊", null, null, "青霉素", DrugRiskLevel.CRITICAL),
                rule("DS-ALLERGY-002", "ALLERGY", "MED-COM-001", "头孢呋辛酯片", null, null, "头孢", DrugRiskLevel.HIGH),
                rule("DS-ALLERGY-003", "ALLERGY", "MED-002", "布洛芬片", null, null, "布洛芬", DrugRiskLevel.HIGH),
                rule("DS-ALLERGY-004", "ALLERGY", "MED-COM-002", "布洛芬缓释胶囊", null, null, "布洛芬", DrugRiskLevel.HIGH),
                rule("DS-ALLERGY-005", "ALLERGY", "MED-PEDS-001", "对乙酰氨基酚混悬滴剂", null, null, "对乙酰氨基酚", DrugRiskLevel.HIGH),
                rule("DS-ALLERGY-006", "ALLERGY", "MED-DERM-001", "氯雷他定片", null, null, "氯雷他定", DrugRiskLevel.HIGH),
                rule("DS-ALLERGY-007", "ALLERGY", "MED-RESP-001", "盐酸氨溴索口服液", null, null, "氨溴索", DrugRiskLevel.MEDIUM),
                rule("DS-ALLERGY-008", "ALLERGY", "MED-RESP-002", "孟鲁司特钠片", null, null, "孟鲁司特", DrugRiskLevel.MEDIUM),
                rule("DS-ALLERGY-009", "ALLERGY", "MED-ENT-002", "西地碘含片", null, null, "碘过敏", DrugRiskLevel.HIGH),
                rule("DS-ALLERGY-010", "ALLERGY", "MED-RESP-003", "沙丁胺醇气雾剂", null, null, "沙丁胺醇", DrugRiskLevel.MEDIUM),
                rule("DS-DDI-001", "DUPLICATE_THERAPY", "MED-002", "布洛芬片", "MED-COM-002", "布洛芬缓释胶囊", null, DrugRiskLevel.HIGH),
                rule("DS-DDI-002", "DDI", "MED-002", "布洛芬片", "MED-PEDS-001", "对乙酰氨基酚混悬滴剂", null, DrugRiskLevel.MEDIUM),
                rule("DS-DDI-003", "DDI", "MED-COM-002", "布洛芬缓释胶囊", "MED-PEDS-001", "对乙酰氨基酚混悬滴剂", null, DrugRiskLevel.MEDIUM),
                rule("DS-DDI-004", "DDI", "MED-RESP-003", "沙丁胺醇气雾剂", "MED-CARD-002", "酒石酸美托洛尔片", null, DrugRiskLevel.HIGH),
                rule("DS-DDI-005", "DDI", "MED-CARD-001", "苯磺酸氨氯地平片", "MED-CARD-002", "酒石酸美托洛尔片", null, DrugRiskLevel.MEDIUM),
                rule("DS-DDI-006", "DDI", "MED-002", "布洛芬片", "MED-CARD-001", "苯磺酸氨氯地平片", null, DrugRiskLevel.MEDIUM),
                rule("DS-DDI-007", "DDI", "MED-COM-002", "布洛芬缓释胶囊", "MED-CARD-002", "酒石酸美托洛尔片", null, DrugRiskLevel.MEDIUM),
                rule("DS-DDI-008", "DDI", "MED-DIG-001", "奥美拉唑肠溶胶囊", "MED-DIG-002", "蒙脱石散", null, DrugRiskLevel.LOW),
                rule("DS-DDI-009", "DDI", "MED-COM-001", "头孢呋辛酯片", "MED-DIG-001", "奥美拉唑肠溶胶囊", null, DrugRiskLevel.LOW),
                rule("DS-DDI-010", "DDI", "MED-COM-001", "头孢呋辛酯片", "MED-DIG-002", "蒙脱石散", null, DrugRiskLevel.LOW));
    }

    private AiDrugSafetyRule rule(String ruleCode, String ruleType, String medicineCodeA, String genericNameA,
            String medicineCodeB, String genericNameB, String allergyKeyword, DrugRiskLevel riskLevel) {
        AiDrugSafetyRule rule = new AiDrugSafetyRule();
        rule.setRuleCode(ruleCode);
        rule.setRuleType(ruleType);
        rule.setMedicineCodeA(medicineCodeA);
        rule.setGenericNameA(genericNameA);
        rule.setMedicineCodeB(medicineCodeB);
        rule.setGenericNameB(genericNameB);
        rule.setAllergyKeyword(allergyKeyword);
        rule.setRiskLevel(riskLevel);
        rule.setWarningMessage("warning for " + ruleCode);
        rule.setClinicalAdvice("advice for " + ruleCode);
        rule.setEnabled(true);
        return rule;
    }
}
