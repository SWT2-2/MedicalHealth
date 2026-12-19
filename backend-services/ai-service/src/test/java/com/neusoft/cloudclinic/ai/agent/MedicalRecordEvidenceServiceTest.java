package com.neusoft.cloudclinic.ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.neusoft.cloudclinic.ai.agent.MedicalRecordEvidenceService.Evidence;
import com.neusoft.cloudclinic.ai.agent.MedicalRecordEvidenceService.Issue;
import com.neusoft.cloudclinic.ai.agent.VisitClinicalBundleLoader.VisitClinicalContext;
import com.neusoft.cloudclinic.ai.client.AiMedicalTechClient.VisitFinalResult;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient.ClinicalBundle;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient.InitialConsultation;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient.MedicalOrder;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient.PrescriptionLine;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient.PrescriptionView;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MedicalRecordEvidenceServiceTest {

    private final MedicalRecordEvidenceService service = new MedicalRecordEvidenceService();
    private final ClinicalBundle visit = new ClinicalBundle(1L, 2L, "模拟患者", 3L, 4L, "IN_CONSULTATION",
            new InitialConsultation("咳嗽三天伴喘息", "否认发热，伴咳嗽", null), List.of(),
            List.of(new MedicalOrder("PRESCRIPTION", "已撤回药", 1, "旧用法"),
                    new MedicalOrder("TREATMENT", "换药", 1, "保持干燥")));

    @Test
    void acceptsGroundedWordingButRejectsReversedNegationAndUnsupportedFindings() {
        var result = service.evaluate(Map.of("medicalRecordContent", Map.of(
                "chiefComplaint", "咳嗽3天，伴有喘息。", "presentIllness", "发热，伴咳嗽",
                "physicalExam", "查体正常", "diagnosis", "肺炎")), new VisitClinicalContext(visit, null, null), List.of());

        assertThat(result.content()).hasSize(8).containsEntry("chiefComplaint", "咳嗽3天，伴有喘息。")
                .containsEntry("presentIllness", "否认发热，伴咳嗽").containsEntry("physicalExam", null)
                .containsEntry("diagnosis", null);
        assertThat(result.qualityIssues()).extracting(Issue::field, Issue::code)
                .contains(tuple("physicalExam", "NO_SOURCE"), tuple("presentIllness", "NEGATION_CONFLICT"));
        assertThat(result.fieldEvidence().get("physicalExam")).isEmpty();
        assertThat(result.fieldEvidence().toString()).doesNotContain("模拟患者", "咳嗽", "发热");
    }

    @Test
    void retainsConfirmedMeasurementsAndConclusionsAndExcludesUnreviewedReports() {
        var clinical = new VisitClinicalContext(visit, null, List.of(
                new VisitFinalResult(7L, "MT7", "血糖", "LAB_TEST", "5.6 mmol/L", "参考范围内", LocalDateTime.of(2026, 1, 1, 9, 0)),
                new VisitFinalResult(8L, "MT8", "胸片", "IMAGE", "肺部阴影", null, null)));
        var result = service.evaluate(Map.of("auxiliaryExamSummary", "血糖：5.6 mg/L"), clinical, List.of());

        assertThat(result.content().get("auxiliaryExamSummary")).isEqualTo("血糖：5.6 mmol/L，参考范围内");
        assertThat(result.fieldEvidence().get("auxiliaryExamSummary")).containsExactly(new Evidence("FINAL_REPORT", "MT7"));
        assertThat(result.qualityIssues()).extracting(Issue::code).contains("UNCONFIRMED_REPORT", "VALUE_CONFLICT");
    }

    @Test
    void filtersPrescriptionsInBothModesAndRestoresTheActualDose() {
        var prescriptions = List.of(rx(1, "CONFIRMED", "甲药", 1L), rx(2, "PAID", "乙药", 1L),
                rx(3, "DRAFT", "草稿药", 1L), rx(4, "WITHDRAWN", "已撤回药", 1L),
                rx(5, "REFUNDED", "退款药", 1L), rx(6, "OTHER", "未知药", 1L), rx(7, "PAID", "其他就诊药", 9L));
        var clinical = new VisitClinicalContext(visit, null, null);
        var offline = service.evaluate(Map.of(), clinical, prescriptions);
        var result = service.evaluate(Map.of("recordContent", Map.of("treatmentAdvice", "甲药 200mg 口服",
                "treatmentSummary", "已发药并服用已撤回药")), clinical, prescriptions);

        assertThat(result.content()).isEqualTo(offline.content());
        assertThat(result.content().get("treatmentSummary")).contains("已开医嘱：换药", "已确认", "已支付")
                .doesNotContain("已发药", "已服用", "已撤回药", "其他就诊药", "草稿药", "退款药", "未知药");
        assertThat(result.content().get("treatmentAdvice")).isEqualTo("保持干燥；甲药 20mg 口服 每日一次 7 天；乙药 20mg 口服 每日一次 7 天");
        assertThat(result.fieldEvidence().get("treatmentAdvice")).extracting(Evidence::ref)
                .containsExactly("本次就诊·医嘱", "RX1", "RX2");
        assertThat(result.qualityIssues()).extracting(Issue::code)
                .contains("PRESCRIPTION_EXCLUDED", "SCOPE_MISMATCH", "VALUE_CONFLICT");
    }

    @Test
    void suggestsRuleOnlyFromAffirmativeIntentAndIgnoresNegatedContext() {
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("按慢病管理整理"))
                .isEqualTo("CHRONIC_DISEASE_MANAGEMENT");
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("复诊对比结果"))
                .isEqualTo("FOLLOW_UP_VISIT");
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("患者无慢病史，按初诊整理"))
                .isEqualTo("OUTPATIENT_FIRST_VISIT");
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("否认慢病")).isNull();
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("非复诊")).isNull();
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("不是复诊")).isNull();
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("不按复诊")).isNull();
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("非初诊")).isNull();
        assertThat(MedicalRecordWorkflowPlanner.suggestRule("非慢性病管理")).isNull();
    }

    private PrescriptionView rx(long id, String status, String drug, Long visitId) {
        var line = new PrescriptionLine(id, id, drug, "20mg", "口服", "每日一次", 7, 1, null, null, null);
        return new PrescriptionView(id, "RX" + id, status, null, visitId, null, 2L, 3L, 4L,
                null, null, null, null, null, null, null, 0L, List.of(line), null);
    }
}
