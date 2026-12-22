package com.neusoft.cloudclinic.prescription.application.cdss;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Deterministic CDSS catalog and rule library.
 *
 * <p>Every drug entry is bound to a real {@code catalog-service} row from {@code V1_4_0} (15),
 * {@code V1_5_0} (15), {@code V1_7_0} (16 TCM decoction pieces) and {@code V1_1_0} (3 legacy rows):
 * 49 in-stock medicines in total. Usage is always addressed by {@code medicineCode} plus the
 * canonical {@code genericName}; the numeric {@code drugId} is used only as an optimistic hint.</p>
 *
 * <p>DDI rule codes and grades are aligned with ai-service {@code V9_2_0}
 * ({@code DS-DDI-001..010}) and {@code V9_3_0} ({@code TCM-DDI-001/002}). The local wording of
 * {@code DS-DDI-004} is corrected: metoprolol tartrate is a cardioselective beta-1 blocker, not a
 * non-selective one. Classic rules whose drugs are outside the in-stock catalog (warfarin,
 * aspirin, kansui, levothyroxine) are marked {@code EXTENDED_CLINICAL_RESERVE}.</p>
 *
 * <p>十八反 / 十九畏 herbs are resolved through an explicit processing map
 * ({@code Map<String, String>}); there is no global 「片」 stripping and no substring matching, so
 * 「复方甘草片」 can never be mistaken for the 甘草 decoction piece.</p>
 */
@Component
public class PrescriptionCdssCatalog {

    public static final String ANALYSIS_SOURCE = "DETERMINISTIC_CDSS_ENGINE";
    public static final String CATALOG_VERSION = "CDSS-T42-CATALOG-V1";
    public static final String RULE_VERSION = "CDSS-T42-RULES-2026.12";
    public static final String AS_OF = "2026-12-22";

    public static final String SOURCE_AI_RULE = "AI_DRUG_SAFETY_RULE";
    public static final String SOURCE_AI_RULE_TCM = "AI_DRUG_SAFETY_RULE_TCM";
    public static final String SOURCE_CATALOG_HIGH_FREQUENCY = "CATALOG_HIGH_FREQUENCY_COMBO";
    public static final String SOURCE_EXTENDED_RESERVE = "EXTENDED_CLINICAL_RESERVE";

    public static final String DISCLAIMER = "本结论由本地确定性规则引擎依据院内药品目录与规则库生成，仅供参考（advisory only），"
            + "不构成用药指令，不替代药师审方与医生临床判断；规则未覆盖的情形一律标注为“未评估”。";

    /** Administration route; drives both dose parsing and scheduling eligibility. */
    public enum Route {
        ORAL,
        ORAL_LIQUID,
        ORAL_DECOCTION,
        SUBLINGUAL,
        TOPICAL,
        INHALATION,
        NASAL_SPRAY,
        INJECTION
    }

    /** Separation groups that need a minimum gap against every other scheduled oral drug. */
    public enum SeparationGroup {
        NONE,
        ADSORBENT,
        ANTACID,
        PROBIOTIC
    }

    public record CatalogDrug(Long seedId, String medicineCode, String genericName, String specification,
            String dosageForm, Route route, Integer strengthPerUnitMg, String unitLabel, Integer dailyMaxMg,
            SeparationGroup separationGroup, Set<String> allergyKeywords, String catalogNote) {
    }

    public record DdiRule(String ruleCode, String source, String riskLevel, String drugA, String drugB,
            String warningMessage, String clinicalAdvice, int separationMinutes, int priority) {
    }

    public record TcmRule(String ruleCode, String incompatibilityType, String riskLevel, String herbA, String herbB,
            String warningMessage, String clinicalAdvice, int separationMinutes) {
    }

    public record DuplicateRule(String ruleCode, String riskLevel, String ingredient, String drugA, String drugB,
            String warningMessage, String clinicalAdvice) {
    }

    /**
     * Rule whose drugs are not all inside the in-stock catalog. It still fires when the prescribed
     * text resolves to one of the explicit aliases, and its source is always
     * {@code EXTENDED_CLINICAL_RESERVE}.
     */
    public record ReservedRule(String ruleCode, String ruleType, String riskLevel, String drugA,
            Set<String> aliasesA, String drugB, Set<String> aliasesB, String warningMessage, String clinicalAdvice,
            int separationMinutes) {
    }

    private final Map<Long, CatalogDrug> drugsById = new LinkedHashMap<>();
    private final Map<String, List<CatalogDrug>> drugsByGenericName = new LinkedHashMap<>();
    private final List<DdiRule> ddiRules;
    private final List<TcmRule> tcmRules;
    private final List<DuplicateRule> duplicateRules;
    private final List<ReservedRule> reservedRules;

    public PrescriptionCdssCatalog() {
        List<CatalogDrug> drugs = buildDrugs();
        for (CatalogDrug drug : drugs) {
            if (drug.seedId() != null) {
                drugsById.put(drug.seedId(), drug);
            }
            drugsByGenericName.computeIfAbsent(normalizeName(drug.genericName()), key -> new ArrayList<>()).add(drug);
        }
        this.ddiRules = buildDdiRules();
        this.tcmRules = buildTcmRules();
        this.duplicateRules = buildDuplicateRules();
        this.reservedRules = buildReservedRules();
    }

    // ------------------------------------------------------------------ drugs

    public List<CatalogDrug> drugs() {
        return drugsByGenericName.values().stream().flatMap(List::stream).toList();
    }

    public Optional<CatalogDrug> findById(Long drugId) {
        return drugId == null ? Optional.empty() : Optional.ofNullable(drugsById.get(drugId));
    }

    public Optional<CatalogDrug> findByGenericName(String genericName) {
        List<CatalogDrug> matches = drugsByGenericName.get(normalizeName(NAME_ALIASES.getOrDefault(
                normalizeName(genericName), genericName)));
        if (matches == null || matches.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(matches.get(0));
    }

    /**
     * Resolves a prescribed line to a catalog row: the numeric drug id wins when it exists in the
     * catalog, otherwise the canonical generic name is used, with an explicit alias table for
     * legacy naming variants.
     */
    public Optional<CatalogDrug> resolve(Long drugId, String drugName) {
        Optional<CatalogDrug> byId = findById(drugId);
        if (byId.isPresent()) {
            return byId;
        }
        if (drugName == null || drugName.isBlank()) {
            return Optional.empty();
        }
        return findByGenericName(drugName);
    }

    /**
     * Resolves a Chinese herbal name to the catalog round-herb name using an explicit processing
     * map only. Unmapped names (for example 「复方甘草片」) resolve to {@code null} and can never take
     * part in a 十八反 / 十九畏 rule.
     */
    public String canonicalHerb(String herbName) {
        String key = normalizeName(herbName);
        if (key.isEmpty()) {
            return null;
        }
        String canonical = HERB_CANONICAL.get(key);
        if (canonical == null) {
            return null;
        }
        return drugsByGenericName.containsKey(canonical) ? canonical : null;
    }

    public static String normalizeName(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('（', '(').replace('）', ')').replace('【', '(').replace('】', ')')
                .replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    public List<DdiRule> ddiRules() {
        return ddiRules;
    }

    public List<TcmRule> tcmRules() {
        return tcmRules;
    }

    public List<DuplicateRule> duplicateRules() {
        return duplicateRules;
    }

    public List<ReservedRule> reservedRules() {
        return reservedRules;
    }

    // ------------------------------------------------------------------ data

    private List<CatalogDrug> buildDrugs() {
        List<CatalogDrug> drugs = new ArrayList<>();
        // catalog-service V1_4_0__catalog_initial_data_expansion.sql
        drugs.add(drug(1001L, "MED-RESP-001", "盐酸氨溴索口服液", "100ml/瓶", "口服液", Route.ORAL_LIQUID,
                null, null, null, SeparationGroup.NONE, allergens("氨溴索"),
                "口服液规格未标注每毫升浓度，无法由剂量文本换算日剂量"));
        drugs.add(drug(1002L, "MED-RESP-002", "孟鲁司特钠片", "10mg*5片", "片剂", Route.ORAL,
                10, "片", 10, SeparationGroup.NONE, allergens("孟鲁司特"), null));
        drugs.add(drug(1003L, "MED-RESP-003", "沙丁胺醇气雾剂", "100ug*200揿", "气雾剂", Route.INHALATION,
                null, null, null, SeparationGroup.NONE, allergens("沙丁胺醇"), "吸入制剂按揿给药，不纳入定时服药轴"));
        drugs.add(drug(1004L, "MED-CARD-001", "苯磺酸氨氯地平片", "5mg*7片", "片剂", Route.ORAL,
                5, "片", 10, SeparationGroup.NONE, allergens("氨氯地平"), null));
        drugs.add(drug(1005L, "MED-CARD-002", "酒石酸美托洛尔片", "25mg*20片", "片剂", Route.ORAL,
                25, "片", 100, SeparationGroup.NONE, allergens("美托洛尔"), null));
        drugs.add(drug(1006L, "MED-DIG-001", "奥美拉唑肠溶胶囊", "20mg*14粒", "胶囊剂", Route.ORAL,
                20, "粒", 40, SeparationGroup.NONE, allergens("奥美拉唑"), null));
        drugs.add(drug(1007L, "MED-DIG-002", "蒙脱石散", "3g*10袋", "散剂", Route.ORAL,
                3000, "袋", 9000, SeparationGroup.ADSORBENT, allergens("蒙脱石"),
                "吸附剂，与任何口服药品需间隔至少 2 小时"));
        drugs.add(drug(1008L, "MED-PEDS-001", "对乙酰氨基酚混悬滴剂", "15ml/瓶", "滴剂", Route.ORAL_LIQUID,
                null, null, null, SeparationGroup.NONE, allergens("对乙酰氨基酚", "扑热息痛"),
                "混悬滴剂规格未标注每毫升浓度，无法由剂量文本换算日剂量"));
        drugs.add(drug(1009L, "MED-DERM-001", "氯雷他定片", "10mg*6片", "片剂", Route.ORAL,
                10, "片", 10, SeparationGroup.NONE, allergens("氯雷他定"), null));
        drugs.add(drug(1010L, "MED-DERM-002", "炉甘石洗剂", "100ml/瓶", "外用洗剂", Route.TOPICAL,
                null, null, null, SeparationGroup.NONE, allergens("炉甘石"), "外用制剂，不纳入定时服药轴"));
        drugs.add(drug(1011L, "MED-ENT-001", "布地奈德鼻喷雾剂", "64ug*120喷", "喷雾剂", Route.NASAL_SPRAY,
                null, null, null, SeparationGroup.NONE, allergens("布地奈德"), "鼻喷制剂按喷给药，不纳入定时服药轴"));
        drugs.add(drug(1012L, "MED-ENT-002", "西地碘含片", "1.5mg*24片", "含片", Route.SUBLINGUAL,
                1, "片", 4, SeparationGroup.NONE, allergens("碘", "西地碘"), "含服制剂，按含服时段排程"));
        drugs.add(drug(1013L, "MED-COM-001", "头孢呋辛酯片", "0.25g*12片", "片剂", Route.ORAL,
                250, "片", 1000, SeparationGroup.NONE, allergens("头孢", "头孢菌素", "头孢呋辛"), null));
        drugs.add(drug(1014L, "MED-COM-002", "布洛芬缓释胶囊", "0.3g*20粒", "胶囊剂", Route.ORAL,
                300, "粒", 600, SeparationGroup.NONE, allergens("布洛芬", "非甾体"), null));
        drugs.add(drug(1015L, "MED-COM-003", "口服补液盐III", "5.125g*6袋", "散剂", Route.ORAL,
                5125, "袋", null, SeparationGroup.NONE, allergens("口服补液盐"), "按需口服补液，无固定服药时段"));
        // catalog-service V1_5_0__catalog_large_initial_data_expansion.sql
        drugs.add(drug(1021L, "MED-RESP-004", "复方甲氧那明胶囊", "60粒/瓶", "胶囊剂", Route.ORAL,
                null, null, null, SeparationGroup.NONE, allergens("甲氧那明"),
                "复方复方制剂未提供单粒有效成分含量，无法换算日剂量"));
        drugs.add(drug(1022L, "MED-RESP-005", "乙酰半胱氨酸颗粒", "0.2g*10袋", "颗粒剂", Route.ORAL,
                200, "袋", 600, SeparationGroup.NONE, allergens("乙酰半胱氨酸"), null));
        drugs.add(drug(1023L, "MED-CARD-003", "缬沙坦胶囊", "80mg*7粒", "胶囊剂", Route.ORAL,
                80, "粒", 160, SeparationGroup.NONE, allergens("缬沙坦"), null));
        drugs.add(drug(1024L, "MED-CARD-004", "硝酸甘油片", "0.5mg*100片", "片剂", Route.SUBLINGUAL,
                1, "片", 2, SeparationGroup.NONE, allergens("硝酸甘油"), "舌下含服急救用药，按需使用"));
        drugs.add(drug(1025L, "MED-DIG-003", "铝碳酸镁咀嚼片", "0.5g*20片", "片剂", Route.ORAL,
                500, "片", 3000, SeparationGroup.ANTACID, allergens("铝碳酸镁"),
                "抗酸剂，与任何口服药品需间隔至少 2 小时"));
        drugs.add(drug(1026L, "MED-DIG-004", "双歧杆菌三联活菌胶囊", "0.21g*24粒", "胶囊剂", Route.ORAL,
                210, "粒", null, SeparationGroup.PROBIOTIC, allergens("双歧杆菌"), "活菌制剂，与抗菌药需间隔至少 2 小时"));
        drugs.add(drug(1027L, "MED-PEDS-002", "小儿豉翘清热颗粒", "2g*9袋", "颗粒剂", Route.ORAL,
                2000, "袋", 6000, SeparationGroup.NONE, allergens("豉翘"), null));
        drugs.add(drug(1028L, "MED-PEDS-003", "枯草杆菌二联活菌颗粒", "1g*10袋", "颗粒剂", Route.ORAL,
                1000, "袋", null, SeparationGroup.PROBIOTIC, allergens("枯草杆菌"), "活菌制剂，与抗菌药需间隔至少 2 小时"));
        drugs.add(drug(1029L, "MED-DERM-003", "糠酸莫米松乳膏", "10g/支", "乳膏剂", Route.TOPICAL,
                null, null, null, SeparationGroup.NONE, allergens("莫米松"), "外用制剂，不纳入定时服药轴"));
        drugs.add(drug(1030L, "MED-DERM-004", "夫西地酸乳膏", "15g/支", "乳膏剂", Route.TOPICAL,
                null, null, null, SeparationGroup.NONE, allergens("夫西地酸"), "外用制剂，不纳入定时服药轴"));
        drugs.add(drug(1031L, "MED-ENT-003", "桉柠蒎肠溶软胶囊", "0.3g*18粒", "胶囊剂", Route.ORAL,
                300, "粒", 900, SeparationGroup.NONE, allergens("桉柠蒎"), null));
        drugs.add(drug(1032L, "MED-ENT-004", "莫匹罗星软膏", "10g/支", "软膏剂", Route.TOPICAL,
                null, null, null, SeparationGroup.NONE, allergens("莫匹罗星"), "外用制剂，不纳入定时服药轴"));
        drugs.add(drug(1033L, "MED-COM-004", "左氧氟沙星片", "0.5g*4片", "片剂", Route.ORAL,
                500, "片", 750, SeparationGroup.NONE, allergens("左氧氟沙星", "喹诺酮"), null));
        drugs.add(drug(1034L, "MED-COM-005", "氯化钠注射液", "100ml/瓶", "注射液", Route.INJECTION,
                null, null, null, SeparationGroup.NONE, allergens("氯化钠"), "注射剂，不纳入口服定时服药轴"));
        drugs.add(drug(1035L, "MED-COM-006", "碘伏消毒液", "100ml/瓶", "外用液体", Route.TOPICAL,
                null, null, null, SeparationGroup.NONE, allergens("碘", "碘伏"), "外用消毒剂，不纳入定时服药轴"));
        // catalog-service V1_7_0__tcm_catalog_and_templates.sql (16 中药饮片)
        drugs.add(tcmDrug(1101L, "MED-TCM-001", "川贝母", "3g/袋", 3000, 9000, allergens("川贝", "川贝母"),
                "十八反：不宜与附子（炮附片）同用"));
        drugs.add(tcmDrug(1102L, "MED-TCM-002", "炮附片", "6g/袋", 6000, 15000, allergens("附子", "炮附片"),
                "先煎 30 分钟以上；十八反：不宜与川贝母、法半夏同用"));
        drugs.add(tcmDrug(1103L, "MED-TCM-003", "法半夏", "6g/袋", 6000, 12000, allergens("半夏", "法半夏"),
                "十八反：不宜与附子（炮附片）同用"));
        drugs.add(tcmDrug(1104L, "MED-TCM-004", "人参片", "3g/袋", 3000, 9000, allergens("人参"), "另煎兑服"));
        drugs.add(tcmDrug(1105L, "MED-TCM-005", "甘草", "6g/袋", 6000, 12000, allergens("甘草"),
                "十八反：不宜与甘遂同用（甘遂不在本院目录，标记为预留规则）"));
        drugs.add(tcmDrug(1106L, "MED-TCM-006", "黄芪", "15g/袋", 15000, 30000, allergens("黄芪"), null));
        drugs.add(tcmDrug(1107L, "MED-TCM-007", "酒当归", "10g/袋", 10000, 20000, allergens("当归", "酒当归"), null));
        drugs.add(tcmDrug(1108L, "MED-TCM-008", "金银花", "10g/袋", 10000, 30000, allergens("金银花"), null));
        drugs.add(tcmDrug(1109L, "MED-TCM-009", "连翘", "10g/袋", 10000, 30000, allergens("连翘"), null));
        drugs.add(tcmDrug(1110L, "MED-TCM-010", "板蓝根", "15g/袋", 15000, 30000, allergens("板蓝根"), null));
        drugs.add(tcmDrug(1111L, "MED-TCM-011", "陈皮", "6g/袋", 6000, 12000, allergens("陈皮"), null));
        drugs.add(tcmDrug(1112L, "MED-TCM-012", "茯苓", "15g/袋", 15000, 30000, allergens("茯苓"), null));
        drugs.add(tcmDrug(1113L, "MED-TCM-013", "麦冬", "10g/袋", 10000, 20000, allergens("麦冬"), null));
        drugs.add(tcmDrug(1114L, "MED-TCM-014", "枸杞子", "10g/袋", 10000, 20000, allergens("枸杞", "枸杞子"), null));
        drugs.add(tcmDrug(1115L, "MED-TCM-015", "北柴胡", "10g/袋", 10000, 20000, allergens("柴胡", "北柴胡"), null));
        drugs.add(tcmDrug(1116L, "MED-TCM-016", "醋延胡索", "10g/袋", 10000, 20000, allergens("延胡索", "醋延胡索"), null));
        // catalog-service V1_1_0__catalog_seed_demo.sql (3 legacy rows, auto-increment ids)
        drugs.add(drug(null, "MED-001", "阿莫西林胶囊", "0.25g*24粒", "胶囊剂", Route.ORAL,
                250, "粒", 2000, SeparationGroup.NONE, allergens("青霉素", "阿莫西林"), null));
        drugs.add(drug(null, "MED-002", "布洛芬片", "0.2g*20片", "片剂", Route.ORAL,
                200, "片", 1200, SeparationGroup.NONE, allergens("布洛芬", "非甾体"), null));
        drugs.add(drug(null, "MED-003", "氯化钠注射液", "250ml", "注射液", Route.INJECTION,
                null, null, null, SeparationGroup.NONE, allergens("氯化钠"), "注射剂，不纳入口服定时服药轴"));
        return Collections.unmodifiableList(drugs);
    }

    private static CatalogDrug drug(Long seedId, String medicineCode, String genericName, String specification,
            String dosageForm, Route route, Integer strengthPerUnitMg, String unitLabel, Integer dailyMaxMg,
            SeparationGroup separationGroup, Set<String> allergyKeywords, String catalogNote) {
        return new CatalogDrug(seedId, medicineCode, genericName, specification, dosageForm, route,
                strengthPerUnitMg, unitLabel, dailyMaxMg, separationGroup, allergyKeywords, catalogNote);
    }

    private static CatalogDrug tcmDrug(Long seedId, String medicineCode, String genericName, String specification,
            int strengthPerUnitMg, int dailyMaxMg, Set<String> allergyKeywords, String catalogNote) {
        return new CatalogDrug(seedId, medicineCode, genericName, specification, "中药饮片", Route.ORAL_DECOCTION,
                strengthPerUnitMg, "袋", dailyMaxMg, SeparationGroup.NONE, allergyKeywords, catalogNote);
    }

    private static Set<String> allergens(String... keywords) {
        Set<String> set = new LinkedHashSet<>();
        for (String keyword : keywords) {
            set.add(normalizeName(keyword));
        }
        return Collections.unmodifiableSet(set);
    }

    private List<DdiRule> buildDdiRules() {
        List<DdiRule> rules = new ArrayList<>();
        rules.add(new DdiRule("DS-DDI-001", SOURCE_AI_RULE, "HIGH", "布洛芬片", "布洛芬缓释胶囊",
                "布洛芬片与布洛芬缓释胶囊为同一活性成分，联合使用属于重复用药。",
                "仅保留一种布洛芬制剂，避免重复用药导致胃肠道和肾损伤风险。", 0, 10));
        rules.add(new DdiRule("DS-DDI-002", SOURCE_AI_RULE, "MEDIUM", "布洛芬片", "对乙酰氨基酚混悬滴剂",
                "布洛芬片与对乙酰氨基酚混悬滴剂均为解热镇痛药，联合或交替使用存在胃肠道刺激和肝肾负担风险。",
                "如需联合或交替使用，应控制总剂量与疗程，并评估胃肠道及肝肾功能。", 0, 20));
        rules.add(new DdiRule("DS-DDI-003", SOURCE_AI_RULE, "MEDIUM", "布洛芬缓释胶囊", "对乙酰氨基酚混悬滴剂",
                "布洛芬缓释胶囊与对乙酰氨基酚混悬滴剂联合使用可能增加胃肠道和肝肾负担。",
                "避免长期联合，控制单日总剂量并评估肝肾功能。", 0, 20));
        rules.add(new DdiRule("DS-DDI-004", SOURCE_AI_RULE, "HIGH", "沙丁胺醇气雾剂", "酒石酸美托洛尔片",
                "酒石酸美托洛尔片为选择性 β1 受体阻滞剂，大剂量或敏感患者仍可能拮抗沙丁胺醇气雾剂的支气管扩张作用。",
                "哮喘患者联用需评估气道反应并监测肺功能；必要时改用其他心脏选择性 β1 受体阻滞剂或调整方案。", 0, 10));
        rules.add(new DdiRule("DS-DDI-005", SOURCE_AI_RULE, "MEDIUM", "苯磺酸氨氯地平片", "酒石酸美托洛尔片",
                "苯磺酸氨氯地平片与酒石酸美托洛尔片联合使用可能增强降压作用并减慢心率。",
                "联用时监测血压和心率，必要时调整剂量。", 0, 20));
        rules.add(new DdiRule("DS-DDI-006", SOURCE_AI_RULE, "MEDIUM", "布洛芬片", "苯磺酸氨氯地平片",
                "布洛芬片可能减弱苯磺酸氨氯地平片的降压效果，并增加水钠潴留风险。",
                "监测血压和水肿情况，尽量避免长期联用。", 0, 20));
        rules.add(new DdiRule("DS-DDI-007", SOURCE_AI_RULE, "MEDIUM", "布洛芬缓释胶囊", "酒石酸美托洛尔片",
                "布洛芬缓释胶囊与酒石酸美托洛尔片联用可能减弱降压效果并增加水钠潴留风险。",
                "监测血压、心率及水肿情况，短期使用并评估替代方案。", 0, 20));
        rules.add(new DdiRule("DS-DDI-008", SOURCE_AI_RULE, "LOW", "奥美拉唑肠溶胶囊", "蒙脱石散",
                "蒙脱石散可能吸附奥美拉唑肠溶胶囊，降低其吸收。",
                "两种药物错开至少 2 小时服用。", 120, 30));
        rules.add(new DdiRule("DS-DDI-009", SOURCE_AI_RULE, "LOW", "头孢呋辛酯片", "奥美拉唑肠溶胶囊",
                "奥美拉唑肠溶胶囊抑制胃酸，可能降低头孢呋辛酯片的吸收。",
                "建议餐后服用头孢呋辛酯片，并观察抗感染疗效。", 0, 30));
        rules.add(new DdiRule("DS-DDI-010", SOURCE_AI_RULE, "LOW", "头孢呋辛酯片", "蒙脱石散",
                "蒙脱石散可能吸附头孢呋辛酯片，降低其吸收。",
                "两种药物错开至少 2 小时服用。", 120, 30));
        // Real in-stock high-frequency combinations that ai-service V9_2_0 does not cover yet.
        rules.add(new DdiRule("CAT-DDI-001", SOURCE_CATALOG_HIGH_FREQUENCY, "HIGH", "左氧氟沙星片", "铝碳酸镁咀嚼片",
                "铝碳酸镁咀嚼片中的金属离子与左氧氟沙星螯合，显著降低其口服吸收，可能导致抗感染失败。",
                "左氧氟沙星片应在铝碳酸镁咀嚼片前 2 小时或后 4 小时服用。", 120, 10));
        rules.add(new DdiRule("CAT-DDI-002", SOURCE_CATALOG_HIGH_FREQUENCY, "MEDIUM", "阿莫西林胶囊", "头孢呋辛酯片",
                "阿莫西林胶囊与头孢呋辛酯片同属 β-内酰胺类抗菌药，联合使用抗菌谱重叠且增加不良反应风险。",
                "复核感染证据，通常仅保留一种 β-内酰胺类抗菌药。", 0, 20));
        rules.add(new DdiRule("CAT-DDI-003", SOURCE_CATALOG_HIGH_FREQUENCY, "MEDIUM", "双歧杆菌三联活菌胶囊",
                "头孢呋辛酯片",
                "头孢呋辛酯片等抗菌药可能杀灭双歧杆菌三联活菌胶囊中的活菌，降低其疗效。",
                "活菌制剂与抗菌药间隔至少 2 小时服用。", 120, 20));
        rules.add(new DdiRule("CAT-DDI-004", SOURCE_CATALOG_HIGH_FREQUENCY, "MEDIUM", "枯草杆菌二联活菌颗粒",
                "阿莫西林胶囊",
                "阿莫西林胶囊可能杀灭枯草杆菌二联活菌颗粒中的活菌，降低其疗效。",
                "活菌制剂与抗菌药间隔至少 2 小时服用。", 120, 20));
        rules.add(new DdiRule("CAT-DDI-005", SOURCE_CATALOG_HIGH_FREQUENCY, "MEDIUM", "蒙脱石散", "铝碳酸镁咀嚼片",
                "蒙脱石散与铝碳酸镁咀嚼片同为吸附/抗酸制剂，联用会相互影响吸附与释放并加重便秘。",
                "两者间隔至少 2 小时服用，并评估是否需要同时保留。", 120, 20));
        return Collections.unmodifiableList(rules);
    }

    private List<TcmRule> buildTcmRules() {
        List<TcmRule> rules = new ArrayList<>();
        rules.add(new TcmRule("TCM-DDI-001", "十八反", "CRITICAL", "川贝母", "炮附片",
                "中药十八反配伍禁忌：川贝母不宜与附子（炮附片）同用（《中国药典》2025年版一部）。",
                "禁止同方配伍；请由医生核对辨证并删除冲突饮片或更换替代方案，如需特殊临床处置须人工复核并填写充分理由。",
                0));
        rules.add(new TcmRule("TCM-DDI-002", "十八反", "CRITICAL", "法半夏", "炮附片",
                "中药十八反配伍禁忌：半夏（法半夏）不宜与附子（炮附片）同用（《中国药典》2025年版一部）。",
                "禁止同方配伍；请由医生核对辨证并调整饮片组成，如需特殊临床处置须人工复核并填写充分理由。", 0));
        return Collections.unmodifiableList(rules);
    }

    private List<DuplicateRule> buildDuplicateRules() {
        List<DuplicateRule> rules = new ArrayList<>();
        rules.add(new DuplicateRule("DS-DDI-001", "HIGH", "布洛芬", "布洛芬片", "布洛芬缓释胶囊",
                "布洛芬片与布洛芬缓释胶囊为同一活性成分，联合使用属于重复用药。",
                "仅保留一种布洛芬制剂，避免重复用药导致胃肠道和肾损伤风险。"));
        return Collections.unmodifiableList(rules);
    }

    private List<ReservedRule> buildReservedRules() {
        List<ReservedRule> rules = new ArrayList<>();
        rules.add(new ReservedRule("EXT-DDI-001", "DDI", "HIGH", "华法林",
                exact("华法林", "华法林钠", "华法林钠片"), "阿司匹林",
                exact("阿司匹林", "阿司匹林肠溶片", "拜阿司匹灵"),
                "华法林与阿司匹林联用显著增加出血风险（抗凝叠加 + 血小板抑制）。",
                "除非有明确抗栓指征，避免联用；确需联用时监测 INR 与出血征象。", 0));
        rules.add(new ReservedRule("EXT-TCM-001", "TCM", "CRITICAL", "甘草",
                exact("甘草", "生甘草", "炙甘草"), "甘遂",
                exact("甘遂", "醋甘遂"),
                "中药十八反配伍禁忌：甘草不宜与甘遂同用（《中国药典》2025年版一部）。",
                "禁止同方配伍；甘遂不在本院目录，需人工核对院外用药。", 0));
        rules.add(new ReservedRule("EXT-DDI-002", "DDI", "HIGH", "左甲状腺素",
                exact("左甲状腺素", "左甲状腺素钠", "左甲状腺素钠片", "优甲乐"), "铝碳酸镁咀嚼片",
                exact("铝碳酸镁咀嚼片", "铝碳酸镁"),
                "铝碳酸镁咀嚼片中的金属离子影响左甲状腺素吸收，降低甲状腺替代治疗效果。",
                "左甲状腺素应与其他药物间隔至少 4 小时服用，并定期复查甲状腺功能。", 240));
        rules.add(new ReservedRule("EXT-DDI-003", "DDI", "HIGH", "左甲状腺素",
                exact("左甲状腺素", "左甲状腺素钠", "左甲状腺素钠片", "优甲乐"), "蒙脱石散",
                exact("蒙脱石散"),
                "蒙脱石散吸附左甲状腺素，降低其吸收与替代治疗效果。",
                "左甲状腺素应与蒙脱石散间隔至少 4 小时服用。", 240));
        rules.add(new ReservedRule("EXT-DDI-004", "DDI", "HIGH", "左甲状腺素",
                exact("左甲状腺素", "左甲状腺素钠", "左甲状腺素钠片", "优甲乐"), "奥美拉唑肠溶胶囊",
                exact("奥美拉唑肠溶胶囊", "奥美拉唑"),
                "奥美拉唑抑制胃酸分泌，可降低左甲状腺素的吸收。",
                "左甲状腺素与奥美拉唑间隔至少 4 小时服用，并复查甲状腺功能。", 240));
        return Collections.unmodifiableList(rules);
    }

    private static Set<String> exact(String... names) {
        Set<String> set = new LinkedHashSet<>();
        for (String name : names) {
            set.add(normalizeName(name));
        }
        return Collections.unmodifiableSet(set);
    }

    /**
     * Explicit 炮制 / naming map for 十八反-十九畏 herbs. Only exact keys resolve; unknown names
     * (including 「复方甘草片」) stay unresolved so a compound Western tablet can never be mistaken
     * for a single decoction piece.
     */
    private static final Map<String, String> HERB_CANONICAL = Map.ofEntries(
            Map.entry(normalizeName("川贝"), "川贝母"),
            Map.entry(normalizeName("川贝母"), "川贝母"),
            Map.entry(normalizeName("川贝粉"), "川贝母"),
            Map.entry(normalizeName("附子"), "炮附片"),
            Map.entry(normalizeName("炮附片"), "炮附片"),
            Map.entry(normalizeName("附片"), "炮附片"),
            Map.entry(normalizeName("制附子"), "炮附片"),
            Map.entry(normalizeName("淡附片"), "炮附片"),
            Map.entry(normalizeName("半夏"), "法半夏"),
            Map.entry(normalizeName("法半夏"), "法半夏"),
            Map.entry(normalizeName("姜半夏"), "法半夏"),
            Map.entry(normalizeName("清半夏"), "法半夏"),
            Map.entry(normalizeName("人参"), "人参片"),
            Map.entry(normalizeName("人参片"), "人参片"),
            Map.entry(normalizeName("生晒参"), "人参片"),
            Map.entry(normalizeName("甘草"), "甘草"),
            Map.entry(normalizeName("生甘草"), "甘草"),
            Map.entry(normalizeName("炙甘草"), "甘草"),
            Map.entry(normalizeName("黄芪"), "黄芪"),
            Map.entry(normalizeName("生黄芪"), "黄芪"),
            Map.entry(normalizeName("炙黄芪"), "黄芪"),
            Map.entry(normalizeName("当归"), "酒当归"),
            Map.entry(normalizeName("酒当归"), "酒当归"),
            Map.entry(normalizeName("金银花"), "金银花"),
            Map.entry(normalizeName("连翘"), "连翘"),
            Map.entry(normalizeName("板蓝根"), "板蓝根"),
            Map.entry(normalizeName("陈皮"), "陈皮"),
            Map.entry(normalizeName("橘皮"), "陈皮"),
            Map.entry(normalizeName("茯苓"), "茯苓"),
            Map.entry(normalizeName("麦冬"), "麦冬"),
            Map.entry(normalizeName("枸杞子"), "枸杞子"),
            Map.entry(normalizeName("枸杞"), "枸杞子"),
            Map.entry(normalizeName("柴胡"), "北柴胡"),
            Map.entry(normalizeName("北柴胡"), "北柴胡"),
            Map.entry(normalizeName("延胡索"), "醋延胡索"),
            Map.entry(normalizeName("醋延胡索"), "醋延胡索"),
            Map.entry(normalizeName("元胡"), "醋延胡索"));

    /** Explicit alias table for legacy naming variants of in-stock catalog rows. */
    private static final Map<String, String> NAME_ALIASES = Map.ofEntries(
            Map.entry(normalizeName("口服补液盐Ⅲ"), "口服补液盐III"),
            Map.entry(normalizeName("口服补液盐3"), "口服补液盐III"),
            Map.entry(normalizeName("蒙脱石散剂"), "蒙脱石散"),
            Map.entry(normalizeName("布洛芬缓释胶囊(芬必得)"), "布洛芬缓释胶囊"));
}
