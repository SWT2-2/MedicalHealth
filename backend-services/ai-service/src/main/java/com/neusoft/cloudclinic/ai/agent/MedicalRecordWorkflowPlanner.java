package com.neusoft.cloudclinic.ai.agent;

import com.neusoft.cloudclinic.ai.client.AiMedicalRecordClient.ArchiveReadinessPreview;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only the predefined checks below can be scheduled by free-text intent. */
final class MedicalRecordWorkflowPlanner {
    private MedicalRecordWorkflowPlanner() {}

    record Step(String step, String label, String status, String reason) {}

    /**
     * Negation markers directly in front of a rule keyword (e.g. 无慢病史 / 否认慢病 / 非复诊 /
     * 不是复诊 / 不按复诊 / 非初诊) must not be misread as a rule-conflict trigger.
     */
    private static final Pattern NEGATED_SUFFIX = Pattern.compile(
            "(?:否认|没有|不是|不按|不以|并非|无需|无须|排除|不|无|未|没|非)$");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s，,。；;、]");

    static String suggestRule(String intent) {
        if (intent == null) return null;
        if (affirms(intent, "慢病") || affirms(intent, "慢性病管理")) return "CHRONIC_DISEASE_MANAGEMENT";
        if (affirms(intent, "复诊") || affirms(intent, "复查随访")) return "FOLLOW_UP_VISIT";
        if (affirms(intent, "初诊") || affirms(intent, "首次就诊")) return "OUTPATIENT_FIRST_VISIT";
        return null;
    }

    private static boolean affirms(String intent, String keyword) {
        Matcher matcher = Pattern.compile(Pattern.quote(keyword)).matcher(intent);
        while (matcher.find()) {
            if (!negated(intent, matcher.start())) {
                return true;
            }
        }
        return false;
    }

    private static boolean negated(String intent, int keywordStart) {
        String prefix = SEPARATORS.matcher(intent.substring(Math.max(0, keywordStart - 6), keywordStart))
                .replaceAll("");
        return NEGATED_SUFFIX.matcher(prefix).find();
    }

    static List<Step> check(String rule, String intent, VisitClinicalBundleLoader.VisitClinicalContext clinical,
            MedicalRecordEvidenceService.Result draft, int prescriptionCount, boolean prescriptionReadFailed,
            ArchiveReadinessPreview preview) {
        List<Step> steps = new ArrayList<>();
        String focus = intent == null ? "" : intent;
        Set<String> checks = new LinkedHashSet<>();
        if (focus.contains("用药") || focus.contains("处方")) checks.add("MEDICATION");
        if (focus.contains("对比") || focus.contains("比较")) checks.add("COMPARE_REPORTS");
        if (focus.contains("查体") || focus.contains("体征")) checks.add("EXAM");
        if (focus.contains("病史")) checks.add("HISTORY");
        switch (rule) {
            case "FOLLOW_UP_VISIT" -> checks.addAll(List.of("COMPARE_REPORTS", "RESPONSE"));
            case "CHRONIC_DISEASE_MANAGEMENT" -> checks.addAll(List.of("CONTROL", "MEDICATION", "FOLLOW_UP"));
            default -> checks.addAll(List.of("HISTORY", "EXAM"));
        }
        checks.add("MEDICATION");
        var initial = clinical.initialConsultation();
        int reports = draft.fieldEvidence().get("auxiliaryExamSummary").size();
        for (String check : checks) {
            steps.add(switch (check) {
                case "HISTORY" -> {
                    List<String> missing = new ArrayList<>();
                    if (blank(clinical.chiefComplaint())) missing.add("主诉");
                    if (initial == null || blank(initial.presentIllness())) missing.add("现病史");
                    if (blank(clinical.pastMedicalHistory())) missing.add("既往史");
                    if (blank(clinical.allergyHistory())) missing.add("过敏史");
                    yield missing.isEmpty() ? new Step(check, "病史核对", "COMPLETED", "已读取主诉、病史与过敏史")
                            : new Step(check, "病史核对", "MISSING_DATA", "待补充：" + String.join("、", missing));
                }
                case "EXAM" -> initial == null || blank(initial.physicalExam())
                        ? new Step(check, "体格检查", "MISSING_DATA", "未找到本次查体记录")
                        : new Step(check, "体格检查", "COMPLETED", "已取得本次体征记录，请核对必要的阴性体征");
                case "COMPARE_REPORTS" -> new Step(check, "复查结果比较", "MISSING_DATA",
                        "本次已确认报告 " + reports + " 份，当前未接入上次报告，无法判断变化");
                case "RESPONSE" -> new Step(check, "疗效与不良反应", "REVIEW", "请结合本次病史核对疗效和不良反应");
                case "CONTROL" -> new Step(check, "慢病控制指标", reports == 0 ? "MISSING_DATA" : "REVIEW",
                        reports == 0 ? "未取得已确认的指标报告" : "有 " + reports + " 份报告，请核对监测指标及单位");
                case "FOLLOW_UP" -> new Step(check, "长期用药与随访", "REVIEW", "请确认服药依从性、复查项目和随访日期");
                case "MEDICATION" -> {
                    if (prescriptionReadFailed) yield new Step(check, "用药核对", "FAILED", "处方读取失败，请人工核实");
                    long active = draft.fieldEvidence().get("treatmentAdvice").stream()
                            .filter(e -> "PRESCRIPTION".equals(e.source())).count();
                    yield new Step(check, "用药核对", active == 0 ? "NOT_APPLICABLE" : "COMPLETED",
                            "本次处方 " + prescriptionCount + " 张，纳入用药核对 " + active + " 张");
                }
                default -> throw new IllegalStateException(check);
            });
        }
        if (preview == null) steps.add(new Step("ARCHIVE", "归档预检", "FAILED", "归档条件暂无法核实"));
        else {
            int blockers = preview.externalBlocking() == null ? 0 : preview.externalBlocking().size();
            steps.add(new Step("ARCHIVE", "归档预检", blockers == 0 ? "COMPLETED" : "BLOCKED",
                    blockers == 0 ? "暂无外部阻断" : "存在 " + blockers + " 项外部阻断"));
        }
        return steps;
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
}
