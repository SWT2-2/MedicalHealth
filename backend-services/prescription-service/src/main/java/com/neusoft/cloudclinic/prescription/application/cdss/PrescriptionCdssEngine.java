package com.neusoft.cloudclinic.prescription.application.cdss;

import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic 5-dimension CDSS evaluation engine (0 LLM tokens, pure stateless evaluation).
 *
 * <p>Implements a strict four-state model ({@link AssessmentStatus#PASS}, {@link AssessmentStatus#WARN},
 * {@link AssessmentStatus#FAIL}, {@link AssessmentStatus#UNASSESSABLE}). Unassessable dimensions
 * produce {@code null} radar scores instead of fake 100s.</p>
 */
@Component
public class PrescriptionCdssEngine {

    private static final Pattern MASS_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(mg|g|毫克|克)", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIT_COUNT_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(片|粒|袋|包|丸)");
    private static final Pattern LIQUID_OR_SPRAY_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(ml|毫升|喷|揿|滴)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DAILY_TIMES_CN_PATTERN = Pattern.compile("每[日天]([1-6一二三四五六])次");
    private static final Pattern EVERY_HOURS_PATTERN = Pattern.compile("每(\\d{1,2})小时|q(\\d{1,2})h", Pattern.CASE_INSENSITIVE);
    private static final Pattern DAILY_DECOCTION_PATTERN = Pattern.compile("每[日天]([1-3一二三])剂");

    private static final Set<String> ANTIBIOTIC_NAMES = Set.of(
            "阿莫西林胶囊", "头孢呋辛酯片", "左氧氟沙星片");
    private static final Set<String> QUINOLONE_NAMES = Set.of("左氧氟沙星片");
    private static final Set<String> NSAID_NAMES = Set.of("布洛芬片", "布洛芬缓释胶囊");
    private static final Set<String> PENICILLIN_NAMES = Set.of("阿莫西林胶囊");
    private static final Set<String> CEPHALOSPORIN_NAMES = Set.of("头孢呋辛酯片");

    private static final List<String> UNKNOWN_ALLERGY_TOKENS = List.of(
            "不详", "未知", "未询问", "未采集", "待查", "不清楚", "UNKNOWN");
    private static final List<String> NEGATION_PREFIXES = List.of(
            "否认", "无", "未见", "没有", "不", "未曾", "未发现");
    private static final Map<String, Set<String>> KNOWN_ALLERGY_CLASSES = Map.of(
            "青霉素", Set.of("青霉素", "阿莫西林", "氨苄西林"),
            "头孢", Set.of("头孢", "头孢菌素", "头孢呋辛"),
            "布洛芬", Set.of("布洛芬", "非甾体", "解热镇痛", "阿司匹林", "NSAID"),
            "左氧氟沙星", Set.of("左氧氟沙星", "喹诺酮", "氧氟沙星"),
            "对乙酰氨基酚", Set.of("对乙酰氨基酚", "扑热息痛"),
            "磺胺", Set.of("磺胺"),
            "碘", Set.of("碘", "碘伏", "西地碘"));

    public record CdssDrugItem(
            int index,
            Long drugId,
            String drugName,
            String dosage,
            String usageMethod,
            String frequency,
            Integer durationDays,
            Integer quantity) {
    }

    public record CdssEvaluationContext(
            Long prescriptionId,
            String diagnosisSummary,
            List<CdssDrugItem> items,
            String patientGender,
            LocalDate patientBirthDate,
            String allergyHistory,
            LocalDate referenceDate,
            boolean patientLookupAvailable) {
    }

    public enum AllergyState {
        ALLERGY_RECORDED,
        EXPLICITLY_DENIED,
        NOT_RECORDED
    }

    public record ParsedAllergy(
            AllergyState state,
            Set<String> positiveKeywords,
            boolean hasUnstructuredPositive) {
    }

    private record FrequencySpec(
            String label,
            List<Integer> baseMinutes,
            int dosesPerDay,
            boolean scheduled,
            boolean weightBased,
            boolean prn,
            String unscheduledReason,
            boolean tcmDecoction,
            int tcmDosesPerDayForMass) {
    }

    private record ResolvedItem(
            CdssDrugItem source,
            Optional<PrescriptionCdssCatalog.CatalogDrug> catalogDrug,
            String canonicalHerb,
            boolean catalogMatched,
            String displayName,
            FrequencySpec frequencySpec) {
    }

    private final PrescriptionCdssCatalog catalog;
    private final ChronopharmacologyScheduleService scheduleService;

    public PrescriptionCdssEngine(
            PrescriptionCdssCatalog catalog,
            ChronopharmacologyScheduleService scheduleService) {
        this.catalog = catalog;
        this.scheduleService = scheduleService;
    }

    public PrescriptionCdssResponse evaluate(CdssEvaluationContext context) {
        List<CdssDrugItem> rawItems = context.items() == null ? List.of() : context.items();
        List<String> limitations = new ArrayList<>();
        List<ResolvedItem> resolved = new ArrayList<>();
        int catalogMatchedCount = 0;

        for (CdssDrugItem item : rawItems) {
            Optional<PrescriptionCdssCatalog.CatalogDrug> drugOpt = catalog.resolve(item.drugId(), item.drugName());
            String canonicalHerb = drugOpt
                    .filter(d -> d.route() == PrescriptionCdssCatalog.Route.ORAL_DECOCTION)
                    .map(PrescriptionCdssCatalog.CatalogDrug::genericName)
                    .orElseGet(() -> catalog.canonicalHerb(item.drugName()));
            boolean matched = drugOpt.isPresent();
            if (matched) {
                catalogMatchedCount++;
            } else {
                limitations.add("第 " + item.index() + " 项“" + safeName(item.drugName())
                        + "”未匹配院内 49 种标准药品目录，相关安全与剂量校验标记为未评估（UNASSESSABLE）。");
            }
            String displayName = drugOpt.map(PrescriptionCdssCatalog.CatalogDrug::genericName)
                    .orElseGet(() -> safeName(item.drugName()));
            FrequencySpec freq = parseFrequency(item, drugOpt.orElse(null));
            resolved.add(new ResolvedItem(item, drugOpt, canonicalHerb, matched, displayName, freq));
        }

        // 1. DDI findings + separation constraints
        List<PrescriptionCdssResponse.DdiFinding> ddiFindings = new ArrayList<>();
        List<ChronopharmacologyScheduleService.SeparationConstraint> separationConstraints = new ArrayList<>();
        evaluateDdi(resolved, ddiFindings, separationConstraints);

        // 2. TCM 十八反 / 十九畏 findings
        List<PrescriptionCdssResponse.TcmCompatibilityFinding> tcmFindings = new ArrayList<>();
        evaluateTcmCompatibility(resolved, tcmFindings, separationConstraints);

        // 3. Duplicate findings
        List<PrescriptionCdssResponse.DuplicateFinding> duplicateFindings = new ArrayList<>();
        evaluateDuplicates(resolved, duplicateFindings);

        // 4. Dosage & duration findings
        List<PrescriptionCdssResponse.DosageFinding> dosageFindings = new ArrayList<>();
        int dosageEvaluatedCount = evaluateDosages(resolved, dosageFindings, limitations);

        // 5. Population safety (allergy 3-state + reference-date age + explicit uncollected data limitation)
        List<PrescriptionCdssResponse.PopulationFinding> populationFindings = new ArrayList<>();
        boolean populationUnassessable = evaluatePopulation(context, resolved, populationFindings, limitations);

        // Always disclose uncollected pregnancy/lactation/weight/liver-kidney data honestly
        limitations.add("患者档案未采集妊娠/哺乳状态、体重及肝肾功能指标，相关特殊人群子项为未评估（UNASSESSABLE）。");

        // Build per-dimension status & radar scores
        boolean anyUnmatchedCatalog = catalogMatchedCount < rawItems.size();
        boolean anyUnassessableDosage = dosageFindings.stream()
                .anyMatch(f -> f.status() == AssessmentStatus.UNASSESSABLE);

        AssessmentStatus ddiStatus = computePairDimensionStatus(
                ddiFindings.stream().map(PrescriptionCdssResponse.DdiFinding::status).toList(),
                anyUnmatchedCatalog);
        AssessmentStatus dupStatus = computePairDimensionStatus(
                duplicateFindings.stream().map(PrescriptionCdssResponse.DuplicateFinding::status).toList(),
                anyUnmatchedCatalog);
        AssessmentStatus tcmStatus = computePairDimensionStatus(
                tcmFindings.stream().map(PrescriptionCdssResponse.TcmCompatibilityFinding::status).toList(),
                false);
        AssessmentStatus dosageStatus = computeDosageDimensionStatus(dosageFindings, anyUnassessableDosage);
        AssessmentStatus populationStatus = computePopulationDimensionStatus(populationFindings, populationUnassessable);

        List<PrescriptionCdssResponse.DimensionStatus> dimensionStatuses = List.of(
                new PrescriptionCdssResponse.DimensionStatus(
                        PrescriptionCdssResponse.DIMENSION_INTERACTION, "药物相互作用", ddiStatus,
                        summarizeDimension(ddiStatus, ddiFindings.size(), "未检出配伍相互作用")),
                new PrescriptionCdssResponse.DimensionStatus(
                        PrescriptionCdssResponse.DIMENSION_DUPLICATE, "同类重复用药", dupStatus,
                        summarizeDimension(dupStatus, duplicateFindings.size(), "未检出重复用药")),
                new PrescriptionCdssResponse.DimensionStatus(
                        PrescriptionCdssResponse.DIMENSION_DOSAGE, "剂量与疗程", dosageStatus,
                        summarizeDimension(dosageStatus, (int) dosageFindings.stream()
                                .filter(f -> f.status() == AssessmentStatus.WARN || f.status() == AssessmentStatus.FAIL).count(),
                                "可评估药品日剂量与疗程均在安全窗内")),
                new PrescriptionCdssResponse.DimensionStatus(
                        PrescriptionCdssResponse.DIMENSION_POPULATION, "特殊人群与过敏", populationStatus,
                        summarizeDimension(populationStatus, (int) populationFindings.stream()
                                .filter(f -> f.status() == AssessmentStatus.WARN || f.status() == AssessmentStatus.FAIL).count(),
                                "已评估人群与过敏维度无禁忌")),
                new PrescriptionCdssResponse.DimensionStatus(
                        PrescriptionCdssResponse.DIMENSION_TCM, "中药配伍禁忌", tcmStatus,
                        summarizeDimension(tcmStatus, tcmFindings.size(), "未检出十八反/十九畏配伍禁忌")));

        Integer interactionScore = ddiStatus == AssessmentStatus.UNASSESSABLE
                ? null : scoreFromRisks(ddiFindings.stream().map(PrescriptionCdssResponse.DdiFinding::riskLevel).toList());
        Integer duplicateScore = dupStatus == AssessmentStatus.UNASSESSABLE
                ? null : scoreFromRisks(duplicateFindings.stream().map(PrescriptionCdssResponse.DuplicateFinding::riskLevel).toList());
        Integer dosageScore = dosageStatus == AssessmentStatus.UNASSESSABLE
                ? null : scoreFromStatuses(dosageFindings.stream().map(PrescriptionCdssResponse.DosageFinding::status).toList());
        Integer populationScore = populationStatus == AssessmentStatus.UNASSESSABLE
                ? null : scoreFromRisks(populationFindings.stream()
                        .filter(f -> f.status() == AssessmentStatus.WARN || f.status() == AssessmentStatus.FAIL)
                        .map(PrescriptionCdssResponse.PopulationFinding::riskLevel).toList());
        Integer tcmScore = tcmStatus == AssessmentStatus.UNASSESSABLE
                ? null : scoreFromRisks(tcmFindings.stream().map(PrescriptionCdssResponse.TcmCompatibilityFinding::riskLevel).toList());

        PrescriptionCdssResponse.RadarScores radarScores = new PrescriptionCdssResponse.RadarScores(
                interactionScore, duplicateScore, dosageScore, populationScore, tcmScore);

        int overallScore = averageNonNullScores(interactionScore, duplicateScore, dosageScore, populationScore, tcmScore);

        // Compute highest risk level across all active findings
        List<String> allRisks = new ArrayList<>();
        ddiFindings.forEach(f -> allRisks.add(f.riskLevel()));
        tcmFindings.forEach(f -> allRisks.add(f.riskLevel()));
        duplicateFindings.forEach(f -> allRisks.add(f.riskLevel()));
        dosageFindings.forEach(f -> {
            if (f.status() == AssessmentStatus.FAIL) {
                allRisks.add(PrescriptionCdssResponse.RISK_HIGH);
            } else if (f.status() == AssessmentStatus.WARN) {
                allRisks.add(PrescriptionCdssResponse.RISK_MEDIUM);
            }
        });
        populationFindings.forEach(f -> {
            if (f.status() == AssessmentStatus.FAIL || f.status() == AssessmentStatus.WARN) {
                allRisks.add(f.riskLevel());
            }
        });

        int unassessableItemCount = (int) resolved.stream().filter(r -> {
            if (!r.catalogMatched()) {
                return true;
            }
            return dosageFindings.stream().anyMatch(df ->
                    df.itemIndex().equals(String.valueOf(r.source().index()))
                            && df.status() == AssessmentStatus.UNASSESSABLE);
        }).count();

        String overallRiskLevel = resolveOverallRiskLevel(allRisks, unassessableItemCount, dimensionStatuses);

        // Build deterministic safety graph
        PrescriptionCdssResponse.SafetyGraph safetyGraph = buildSafetyGraph(
                resolved, ddiFindings, tcmFindings, duplicateFindings, dosageFindings, populationFindings);

        // Build 24h chronopharmacology schedule
        List<ChronopharmacologyScheduleService.ScheduledCandidate> candidates = new ArrayList<>();
        int scheduledItemCount = 0;
        for (ResolvedItem r : resolved) {
            if (r.frequencySpec().scheduled()) {
                scheduledItemCount++;
            }
            String itemRisk = highestRiskForDrug(r.displayName(), ddiFindings, tcmFindings, duplicateFindings,
                    dosageFindings, populationFindings);
            PrescriptionCdssCatalog.SeparationGroup sepGroup = r.catalogDrug()
                    .map(PrescriptionCdssCatalog.CatalogDrug::separationGroup)
                    .orElse(PrescriptionCdssCatalog.SeparationGroup.NONE);
            boolean antibiotic = ANTIBIOTIC_NAMES.contains(r.displayName());
            String note = r.catalogDrug().map(PrescriptionCdssCatalog.CatalogDrug::catalogNote).orElse("");
            candidates.add(new ChronopharmacologyScheduleService.ScheduledCandidate(
                    r.source().index(),
                    r.source().drugId(),
                    r.displayName(),
                    r.source().dosage(),
                    r.source().usageMethod(),
                    r.source().frequency(),
                    r.frequencySpec().baseMinutes(),
                    r.frequencySpec().scheduled(),
                    r.frequencySpec().unscheduledReason(),
                    sepGroup,
                    antibiotic,
                    itemRisk,
                    note));
        }

        PrescriptionCdssResponse.ChronopharmacologySchedule schedule = scheduleService.buildSchedule(
                candidates, separationConstraints);

        PrescriptionCdssResponse.Coverage coverage = new PrescriptionCdssResponse.Coverage(
                rawItems.size(),
                catalogMatchedCount,
                dosageEvaluatedCount,
                scheduledItemCount,
                unassessableItemCount);

        return new PrescriptionCdssResponse(
                PrescriptionCdssCatalog.ANALYSIS_SOURCE,
                PrescriptionCdssCatalog.CATALOG_VERSION,
                PrescriptionCdssCatalog.RULE_VERSION,
                PrescriptionCdssCatalog.AS_OF,
                true,
                context.prescriptionId(),
                overallRiskLevel,
                overallScore,
                dimensionStatuses,
                coverage,
                Collections.unmodifiableList(limitations),
                radarScores,
                Collections.unmodifiableList(ddiFindings),
                Collections.unmodifiableList(tcmFindings),
                Collections.unmodifiableList(duplicateFindings),
                Collections.unmodifiableList(dosageFindings),
                Collections.unmodifiableList(populationFindings),
                safetyGraph,
                schedule,
                PrescriptionCdssCatalog.DISCLAIMER);
    }

    // ------------------------------------------------------------------ 1. DDI

    private void evaluateDdi(
            List<ResolvedItem> items,
            List<PrescriptionCdssResponse.DdiFinding> findings,
            List<ChronopharmacologyScheduleService.SeparationConstraint> constraints) {
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < items.size(); i++) {
            for (int j = i + 1; j < items.size(); j++) {
                ResolvedItem a = items.get(i);
                ResolvedItem b = items.get(j);
                String nameA = PrescriptionCdssCatalog.normalizeName(a.displayName());
                String nameB = PrescriptionCdssCatalog.normalizeName(b.displayName());

                for (PrescriptionCdssCatalog.DdiRule rule : catalog.ddiRules()) {
                    String rA = PrescriptionCdssCatalog.normalizeName(rule.drugA());
                    String rB = PrescriptionCdssCatalog.normalizeName(rule.drugB());
                    if ((nameA.equals(rA) && nameB.equals(rB)) || (nameA.equals(rB) && nameB.equals(rA))) {
                        String dedupKey = rule.ruleCode() + ":" + Math.min(a.source().index(), b.source().index())
                                + ":" + Math.max(a.source().index(), b.source().index());
                        if (seen.add(dedupKey)) {
                            findings.add(new PrescriptionCdssResponse.DdiFinding(
                                    rule.ruleCode(), rule.source(), rule.riskLevel(),
                                    statusForRisk(rule.riskLevel()),
                                    a.displayName(), b.displayName(),
                                    rule.warningMessage(), rule.clinicalAdvice(), rule.separationMinutes()));
                            if (rule.separationMinutes() > 0) {
                                constraints.add(new ChronopharmacologyScheduleService.SeparationConstraint(
                                        rule.ruleCode(), a.source().index(), b.source().index(),
                                        a.displayName(), b.displayName(),
                                        rule.separationMinutes(), rule.priority(), rule.clinicalAdvice()));
                            }
                        }
                    }
                }

                // Extended clinical reserve DDI rules (matched strictly by exact alias sets)
                String rawA = PrescriptionCdssCatalog.normalizeName(a.source().drugName());
                String rawB = PrescriptionCdssCatalog.normalizeName(b.source().drugName());
                for (PrescriptionCdssCatalog.ReservedRule rule : catalog.reservedRules()) {
                    if (!"DDI".equals(rule.ruleType())) {
                        continue;
                    }
                    boolean matchForward = (rule.aliasesA().contains(nameA) || rule.aliasesA().contains(rawA))
                            && (rule.aliasesB().contains(nameB) || rule.aliasesB().contains(rawB));
                    boolean matchReverse = (rule.aliasesA().contains(nameB) || rule.aliasesA().contains(rawB))
                            && (rule.aliasesB().contains(nameA) || rule.aliasesB().contains(rawA));
                    if (matchForward || matchReverse) {
                        String dedupKey = rule.ruleCode() + ":" + Math.min(a.source().index(), b.source().index())
                                + ":" + Math.max(a.source().index(), b.source().index());
                        if (seen.add(dedupKey)) {
                            findings.add(new PrescriptionCdssResponse.DdiFinding(
                                    rule.ruleCode(), PrescriptionCdssCatalog.SOURCE_EXTENDED_RESERVE,
                                    rule.riskLevel(), statusForRisk(rule.riskLevel()),
                                    a.displayName(), b.displayName(),
                                    rule.warningMessage(), rule.clinicalAdvice(), rule.separationMinutes()));
                            if (rule.separationMinutes() > 0) {
                                constraints.add(new ChronopharmacologyScheduleService.SeparationConstraint(
                                        rule.ruleCode(), a.source().index(), b.source().index(),
                                        a.displayName(), b.displayName(),
                                        rule.separationMinutes(), 10, rule.clinicalAdvice()));
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 2. TCM

    private void evaluateTcmCompatibility(
            List<ResolvedItem> items,
            List<PrescriptionCdssResponse.TcmCompatibilityFinding> findings,
            List<ChronopharmacologyScheduleService.SeparationConstraint> constraints) {
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < items.size(); i++) {
            for (int j = i + 1; j < items.size(); j++) {
                ResolvedItem a = items.get(i);
                ResolvedItem b = items.get(j);
                String herbA = a.canonicalHerb();
                String herbB = b.canonicalHerb();
                if (herbA != null && herbB != null) {
                    for (PrescriptionCdssCatalog.TcmRule rule : catalog.tcmRules()) {
                        if ((herbA.equals(rule.herbA()) && herbB.equals(rule.herbB()))
                                || (herbA.equals(rule.herbB()) && herbB.equals(rule.herbA()))) {
                            String dedupKey = rule.ruleCode() + ":" + Math.min(a.source().index(), b.source().index())
                                    + ":" + Math.max(a.source().index(), b.source().index());
                            if (seen.add(dedupKey)) {
                                findings.add(new PrescriptionCdssResponse.TcmCompatibilityFinding(
                                        rule.ruleCode(), rule.incompatibilityType(), rule.riskLevel(),
                                        AssessmentStatus.FAIL, a.displayName(), b.displayName(),
                                        rule.warningMessage(), rule.clinicalAdvice(), rule.separationMinutes()));
                            }
                        }
                    }
                }
                // Extended reserve TCM rules (e.g. 甘草 + 甘遂) using exact alias set only (never substring!)
                String rawA = PrescriptionCdssCatalog.normalizeName(a.source().drugName());
                String rawB = PrescriptionCdssCatalog.normalizeName(b.source().drugName());
                for (PrescriptionCdssCatalog.ReservedRule rule : catalog.reservedRules()) {
                    if (!"TCM".equals(rule.ruleType())) {
                        continue;
                    }
                    boolean matchForward = rule.aliasesA().contains(rawA) && rule.aliasesB().contains(rawB);
                    boolean matchReverse = rule.aliasesA().contains(rawB) && rule.aliasesB().contains(rawA);
                    if (matchForward || matchReverse) {
                        String dedupKey = rule.ruleCode() + ":" + Math.min(a.source().index(), b.source().index())
                                + ":" + Math.max(a.source().index(), b.source().index());
                        if (seen.add(dedupKey)) {
                            findings.add(new PrescriptionCdssResponse.TcmCompatibilityFinding(
                                    rule.ruleCode(), "十八反", rule.riskLevel(),
                                    AssessmentStatus.FAIL, a.displayName(), b.displayName(),
                                    rule.warningMessage(), rule.clinicalAdvice(), rule.separationMinutes()));
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 3. Duplicate

    private void evaluateDuplicates(
            List<ResolvedItem> items,
            List<PrescriptionCdssResponse.DuplicateFinding> findings) {
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < items.size(); i++) {
            for (int j = i + 1; j < items.size(); j++) {
                ResolvedItem a = items.get(i);
                ResolvedItem b = items.get(j);
                String normA = PrescriptionCdssCatalog.normalizeName(a.displayName());
                String normB = PrescriptionCdssCatalog.normalizeName(b.displayName());

                // Exact same generic drug prescribed twice
                if (!normA.isEmpty() && normA.equals(normB)) {
                    String key = "DUP-SAME:" + normA + ":" + i + ":" + j;
                    if (seen.add(key)) {
                        findings.add(new PrescriptionCdssResponse.DuplicateFinding(
                                "DUP-SAME-001", PrescriptionCdssResponse.RISK_HIGH, AssessmentStatus.FAIL,
                                a.displayName(), a.displayName(), b.displayName(),
                                "同一药品“" + a.displayName() + "”在处方中重复开具。",
                                "请合并为一条处方明细并核对单日总剂量。"));
                    }
                    continue;
                }

                // Explicit duplicate rules (e.g., 布洛芬片 + 布洛芬缓释胶囊)
                for (PrescriptionCdssCatalog.DuplicateRule rule : catalog.duplicateRules()) {
                    String rA = PrescriptionCdssCatalog.normalizeName(rule.drugA());
                    String rB = PrescriptionCdssCatalog.normalizeName(rule.drugB());
                    if ((normA.equals(rA) && normB.equals(rB)) || (normA.equals(rB) && normB.equals(rA))) {
                        String key = rule.ruleCode() + ":" + i + ":" + j;
                        if (seen.add(key)) {
                            findings.add(new PrescriptionCdssResponse.DuplicateFinding(
                                    rule.ruleCode(), rule.riskLevel(), statusForRisk(rule.riskLevel()),
                                    rule.ingredient(), a.displayName(), b.displayName(),
                                    rule.warningMessage(), rule.clinicalAdvice()));
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 4. Dosage & Duration

    private int evaluateDosages(
            List<ResolvedItem> items,
            List<PrescriptionCdssResponse.DosageFinding> findings,
            List<String> limitations) {
        int evaluatedCount = 0;
        for (ResolvedItem r : items) {
            CdssDrugItem src = r.source();
            String idx = String.valueOf(src.index());
            String dosageText = safeText(src.dosage());
            String freqText = safeText(src.frequency());

            if (!r.catalogMatched()) {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, null,
                        AssessmentStatus.UNASSESSABLE,
                        "药品未匹配院内目录，无法评估日极量。",
                        "请确认药品规格并人工核对日剂量上限。"));
                continue;
            }

            PrescriptionCdssCatalog.CatalogDrug drug = r.catalogDrug().orElseThrow();
            if (drug.route() == PrescriptionCdssCatalog.Route.TOPICAL
                    || drug.route() == PrescriptionCdssCatalog.Route.NASAL_SPRAY
                    || drug.route() == PrescriptionCdssCatalog.Route.INHALATION
                    || drug.route() == PrescriptionCdssCatalog.Route.INJECTION) {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, null,
                        AssessmentStatus.UNASSESSABLE,
                        drug.catalogNote() != null ? drug.catalogNote() : "非口服定型制剂，无法换算成人日剂量。",
                        "请按说明书及临床路径人工核对用法用量。"));
                limitations.add("第 " + idx + " 项“" + r.displayName() + "”为非口服定型制剂，日剂量维度标记为 UNASSESSABLE。");
                continue;
            }

            if (drug.dailyMaxMg() == null) {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, null,
                        AssessmentStatus.UNASSESSABLE,
                        drug.catalogNote() != null ? drug.catalogNote() : "目录未标注浓度或成人日极量，无法自动换算。",
                        "请人工核对说明书剂量上限。"));
                limitations.add("第 " + idx + " 项“" + r.displayName() + "”缺少浓度或日极量标准，日剂量标记为 UNASSESSABLE。");
                continue;
            }

            if (dosageText.isEmpty() || freqText.isEmpty()
                    || r.frequencySpec().weightBased() || r.frequencySpec().prn()
                    || dosageText.contains("按体重") || dosageText.contains("必要时")
                    || dosageText.contains("少量多次") || dosageText.contains("薄涂")
                    || dosageText.contains("喷")) {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, null,
                        AssessmentStatus.UNASSESSABLE,
                        "剂量/频次为空或属于按体重/按需/非定标表述，引擎拒绝猜测日剂量。",
                        "请补齐明确单次剂量与频次，或由医生人工复核。"));
                limitations.add("第 " + idx + " 项“" + r.displayName() + "”剂量或频次不可定标（" + dosageText + " / " + freqText + "），标记为 UNASSESSABLE。");
                continue;
            }

            if (LIQUID_OR_SPRAY_PATTERN.matcher(dosageText).find() && drug.strengthPerUnitMg() == null) {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, null,
                        AssessmentStatus.UNASSESSABLE,
                        "液体/喷雾剂型缺少单位浓度换算标准，无法折算有效成分日剂量。",
                        "请结合药品说明书核对单日最大用量。"));
                limitations.add("第 " + idx + " 项“" + r.displayName() + "”为容量表述且缺少浓度参数，标记为 UNASSESSABLE。");
                continue;
            }

            Integer singleDoseMg = parseSingleDoseMg(dosageText, drug);
            if (singleDoseMg == null || r.frequencySpec().dosesPerDay() <= 0) {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, null,
                        AssessmentStatus.UNASSESSABLE,
                        "无法确定性解析剂量文本“" + dosageText + "”与频次“" + freqText + "”。",
                        "请使用规范质量单位（mg/g）或标准片/粒/袋表述。"));
                limitations.add("第 " + idx + " 项“" + r.displayName() + "”剂量文本解析失败，标记为 UNASSESSABLE。");
                continue;
            }

            // Dual-track daily dose calculation:
            // For TCM decoction with "每日一剂分二次温服", daily mass is singleDoseMg * tcmDosesPerDayForMass (NOT * 2!).
            int multiplier = r.frequencySpec().tcmDecoction()
                    ? r.frequencySpec().tcmDosesPerDayForMass()
                    : r.frequencySpec().dosesPerDay();
            int dailyDoseMg = singleDoseMg * multiplier;
            String parsedDailyLabel = formatDoseMg(dailyDoseMg, drug.route() == PrescriptionCdssCatalog.Route.ORAL_DECOCTION);
            evaluatedCount++;

            Integer durationDays = src.durationDays();
            boolean antibiotic = ANTIBIOTIC_NAMES.contains(r.displayName());
            if (dailyDoseMg > drug.dailyMaxMg()) {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, parsedDailyLabel,
                        AssessmentStatus.FAIL,
                        "估算日剂量 " + parsedDailyLabel + " 超过安全日极量上限 "
                                + formatDoseMg(drug.dailyMaxMg(), drug.route() == PrescriptionCdssCatalog.Route.ORAL_DECOCTION) + "。",
                        "请核对单次剂量与给药频次，避免超极量用药。"));
            } else if (durationDays != null && ((antibiotic && durationDays > 10) || (!antibiotic && durationDays > 14))) {
                int maxDays = antibiotic ? 10 : 14;
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, parsedDailyLabel,
                        AssessmentStatus.WARN,
                        "疗程 " + durationDays + " 天超过门诊常规建议疗程（" + maxDays + " 天）。",
                        "请核对慢性病或抗感染疗程指征并在病历中记录。"));
            } else {
                findings.add(new PrescriptionCdssResponse.DosageFinding(
                        idx, r.displayName(), dosageText, freqText, parsedDailyLabel,
                        AssessmentStatus.PASS,
                        "日剂量 " + parsedDailyLabel + " 在安全上限 "
                                + formatDoseMg(drug.dailyMaxMg(), drug.route() == PrescriptionCdssCatalog.Route.ORAL_DECOCTION) + " 内。",
                        "符合常规剂量范围。"));
            }
        }
        return evaluatedCount;
    }

    private Integer parseSingleDoseMg(String dosageText, PrescriptionCdssCatalog.CatalogDrug drug) {
        // Prefer explicit mass inside text (e.g., "1袋(3g)" -> 3000mg, "0.25g" -> 250mg, "500mg" -> 500mg)
        Matcher massMatcher = MASS_PATTERN.matcher(dosageText);
        if (massMatcher.find()) {
            BigDecimal value = new BigDecimal(massMatcher.group(1));
            String unit = massMatcher.group(2).toLowerCase(Locale.ROOT);
            if ("g".equals(unit) || "克".equals(unit)) {
                return value.multiply(BigDecimal.valueOf(1000)).intValue();
            }
            return value.intValue();
        }
        // Fallback to discrete unit count when catalog provides verified strengthPerUnitMg
        Matcher unitMatcher = UNIT_COUNT_PATTERN.matcher(dosageText);
        if (unitMatcher.find() && drug.strengthPerUnitMg() != null) {
            BigDecimal count = new BigDecimal(unitMatcher.group(1));
            return count.multiply(BigDecimal.valueOf(drug.strengthPerUnitMg())).intValue();
        }
        return null;
    }

    // ------------------------------------------------------------------ 5. Population & Allergy

    private boolean evaluatePopulation(
            CdssEvaluationContext context,
            List<ResolvedItem> items,
            List<PrescriptionCdssResponse.PopulationFinding> findings,
            List<String> limitations) {
        boolean anyUnassessable = false;

        if (!context.patientLookupAvailable()) {
            anyUnassessable = true;
            limitations.add("未关联有效就诊记录或患者服务暂不可用，年龄与过敏史校验标记为 UNASSESSABLE。");
            findings.add(new PrescriptionCdssResponse.PopulationFinding(
                    "PATIENT_CONTEXT_MISSING", "全部药品", PrescriptionCdssResponse.RISK_INCOMPLETE,
                    AssessmentStatus.UNASSESSABLE,
                    "未获取到服务端可信患者档案，无法自动评估年龄禁忌与过敏交叉。",
                    "请在接诊上下文中预览或人工核对患者年龄与过敏史。"));
            return true;
        }

        // 5a. Allergy 3-state parsing
        ParsedAllergy parsedAllergy = parseAllergyHistory(context.allergyHistory());
        if (parsedAllergy.state() == AllergyState.NOT_RECORDED) {
            anyUnassessable = true;
            limitations.add("患者过敏史未记录或不详，过敏交叉维度标记为 UNASSESSABLE（不可当作无过敏）。");
            findings.add(new PrescriptionCdssResponse.PopulationFinding(
                    "ALLERGY_NOT_RECORDED", "全部药品", PrescriptionCdssResponse.RISK_INCOMPLETE,
                    AssessmentStatus.UNASSESSABLE,
                    "患者档案中过敏史未记录或不详，无法排除药物过敏风险。",
                    "开方前请向患者当面核实过敏史并补录档案。"));
        } else if (parsedAllergy.state() == AllergyState.ALLERGY_RECORDED) {
            if (parsedAllergy.hasUnstructuredPositive()) {
                limitations.add("患者存在未结构化或待排除的过敏描述，请医生人工核对过敏原明细。");
            }
            for (ResolvedItem r : items) {
                Set<String> drugAllergens = r.catalogDrug()
                        .map(PrescriptionCdssCatalog.CatalogDrug::allergyKeywords)
                        .orElse(Set.of());
                boolean directHit = false;
                for (String pos : parsedAllergy.positiveKeywords()) {
                    if (drugAllergens.contains(pos)
                            || (pos.contains("青霉素") && PENICILLIN_NAMES.contains(r.displayName()))
                            || (pos.contains("头孢") && CEPHALOSPORIN_NAMES.contains(r.displayName()))
                            || ((pos.contains("布洛芬") || pos.contains("非甾体") || pos.contains("阿司匹林"))
                                    && NSAID_NAMES.contains(r.displayName()))
                            || ((pos.contains("左氧氟沙星") || pos.contains("喹诺酮"))
                                    && QUINOLONE_NAMES.contains(r.displayName()))) {
                        directHit = true;
                        findings.add(new PrescriptionCdssResponse.PopulationFinding(
                                "ALLERGY_DIRECT", r.displayName(), PrescriptionCdssResponse.RISK_CRITICAL,
                                AssessmentStatus.FAIL,
                                "患者过敏史包含“" + pos + "”，与处方药品“" + r.displayName() + "”存在直接过敏禁忌。",
                                "禁止开具该药，请更换无交叉过敏风险的替代方案。"));
                        break;
                    }
                }
                if (!directHit && parsedAllergy.positiveKeywords().stream().anyMatch(p -> p.contains("青霉素"))
                        && CEPHALOSPORIN_NAMES.contains(r.displayName())) {
                    findings.add(new PrescriptionCdssResponse.PopulationFinding(
                            "ALLERGY_CROSS", r.displayName(), PrescriptionCdssResponse.RISK_HIGH,
                            AssessmentStatus.FAIL,
                            "患者有青霉素类过敏史，使用头孢菌素“" + r.displayName() + "”存在交叉过敏风险。",
                            "请核实既往过敏反应严重程度（如休克史禁用），必要时更换非 β-内酰胺类抗菌药。"));
                }
            }
        }

        // 5b. Age evaluation anchored strictly to referenceDate
        if (context.patientBirthDate() == null || context.referenceDate() == null) {
            anyUnassessable = true;
            limitations.add("缺少患者出生日期或就诊/开方参考日期，年龄分段禁忌标记为 UNASSESSABLE。");
            findings.add(new PrescriptionCdssResponse.PopulationFinding(
                    "AGE_UNASSESSABLE", "全部药品", PrescriptionCdssResponse.RISK_INCOMPLETE,
                    AssessmentStatus.UNASSESSABLE,
                    "缺少出生日期或有效参考日期，无法确定性计算就诊时点年龄。",
                    "请人工核实患者年龄并复核儿童/老年用药禁忌。"));
        } else {
            int ageYears = Period.between(context.patientBirthDate(), context.referenceDate()).getYears();
            if (ageYears < 0 || ageYears > 130) {
                anyUnassessable = true;
                limitations.add("患者出生日期与参考日期差值异常，年龄维度标记为 UNASSESSABLE。");
            } else {
                for (ResolvedItem r : items) {
                    if (ageYears < 18 && QUINOLONE_NAMES.contains(r.displayName())) {
                        findings.add(new PrescriptionCdssResponse.PopulationFinding(
                                "AGE_PEDIATRIC_CONTRAINDICATION", r.displayName(), PrescriptionCdssResponse.RISK_CRITICAL,
                                AssessmentStatus.FAIL,
                                "患者就诊时点年龄为 " + ageYears + " 岁（<18岁），禁用喹诺酮类抗菌药“" + r.displayName() + "”（可能影响软骨发育）。",
                                "未成年人禁止使用左氧氟沙星，请更换儿童安全抗菌药。"));
                    }
                    if (ageYears >= 65 && NSAID_NAMES.contains(r.displayName())) {
                        findings.add(new PrescriptionCdssResponse.PopulationFinding(
                                "AGE_ELDERLY_CAUTION", r.displayName(), PrescriptionCdssResponse.RISK_MEDIUM,
                                AssessmentStatus.WARN,
                                "患者就诊时点年龄为 " + ageYears + " 岁（≥65岁），使用 NSAIDs“" + r.displayName() + "”需警惕消化道出血与肾损伤风险。",
                                "建议最低有效剂量短期使用，并评估联用胃黏膜保护剂。"));
                    }
                }
            }
        }

        return anyUnassessable;
    }

    /**
     * Three-state free-text allergy parser:
     * 1) null/blank/unknown tokens -> NOT_RECORDED
     * 2) all clauses negated (e.g. "否认青霉素过敏", "无药物过敏史") -> EXPLICITLY_DENIED
     * 3) positive clauses matched to canonical allergen keywords -> ALLERGY_RECORDED
     */
    public static ParsedAllergy parseAllergyHistory(String allergyHistory) {
        if (allergyHistory == null || allergyHistory.isBlank()) {
            return new ParsedAllergy(AllergyState.NOT_RECORDED, Set.of(), false);
        }
        String trimmed = allergyHistory.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (String unknown : UNKNOWN_ALLERGY_TOKENS) {
            if (upper.contains(unknown)) {
                return new ParsedAllergy(AllergyState.NOT_RECORDED, Set.of(), false);
            }
        }

        String[] clauses = trimmed.split("[,，;；。、\\n]+");
        Set<String> positives = new LinkedHashSet<>();
        boolean anyNonNegatedClause = false;
        boolean hasUnstructuredPositive = false;

        for (String rawClause : clauses) {
            String clause = rawClause.trim();
            if (clause.isEmpty()) {
                continue;
            }
            if (startsWithNegation(clause)) {
                continue;
            }
            anyNonNegatedClause = true;
            String normalizedClause = PrescriptionCdssCatalog.normalizeName(clause);
            boolean matchedKnown = false;
            for (Map.Entry<String, Set<String>> entry : KNOWN_ALLERGY_CLASSES.entrySet()) {
                for (String kw : entry.getValue()) {
                    if (normalizedClause.contains(PrescriptionCdssCatalog.normalizeName(kw))) {
                        positives.add(PrescriptionCdssCatalog.normalizeName(entry.getKey()));
                        matchedKnown = true;
                    }
                }
            }
            if (!matchedKnown || clause.contains("疑似") || clause.contains("待排除") || clause.contains("可能")) {
                hasUnstructuredPositive = true;
            }
        }

        if (!anyNonNegatedClause) {
            return new ParsedAllergy(AllergyState.EXPLICITLY_DENIED, Set.of(), false);
        }
        return new ParsedAllergy(AllergyState.ALLERGY_RECORDED, Collections.unmodifiableSet(positives),
                hasUnstructuredPositive);
    }

    private static boolean startsWithNegation(String clause) {
        for (String prefix : NEGATION_PREFIXES) {
            if (clause.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Frequency parser

    private FrequencySpec parseFrequency(CdssDrugItem item, PrescriptionCdssCatalog.CatalogDrug drug) {
        String raw = safeText(item.frequency());
        String upper = raw.toUpperCase(Locale.ROOT);
        String dosageRaw = safeText(item.dosage());
        String usageRaw = safeText(item.usageMethod());

        if (drug != null) {
            if (drug.route() == PrescriptionCdssCatalog.Route.TOPICAL) {
                return unscheduled(raw, false, false, "外用制剂按患处涂抹，不纳入 24h 口服时间轴");
            }
            if (drug.route() == PrescriptionCdssCatalog.Route.NASAL_SPRAY
                    || drug.route() == PrescriptionCdssCatalog.Route.INHALATION) {
                return unscheduled(raw, false, false, "吸入/鼻喷制剂按需喷吸，不纳入 24h 口服时间轴");
            }
            if (drug.route() == PrescriptionCdssCatalog.Route.INJECTION) {
                return unscheduled(raw, false, false, "注射剂由医护按医嘱执行，不纳入居家服药时间轴");
            }
            if ("MED-COM-003".equals(drug.medicineCode()) || "MED-CARD-004".equals(drug.medicineCode())) {
                return unscheduled(raw, false, true, drug.catalogNote() != null ? drug.catalogNote() : "按需使用，不排入固定时段");
            }
        }

        if (dosageRaw.contains("按体重") || raw.contains("按体重")) {
            return unscheduled(raw, true, false, "按体重计算剂量，需核实实际体重后由医生确定服药安排");
        }
        if (raw.contains("必要时") || upper.contains("PRN") || dosageRaw.contains("必要时")
                || raw.contains("少量多次") || dosageRaw.contains("少量多次")) {
            return unscheduled(raw, false, true, "按需/少量多次给药，无固定 24h 定时槽");
        }
        if (raw.isEmpty()) {
            return unscheduled("", false, false, "频次为空，无法自动生成 24h 服药时段");
        }

        // TCM decoction pattern: "每日一剂分二次温服" -> daily mass = 1剂, schedule = 2 times (08:30, 19:00)
        if ((drug != null && drug.route() == PrescriptionCdssCatalog.Route.ORAL_DECOCTION)
                || raw.contains("剂") || raw.contains("温服")) {
            int dosesForMass = 1;
            Matcher m = DAILY_DECOCTION_PATTERN.matcher(raw);
            if (m.find()) {
                dosesForMass = parseChineseOrDigit(m.group(1), 1);
            }
            List<Integer> times = raw.contains("三次") || raw.contains("3次")
                    ? List.of(510, 750, 1110)
                    : List.of(510, 1140); // 08:30, 19:00
            return new FrequencySpec(raw, times, times.size(), true, false, false, null, true, dosesForMass);
        }

        // Every N hours (q8h / q12h / 每8小时)
        Matcher everyHours = EVERY_HOURS_PATTERN.matcher(raw);
        if (everyHours.find()) {
            int hours = Integer.parseInt(everyHours.group(1) != null ? everyHours.group(1) : everyHours.group(2));
            if (hours == 8) {
                return new FrequencySpec(raw, List.of(420, 900, 1380), 3, true, false, false, null, false, 3);
            }
            if (hours == 12) {
                return new FrequencySpec(raw, List.of(480, 1200), 2, true, false, false, null, false, 2);
            }
            if (hours == 6) {
                return new FrequencySpec(raw, List.of(390, 750, 1110, 1380), 4, true, false, false, null, false, 4);
            }
        }

        // Standard qn / bedtime
        if (upper.equals("QN") || raw.contains("睡前") || raw.contains("每晚")) {
            return new FrequencySpec(raw, List.of(1320), 1, true, false, false, null, false, 1);
        }

        int timesPerDay = resolveTimesPerDay(raw, upper);
        if (timesPerDay <= 0) {
            return unscheduled(raw, false, false, "频次“" + raw + "”无法确定性映射至标准时段");
        }

        List<Integer> baseMinutes = selectBaselineMinutes(timesPerDay, usageRaw, raw, drug);
        return new FrequencySpec(raw, baseMinutes, timesPerDay, true, false, false, null, false, timesPerDay);
    }

    private int resolveTimesPerDay(String raw, String upper) {
        if (upper.equals("QD") || upper.contains("QD")) {
            return 1;
        }
        if (upper.equals("BID") || upper.contains("BID")) {
            return 2;
        }
        if (upper.equals("TID") || upper.contains("TID")) {
            return 3;
        }
        if (upper.equals("QID") || upper.contains("QID")) {
            return 4;
        }
        Matcher m = DAILY_TIMES_CN_PATTERN.matcher(raw);
        if (m.find()) {
            return parseChineseOrDigit(m.group(1), 0);
        }
        if (raw.contains("一次") || raw.contains("1次")) {
            return 1;
        }
        if (raw.contains("二次") || raw.contains("两次") || raw.contains("2次")) {
            return 2;
        }
        if (raw.contains("三次") || raw.contains("3次")) {
            return 3;
        }
        if (raw.contains("四次") || raw.contains("4次")) {
            return 4;
        }
        return 0;
    }

    private List<Integer> selectBaselineMinutes(
            int timesPerDay, String usageRaw, String freqRaw, PrescriptionCdssCatalog.CatalogDrug drug) {
        String hint = usageRaw + " " + freqRaw;
        boolean beforeMeal = hint.contains("餐前") || hint.contains("饭前") || hint.contains("空腹")
                || (drug != null && "MED-DIG-001".equals(drug.medicineCode()));
        boolean bedtime = hint.contains("睡前") || hint.contains("每晚")
                || (drug != null && "MED-RESP-002".equals(drug.medicineCode()));

        if (timesPerDay == 1) {
            if (bedtime) {
                return List.of(1320); // 22:00
            }
            if (beforeMeal) {
                return List.of(450); // 07:30 早餐前
            }
            return List.of(510); // 08:30 早餐后
        }
        if (timesPerDay == 2) {
            return beforeMeal ? List.of(450, 1080) : List.of(510, 1110); // 07:30/18:00 or 08:30/18:30
        }
        if (timesPerDay == 3) {
            return beforeMeal ? List.of(450, 720, 1080) : List.of(510, 750, 1110); // 早/中/晚
        }
        return List.of(480, 750, 1080, 1320); // 4次: 08:00, 12:30, 18:00, 22:00
    }

    private static FrequencySpec unscheduled(String label, boolean weightBased, boolean prn, String reason) {
        return new FrequencySpec(label, List.of(), 0, false, weightBased, prn, reason, false, 0);
    }

    private static int parseChineseOrDigit(String token, int fallback) {
        return switch (token) {
            case "1", "一" -> 1;
            case "2", "二", "两" -> 2;
            case "3", "三" -> 3;
            case "4", "四" -> 4;
            case "5", "五" -> 5;
            case "6", "六" -> 6;
            default -> fallback;
        };
    }

    // ------------------------------------------------------------------ Graph & Scoring helpers

    private PrescriptionCdssResponse.SafetyGraph buildSafetyGraph(
            List<ResolvedItem> items,
            List<PrescriptionCdssResponse.DdiFinding> ddiFindings,
            List<PrescriptionCdssResponse.TcmCompatibilityFinding> tcmFindings,
            List<PrescriptionCdssResponse.DuplicateFinding> dupFindings,
            List<PrescriptionCdssResponse.DosageFinding> dosageFindings,
            List<PrescriptionCdssResponse.PopulationFinding> popFindings) {
        List<PrescriptionCdssResponse.GraphNode> nodes = new ArrayList<>();
        List<PrescriptionCdssResponse.GraphLink> links = new ArrayList<>();
        Map<String, String> drugNodeIds = new LinkedHashMap<>();

        int drugStep = items.size() <= 1 ? 0 : Math.max(60, 320 / Math.max(1, items.size() - 1));
        int idx = 0;
        for (ResolvedItem r : items) {
            String nodeId = "drug-" + r.source().index();
            String risk = highestRiskForDrug(r.displayName(), ddiFindings, tcmFindings, dupFindings, dosageFindings, popFindings);
            int y = 70 + idx * drugStep;
            nodes.add(new PrescriptionCdssResponse.GraphNode(
                    nodeId, r.displayName(), "DRUG", 160, y, 36, risk));
            drugNodeIds.putIfAbsent(r.displayName(), nodeId);
            idx++;
        }

        record RiskNodeSpec(String id, String label, String riskLevel, List<String> linkedDrugs, String edgeLabel) {}
        List<RiskNodeSpec> riskSpecs = new ArrayList<>();
        int rSeq = 1;
        for (PrescriptionCdssResponse.DdiFinding f : ddiFindings) {
            riskSpecs.add(new RiskNodeSpec("risk-ddi-" + (rSeq++), f.ruleCode() + " 相互作用",
                    f.riskLevel(), List.of(f.drugA(), f.drugB()), f.riskLevel()));
        }
        for (PrescriptionCdssResponse.TcmCompatibilityFinding f : tcmFindings) {
            riskSpecs.add(new RiskNodeSpec("risk-tcm-" + (rSeq++), f.ruleCode() + " " + f.incompatibilityType(),
                    f.riskLevel(), List.of(f.herbA(), f.herbB()), f.incompatibilityType()));
        }
        for (PrescriptionCdssResponse.DuplicateFinding f : dupFindings) {
            riskSpecs.add(new RiskNodeSpec("risk-dup-" + (rSeq++), f.ruleCode() + " 重复用药",
                    f.riskLevel(), List.of(f.drugA(), f.drugB()), "重复成分"));
        }
        for (PrescriptionCdssResponse.DosageFinding f : dosageFindings) {
            if (f.status() == AssessmentStatus.FAIL || f.status() == AssessmentStatus.WARN) {
                String lvl = f.status() == AssessmentStatus.FAIL ? PrescriptionCdssResponse.RISK_HIGH : PrescriptionCdssResponse.RISK_MEDIUM;
                riskSpecs.add(new RiskNodeSpec("risk-dose-" + (rSeq++), "剂量/疗程告警",
                        lvl, List.of(f.drugName()), f.status().name()));
            }
        }
        for (PrescriptionCdssResponse.PopulationFinding f : popFindings) {
            if (f.status() == AssessmentStatus.FAIL || f.status() == AssessmentStatus.WARN) {
                riskSpecs.add(new RiskNodeSpec("risk-pop-" + (rSeq++), f.findingType(),
                        f.riskLevel(), List.of(f.drugName()), f.riskLevel()));
            }
        }

        if (riskSpecs.isEmpty()) {
            nodes.add(new PrescriptionCdssResponse.GraphNode(
                    "safe-pass", "已评估维度无风险告警", "SAFE", 620, 180, 40, PrescriptionCdssResponse.RISK_SAFE));
            for (String drugId : drugNodeIds.values()) {
                links.add(new PrescriptionCdssResponse.GraphLink(drugId, "safe-pass", "安全通过", PrescriptionCdssResponse.RISK_SAFE));
            }
        } else {
            int riskStep = riskSpecs.size() <= 1 ? 0 : Math.max(60, 320 / Math.max(1, riskSpecs.size() - 1));
            for (int k = 0; k < riskSpecs.size(); k++) {
                RiskNodeSpec spec = riskSpecs.get(k);
                int y = 70 + k * riskStep;
                nodes.add(new PrescriptionCdssResponse.GraphNode(
                        spec.id(), spec.label(), "RISK", 620, y, 38, spec.riskLevel()));
                for (String drugName : spec.linkedDrugs()) {
                    String drugNodeId = drugNodeIds.get(drugName);
                    if (drugNodeId != null) {
                        links.add(new PrescriptionCdssResponse.GraphLink(drugNodeId, spec.id(), spec.edgeLabel(), spec.riskLevel()));
                    }
                }
            }
        }

        return new PrescriptionCdssResponse.SafetyGraph("none", nodes, links);
    }

    private String highestRiskForDrug(
            String drugName,
            List<PrescriptionCdssResponse.DdiFinding> ddi,
            List<PrescriptionCdssResponse.TcmCompatibilityFinding> tcm,
            List<PrescriptionCdssResponse.DuplicateFinding> dup,
            List<PrescriptionCdssResponse.DosageFinding> dosage,
            List<PrescriptionCdssResponse.PopulationFinding> pop) {
        List<String> risks = new ArrayList<>();
        ddi.stream().filter(f -> drugName.equals(f.drugA()) || drugName.equals(f.drugB())).forEach(f -> risks.add(f.riskLevel()));
        tcm.stream().filter(f -> drugName.equals(f.herbA()) || drugName.equals(f.herbB())).forEach(f -> risks.add(f.riskLevel()));
        dup.stream().filter(f -> drugName.equals(f.drugA()) || drugName.equals(f.drugB())).forEach(f -> risks.add(f.riskLevel()));
        dosage.stream().filter(f -> drugName.equals(f.drugName())).forEach(f -> {
            if (f.status() == AssessmentStatus.FAIL) {
                risks.add(PrescriptionCdssResponse.RISK_HIGH);
            } else if (f.status() == AssessmentStatus.WARN) {
                risks.add(PrescriptionCdssResponse.RISK_MEDIUM);
            }
        });
        pop.stream().filter(f -> drugName.equals(f.drugName()) && (f.status() == AssessmentStatus.FAIL || f.status() == AssessmentStatus.WARN))
                .forEach(f -> risks.add(f.riskLevel()));
        return highestRisk(risks);
    }

    private static AssessmentStatus statusForRisk(String riskLevel) {
        if (PrescriptionCdssResponse.RISK_CRITICAL.equals(riskLevel)
                || PrescriptionCdssResponse.RISK_HIGH.equals(riskLevel)) {
            return AssessmentStatus.FAIL;
        }
        return AssessmentStatus.WARN;
    }

    private static AssessmentStatus computePairDimensionStatus(List<AssessmentStatus> statuses, boolean anyUnmatched) {
        if (statuses.contains(AssessmentStatus.FAIL)) {
            return AssessmentStatus.FAIL;
        }
        if (statuses.contains(AssessmentStatus.WARN)) {
            return AssessmentStatus.WARN;
        }
        return anyUnmatched ? AssessmentStatus.UNASSESSABLE : AssessmentStatus.PASS;
    }

    private static AssessmentStatus computeDosageDimensionStatus(
            List<PrescriptionCdssResponse.DosageFinding> findings, boolean anyUnassessable) {
        if (findings.stream().anyMatch(f -> f.status() == AssessmentStatus.FAIL)) {
            return AssessmentStatus.FAIL;
        }
        if (findings.stream().anyMatch(f -> f.status() == AssessmentStatus.WARN)) {
            return AssessmentStatus.WARN;
        }
        return (findings.isEmpty() || anyUnassessable) ? AssessmentStatus.UNASSESSABLE : AssessmentStatus.PASS;
    }

    private static AssessmentStatus computePopulationDimensionStatus(
            List<PrescriptionCdssResponse.PopulationFinding> findings, boolean anyUnassessable) {
        if (findings.stream().anyMatch(f -> f.status() == AssessmentStatus.FAIL)) {
            return AssessmentStatus.FAIL;
        }
        if (findings.stream().anyMatch(f -> f.status() == AssessmentStatus.WARN)) {
            return AssessmentStatus.WARN;
        }
        return anyUnassessable ? AssessmentStatus.UNASSESSABLE : AssessmentStatus.PASS;
    }

    private static String summarizeDimension(AssessmentStatus status, int hitCount, String passText) {
        return switch (status) {
            case FAIL -> "检出 " + hitCount + " 项高危/禁忌告警，须医生核查处理";
            case WARN -> "检出 " + hitCount + " 项风险提示，建议关注";
            case UNASSESSABLE -> "存在未评估或缺失数据项，当前维度结论不完整";
            case PASS -> passText;
        };
    }

    private static int scoreFromRisks(List<String> risks) {
        int score = 100;
        for (String risk : risks) {
            if (PrescriptionCdssResponse.RISK_CRITICAL.equals(risk)) {
                score -= 45;
            } else if (PrescriptionCdssResponse.RISK_HIGH.equals(risk)) {
                score -= 25;
            } else if (PrescriptionCdssResponse.RISK_MEDIUM.equals(risk)) {
                score -= 12;
            } else if (PrescriptionCdssResponse.RISK_LOW.equals(risk)) {
                score -= 5;
            }
        }
        return Math.max(0, score);
    }

    private static int scoreFromStatuses(List<AssessmentStatus> statuses) {
        int score = 100;
        for (AssessmentStatus s : statuses) {
            if (s == AssessmentStatus.FAIL) {
                score -= 30;
            } else if (s == AssessmentStatus.WARN) {
                score -= 12;
            }
        }
        return Math.max(0, score);
    }

    private static int averageNonNullScores(Integer... scores) {
        int sum = 0;
        int count = 0;
        for (Integer s : scores) {
            if (s != null) {
                sum += s;
                count++;
            }
        }
        return count == 0 ? 0 : Math.round((float) sum / count);
    }

    private static String resolveOverallRiskLevel(
            List<String> risks,
            int unassessableItems,
            List<PrescriptionCdssResponse.DimensionStatus> dimensions) {
        String top = highestRisk(risks);
        if (!PrescriptionCdssResponse.RISK_SAFE.equals(top)) {
            return top;
        }
        boolean anyDimUnassessable = dimensions.stream().anyMatch(d -> d.status() == AssessmentStatus.UNASSESSABLE);
        return (unassessableItems > 0 || anyDimUnassessable)
                ? PrescriptionCdssResponse.RISK_INCOMPLETE
                : PrescriptionCdssResponse.RISK_SAFE;
    }

    private static String highestRisk(List<String> risks) {
        if (risks.contains(PrescriptionCdssResponse.RISK_CRITICAL)) {
            return PrescriptionCdssResponse.RISK_CRITICAL;
        }
        if (risks.contains(PrescriptionCdssResponse.RISK_HIGH)) {
            return PrescriptionCdssResponse.RISK_HIGH;
        }
        if (risks.contains(PrescriptionCdssResponse.RISK_MEDIUM)) {
            return PrescriptionCdssResponse.RISK_MEDIUM;
        }
        if (risks.contains(PrescriptionCdssResponse.RISK_LOW)) {
            return PrescriptionCdssResponse.RISK_LOW;
        }
        return PrescriptionCdssResponse.RISK_SAFE;
    }

    private static String formatDoseMg(int mg, boolean preferGrams) {
        if (preferGrams || mg >= 1000) {
            BigDecimal g = BigDecimal.valueOf(mg).divide(BigDecimal.valueOf(1000)).stripTrailingZeros();
            return g.toPlainString() + "g/日";
        }
        return mg + "mg/日";
    }

    private static String safeName(String name) {
        return name == null || name.isBlank() ? "未命名药品" : name.trim();
    }

    private static String safeText(String value) {
        return value == null ? "" : value.trim();
    }
}
