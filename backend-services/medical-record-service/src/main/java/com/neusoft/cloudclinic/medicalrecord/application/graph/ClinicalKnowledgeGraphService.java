package com.neusoft.cloudclinic.medicalrecord.application.graph;

import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalKnowledgeGraphCatalog.Icd10Entry;
import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalKnowledgeGraphCatalog.SymptomEntry;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Conflict;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Edge;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.IcdCandidate;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Node;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Summary;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stateless, deterministic clinical knowledge graph engine. It never calls an external model,
 * never persists anything and never writes a candidate code back to the medical record.
 *
 * <p>F05 boundary: {@code DIAGNOSIS} / {@code DIFFERENTIAL} / {@code ICD10} nodes are derived
 * exclusively from the doctor-authored {@code diagnosis} field. Symptoms and examination findings
 * only create {@code SYMPTOM} / {@code FINDING} nodes and {@code SUPPORTS} evidence edges.</p>
 */
public final class ClinicalKnowledgeGraphService {

    private static final String TYPE_SYMPTOM = "SYMPTOM";
    private static final String TYPE_FINDING = "FINDING";
    private static final String TYPE_DIAGNOSIS = "DIAGNOSIS";
    private static final String TYPE_DIFFERENTIAL = "DIFFERENTIAL";
    private static final String TYPE_ICD10 = "ICD10";
    private static final String TYPE_ADVICE = "ADVICE";

    private static final String EDGE_SUPPORTS = "SUPPORTS";
    private static final String EDGE_CODED_AS = "CODED_AS";
    private static final String EDGE_TREATED_BY = "TREATED_BY";
    private static final String EDGE_CONFLICT = "CONFLICT";

    private static final String SOURCE_FIELD_DIAGNOSIS = "diagnosis";
    private static final String SOURCE_FIELD_PHYSICAL_EXAM = "physicalExam";
    private static final String SOURCE_FIELD_AUXILIARY_EXAM = "auxiliaryExamSummary";
    private static final String SOURCE_FIELD_TREATMENT_ADVICE = "treatmentAdvice";

    private static final String CONSISTENT = "CONSISTENT";
    private static final String ATTENTION = "ATTENTION";
    private static final String INCONSISTENT = "INCONSISTENT";
    private static final String INSUFFICIENT = "INSUFFICIENT";

    private static final int MAX_NODES = 24;
    private static final int MAX_ADVICE_NODES = 3;
    private static final int MAX_SNIPPET_LENGTH = 120;
    private static final int MAX_UNKNOWN_DIAGNOSIS_NAME = 80;
    private static final int MAX_SHORT_LABEL = 10;
    private static final int MAX_CANDIDATE_TERMS = 16;

    private static final List<String> FIELD_ORDER = List.of(
            "chiefComplaint", "presentIllness", "pastHistory", "physicalExam",
            "auxiliaryExamSummary", "treatmentSummary", "diagnosis", "treatmentAdvice");
    private static final List<String> CORE_FIELDS = List.of("chiefComplaint", "presentIllness", "diagnosis");
    private static final List<String> SYMPTOM_FIELDS = List.of("chiefComplaint", "presentIllness");
    private static final List<String> FINDING_FIELDS = List.of(SOURCE_FIELD_PHYSICAL_EXAM, SOURCE_FIELD_AUXILIARY_EXAM);
    private static final Set<String> PATIENT_NODE_TYPES = Set.of(
            TYPE_SYMPTOM, TYPE_FINDING, TYPE_DIAGNOSIS, TYPE_ICD10, TYPE_ADVICE);
    private static final Set<String> PATIENT_EDGE_TYPES = Set.of(EDGE_SUPPORTS, EDGE_CODED_AS, EDGE_TREATED_BY);

    private static final Map<String, String> FIELD_LABELS = fieldLabels();

    private static final Pattern CLAUSE_SPLITTER = Pattern.compile("[。；;，,！!？?\\r\\n]+");
    private static final Pattern TRANSITION_SPLITTER = Pattern.compile(
            "(?:但是|但|然而|不过|随后|复查后|后来|之后)");
    private static final Pattern DIAGNOSIS_SPLITTER = Pattern.compile("[。；;，,、！!？?\\r\\n]+");
    private static final Pattern ADVICE_SPLITTER = Pattern.compile("[。；;\\r\\n]+");
    private static final DateTimeFormatter GENERATED_AT_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final Pattern DIAGNOSIS_LABEL = Pattern.compile(
            "^\\s*(?:初步诊断|临床诊断|诊断结论|诊断|主诊断|次诊断)\\s*[:：]\\s*");
    private static final List<String> NON_NEGATING_PHRASES = List.of(
            "无明显诱因", "无明显原因", "无诱因", "无痛性", "无力", "无特殊",
            "无药物过敏史", "无过敏史", "无明显不适");

    private ClinicalKnowledgeGraphService() {
    }

    public static MedicalRecordClinicalGraphResponse analyze(ClinicalGraphInput input) {
        ClinicalGraphInput safeInput = input == null ? ClinicalGraphInput.fromPreviewRequest(null) : input;
        LinkedHashMap<String, String> fields = fieldsOf(safeInput);
        List<String> missingFields = new ArrayList<>();
        for (String fieldName : FIELD_ORDER) {
            if (isBlank(fields.get(fieldName))) {
                missingFields.add(fieldName);
            }
        }

        LinkedHashMap<String, NodeDraft> nodes = new LinkedHashMap<>();
        LinkedHashMap<String, CandidateDraft> candidates = new LinkedHashMap<>();
        List<EdgeDraft> edges = new ArrayList<>();
        Set<String> edgeKeys = new LinkedHashSet<>();
        List<Conflict> highConflicts = new ArrayList<>();
        List<Conflict> diagnosisWarnings = new ArrayList<>();
        List<String> diagnosisNodeIds = new ArrayList<>();
        Set<String> negatedFeverFields = new LinkedHashSet<>();
        Set<String> temperatureFields = new LinkedHashSet<>();
        String primaryCode = null;
        String primaryCandidateCode = null;

        for (String fieldName : SYMPTOM_FIELDS) {
            extractSymptoms(fields.get(fieldName), fieldName, nodes, negatedFeverFields);
        }
        for (String fieldName : FINDING_FIELDS) {
            extractFindings(fields.get(fieldName), fieldName, nodes, temperatureFields);
        }

        List<String> diagnosisSegments = splitDiagnosis(fields.get(SOURCE_FIELD_DIAGNOSIS));
        int unknownDiagnosisIndex = 0;
        LinkedHashMap<String, Boolean> confirmedSupport = new LinkedHashMap<>();
        for (String segment : diagnosisSegments) {
            boolean uncertain = containsUncertainWord(segment);
            List<EntryHit> hits = findIcdMatches(segment);
            if (hits.isEmpty()) {
                String nodeId = (uncertain ? "diff:unknown:" : "diag:unknown:") + (++unknownDiagnosisIndex);
                putNode(nodes, new NodeDraft(nodeId, abbreviate(segment, MAX_UNKNOWN_DIAGNOSIS_NAME),
                        shortLabel(segment), uncertain ? TYPE_DIFFERENTIAL : TYPE_DIAGNOSIS,
                        SOURCE_FIELD_DIAGNOSIS, abbreviate(segment, MAX_SNIPPET_LENGTH), false, uncertain));
                diagnosisNodeIds.add(nodeId);
                diagnosisWarnings.add(new Conflict("WARNING_DIAGNOSIS_UNMATCHED", "WARNING",
                        "诊断未命中内置高频词典",
                        "诊断未命中内置高频 ICD-10 词典，仅保留医生原文诊断节点，不生成候选编码",
                        List.of(SOURCE_FIELD_DIAGNOSIS)));
                continue;
            }
            for (EntryHit hit : hits) {
                String nodeId = (uncertain ? "diff:" : "diag:") + hit.entry.code();
                putNode(nodes, new NodeDraft(nodeId, hit.entry.name(), shortLabel(hit.entry.name()),
                        uncertain ? TYPE_DIFFERENTIAL : TYPE_DIAGNOSIS, SOURCE_FIELD_DIAGNOSIS,
                        abbreviate(segment, MAX_SNIPPET_LENGTH), false, uncertain));
                if (!diagnosisNodeIds.contains(nodeId)) {
                    diagnosisNodeIds.add(nodeId);
                }
                List<NodeDraft> supportNodes = supportNodes(nodes, hit.entry);
                for (NodeDraft support : supportNodes) {
                    addEdge(edges, edgeKeys, support.id, nodeId, EDGE_SUPPORTS,
                            TYPE_FINDING.equals(support.type) ? "检查支持" : "症状支持", false);
                }
                CandidateDraft candidate = mergeCandidate(candidates, hit, segment, supportNodes, uncertain);
                candidate.diagnosisNodeIds.add(nodeId);
                if (!uncertain) {
                    boolean hasSupport = !supportNodes.isEmpty();
                    confirmedSupport.merge(hit.entry.code(), hasSupport, (existing, incoming) -> existing || incoming);
                    if (primaryCandidateCode == null) {
                        primaryCandidateCode = hit.entry.code();
                    }
                }
            }
        }

        for (CandidateDraft candidate : candidates.values()) {
            putNode(nodes, new NodeDraft("icd:" + candidate.code, candidate.name + " (" + candidate.code + ")",
                    candidate.code, TYPE_ICD10, SOURCE_FIELD_DIAGNOSIS, candidate.evidenceSnippet,
                    false, candidate.uncertain));
            for (String diagnosisNodeId : candidate.diagnosisNodeIds) {
                addEdge(edges, edgeKeys, diagnosisNodeId, "icd:" + candidate.code, EDGE_CODED_AS,
                        "候选编码", false);
            }
        }
        primaryCode = primaryCandidateCode;

        List<NodeDraft> adviceNodes = createAdviceNodes(fields.get(SOURCE_FIELD_TREATMENT_ADVICE), nodes);
        for (String diagnosisNodeId : diagnosisNodeIds) {
            for (NodeDraft advice : adviceNodes) {
                addEdge(edges, edgeKeys, diagnosisNodeId, advice.id, EDGE_TREATED_BY, "诊疗建议", false);
            }
        }

        if (!negatedFeverFields.isEmpty() && nodes.containsKey("find:fever")) {
            List<String> involvedFields = new ArrayList<>();
            for (String fieldName : FIELD_ORDER) {
                if (negatedFeverFields.contains(fieldName) || temperatureFields.contains(fieldName)) {
                    involvedFields.add(fieldName);
                }
            }
            String temperatureLabel = temperatureFields.stream()
                    .map(FIELD_LABELS::get).filter(java.util.Objects::nonNull)
                    .reduce((left, right) -> left + "/" + right).orElse("体格检查");
            highConflicts.add(new Conflict("CONFLICT_FEVER_CONTRADICTION", "HIGH",
                    "发热描述与体温体征矛盾",
                    "主诉/现病史包含否定表述“无发热”，但" + temperatureLabel + "记录体温升高",
                    involvedFields));
            if (nodes.containsKey("sym:fever")) {
                addEdge(edges, edgeKeys, "sym:fever", "find:fever", EDGE_CONFLICT, "描述与体征矛盾", true);
            }
        }

        for (Map.Entry<String, Boolean> entry : confirmedSupport.entrySet()) {
            if (!entry.getValue()) {
                diagnosisWarnings.add(new Conflict("WARNING_DIAGNOSIS_WITHOUT_SUPPORT", "WARNING",
                        "诊断缺少明显支撑证据",
                        "诊断未找到对应的症状或体征证据，请核实",
                        List.of(SOURCE_FIELD_DIAGNOSIS)));
            }
        }

        List<Conflict> warnings = new ArrayList<>();
        List<String> missingCoreFields = new ArrayList<>();
        for (String coreField : CORE_FIELDS) {
            if (missingFields.contains(coreField)) {
                missingCoreFields.add(coreField);
            }
        }
        if (!missingCoreFields.isEmpty()) {
            String labels = missingCoreFields.stream().map(FIELD_LABELS::get)
                    .reduce((left, right) -> left + "、" + right).orElse("");
            warnings.add(new Conflict("WARNING_MISSING_CORE_FIELDS", "WARNING",
                    "核心病历字段缺失", "缺少核心字段：" + labels, List.copyOf(missingCoreFields)));
        }
        warnings.addAll(diagnosisWarnings);

        List<NodeDraft> keptNodes = trimNodes(nodes.values());
        Set<String> keptNodeIds = new LinkedHashSet<>();
        for (NodeDraft node : keptNodes) {
            keptNodeIds.add(node.id);
        }
        List<Edge> responseEdges = new ArrayList<>();
        for (EdgeDraft edge : edges) {
            if (keptNodeIds.contains(edge.source) && keptNodeIds.contains(edge.target)) {
                responseEdges.add(new Edge(edge.source, edge.target, edge.type, edge.label, edge.conflict));
            }
        }

        List<IcdCandidate> responseCandidates = new ArrayList<>();
        for (CandidateDraft candidate : candidates.values()) {
            if (!keptNodeIds.contains("icd:" + candidate.code)) {
                continue;
            }
            boolean primary = !candidate.uncertain && candidate.code.equals(primaryCode);
            responseCandidates.add(new IcdCandidate(candidate.code, candidate.name, candidate.category,
                    primary, candidate.uncertain, candidate.confidence, candidate.score,
                    candidate.matchedTerms(), candidate.sourceFields(), candidate.differentials));
        }
        List<Node> responseNodes = new ArrayList<>();
        for (NodeDraft node : keptNodes) {
            responseNodes.add(new Node(node.id, node.name, node.shortLabel, node.type, node.sourceField,
                    node.evidenceSnippet, node.negated, node.uncertain));
        }
        List<Conflict> conflicts = new ArrayList<>(highConflicts);
        conflicts.addAll(warnings);

        int highCount = highConflicts.size();
        int warningCount = warnings.size();
        int score = 100 - 25 * highCount - 8 * warningCount - 4 * missingFields.size();
        score = Math.max(0, Math.min(100, score));
        String level;
        if (responseNodes.isEmpty()) {
            level = INSUFFICIENT;
        } else if (highCount > 0) {
            level = INCONSISTENT;
        } else if (warningCount > 0 || score < 85) {
            level = ATTENTION;
        } else {
            level = CONSISTENT;
        }
        Summary summary = new Summary(responseNodes.size(), responseEdges.size(), responseCandidates.size(),
                highCount, warningCount, level, score);
        return new MedicalRecordClinicalGraphResponse(safeInput.source(), safeInput.recordId(),
                safeInput.recordNo(), ClinicalKnowledgeGraphCatalog.ENGINE,
                ClinicalKnowledgeGraphCatalog.CATALOG_VERSION,
                LocalDateTime.now().format(GENERATED_AT_FORMAT), summary, List.copyOf(missingFields),
                responseCandidates, responseNodes, responseEdges, conflicts);
    }

    /**
     * Rebuilds a patient-safe view by allow-list instead of mutating the doctor response. Uncertain
     * and differential data, conflict edges, warning details and internal quality metrics are
     * removed; counts are recomputed from the trimmed graph.
     */
    public static MedicalRecordClinicalGraphResponse sanitizeForPatient(
            MedicalRecordClinicalGraphResponse response) {
        if (response == null) {
            return null;
        }
        Set<String> keptNodeIds = new LinkedHashSet<>();
        List<Node> nodes = new ArrayList<>();
        for (Node node : safe(response.nodes())) {
            if (node == null || node.uncertain() || !PATIENT_NODE_TYPES.contains(node.type())) {
                continue;
            }
            keptNodeIds.add(node.id());
            nodes.add(new Node(node.id(), node.name(), node.shortLabel(), node.type(), node.sourceField(),
                    node.evidenceSnippet(), node.negated(), false));
        }
        List<Edge> edges = new ArrayList<>();
        for (Edge edge : safe(response.edges())) {
            if (edge == null || edge.conflict() || !PATIENT_EDGE_TYPES.contains(edge.type())) {
                continue;
            }
            if (!keptNodeIds.contains(edge.source()) || !keptNodeIds.contains(edge.target())) {
                continue;
            }
            edges.add(new Edge(edge.source(), edge.target(), edge.type(), edge.label(), false));
        }
        List<IcdCandidate> candidates = new ArrayList<>();
        for (IcdCandidate candidate : safe(response.icdCandidates())) {
            if (candidate == null || candidate.uncertain()) {
                continue;
            }
            candidates.add(new IcdCandidate(candidate.code(), candidate.name(), candidate.category(),
                    candidate.primary(), false, candidate.confidence(), candidate.score(),
                    candidate.matchedTerms() == null ? List.of() : List.copyOf(candidate.matchedTerms()),
                    candidate.sourceFields() == null ? List.of() : List.copyOf(candidate.sourceFields()),
                    null));
        }
        Summary summary = new Summary(nodes.size(), edges.size(), candidates.size(), null, null, null, null);
        return new MedicalRecordClinicalGraphResponse(response.source(), response.recordId(), response.recordNo(),
                response.engine(), response.catalogVersion(), response.generatedAt(), summary, List.of(),
                candidates, nodes, edges, List.of());
    }

    private static LinkedHashMap<String, String> fieldsOf(ClinicalGraphInput input) {
        LinkedHashMap<String, String> fields = new LinkedHashMap<>();
        fields.put("chiefComplaint", input.chiefComplaint());
        fields.put("presentIllness", input.presentIllness());
        fields.put("pastHistory", input.pastHistory());
        fields.put(SOURCE_FIELD_PHYSICAL_EXAM, input.physicalExam());
        fields.put(SOURCE_FIELD_AUXILIARY_EXAM, input.auxiliaryExamSummary());
        fields.put("treatmentSummary", input.treatmentSummary());
        fields.put(SOURCE_FIELD_DIAGNOSIS, input.diagnosis());
        fields.put(SOURCE_FIELD_TREATMENT_ADVICE, input.treatmentAdvice());
        return fields;
    }

    private static void extractSymptoms(String text, String fieldName, LinkedHashMap<String, NodeDraft> nodes,
            Set<String> negatedFeverFields) {
        if (isBlank(text)) {
            return;
        }
        for (String clause : splitText(text, CLAUSE_SPLITTER)) {
            for (String segment : splitText(clause, TRANSITION_SPLITTER)) {
                if (isBlank(segment)) {
                    continue;
                }
                String masked = maskNonNegatingPhrases(segment);
                for (SymptomHit hit : findSymptomHits(segment)) {
                    boolean negated = isNegatedAt(masked, hit.position);
                    NodeDraft node = new NodeDraft("sym:" + hit.entry.key(), hit.entry.name(),
                            shortLabel(hit.entry.name()), TYPE_SYMPTOM, fieldName,
                            abbreviate(segment, MAX_SNIPPET_LENGTH), negated, false);
                    node.sourceFields.add(fieldName);
                    putNode(nodes, node);
                    if ("fever".equals(hit.entry.key()) && negated) {
                        negatedFeverFields.add(fieldName);
                    }
                }
            }
        }
    }

    private static void extractFindings(String text, String fieldName, LinkedHashMap<String, NodeDraft> nodes,
            Set<String> temperatureFields) {
        if (isBlank(text)) {
            return;
        }
        Matcher temperature = ClinicalKnowledgeGraphCatalog.TEMPERATURE_PATTERN.matcher(text);
        while (temperature.find()) {
            double value = parseDouble(temperature.group(1));
            if (value >= ClinicalKnowledgeGraphCatalog.FEVER_THRESHOLD) {
                temperatureFields.add(fieldName);
                addFinding(nodes, "find:fever", "发热", fieldName,
                        clauseAround(text, temperature.start(), temperature.end()));
                break;
            }
        }
        Matcher bloodPressure = ClinicalKnowledgeGraphCatalog.BLOOD_PRESSURE_PATTERN.matcher(text);
        while (bloodPressure.find()) {
            int systolic = parseInt(bloodPressure.group(1));
            int diastolic = parseInt(bloodPressure.group(2));
            if (systolic >= ClinicalKnowledgeGraphCatalog.SYSTOLIC_THRESHOLD
                    || diastolic >= ClinicalKnowledgeGraphCatalog.DIASTOLIC_THRESHOLD) {
                addFinding(nodes, "find:high_blood_pressure", "血压升高", fieldName,
                        clauseAround(text, bloodPressure.start(), bloodPressure.end()));
                break;
            }
        }
        Matcher glucose = ClinicalKnowledgeGraphCatalog.GLUCOSE_PATTERN.matcher(text);
        while (glucose.find()) {
            if (parseDouble(glucose.group(1)) >= ClinicalKnowledgeGraphCatalog.GLUCOSE_THRESHOLD) {
                addFinding(nodes, "find:high_glucose", "血糖升高", fieldName,
                        clauseAround(text, glucose.start(), glucose.end()));
                break;
            }
        }
        Matcher inflammatory = ClinicalKnowledgeGraphCatalog.INFLAMMATORY_PATTERN.matcher(text);
        while (inflammatory.find()) {
            if (parseDouble(inflammatory.group(1)) >= ClinicalKnowledgeGraphCatalog.INFLAMMATORY_THRESHOLD) {
                addFinding(nodes, "find:inflammation", "炎症指标升高", fieldName,
                        clauseAround(text, inflammatory.start(), inflammatory.end()));
                break;
            }
        }
    }

    private static void addFinding(LinkedHashMap<String, NodeDraft> nodes, String id, String name,
            String fieldName, String snippet) {
        NodeDraft node = new NodeDraft(id, name, shortLabel(name), TYPE_FINDING, fieldName,
                abbreviate(snippet, MAX_SNIPPET_LENGTH), false, false);
        node.sourceFields.add(fieldName);
        putNode(nodes, node);
    }

    private static List<String> splitDiagnosis(String diagnosis) {
        List<String> segments = new ArrayList<>();
        if (isBlank(diagnosis)) {
            return segments;
        }
        for (String raw : splitText(diagnosis, DIAGNOSIS_SPLITTER)) {
            String segment = DIAGNOSIS_LABEL.matcher(raw.trim()).replaceFirst("").trim();
            if (segment.isEmpty() || containsPastHistoryWord(segment)) {
                continue;
            }
            if (containsNegationWord(maskNonNegatingPhrases(segment))) {
                continue;
            }
            segments.add(segment);
        }
        return segments;
    }

    private static List<NodeDraft> createAdviceNodes(String treatmentAdvice, LinkedHashMap<String, NodeDraft> nodes) {
        List<NodeDraft> advice = new ArrayList<>();
        if (isBlank(treatmentAdvice)) {
            return advice;
        }
        int index = 0;
        for (String raw : splitText(treatmentAdvice, ADVICE_SPLITTER)) {
            String segment = raw.trim();
            if (segment.isEmpty()) {
                continue;
            }
            if (index >= MAX_ADVICE_NODES) {
                break;
            }
            index++;
            NodeDraft node = new NodeDraft("adv:" + index, abbreviate(segment, 60),
                    shortLabel(segment), TYPE_ADVICE, SOURCE_FIELD_TREATMENT_ADVICE,
                    abbreviate(segment, MAX_SNIPPET_LENGTH), false, false);
            node.sourceFields.add(SOURCE_FIELD_TREATMENT_ADVICE);
            putNode(nodes, node);
            advice.add(node);
        }
        return advice;
    }

    private static List<NodeDraft> supportNodes(Map<String, NodeDraft> nodes, Icd10Entry entry) {
        List<NodeDraft> support = new ArrayList<>();
        for (NodeDraft node : nodes.values()) {
            if (node.negated) {
                continue;
            }
            if (!TYPE_SYMPTOM.equals(node.type) && !TYPE_FINDING.equals(node.type)) {
                continue;
            }
            if (entry.typicalSymptoms().contains(node.name)) {
                support.add(node);
            }
        }
        return support;
    }

    private static CandidateDraft mergeCandidate(LinkedHashMap<String, CandidateDraft> candidates, EntryHit hit,
            String segment, List<NodeDraft> supportNodes, boolean uncertain) {
        CandidateDraft candidate = candidates.get(hit.entry.code());
        if (candidate == null) {
            candidate = new CandidateDraft(hit.entry.code(), hit.entry.name(), hit.entry.category(),
                    hit.entry.differentialCodes(), hit.term, abbreviate(segment, MAX_SNIPPET_LENGTH));
            candidates.put(hit.entry.code(), candidate);
        }
        candidate.uncertain = candidate.uncertain && uncertain;
        for (NodeDraft support : supportNodes) {
            candidate.matchedSymptomNames.add(support.name);
            candidate.sourceFields.addAll(support.sourceFields);
        }
        candidate.refreshMetrics();
        return candidate;
    }

    private static List<EntryHit> findIcdMatches(String segment) {
        List<EntryHit> occurrences = new ArrayList<>();
        for (Icd10Entry entry : ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES) {
            EntryHit best = null;
            List<String> terms = new ArrayList<>();
            terms.add(entry.name());
            terms.addAll(entry.aliases());
            for (String term : terms) {
                int index = segment.indexOf(term);
                if (index < 0) {
                    continue;
                }
                if (best == null || term.length() > best.term.length()
                        || (term.length() == best.term.length() && index < best.start)) {
                    best = new EntryHit(entry, term, index, index + term.length());
                }
            }
            if (best != null) {
                occurrences.add(best);
            }
        }
        occurrences.sort((left, right) -> {
            int lengthCompare = Integer.compare(right.end - right.start, left.end - left.start);
            if (lengthCompare != 0) {
                return lengthCompare;
            }
            int startCompare = Integer.compare(left.start, right.start);
            if (startCompare != 0) {
                return startCompare;
            }
            return left.entry.code().compareTo(right.entry.code());
        });
        List<EntryHit> selected = new ArrayList<>();
        for (EntryHit candidate : occurrences) {
            boolean contained = false;
            for (EntryHit kept : selected) {
                if (!kept.entry.code().equals(candidate.entry.code())
                        && candidate.start >= kept.start && candidate.end <= kept.end) {
                    contained = true;
                    break;
                }
            }
            if (!contained) {
                selected.add(candidate);
            }
        }
        selected.sort((left, right) -> {
            int startCompare = Integer.compare(left.start, right.start);
            if (startCompare != 0) {
                return startCompare;
            }
            int endCompare = Integer.compare(right.end, left.end);
            if (endCompare != 0) {
                return endCompare;
            }
            return left.entry.code().compareTo(right.entry.code());
        });
        return selected;
    }

    private static List<SymptomHit> findSymptomHits(String segment) {
        List<SymptomHit> hits = new ArrayList<>();
        int order = 0;
        for (SymptomEntry entry : ClinicalKnowledgeGraphCatalog.SYMPTOMS) {
            int earliest = -1;
            List<String> terms = new ArrayList<>();
            terms.add(entry.name());
            terms.addAll(entry.aliases());
            for (String term : terms) {
                int index = segment.indexOf(term);
                if (index >= 0 && (earliest < 0 || index < earliest)) {
                    earliest = index;
                }
            }
            if (earliest >= 0) {
                hits.add(new SymptomHit(entry, earliest, order));
            }
            order++;
        }
        hits.sort((left, right) -> {
            int positionCompare = Integer.compare(left.position, right.position);
            if (positionCompare != 0) {
                return positionCompare;
            }
            return Integer.compare(left.order, right.order);
        });
        return hits;
    }

    private static NodeDraft putNode(LinkedHashMap<String, NodeDraft> nodes, NodeDraft incoming) {
        NodeDraft existing = nodes.get(incoming.id);
        if (existing == null) {
            nodes.put(incoming.id, incoming);
            return incoming;
        }
        existing.sourceFields.addAll(incoming.sourceFields);
        if (existing.negated && !incoming.negated) {
            existing.negated = false;
            existing.evidenceSnippet = incoming.evidenceSnippet;
            existing.sourceField = incoming.sourceField;
        }
        if (existing.uncertain && !incoming.uncertain) {
            existing.uncertain = false;
        }
        return existing;
    }

    private static void addEdge(List<EdgeDraft> edges, Set<String> edgeKeys, String source, String target,
            String type, String label, boolean conflict) {
        String key = source + "|" + target + "|" + type;
        if (edgeKeys.add(key)) {
            edges.add(new EdgeDraft(source, target, type, label, conflict));
        }
    }

    private static List<NodeDraft> trimNodes(Iterable<NodeDraft> values) {
        List<NodeDraft> all = new ArrayList<>();
        for (NodeDraft node : values) {
            all.add(node);
        }
        if (all.size() <= MAX_NODES) {
            return all;
        }
        List<NodeDraft> essential = new ArrayList<>();
        List<NodeDraft> symptomFindings = new ArrayList<>();
        for (NodeDraft node : all) {
            if (TYPE_SYMPTOM.equals(node.type) || TYPE_FINDING.equals(node.type)) {
                symptomFindings.add(node);
            } else {
                essential.add(node);
            }
        }
        List<NodeDraft> selectedEssential = essential.size() > MAX_NODES
                ? essential.subList(0, MAX_NODES) : essential;
        int remaining = MAX_NODES - selectedEssential.size();
        Set<String> keptIds = new LinkedHashSet<>();
        for (NodeDraft node : selectedEssential) {
            keptIds.add(node.id);
        }
        for (int i = 0; i < symptomFindings.size() && i < remaining; i++) {
            keptIds.add(symptomFindings.get(i).id);
        }
        List<NodeDraft> trimmed = new ArrayList<>();
        for (NodeDraft node : all) {
            if (keptIds.contains(node.id)) {
                trimmed.add(node);
            }
        }
        return trimmed;
    }

    private static boolean containsNegationWord(String segment) {
        for (String word : ClinicalKnowledgeGraphCatalog.NEGATION_WORDS) {
            if (segment.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsUncertainWord(String segment) {
        for (String word : ClinicalKnowledgeGraphCatalog.UNCERTAIN_WORDS) {
            if (segment.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsPastHistoryWord(String segment) {
        for (String word : ClinicalKnowledgeGraphCatalog.PAST_HISTORY_WORDS) {
            if (segment.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNegatedAt(String masked, int position) {
        for (String word : ClinicalKnowledgeGraphCatalog.NEGATION_WORDS) {
            int index = masked.indexOf(word);
            while (index >= 0) {
                if (index + word.length() <= position) {
                    return true;
                }
                index = masked.indexOf(word, index + 1);
            }
        }
        return false;
    }

    private static String maskNonNegatingPhrases(String text) {
        char[] chars = text.toCharArray();
        for (String phrase : NON_NEGATING_PHRASES) {
            int index = text.indexOf(phrase);
            while (index >= 0) {
                for (int i = index; i < index + phrase.length(); i++) {
                    chars[i] = '〇';
                }
                index = text.indexOf(phrase, index + phrase.length());
            }
        }
        return new String(chars);
    }

    private static List<String> splitText(String text, Pattern pattern) {
        String[] parts = pattern.split(text);
        List<String> segments = new ArrayList<>();
        for (String part : parts) {
            if (!part.isBlank()) {
                segments.add(part.trim());
            }
        }
        return segments;
    }

    private static String clauseAround(String text, int start, int end) {
        int left = start;
        while (left > 0 && !isClauseDelimiter(text.charAt(left - 1))) {
            left--;
        }
        int right = end;
        while (right < text.length() && !isClauseDelimiter(text.charAt(right))) {
            right++;
        }
        return text.substring(left, right).trim();
    }

    private static boolean isClauseDelimiter(char value) {
        return value == '。' || value == '；' || value == ';' || value == '，' || value == ','
                || value == '！' || value == '!' || value == '？' || value == '?' || value == '\r'
                || value == '\n';
    }

    private static String abbreviate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.codePointCount(0, trimmed.length()) <= maxLength) {
            return trimmed;
        }
        int end = trimmed.offsetByCodePoints(0, maxLength);
        return trimmed.substring(0, end) + "…";
    }

    private static String shortLabel(String value) {
        return abbreviate(value, MAX_SHORT_LABEL);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static double parseDouble(String value) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException ex) {
            return 0d;
        }
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static Map<String, String> fieldLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("chiefComplaint", "主诉");
        labels.put("presentIllness", "现病史");
        labels.put("pastHistory", "既往史");
        labels.put(SOURCE_FIELD_PHYSICAL_EXAM, "体格检查");
        labels.put(SOURCE_FIELD_AUXILIARY_EXAM, "辅助检查");
        labels.put("treatmentSummary", "处置摘要");
        labels.put(SOURCE_FIELD_DIAGNOSIS, "诊断");
        labels.put(SOURCE_FIELD_TREATMENT_ADVICE, "治疗意见");
        return java.util.Collections.unmodifiableMap(labels);
    }

    private static final class NodeDraft {
        private final String id;
        private final String name;
        private final String shortLabel;
        private final String type;
        private String sourceField;
        private String evidenceSnippet;
        private boolean negated;
        private boolean uncertain;
        private final LinkedHashSet<String> sourceFields = new LinkedHashSet<>();

        private NodeDraft(String id, String name, String shortLabel, String type, String sourceField,
                String evidenceSnippet, boolean negated, boolean uncertain) {
            this.id = id;
            this.name = name;
            this.shortLabel = shortLabel;
            this.type = type;
            this.sourceField = sourceField;
            this.evidenceSnippet = evidenceSnippet;
            this.negated = negated;
            this.uncertain = uncertain;
        }
    }

    private static final class CandidateDraft {
        private final String code;
        private final String name;
        private final String category;
        private final List<String> differentials;
        private final String diagnosisTerm;
        private final String evidenceSnippet;
        private final LinkedHashSet<String> matchedSymptomNames = new LinkedHashSet<>();
        private final LinkedHashSet<String> sourceFields = new LinkedHashSet<>();
        private final LinkedHashSet<String> diagnosisNodeIds = new LinkedHashSet<>();
        private boolean uncertain;
        private int score;
        private String confidence;

        private CandidateDraft(String code, String name, String category, List<String> differentialCodes,
                String diagnosisTerm, String evidenceSnippet) {
            this.code = code;
            this.name = name;
            this.category = category;
            List<String> resolved = new ArrayList<>();
            for (String differentialCode : differentialCodes) {
                Icd10Entry differential = ClinicalKnowledgeGraphCatalog.ICD10_BY_CODE.get(differentialCode);
                if (differential != null) {
                    resolved.add(differential.name() + " (" + differentialCode + ")");
                }
            }
            this.differentials = List.copyOf(resolved);
            this.diagnosisTerm = diagnosisTerm;
            this.evidenceSnippet = evidenceSnippet;
            this.uncertain = true;
            this.sourceFields.add(SOURCE_FIELD_DIAGNOSIS);
            refreshMetrics();
        }

        private void refreshMetrics() {
            this.score = Math.min(100, 60 + 8 * matchedSymptomNames.size());
            if (uncertain) {
                this.confidence = "LOW";
            } else if (score >= 80) {
                this.confidence = "HIGH";
            } else if (score >= 60) {
                this.confidence = "MEDIUM";
            } else {
                this.confidence = "LOW";
            }
        }

        private List<String> matchedTerms() {
            LinkedHashSet<String> terms = new LinkedHashSet<>();
            terms.add(diagnosisTerm);
            terms.addAll(matchedSymptomNames);
            List<String> values = new ArrayList<>(terms);
            return values.size() > MAX_CANDIDATE_TERMS ? List.copyOf(values.subList(0, MAX_CANDIDATE_TERMS))
                    : List.copyOf(values);
        }

        private List<String> sourceFields() {
            LinkedHashSet<String> ordered = new LinkedHashSet<>();
            if (sourceFields.contains(SOURCE_FIELD_DIAGNOSIS)) {
                ordered.add(SOURCE_FIELD_DIAGNOSIS);
            }
            for (String fieldName : FIELD_ORDER) {
                if (!SOURCE_FIELD_DIAGNOSIS.equals(fieldName) && sourceFields.contains(fieldName)) {
                    ordered.add(fieldName);
                }
            }
            return List.copyOf(ordered);
        }
    }

    private record EntryHit(Icd10Entry entry, String term, int start, int end) {
    }

    private record SymptomHit(SymptomEntry entry, int position, int order) {
    }

    private record EdgeDraft(String source, String target, String type, String label, boolean conflict) {
    }
}
