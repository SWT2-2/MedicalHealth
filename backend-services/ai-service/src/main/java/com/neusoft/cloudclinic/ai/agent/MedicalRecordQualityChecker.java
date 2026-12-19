package com.neusoft.cloudclinic.ai.agent;

import com.neusoft.cloudclinic.ai.agent.MedicalRecordEvidenceService.Issue;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/** Accept wording changes only when the clinical statements can still be matched in order. */
final class MedicalRecordQualityChecker {

    private static final Pattern NEGATION = Pattern.compile("否认|未见|没有|不伴|无|未|阴性|阳性|[（(][+-][)）]");
    private static final Pattern MEASUREMENT = Pattern.compile(
            "[<>≤≥+-]?\\d+(?:\\.\\d+)?(?:[a-zA-Zμµ℃%/]+|毫克|毫升|克|片|粒|次|天|周|月|年|小时)?");
    private static final Pattern DURATION = Pattern.compile("(?<![零一二三四五六七八九十百])[一二三四五六七八九十](?=天|周|小时|个月|年)");

    private MedicalRecordQualityChecker() {}

    static String check(String field, String original, String candidate, List<Issue> issues) {
        if (original.isEmpty()) {
            String message = switch (field) {
                case "physicalExam" -> "未找到本次查体记录，请医生补录";
                case "auxiliaryExamSummary" -> "暂无可引用的已复核报告，请核对报告进度";
                case "treatmentAdvice" -> "未找到可引用的医嘱说明或有效处方，请医生核对";
                default -> "未找到对应的临床记录，请医生核对或补录";
            };
            issues.add(new Issue(field, "NO_SOURCE", message));
            return null;
        }
        String value = original;
        if (candidate != null && !candidate.equals(original)) {
            String source = normalize(field, original);
            String proposed = normalize(field, candidate);
            if (source.equals(proposed)) {
                value = candidate;
            } else {
                issues.add(conflict(field, source, proposed));
            }
        }
        if ("chiefComplaint".equals(field) && value.length() > 2000) {
            issues.add(new Issue(field, "TOO_LONG", "主诉超过 2000 字符，已截短，请核对并精简"));
            return value.substring(0, 2000);
        }
        return value;
    }

    private static String normalize(String field, String value) {
        String result = value.replaceAll("\\s+", " ").replaceAll("(?<!\\d) | (?!\\d)", "").replaceAll("[。；;]$", "")
                .replace(',', '，').replace(';', '；').replace(':', '：')
                .replace('(', '（').replace(')', '）');
        // Preserve clause boundaries (especially the scope of negatives), units, and attribution to each drug.
        if ("chiefComplaint".equals(field) || "presentIllness".equals(field) || "pastHistory".equals(field)) {
            result = result.replaceFirst("^(?:患者)?(?:自述|主诉)：?", "").replace("伴有", "伴")
                    .replace("否认", "无").replace("没有", "无").replace("不伴", "无")
                    .replace("，无", "；无");
            if (!NEGATION.matcher(result).find()) {
                result = result.replace("，伴", "伴");
            }
            result = DURATION.matcher(result).replaceAll(m -> String.valueOf("零一二三四五六七八九十".indexOf(m.group())));
        }
        return result;
    }

    private static Issue conflict(String field, String source, String candidate) {
        if (!tokens(NEGATION, source).equals(tokens(NEGATION, candidate))) {
            return new Issue(field, "NEGATION_CONFLICT", "模型表述与原记录的阴性或肯定信息不一致，已保留原始依据，请复核");
        }
        if (!tokens(MEASUREMENT, source).equals(tokens(MEASUREMENT, candidate))) {
            return new Issue(field, "VALUE_CONFLICT", "模型表述与原记录的数值或单位不一致，已保留原始依据，请复核");
        }
        if ("treatmentAdvice".equals(field) || "treatmentSummary".equals(field)) {
            return new Issue(field, "TREATMENT_CONFLICT", "模型表述无法与医嘱或有效处方逐项核对，已按原始记录整理，请复核");
        }
        return new Issue(field, "UNSUPPORTED_CONTENT", "模型表述无法与临床记录核对，已保留原始依据，请复核");
    }

    private static List<String> tokens(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(MatchResult::group).toList();
    }
}
