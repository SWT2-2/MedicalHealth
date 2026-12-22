package com.neusoft.cloudclinic.medicalrecord.application.graph;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Deterministic, read-only clinical dictionary backing the lightweight knowledge graph.
 *
 * <p>All collections are immutable and keep their declaration order so the same medical record
 * always produces the same graph. The catalog contains exactly {@value #ICD10_ENTRY_COUNT}
 * outpatient ICD-10 entries; codes are unique and aliases never map to two different codes.</p>
 */
public final class ClinicalKnowledgeGraphCatalog {

    public static final String CATALOG_VERSION = "ICD10-CLINICAL-42-V1";
    public static final String ENGINE = "DETERMINISTIC_GRAPHRAG_V1";
    public static final int ICD10_ENTRY_COUNT = 42;

    public static final Pattern ICD10_CODE_PATTERN = Pattern.compile("^[A-Z][0-9]{2}(\\.[0-9]{1,2})?$");
    public static final Pattern TEMPERATURE_PATTERN = Pattern.compile(
            "(?:T|体温|腋温|口温|肛温)\\s*[:：]?\\s*(3[4-9](?:\\.\\d)?|4[0-2](?:\\.\\d)?)\\s*(?:℃|°C|度)?");
    public static final Pattern BLOOD_PRESSURE_PATTERN = Pattern.compile(
            "(?:BP|血压)\\s*[:：]?\\s*(\\d{2,3})\\s*/\\s*(\\d{2,3})");
    public static final Pattern GLUCOSE_PATTERN = Pattern.compile(
            "(?:空腹血糖|FBG|血糖)\\s*[:：]?\\s*(\\d{1,2}(?:\\.\\d)?)\\s*(?:mmol/L)?");
    public static final Pattern INFLAMMATORY_PATTERN = Pattern.compile(
            "(?:WBC|白细胞|CRP|C反应蛋白)\\s*[:：]?\\s*(\\d+(?:\\.\\d+)?)");

    public static final List<String> NEGATION_WORDS = List.of(
            "无", "否认", "未见", "不伴", "排除", "未诉", "没有", "未发现");
    public static final List<String> TRANSITION_WORDS = List.of(
            "但是", "但", "然而", "不过", "随后", "复查后", "后来", "之后");
    public static final List<String> UNCERTAIN_WORDS = List.of(
            "不除外", "待排", "待查", "考虑", "拟诊", "可疑", "可能");
    public static final List<String> PAST_HISTORY_WORDS = List.of(
            "既往", "曾患", "曾诊断", "曾于", "曾因");

    public static final double FEVER_THRESHOLD = 37.3d;
    public static final int SYSTOLIC_THRESHOLD = 140;
    public static final int DIASTOLIC_THRESHOLD = 90;
    public static final double GLUCOSE_THRESHOLD = 7.0d;
    public static final double INFLAMMATORY_THRESHOLD = 10.0d;

    private static final List<Icd10Entry> ENTRIES = List.of(
            entry("J06.9", "急性上呼吸道感染", "呼吸系统疾病", List.of("上呼吸道感染", "急性上感", "上感", "普通感冒", "感冒"),
                    List.of("发热", "咽痛", "咳嗽", "鼻塞", "流涕"), List.of("J20.9", "J11.1")),
            entry("J20.9", "急性支气管炎", "呼吸系统疾病", List.of("支气管炎"),
                    List.of("咳嗽", "咳痰", "发热"), List.of("J06.9", "J18.9")),
            entry("J18.9", "肺炎", "呼吸系统疾病", List.of("社区获得性肺炎", "肺部感染"),
                    List.of("发热", "咳嗽", "咳痰", "胸痛", "呼吸困难"), List.of("J20.9", "J06.9")),
            entry("J45.9", "支气管哮喘", "呼吸系统疾病", List.of("哮喘"),
                    List.of("喘息", "呼吸困难", "咳嗽", "胸闷"), List.of("J06.9", "J44.9")),
            entry("J44.9", "慢性阻塞性肺疾病", "呼吸系统疾病", List.of("慢阻肺", "COPD", "慢性阻塞性肺病"),
                    List.of("咳嗽", "咳痰", "呼吸困难", "胸闷"), List.of("J45.9", "J20.9")),
            entry("J11.1", "流行性感冒", "呼吸系统疾病", List.of("流感"),
                    List.of("发热", "头痛", "乏力", "咽痛", "咳嗽"), List.of("J06.9", "J18.9")),
            entry("K29.7", "胃炎", "消化系统疾病", List.of("急性胃炎", "慢性胃炎", "浅表性胃炎"),
                    List.of("腹痛", "恶心", "呕吐", "反酸", "烧心"), List.of("K21.9", "K52.9")),
            entry("K21.9", "胃食管反流病", "消化系统疾病", List.of("反流性食管炎", "GERD"),
                    List.of("反酸", "烧心", "胸痛", "腹痛"), List.of("K29.7", "K25.9")),
            entry("K52.9", "急性胃肠炎", "消化系统疾病", List.of("急性肠炎", "感染性腹泻", "急性腹泻"),
                    List.of("腹泻", "腹痛", "恶心", "呕吐", "发热"), List.of("K29.7", "K59.0")),
            entry("K59.0", "便秘", "消化系统疾病", List.of("功能性便秘"),
                    List.of("便秘", "腹痛", "腹胀"), List.of("K29.7", "K52.9")),
            entry("K25.9", "胃溃疡", "消化系统疾病", List.of("消化性溃疡"),
                    List.of("腹痛", "反酸", "黑便", "恶心"), List.of("K29.7", "K21.9")),
            entry("K80.2", "胆囊结石", "消化系统疾病", List.of("胆石症"),
                    List.of("腹痛", "恶心", "呕吐"), List.of("K81.0", "K29.7")),
            entry("K81.0", "胆囊炎", "消化系统疾病", List.of("急性胆囊炎", "慢性胆囊炎"),
                    List.of("腹痛", "发热", "恶心", "呕吐"), List.of("K80.2", "K29.7")),
            entry("I10", "高血压", "循环系统疾病", List.of("原发性高血压", "高血压病"),
                    List.of("头晕", "头痛", "心悸"), List.of("I25.9", "I48.9")),
            entry("I25.9", "冠心病", "循环系统疾病", List.of("冠状动脉粥样硬化性心脏病", "心绞痛"),
                    List.of("胸痛", "胸闷", "心悸", "呼吸困难"), List.of("I10", "I21.9")),
            entry("I21.9", "急性心肌梗死", "循环系统疾病", List.of("心肌梗死", "心梗"),
                    List.of("胸痛", "胸闷", "呼吸困难", "大汗", "心悸"), List.of("I25.9", "I10")),
            entry("I48.9", "心房颤动", "循环系统疾病", List.of("房颤"),
                    List.of("心悸", "胸闷", "头晕", "乏力"), List.of("I10", "I25.9")),
            entry("I63.9", "脑梗死", "神经系统疾病", List.of("缺血性脑卒中", "脑梗塞"),
                    List.of("头晕", "头痛", "肢体无力", "麻木", "言语不清"), List.of("I61.9", "I48.9")),
            entry("I61.9", "脑出血", "神经系统疾病", List.of("出血性脑卒中", "脑溢血"),
                    List.of("头痛", "呕吐", "肢体无力", "言语不清"), List.of("I63.9", "I10")),
            entry("G43.9", "偏头痛", "神经系统疾病", List.of("血管性头痛"),
                    List.of("头痛", "恶心", "呕吐"), List.of("G44.2", "H81.1")),
            entry("G44.2", "紧张性头痛", "神经系统疾病", List.of("紧张型头痛"),
                    List.of("头痛", "头晕", "失眠", "乏力"), List.of("G43.9", "G47.0")),
            entry("G47.0", "失眠", "神经系统疾病", List.of("失眠症"),
                    List.of("失眠", "头晕", "乏力"), List.of("G44.2", "G43.9")),
            entry("E11.9", "2型糖尿病", "内分泌系统疾病", List.of("二型糖尿病", "糖尿病"),
                    List.of("多饮", "多尿", "体重下降", "乏力", "视物模糊"), List.of("E78.5", "I10")),
            entry("E78.5", "高脂血症", "内分泌系统疾病", List.of("血脂异常", "高胆固醇血症"),
                    List.of("头晕", "乏力"), List.of("E11.9", "I25.9")),
            entry("E03.9", "甲状腺功能减退症", "内分泌系统疾病", List.of("甲减"),
                    List.of("乏力", "怕冷", "体重增加", "便秘"), List.of("E05.9", "E11.9")),
            entry("E05.9", "甲状腺功能亢进症", "内分泌系统疾病", List.of("甲亢"),
                    List.of("心悸", "多汗", "体重下降", "易怒", "多饮"), List.of("E03.9", "I10")),
            entry("N39.0", "尿路感染", "泌尿系统疾病", List.of("泌尿道感染"),
                    List.of("尿频", "尿急", "尿痛", "发热"), List.of("N30.0", "N20.0")),
            entry("N30.0", "膀胱炎", "泌尿系统疾病", List.of("急性膀胱炎", "慢性膀胱炎"),
                    List.of("尿频", "尿急", "尿痛", "腹痛"), List.of("N39.0", "N20.0")),
            entry("N20.0", "肾结石", "泌尿系统疾病", List.of("泌尿系结石", "尿路结石"),
                    List.of("腰痛", "血尿", "恶心", "呕吐"), List.of("N39.0", "N30.0")),
            entry("N18.9", "慢性肾脏病", "泌尿系统疾病", List.of("慢性肾功能不全", "慢性肾病"),
                    List.of("水肿", "乏力", "恶心", "少尿"), List.of("I10", "E11.9")),
            entry("M54.5", "腰痛", "骨科疾病", List.of("腰肌劳损", "下腰痛"),
                    List.of("腰痛", "麻木", "肢体无力"), List.of("M51.2", "M17.9")),
            entry("M51.2", "腰椎间盘突出", "骨科疾病", List.of("腰椎间盘突出症", "腰椎间盘脱出"),
                    List.of("腰痛", "麻木", "肢体无力"), List.of("M54.5", "M17.9")),
            entry("M10.9", "痛风", "骨科疾病", List.of("痛风性关节炎"),
                    List.of("关节痛", "关节红肿", "活动受限"), List.of("M17.9", "M54.5")),
            entry("M17.9", "骨关节炎", "骨科疾病", List.of("膝关节炎", "退行性关节炎", "膝关节骨性关节炎"),
                    List.of("关节痛", "关节红肿", "活动受限"), List.of("M10.9", "M54.5")),
            entry("L23.9", "接触性皮炎", "皮肤疾病", List.of("过敏性皮炎"),
                    List.of("皮疹", "瘙痒", "皮肤红肿"), List.of("L20.9", "L50.9")),
            entry("L20.9", "湿疹", "皮肤疾病", List.of("特应性皮炎"),
                    List.of("皮疹", "瘙痒", "皮肤红肿"), List.of("L23.9", "L50.9")),
            entry("L50.9", "荨麻疹", "皮肤疾病", List.of("风疹块"),
                    List.of("皮疹", "瘙痒", "皮肤红肿"), List.of("L20.9", "L23.9")),
            entry("H66.9", "中耳炎", "五官科疾病", List.of("急性中耳炎", "慢性中耳炎"),
                    List.of("耳痛", "耳鸣", "听力下降", "发热"), List.of("H10.9", "J06.9")),
            entry("H10.9", "结膜炎", "五官科疾病", List.of("急性结膜炎", "细菌性结膜炎"),
                    List.of("眼红", "眼痒", "视物模糊"), List.of("H66.9", "J06.9")),
            entry("H81.1", "良性阵发性位置性眩晕", "五官科疾病", List.of("耳石症", "耳石性眩晕"),
                    List.of("头晕", "恶心", "呕吐"), List.of("G43.9", "I63.9")),
            entry("B08.4", "手足口病", "儿科疾病", List.of("手足口"),
                    List.of("发热", "皮疹", "口腔溃疡"), List.of("J06.9", "K52.9")),
            entry("T78.4", "过敏反应", "常见急症", List.of("过敏性休克", "严重过敏反应"),
                    List.of("皮疹", "瘙痒", "呼吸困难", "心悸"), List.of("J45.9", "L50.9")));

    public static final List<Icd10Entry> ICD10_ENTRIES = Collections.unmodifiableList(ENTRIES);
    public static final Map<String, Icd10Entry> ICD10_BY_CODE = indexByCode(ICD10_ENTRIES);

    public static final List<SymptomEntry> SYMPTOMS = List.of(
            symptom("fever", "发热", List.of("发烧", "高热", "低热")),
            symptom("cough", "咳嗽", List.of("干咳")),
            symptom("sputum", "咳痰", List.of("有痰", "咯痰")),
            symptom("sore_throat", "咽痛", List.of("咽部疼痛", "嗓子痛")),
            symptom("nasal_congestion", "鼻塞", List.of("鼻子不通气")),
            symptom("runny_nose", "流涕", List.of("流鼻涕", "鼻涕")),
            symptom("headache", "头痛", List.of("头疼")),
            symptom("dizziness", "头晕", List.of("眩晕", "头昏")),
            symptom("fatigue", "乏力", List.of("疲乏", "疲倦", "疲劳")),
            symptom("nausea", "恶心", List.of("反胃")),
            symptom("vomiting", "呕吐", List.of()),
            symptom("abdominal_pain", "腹痛", List.of("腹部疼痛")),
            symptom("diarrhea", "腹泻", List.of("拉肚子", "稀便")),
            symptom("constipation", "便秘", List.of()),
            symptom("chest_pain", "胸痛", List.of("胸部疼痛")),
            symptom("chest_tightness", "胸闷", List.of("胸部憋闷")),
            symptom("palpitation", "心悸", List.of("心慌")),
            symptom("dyspnea", "呼吸困难", List.of("气促", "喘不上气")),
            symptom("wheezing", "喘息", List.of("喘鸣")),
            symptom("abdominal_bloating", "腹胀", List.of("肚子胀")),
            symptom("acid_reflux", "反酸", List.of("泛酸")),
            symptom("heartburn", "烧心", List.of("胃灼热")),
            symptom("melena", "黑便", List.of("柏油样便")),
            symptom("urinary_frequency", "尿频", List.of()),
            symptom("urinary_urgency", "尿急", List.of()),
            symptom("dysuria", "尿痛", List.of()),
            symptom("hematuria", "血尿", List.of("尿中带血")),
            symptom("oliguria", "少尿", List.of("尿量减少")),
            symptom("edema", "水肿", List.of("浮肿")),
            symptom("arthralgia", "关节痛", List.of("关节疼痛")),
            symptom("joint_swelling", "关节红肿", List.of("关节肿胀")),
            symptom("limited_mobility", "活动受限", List.of("关节活动受限")),
            symptom("rash", "皮疹", List.of("疹子")),
            symptom("pruritus", "瘙痒", List.of("皮肤瘙痒")),
            symptom("skin_redness", "皮肤红肿", List.of("皮肤发红")),
            symptom("insomnia", "失眠", List.of("入睡困难")),
            symptom("night_sweat", "盗汗", List.of()),
            symptom("hyperhidrosis", "多汗", List.of("出汗多")),
            symptom("cold_intolerance", "怕冷", List.of("畏寒")),
            symptom("weight_loss", "体重下降", List.of("消瘦")),
            symptom("weight_gain", "体重增加", List.of("体重上升")),
            symptom("polydipsia", "多饮", List.of("口干多饮")),
            symptom("polyuria", "多尿", List.of()),
            symptom("blurred_vision", "视物模糊", List.of("视力模糊")),
            symptom("anorexia", "食欲不振", List.of("纳差", "食欲减退")),
            symptom("dysarthria", "言语不清", List.of("说话不清")),
            symptom("limb_weakness", "肢体无力", List.of("四肢无力", "无力")),
            symptom("numbness", "麻木", List.of("肢体麻木", "手脚麻木")),
            symptom("flank_pain", "腰痛", List.of("腰部疼痛")),
            symptom("ear_pain", "耳痛", List.of("耳朵痛")),
            symptom("tinnitus", "耳鸣", List.of("耳朵嗡嗡响")),
            symptom("hearing_loss", "听力下降", List.of("听力减退")),
            symptom("eye_redness", "眼红", List.of("结膜充血")),
            symptom("eye_itching", "眼痒", List.of("眼睛痒")),
            symptom("oral_ulcer", "口腔溃疡", List.of("口疮")),
            symptom("irritability", "易怒", List.of("烦躁")),
            symptom("diaphoresis", "大汗", List.of("大汗淋漓")));

    public static final Map<String, SymptomEntry> SYMPTOMS_BY_KEY = indexSymptoms(SYMPTOMS);

    private ClinicalKnowledgeGraphCatalog() {
    }

    private static Icd10Entry entry(String code, String name, String category, List<String> aliases,
            List<String> typicalSymptoms, List<String> differentialCodes) {
        return new Icd10Entry(code, name, category, List.copyOf(aliases), List.copyOf(typicalSymptoms),
                List.copyOf(differentialCodes));
    }

    private static SymptomEntry symptom(String key, String name, List<String> aliases) {
        return new SymptomEntry(key, name, List.copyOf(aliases));
    }

    private static Map<String, Icd10Entry> indexByCode(List<Icd10Entry> entries) {
        Map<String, Icd10Entry> index = new LinkedHashMap<>();
        for (Icd10Entry entry : entries) {
            if (index.put(entry.code(), entry) != null) {
                throw new IllegalStateException("duplicate ICD-10 code in catalog: " + entry.code());
            }
        }
        return Collections.unmodifiableMap(index);
    }

    private static Map<String, SymptomEntry> indexSymptoms(List<SymptomEntry> symptoms) {
        Map<String, SymptomEntry> index = new LinkedHashMap<>();
        for (SymptomEntry symptom : symptoms) {
            if (index.put(symptom.key(), symptom) != null) {
                throw new IllegalStateException("duplicate symptom key in catalog: " + symptom.key());
            }
        }
        return Collections.unmodifiableMap(index);
    }

    public record Icd10Entry(String code, String name, String category, List<String> aliases,
            List<String> typicalSymptoms, List<String> differentialCodes) {
    }

    public record SymptomEntry(String key, String name, List<String> aliases) {
    }
}
