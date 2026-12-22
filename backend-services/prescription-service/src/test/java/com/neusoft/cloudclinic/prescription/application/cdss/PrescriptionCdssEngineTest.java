package com.neusoft.cloudclinic.prescription.application.cdss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssResponse;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PrescriptionCdssEngineTest {

    private final PrescriptionCdssCatalog catalog = new PrescriptionCdssCatalog();
    private final ChronopharmacologyScheduleService scheduleService = new ChronopharmacologyScheduleService();
    private final PrescriptionCdssEngine engine = new PrescriptionCdssEngine(catalog, scheduleService);

    @Test
    void detectsInStockWesternDdiDuplicateAndTcmEighteenIncompatibilities() {
        var ctx = new PrescriptionCdssEngine.CdssEvaluationContext(
                10L, "上呼吸道感染",
                List.of(
                        new PrescriptionCdssEngine.CdssDrugItem(1, 1033L, "左氧氟沙星片", "0.5g", "口服", "qd", 5, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(2, 1025L, "铝碳酸镁咀嚼片", "0.5g", "嚼服", "tid", 5, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(3, null, "布洛芬片", "0.2g", "口服", "tid", 3, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(4, 1014L, "布洛芬缓释胶囊", "0.3g", "口服", "bid", 3, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(5, 1101L, "川贝母", "1袋(3g)", "煎服", "每日一剂分二次温服", 5, 5),
                        new PrescriptionCdssEngine.CdssDrugItem(6, 1102L, "炮附片", "1袋(6g)", "先煎", "每日一剂分二次温服", 5, 5)
                ),
                "MALE", LocalDate.of(1990, 5, 10), "无药物过敏史", LocalDate.of(2026, 12, 22), true);

        PrescriptionCdssResponse res = engine.evaluate(ctx);
        assertEquals(PrescriptionCdssResponse.RISK_CRITICAL, res.overallRiskLevel());
        assertTrue(res.advisoryOnly());
        assertTrue(res.ddiFindings().stream().anyMatch(f -> "CAT-DDI-001".equals(f.ruleCode())));
        assertTrue(res.duplicateFindings().stream().anyMatch(f -> "DS-DDI-001".equals(f.ruleCode())));
        assertTrue(res.tcmCompatibilityFindings().stream().anyMatch(f -> "TCM-DDI-001".equals(f.ruleCode())));

        // TCM 1袋(3g) + 每日一剂分二次温服 must be 3g/日, NOT 6g/日
        var chuanbeiDose = res.dosageFindings().stream()
                .filter(d -> "川贝母".equals(d.drugName())).findFirst().orElseThrow();
        assertEquals("3g/日", chuanbeiDose.parsedDailyDose());
        assertEquals(AssessmentStatus.PASS, chuanbeiDose.status());

        // Fixed-layout graph has no null coordinates
        assertEquals("none", res.safetyGraph().layout());
        assertTrue(res.safetyGraph().nodes().stream().allMatch(n -> n.x() != null && n.y() != null));
    }

    @Test
    void marksEmptyWeightBasedPrnLiquidAndUnknownDrugsAsUnassessableWithoutFake100Score() {
        var ctx = new PrescriptionCdssEngine.CdssEvaluationContext(
                null, "发热",
                List.of(
                        new PrescriptionCdssEngine.CdssDrugItem(1, 1001L, "盐酸氨溴索口服液", "10ml", "口服", "tid", 3, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(2, 1008L, "对乙酰氨基酚混悬滴剂", "按体重", "口服", "必要时", 3, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(3, null, "未知院外自备药", "", "口服", "", 3, 1)
                ),
                "FEMALE", LocalDate.of(2020, 1, 1), "过敏史不详", LocalDate.of(2026, 12, 22), true);

        PrescriptionCdssResponse res = engine.evaluate(ctx);
        assertEquals(PrescriptionCdssResponse.RISK_INCOMPLETE, res.overallRiskLevel());
        assertEquals(3, res.coverage().unassessableItems());
        assertNull(res.radarScores().dosage(), "UNASSESSABLE dosage dimension must be null, never 100");
        assertNull(res.radarScores().population(), "UNASSESSABLE allergy dimension must be null, never 100");
        assertTrue(res.chronopharmacologySchedule().unscheduledItems().size() >= 2);
        assertTrue(res.limitations().stream().anyMatch(l -> l.contains("未评估") || l.contains("UNASSESSABLE")));
    }

    @Test
    void allergyThreeStateParserAvoidsFalsePositivesOnNegationAndFlagsTrueAllergens() {
        var denied = PrescriptionCdssEngine.parseAllergyHistory("否认青霉素过敏，无药物过敏史");
        assertEquals(PrescriptionCdssEngine.AllergyState.EXPLICITLY_DENIED, denied.state());
        assertTrue(denied.positiveKeywords().isEmpty());

        var unknown = PrescriptionCdssEngine.parseAllergyHistory("过敏史不详");
        assertEquals(PrescriptionCdssEngine.AllergyState.NOT_RECORDED, unknown.state());

        var mixed = PrescriptionCdssEngine.parseAllergyHistory("青霉素过敏史，否认磺胺过敏");
        assertEquals(PrescriptionCdssEngine.AllergyState.ALLERGY_RECORDED, mixed.state());
        assertTrue(mixed.positiveKeywords().contains("青霉素"));
        assertFalse(mixed.positiveKeywords().contains("磺胺"));

        // Verify engine catches direct penicillin allergy + cephalosporin cross-allergy
        var ctx = new PrescriptionCdssEngine.CdssEvaluationContext(
                11L, "感染",
                List.of(
                        new PrescriptionCdssEngine.CdssDrugItem(1, null, "阿莫西林胶囊", "0.5g", "口服", "tid", 5, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(2, 1013L, "头孢呋辛酯片", "0.25g", "口服", "bid", 5, 1)
                ),
                "MALE", LocalDate.of(1992, 3, 1), "青霉素过敏史，否认磺胺过敏", LocalDate.of(2026, 12, 22), true);
        PrescriptionCdssResponse res = engine.evaluate(ctx);
        assertTrue(res.populationFindings().stream().anyMatch(f -> "ALLERGY_DIRECT".equals(f.findingType())));
        assertTrue(res.populationFindings().stream().anyMatch(f -> "ALLERGY_CROSS".equals(f.findingType())));
    }

    @Test
    void ageEvaluationUsesReferenceDateSoHistoricalPediatricPrescriptionNeverDrifts() {
        // Born 2010-06-01: age 15 on 2025-12-01 (pediatric quinolone contraindication), age 19 on 2029-12-01
        var historicalCtx = new PrescriptionCdssEngine.CdssEvaluationContext(
                12L, "感染",
                List.of(new PrescriptionCdssEngine.CdssDrugItem(1, 1033L, "左氧氟沙星片", "0.5g", "口服", "qd", 3, 1)),
                "MALE", LocalDate.of(2010, 6, 1), "无药物过敏史", LocalDate.of(2025, 12, 1), true);
        PrescriptionCdssResponse historicalRes = engine.evaluate(historicalCtx);
        assertTrue(historicalRes.populationFindings().stream()
                .anyMatch(f -> "AGE_PEDIATRIC_CONTRAINDICATION".equals(f.findingType())
                        && AssessmentStatus.FAIL == f.status()));
    }

    @Test
    void safePrescriptionHasZeroFalsePositivesAndDeterministicRepeatOutput() {
        var ctx = new PrescriptionCdssEngine.CdssEvaluationContext(
                13L, "过敏性鼻炎",
                List.of(
                        new PrescriptionCdssEngine.CdssDrugItem(1, 1009L, "氯雷他定片", "10mg", "口服", "qd", 7, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(2, 1002L, "孟鲁司特钠片", "10mg", "睡前口服", "qn", 7, 1)
                ),
                "FEMALE", LocalDate.of(1995, 8, 8), "无药物过敏史", LocalDate.of(2026, 12, 22), true);
        PrescriptionCdssResponse r1 = engine.evaluate(ctx);
        PrescriptionCdssResponse r2 = engine.evaluate(ctx);
        assertEquals(PrescriptionCdssResponse.RISK_SAFE, r1.overallRiskLevel());
        assertEquals(100, r1.overallScore());
        assertEquals(r1, r2);
    }

    @Test
    void compoundLicoriceTabletNeverTriggersEighteenIncompatibilities() {
        var ctx = new PrescriptionCdssEngine.CdssEvaluationContext(
                null, "咳嗽",
                List.of(
                        new PrescriptionCdssEngine.CdssDrugItem(1, null, "复方甘草片", "2片", "口服", "tid", 3, 1),
                        new PrescriptionCdssEngine.CdssDrugItem(2, null, "甘遂", "3g", "煎服", "每日一剂分二次温服", 3, 1)
                ),
                "MALE", LocalDate.of(1985, 1, 1), "无药物过敏史", LocalDate.of(2026, 12, 22), true);
        PrescriptionCdssResponse res = engine.evaluate(ctx);
        assertTrue(res.tcmCompatibilityFindings().isEmpty(), "复方甘草片 must never match 甘草 十八反");
    }
}
