package com.neusoft.cloudclinic.medicalrecord.application.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalKnowledgeGraphCatalog.Icd10Entry;
import com.neusoft.cloudclinic.medicalrecord.dto.ClinicalGraphPreviewRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Conflict;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Edge;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.IcdCandidate;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Node;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClinicalKnowledgeGraphServiceTest {

    @Test
    void upperRespiratoryInfectionProducesCandidateNodesAndEvidenceEdges() {
        ClinicalGraphInput input = input(
                "发热、咽痛伴咳嗽2天",
                "2天前受凉后出现发热，伴咽痛、咳嗽，无胸痛",
                "既往体健",
                "体温 38.2℃，咽部充血",
                "血常规未见明显异常",
                "予对症治疗",
                "急性上呼吸道感染",
                "多饮水，注意休息；必要时复诊");

        MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(input);

        assertThat(response.source()).isEqualTo("DRAFT_PREVIEW");
        assertThat(response.recordId()).isNull();
        assertThat(response.engine()).isEqualTo("DETERMINISTIC_GRAPHRAG_V1");
        assertThat(response.catalogVersion()).isEqualTo("ICD10-CLINICAL-42-V1");
        assertThat(response.generatedAt()).isNotBlank();
        assertThat(response.missingFields()).isEmpty();

        assertThat(response.icdCandidates()).hasSize(1);
        IcdCandidate candidate = response.icdCandidates().get(0);
        assertThat(candidate.code()).isEqualTo("J06.9");
        assertThat(candidate.name()).isEqualTo("急性上呼吸道感染");
        assertThat(candidate.category()).isEqualTo("呼吸系统疾病");
        assertThat(candidate.primary()).isTrue();
        assertThat(candidate.uncertain()).isFalse();
        assertThat(candidate.confidence()).isEqualTo("HIGH");
        assertThat(candidate.score()).isGreaterThanOrEqualTo(80);
        assertThat(candidate.matchedTerms())
                .containsExactly("急性上呼吸道感染", "发热", "咽痛", "咳嗽");
        assertThat(candidate.sourceFields())
                .contains("diagnosis", "chiefComplaint", "presentIllness", "physicalExam");
        assertThat(candidate.differentialDiagnoses())
                .containsExactly("急性支气管炎 (J20.9)", "流行性感冒 (J11.1)");

        assertThat(response.nodes()).extracting(Node::id)
                .contains("sym:fever", "sym:sore_throat", "sym:cough", "find:fever",
                        "diag:J06.9", "icd:J06.9", "adv:1", "adv:2");
        assertThat(node(response, "sym:fever").negated()).isFalse();
        assertThat(node(response, "sym:fever").type()).isEqualTo("SYMPTOM");
        assertThat(node(response, "diag:J06.9").type()).isEqualTo("DIAGNOSIS");
        assertThat(node(response, "icd:J06.9").type()).isEqualTo("ICD10");
        assertThat(node(response, "adv:1").type()).isEqualTo("ADVICE");

        assertThat(response.edges()).anyMatch(edge -> edge.type().equals("SUPPORTS")
                && edge.source().equals("sym:fever") && edge.target().equals("diag:J06.9"));
        assertThat(response.edges()).anyMatch(edge -> edge.type().equals("CODED_AS")
                && edge.source().equals("diag:J06.9") && edge.target().equals("icd:J06.9"));
        assertThat(response.edges()).anyMatch(edge -> edge.type().equals("TREATED_BY")
                && edge.source().equals("diag:J06.9") && edge.target().equals("adv:1"));

        assertThat(response.conflicts()).isEmpty();
        assertThat(response.summary().nodeCount()).isEqualTo(response.nodes().size());
        assertThat(response.summary().edgeCount()).isEqualTo(response.edges().size());
        assertThat(response.summary().icdCandidateCount()).isEqualTo(1);
        assertThat(response.summary().conflictCount()).isZero();
        assertThat(response.summary().warningCount()).isZero();
        assertThat(response.summary().consistencyLevel()).isEqualTo("CONSISTENT");
        assertThat(response.summary().consistencyScore()).isEqualTo(100);
    }

    @Test
    void symptomsWithoutDoctorDiagnosisNeverCreateDiagnosisOrIcdNodes() {
        ClinicalGraphInput input = input(
                "发热、咳嗽3天",
                "咽痛伴咳痰",
                null,
                "体温 38.2℃",
                null,
                null,
                null,
                null);

        MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(input);

        assertThat(response.icdCandidates()).isEmpty();
        assertThat(response.nodes()).isNotEmpty();
        assertThat(response.nodes()).extracting(Node::type)
                .containsOnly("SYMPTOM", "FINDING");
        assertThat(response.nodes()).extracting(Node::id)
                .contains("sym:fever", "sym:cough", "sym:sore_throat", "find:fever")
                .doesNotContain("diag:J06.9", "icd:J06.9");
        assertThat(response.edges()).noneMatch(edge -> edge.type().equals("CODED_AS"));
        assertThat(response.edges()).noneMatch(edge -> edge.type().equals("SUPPORTS"));
        assertThat(response.missingFields())
                .contains("diagnosis", "pastHistory", "auxiliaryExamSummary", "treatmentSummary",
                        "treatmentAdvice")
                .doesNotContain("chiefComplaint", "presentIllness", "physicalExam");
        assertThat(response.summary().icdCandidateCount()).isZero();
        assertThat(response.summary().consistencyLevel()).isNotEqualTo("CONSISTENT");
    }

    @Test
    void negationScopeHonorsEnumerationCommaTransitionAndAllergyHistory() {
        ClinicalGraphInput scoped = input(
                "咳嗽3天",
                "无发热，否认咽痛、流涕，无药物过敏史",
                null, null, null, null, null, null);
        MedicalRecordClinicalGraphResponse scopedResponse = ClinicalKnowledgeGraphService.analyze(scoped);

        assertThat(node(scopedResponse, "sym:fever").negated()).isTrue();
        assertThat(node(scopedResponse, "sym:sore_throat").negated()).isTrue();
        assertThat(node(scopedResponse, "sym:runny_nose").negated()).isTrue();
        assertThat(node(scopedResponse, "sym:cough").negated()).isFalse();
        assertThat(scopedResponse.nodes()).extracting(Node::name)
                .noneMatch(name -> name.contains("过敏"));

        ClinicalGraphInput transition = input(
                null, "无发热但咳嗽3天", null, null, null, null, null, null);
        MedicalRecordClinicalGraphResponse transitionResponse = ClinicalKnowledgeGraphService.analyze(transition);
        assertThat(node(transitionResponse, "sym:fever").negated()).isTrue();
        assertThat(node(transitionResponse, "sym:cough").negated()).isFalse();

        ClinicalGraphInput masked = input(
                null, "无明显诱因出现发热，肢体无力3天，无痛性血尿", null, null, null, null, null, null);
        MedicalRecordClinicalGraphResponse maskedResponse = ClinicalKnowledgeGraphService.analyze(masked);
        assertThat(node(maskedResponse, "sym:fever").negated()).isFalse();
        assertThat(node(maskedResponse, "sym:limb_weakness").negated()).isFalse();
        assertThat(node(maskedResponse, "sym:hematuria").negated()).isFalse();
    }

    @Test
    void uncertainDiagnosesAreMarkedDifferentialAndNotSwallowedByNegation() {
        ClinicalGraphInput input = input(
                null, "咳嗽3天", null, null, null, null,
                "考虑肺炎，待排支气管炎，不除外急性上呼吸道感染", null);

        MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(input);

        assertThat(response.icdCandidates()).extracting(IcdCandidate::code)
                .containsExactly("J18.9", "J20.9", "J06.9");
        assertThat(response.icdCandidates()).allMatch(candidate ->
                candidate.uncertain()
                        && !candidate.primary()
                        && "LOW".equals(candidate.confidence()));
        assertThat(response.nodes()).filteredOn(node -> node.type().equals("DIFFERENTIAL"))
                .extracting(Node::id)
                .containsExactly("diff:J18.9", "diff:J20.9", "diff:J06.9");
        assertThat(response.nodes()).filteredOn(node -> node.type().equals("DIAGNOSIS")).isEmpty();
        assertThat(response.nodes()).filteredOn(node -> node.type().equals("ICD10"))
                .allMatch(Node::uncertain);
        assertThat(response.edges()).noneMatch(edge -> edge.type().equals("CODED_AS")
                && edge.source().startsWith("diag:"));
    }

    @Test
    void pastHistoryIsTreatedAsHistoricalAndNotCurrentDiagnosis() {
        ClinicalGraphInput input = input(
                null, null, "既往高血压病史10年，曾患糖尿病，否认药物过敏史",
                null, null, null, null, null);

        MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(input);

        assertThat(response.nodes()).isEmpty();
        assertThat(response.icdCandidates()).isEmpty();
        assertThat(response.edges()).isEmpty();
        assertThat(response.missingFields()).contains("diagnosis", "chiefComplaint", "presentIllness")
                .doesNotContain("pastHistory");
    }

    @Test
    void feverNegationWithElevatedTemperatureTriggersHighConflict() {
        ClinicalGraphInput input = input(
                "咳嗽3天",
                "无发热，咳嗽3天",
                "既往体健",
                "体温 38.6℃",
                "血常规正常",
                "对症治疗",
                "急性上呼吸道感染",
                "多饮水");

        MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(input);

        assertThat(response.icdCandidates()).extracting(IcdCandidate::code).containsExactly("J06.9");
        assertThat(response.icdCandidates().get(0).primary()).isTrue();
        assertThat(response.conflicts()).hasSize(1);
        Conflict conflict = response.conflicts().get(0);
        assertThat(conflict.code()).isEqualTo("CONFLICT_FEVER_CONTRADICTION");
        assertThat(conflict.severity()).isEqualTo("HIGH");
        assertThat(conflict.title()).isEqualTo("发热描述与体温体征矛盾");
        assertThat(conflict.involvedFields()).containsExactly("presentIllness", "physicalExam");
        assertThat(response.summary().conflictCount()).isEqualTo(1);
        assertThat(response.summary().warningCount()).isZero();
        assertThat(response.summary().consistencyLevel()).isEqualTo("INCONSISTENT");
        assertThat(response.edges()).anyMatch(edge -> edge.type().equals("CONFLICT")
                && edge.conflict()
                && edge.source().equals("sym:fever")
                && edge.target().equals("find:fever"));
    }

    @Test
    void controlledChronicDiseaseMetricsNeverTriggerFalseConflicts() {
        ClinicalGraphInput hypertension = input(
                "头晕1周",
                "无发热，血压控制可",
                "既往高血压",
                "血压 120/80 mmHg",
                "血糖 5.6 mmol/L",
                "口服降压药",
                "高血压",
                "继续服药，监测血压");
        MedicalRecordClinicalGraphResponse hypertensionResponse = ClinicalKnowledgeGraphService.analyze(hypertension);

        assertThat(hypertensionResponse.icdCandidates()).extracting(IcdCandidate::code).contains("I10");
        assertThat(hypertensionResponse.conflicts()).noneMatch(conflict -> "HIGH".equals(conflict.severity()));
        assertThat(hypertensionResponse.conflicts()).extracting(Conflict::code)
                .doesNotContain("CONFLICT_FEVER_CONTRADICTION");
        assertThat(hypertensionResponse.summary().conflictCount()).isZero();
        assertThat(hypertensionResponse.summary().consistencyLevel()).isEqualTo("CONSISTENT");

        ClinicalGraphInput diabetes = input(
                "多饮1月",
                "无发热",
                "既往2型糖尿病",
                "血压 120/80 mmHg",
                "空腹血糖 5.8 mmol/L",
                "口服降糖药",
                "2型糖尿病",
                "继续服药，监测血糖");
        MedicalRecordClinicalGraphResponse diabetesResponse = ClinicalKnowledgeGraphService.analyze(diabetes);

        assertThat(diabetesResponse.icdCandidates()).extracting(IcdCandidate::code).contains("E11.9");
        assertThat(diabetesResponse.conflicts()).noneMatch(conflict -> "HIGH".equals(conflict.severity()));
        assertThat(diabetesResponse.summary().conflictCount()).isZero();
    }

    @Test
    void multipleDiagnosesPreserveDoctorOrderAndOnlyFirstConfirmedIsPrimary() {
        ClinicalGraphInput input = input(
                "咳嗽伴发热",
                "咳嗽、咳痰",
                null, null, null, null,
                "急性支气管炎，急性上呼吸道感染", null);

        MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(input);

        assertThat(response.icdCandidates()).extracting(IcdCandidate::code)
                .containsExactly("J20.9", "J06.9");
        assertThat(response.icdCandidates().get(0).primary()).isTrue();
        assertThat(response.icdCandidates().get(1).primary()).isFalse();
        assertThat(response.nodes()).extracting(Node::id).containsSubsequence("diag:J20.9", "diag:J06.9");
        assertThat(response.edges()).anyMatch(edge -> edge.type().equals("CODED_AS")
                && edge.source().equals("diag:J20.9") && edge.target().equals("icd:J20.9"));
        assertThat(response.edges()).anyMatch(edge -> edge.type().equals("CODED_AS")
                && edge.source().equals("diag:J06.9") && edge.target().equals("icd:J06.9"));

        ClinicalGraphInput reversed = input(
                "咳嗽伴发热",
                "咳嗽、咳痰",
                null, null, null, null,
                "急性上呼吸道感染，急性支气管炎", null);
        MedicalRecordClinicalGraphResponse reversedResponse = ClinicalKnowledgeGraphService.analyze(reversed);
        assertThat(reversedResponse.icdCandidates()).extracting(IcdCandidate::code)
                .containsExactly("J06.9", "J20.9");
        assertThat(reversedResponse.icdCandidates().get(0).primary()).isTrue();
        assertThat(reversedResponse.icdCandidates().get(1).primary()).isFalse();
    }

    @Test
    void emptyRecordAndUnknownDiagnosisDegradeGracefully() {
        ClinicalGraphInput empty = input(null, null, null, null, null, null, null, null);
        MedicalRecordClinicalGraphResponse emptyResponse = ClinicalKnowledgeGraphService.analyze(empty);

        assertThat(emptyResponse.nodes()).isEmpty();
        assertThat(emptyResponse.edges()).isEmpty();
        assertThat(emptyResponse.icdCandidates()).isEmpty();
        assertThat(emptyResponse.missingFields()).hasSize(8);
        assertThat(emptyResponse.summary().nodeCount()).isZero();
        assertThat(emptyResponse.summary().edgeCount()).isZero();
        assertThat(emptyResponse.summary().consistencyLevel()).isEqualTo("INSUFFICIENT");
        assertThat(emptyResponse.summary().consistencyScore()).isBetween(0, 100);

        ClinicalGraphInput unknown = input(
                "乏力2周", "无发热", null, null, null, null, "罕见病XYZ", null);
        MedicalRecordClinicalGraphResponse unknownResponse = ClinicalKnowledgeGraphService.analyze(unknown);

        assertThat(unknownResponse.icdCandidates()).isEmpty();
        assertThat(unknownResponse.nodes()).anyMatch(node -> node.type().equals("DIAGNOSIS")
                && node.id().startsWith("diag:unknown:")
                && node.name().equals("罕见病XYZ"));
        assertThat(unknownResponse.nodes()).noneMatch(node -> node.type().equals("ICD10"));
        assertThat(unknownResponse.conflicts()).anyMatch(conflict ->
                conflict.code().equals("WARNING_DIAGNOSIS_UNMATCHED")
                        && conflict.severity().equals("WARNING"));
        assertThat(unknownResponse.summary().warningCount()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void repeatedAnalysisIsDeterministicForTheSameInput() {
        ClinicalGraphInput input = input(
                "发热、咽痛伴咳嗽2天",
                "无发热，咳嗽3天",
                "既往体健",
                "体温 38.6℃",
                "血常规正常",
                "对症治疗",
                "急性上呼吸道感染，待排肺炎",
                "多饮水，复诊");

        MedicalRecordClinicalGraphResponse first = ClinicalKnowledgeGraphService.analyze(input);
        MedicalRecordClinicalGraphResponse second = ClinicalKnowledgeGraphService.analyze(input);

        assertThat(first.nodes()).isEqualTo(second.nodes());
        assertThat(first.edges()).isEqualTo(second.edges());
        assertThat(first.icdCandidates()).isEqualTo(second.icdCandidates());
        assertThat(first.conflicts()).isEqualTo(second.conflicts());
        assertThat(first.missingFields()).isEqualTo(second.missingFields());
        assertThat(first.summary()).isEqualTo(second.summary());
        assertThat(first.generatedAt()).isNotBlank();
        assertThat(second.generatedAt()).isNotBlank();
    }

    @Test
    void everyCatalogEntryIsReachableByItsOwnName() {
        for (Icd10Entry entry : ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES) {
            MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(
                    input(null, null, null, null, null, null, entry.name(), null));
            assertThat(response.icdCandidates()).anyMatch(candidate -> candidate.code().equals(entry.code()));
        }
    }

    private static ClinicalGraphInput input(String chiefComplaint, String presentIllness, String pastHistory,
            String physicalExam, String auxiliaryExamSummary, String treatmentSummary, String diagnosis,
            String treatmentAdvice) {
        return ClinicalGraphInput.fromPreviewRequest(new ClinicalGraphPreviewRequest(
                chiefComplaint, presentIllness, pastHistory, physicalExam, auxiliaryExamSummary,
                treatmentSummary, diagnosis, treatmentAdvice));
    }

    private static Node node(MedicalRecordClinicalGraphResponse response, String id) {
        return response.nodes().stream().filter(node -> node.id().equals(id)).findFirst()
                .orElseThrow(() -> new AssertionError("missing node " + id));
    }
}
