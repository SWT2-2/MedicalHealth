package com.neusoft.cloudclinic.ai.agent;

import com.neusoft.cloudclinic.ai.agent.VisitClinicalBundleLoader.VisitClinicalContext;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient.ClinicalBundle;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient.PrescriptionView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Builds a visit-scoped draft before considering any model wording. */
@Component
public class MedicalRecordEvidenceService {

    public record Result(Map<String, String> content, Map<String, List<Evidence>> fieldEvidence,
            List<Issue> qualityIssues) {}

    public record Evidence(String source, String ref) {}

    public record Issue(String field, String code, String message) {}

    private record Fact(String text, Evidence evidence) {}

    public Result evaluate(Map<String, Object> modelResult, VisitClinicalContext clinical,
            List<PrescriptionView> prescriptions) {
        Draft draft = new Draft();
        if (clinical != null) {
            collectClinical(draft, clinical);
            if (prescriptions != null) {
                for (PrescriptionView prescription : prescriptions) {
                    collectPrescription(draft, clinical.bundle(), prescription);
                }
            }
        }
        Map<String, Object> model = modelResult == null ? Map.of() : modelResult;
        Map<?, ?> nested = Map.of();
        for (String key : List.of("medicalRecordContent", "recordContent", "content")) {
            if (model.get(key) instanceof Map<?, ?> fields) {
                nested = fields;
                break;
            }
        }
        Map<String, String> content = new LinkedHashMap<>();
        Map<String, List<Evidence>> evidence = new LinkedHashMap<>();
        for (String field : MedicalRecordAgentService.CONTENT_FIELDS) {
            List<Fact> facts = draft.facts.getOrDefault(field, List.of());
            String original = facts.stream().map(Fact::text).collect(Collectors.joining("；"));
            String candidate = text(nested.get(field));
            if (candidate == null) {
                candidate = text(model.get(field));
            }
            content.put(field, MedicalRecordQualityChecker.check(field, original, candidate, draft.issues));
            evidence.put(field, facts.stream().map(Fact::evidence).distinct().toList());
        }
        return new Result(content, evidence, List.copyOf(draft.issues));
    }

    private void collectClinical(Draft draft, VisitClinicalContext clinical) {
        var initial = clinical.initialConsultation();
        if (initial != null) {
            draft.add("chiefComplaint", initial.chiefComplaint(), "INITIAL_CONSULTATION", "初诊记录·主诉");
            draft.add("presentIllness", initial.presentIllness(), "INITIAL_CONSULTATION", "初诊记录·现病史");
            draft.add("physicalExam", initial.physicalExam(), "INITIAL_CONSULTATION", "初诊记录·体格检查");
        }
        if (clinical.patient() != null) {
            if (clinical.bundle() != null && clinical.bundle().patientId() != null
                    && clinical.bundle().patientId().equals(clinical.patient().patientId())) {
                draft.add("pastHistory", clinical.pastMedicalHistory(), "PATIENT_PROFILE", "患者档案·既往史");
            } else {
                draft.issues.add(new Issue("pastHistory", "SCOPE_MISMATCH", "档案归属无法核实，已排除，请核对患者档案"));
            }
        }
        for (var diagnosis : clinical.diagnoses()) {
            if (diagnosis == null || text(diagnosis.diagnosisName()) == null) {
                continue;
            }
            String code = text(diagnosis.diagnosisCode());
            String value = diagnosis.diagnosisName().trim() + (code == null ? "" : "（" + code + "）");
            draft.add("diagnosis", value, "DIAGNOSIS", "本次就诊·门诊诊断");
        }
        for (var report : clinical.finalResults()) {
            if (report == null || report.confirmedAt() == null) {
                draft.issues.add(new Issue("auxiliaryExamSummary", "UNCONFIRMED_REPORT", "报告缺少复核时间，已排除，请核对报告状态"));
                continue;
            }
            String result = join("，", report.resultContent(),
                    Objects.equals(report.resultContent(), report.conclusion()) ? null : report.conclusion());
            if (text(report.itemName()) != null && !result.isEmpty()) {
                draft.add("auxiliaryExamSummary", report.itemName().trim() + "：" + result, "FINAL_REPORT",
                        reference(report.taskNo(), report.taskId(), "医技任务"));
            }
        }
        for (var order : clinical.medicalOrders()) {
            // Prescription orders carry no status. Only the prescription service can establish active drugs.
            if (order == null || !("EXAMINATION".equals(order.orderType()) || "LAB_TEST".equals(order.orderType())
                    || "TREATMENT".equals(order.orderType())) || text(order.itemName()) == null) {
                continue;
            }
            String quantity = order.quantity() != null && order.quantity() > 0 ? " ×" + order.quantity() : "";
            draft.add("treatmentSummary", "已开医嘱：" + order.itemName().trim() + quantity, "MEDICAL_ORDER", "本次就诊·医嘱");
            draft.add("treatmentAdvice", order.instructions(), "MEDICAL_ORDER", "本次就诊·医嘱");
        }
    }

    private void collectPrescription(Draft draft, ClinicalBundle visit, PrescriptionView rx) {
        if (rx == null || visit == null || visit.visitCaseId() == null || !visit.visitCaseId().equals(rx.visitCaseId())
                || visit.patientId() == null || !visit.patientId().equals(rx.patientId())) {
            draft.issues.add(new Issue("treatmentAdvice", "SCOPE_MISMATCH", "处方归属无法核实，已排除，请核对本次就诊"));
            return;
        }
        String status = switch (Objects.toString(rx.status(), "")) {
            case "CONFIRMED" -> "已确认";
            case "PAID" -> "已支付";
            case "DRAFT" -> "草稿";
            case "WITHDRAWN" -> "已撤回";
            case "REFUNDED" -> "已退款";
            default -> "状态未知";
        };
        String ref = reference(rx.prescriptionNo(), rx.id(), "处方");
        if (!("CONFIRMED".equals(rx.status()) || "PAID".equals(rx.status()))) {
            draft.issues.add(new Issue("treatmentAdvice", "PRESCRIPTION_EXCLUDED", ref + "（" + status + "）未纳入本次用药"));
            return;
        }
        if (rx.items() == null || rx.items().isEmpty()) {
            draft.issues.add(new Issue("treatmentAdvice", "MISSING_ITEMS", ref + " 缺少处方明细，请核对"));
            return;
        }
        for (var line : rx.items()) {
            if (line == null || text(line.drugName()) == null) {
                continue;
            }
            String quantity = line.quantity() != null && line.quantity() > 0 ? " ×" + line.quantity() : "";
            draft.add("treatmentSummary", "处方（" + status + "）：" + line.drugName().trim() + quantity, "PRESCRIPTION", ref);
            if (text(line.dosage()) == null) {
                draft.issues.add(new Issue("treatmentAdvice", "MISSING_DOSAGE", ref + " 缺少药品剂量，请核对处方明细"));
            }
            String duration = line.durationDays() != null && line.durationDays() > 0 ? line.durationDays() + " 天" : null;
            draft.add("treatmentAdvice", join(" ", line.drugName(), line.dosage(), line.usageMethod(),
                    line.frequency(), duration), "PRESCRIPTION", ref);
        }
    }

    private static String reference(String number, Long id, String label) {
        return text(number) != null ? number.trim() : label + (id == null ? "" : " #" + id);
    }

    private static String join(String delimiter, String... values) {
        return Stream.of(values).map(MedicalRecordEvidenceService::text).filter(Objects::nonNull)
                .collect(Collectors.joining(delimiter));
    }

    private static String text(Object value) {
        return value instanceof String s && !s.isBlank() ? s.trim() : null;
    }

    private static class Draft {
        final Map<String, List<Fact>> facts = new LinkedHashMap<>();
        final List<Issue> issues = new ArrayList<>();

        void add(String field, String value, String source, String ref) {
            if (text(value) != null) {
                facts.computeIfAbsent(field, key -> new ArrayList<>()).add(new Fact(value.trim(), new Evidence(source, ref)));
            }
        }
    }
}
