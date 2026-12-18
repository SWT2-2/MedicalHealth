package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.DrugSafetyFinding;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.MedicationItem;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.TcmCatalogMappingRegistry;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Deterministic enrichment for ordinary prescription review ({@code PRESCRIPTION_REVIEW}).
 *
 * <p>This is the single place where the ordinary out-patient review path reaches the same Java
 * rule engine and Pharmacopoeia evidence as the AI prescription assistant. It runs inside
 * {@code AiApplicationService.doInvoke()} before the interaction record is persisted, so the
 * returned scene response and the stored {@code raw_result} JSON are identical.</p>
 *
 * <p>Safety rules:</p>
 * <ul>
 *   <li>allergy history is read from {@code patient-service} with the real trusted
 *       {@link InternalActorEnvelope}; when the envelope is absent the lookup is skipped and the
 *       history degrades to empty instead of fabricating an actor or failing the review;</li>
 *   <li>a patient-service failure never blocks the review;</li>
 *   <li>{@code medicineCode} is completed through {@link TcmCatalogMappingRegistry} so both the
 *       code and the generic-name matching paths of {@link DrugSafetyRuleService} work;</li>
 *   <li>the TCM RAG sidecar is only consulted when at least one mapped herbal piece is present and
 *       its failure degrades to no evidence; the deterministic rule engine stays the source of
 *       truth for eighteen-incompatibility warnings;</li>
 *   <li>the final risk level follows {@code CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW}.</li>
 * </ul>
 */
@Service
public class PrescriptionReviewEnricher {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionReviewEnricher.class);
    private static final int MAX_INTERACTION_WARNINGS_LENGTH = 2000;

    private final AiPatientClient patientClient;
    private final DrugSafetyRuleService drugSafetyRuleService;
    private final RagSidecarClient ragSidecarClient;
    private final TcmCatalogMappingRegistry tcmCatalogMappingRegistry;

    @Autowired
    public PrescriptionReviewEnricher(AiPatientClient patientClient, DrugSafetyRuleService drugSafetyRuleService,
            ObjectProvider<RagSidecarClient> ragSidecarClientProvider,
            ObjectProvider<TcmCatalogMappingRegistry> tcmCatalogMappingRegistryProvider) {
        this(patientClient, drugSafetyRuleService,
                ragSidecarClientProvider == null ? null : ragSidecarClientProvider.getIfAvailable(),
                tcmCatalogMappingRegistryProvider == null ? null
                        : tcmCatalogMappingRegistryProvider.getIfAvailable());
    }

    /**
     * Direct constructor for unit tests that wire the collaborators explicitly.
     */
    public PrescriptionReviewEnricher(AiPatientClient patientClient, DrugSafetyRuleService drugSafetyRuleService,
            RagSidecarClient ragSidecarClient, TcmCatalogMappingRegistry tcmCatalogMappingRegistry) {
        this.patientClient = patientClient;
        this.drugSafetyRuleService = drugSafetyRuleService;
        this.ragSidecarClient = ragSidecarClient;
        this.tcmCatalogMappingRegistry = tcmCatalogMappingRegistry;
    }

    /**
     * Merges deterministic rule findings and Pharmacopoeia evidence into the model result map.
     *
     * @return the same map instance (or a new map when {@code result} was {@code null})
     */
    public Map<String, Object> enrich(AiSceneRequest request, Map<String, Object> result,
            InternalActorEnvelope actor, String traceId) {
        Map<String, Object> target = result == null ? new LinkedHashMap<>() : result;
        if (request == null) {
            return target;
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        Map<String, Object> prescription = nestedMap(request.input() == null ? null
                : request.input().get("prescription"));
        List<Map<String, Object>> items = prescriptionItems(request, prescription);
        Long patientId = request.patientId() != null ? request.patientId() : longValue(prescription.get("patientId"));

        AllergyLookup allergyLookup = readAllergyHistory(patientId, actor, effectiveTraceId);
        String allergyHistory = allergyLookup.history();
        if (allergyHistory != null && !allergyHistory.isBlank()) {
            target.put("allergyHistory", allergyHistory);
        }
        target.put("allergyHistoryChecked", allergyLookup.checked());

        List<MedicationItem> medications = new ArrayList<>();
        Set<String> herbNames = new LinkedHashSet<>();
        for (Map<String, Object> item : items) {
            Long drugId = longValue(firstNonNull(item.get("drugId"), item.get("medicineId"), item.get("id")));
            String medicineCode = text(item.get("medicineCode"));
            String drugName = text(item.get("drugName"));
            String genericName = text(item.get("genericName"));
            String tradeName = text(item.get("tradeName"));
            String dosageForm = text(item.get("dosageForm"));
            TcmCatalogMappingRegistry.Entry entry = resolveEntry(drugId, medicineCode,
                    firstNonBlank(genericName, drugName), tradeName);
            String resolvedCode = entry != null ? entry.medicineCode() : blankToNull(medicineCode);
            String resolvedGeneric = entry != null ? entry.genericName()
                    : firstNonBlank(genericName, drugName, tradeName);
            if (isBlank(resolvedCode) && isBlank(resolvedGeneric)) {
                continue;
            }
            medications.add(new MedicationItem(resolvedCode, resolvedGeneric));
            if (entry != null) {
                addIfPresent(herbNames, firstNonBlank(entry.herbName(), entry.genericName()));
            } else if (tcmCatalogMappingRegistry != null
                    && tcmCatalogMappingRegistry.isTcmDosageForm(dosageForm)) {
                addIfPresent(herbNames, firstNonBlank(genericName, drugName));
            }
        }

        DrugRiskLevel highestRisk = parseRisk(target.get("riskLevel"));
        List<DrugSafetyFinding> findings = findings(medications, allergyHistory);
        if (!findings.isEmpty()) {
            highestRisk = higher(highestRisk, drugSafetyRuleService.highestRisk(findings));
            target.put("deterministicRiskLevel", drugSafetyRuleService.highestRisk(findings).name());
        }
        target.put("drugSafetyFindings", findingViews(findings));
        target.put("ddiFindings", filterFindings(findings, false));
        target.put("allergyFindings", filterFindings(findings, true));
        mergeInteractionWarnings(target, findings);

        List<RagSidecarClient.CompatibilityPair> pairs = compatibilityEvidence(herbNames, effectiveTraceId);
        if (!pairs.isEmpty()) {
            List<Map<String, Object>> evidenceViews = new ArrayList<>();
            Set<String> citationIds = new LinkedHashSet<>();
            for (RagSidecarClient.CompatibilityPair pair : pairs) {
                if (pair == null) {
                    continue;
                }
                Map<String, Object> view = new LinkedHashMap<>();
                putIfPresent(view, "herbA", pair.herbA());
                putIfPresent(view, "herbB", pair.herbB());
                putIfPresent(view, "severity", pair.severity());
                putIfPresent(view, "citationId", pair.citationId());
                putIfPresent(view, "source", pair.source());
                putIfPresent(view, "section", pair.section());
                putIfPresent(view, "page", pair.page());
                putIfPresent(view, "snippet", pair.snippet());
                evidenceViews.add(view);
                addIfPresent(citationIds, pair.citationId());
                highestRisk = higher(highestRisk, parseRisk(pair.severity()));
            }
            target.put("compatibilityEvidences", evidenceViews);
            if (!citationIds.isEmpty()) {
                target.put("externalCitations", List.copyOf(citationIds));
            }
        }

        if (highestRisk != null) {
            target.put("riskLevel", highestRisk.name());
        }
        return target;
    }

    private AllergyLookup readAllergyHistory(Long patientId, InternalActorEnvelope actor, String traceId) {
        if (patientClient == null || patientId == null || actor == null || isBlank(actor.role())) {
            // No trusted actor means no patient read: degrade to empty rather than forging a role.
            return new AllergyLookup(null, false);
        }
        try {
            AiPatientClient.PatientSummary summary = patientClient.getPatientSummary(patientId, actor, traceId);
            return new AllergyLookup(summary == null ? null : summary.allergyHistory(), true);
        } catch (RuntimeException ex) {
            log.warn("Prescription review allergy lookup degraded patientId={} traceId={} reason={}",
                    patientId, traceId, ex.getClass().getSimpleName());
            return new AllergyLookup(null, false);
        }
    }

    private List<DrugSafetyFinding> findings(List<MedicationItem> medications, String allergyHistory) {
        if (drugSafetyRuleService == null) {
            return List.of();
        }
        try {
            List<DrugSafetyFinding> findings = drugSafetyRuleService.checkMedications(medications, allergyHistory);
            return findings == null ? List.of() : findings;
        } catch (RuntimeException ex) {
            log.warn("Prescription review deterministic rule check degraded reason={}",
                    ex.getClass().getSimpleName());
            return List.of();
        }
    }

    private List<RagSidecarClient.CompatibilityPair> compatibilityEvidence(Set<String> herbNames, String traceId) {
        if (ragSidecarClient == null || herbNames.isEmpty()) {
            return List.of();
        }
        try {
            List<RagSidecarClient.CompatibilityPair> pairs = ragSidecarClient.compatibilityEvidence(
                    List.copyOf(herbNames), traceId);
            return pairs == null ? List.of() : pairs;
        } catch (RuntimeException ex) {
            log.warn("Prescription review TCM compatibility evidence degraded reason={}",
                    ex.getClass().getSimpleName());
            return List.of();
        }
    }

    private TcmCatalogMappingRegistry.Entry resolveEntry(Long drugId, String medicineCode, String name,
            String tradeName) {
        if (tcmCatalogMappingRegistry == null) {
            return null;
        }
        return tcmCatalogMappingRegistry.resolve(drugId, medicineCode, name, tradeName).orElse(null);
    }

    private List<Map<String, Object>> prescriptionItems(AiSceneRequest request, Map<String, Object> prescription) {
        Object items = prescription.get("items");
        if (!(items instanceof List<?>)) {
            items = request.input() == null ? null : request.input().get("items");
        }
        if (!(items instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> maps = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> copy = new LinkedHashMap<>();
                map.forEach((key, value) -> {
                    if (key != null && value != null) {
                        copy.put(String.valueOf(key), value);
                    }
                });
                maps.add(copy);
            }
        }
        return maps;
    }

    private void mergeInteractionWarnings(Map<String, Object> target, List<DrugSafetyFinding> findings) {
        if (findings == null || findings.isEmpty()) {
            return;
        }
        List<String> warnings = findings.stream()
                .map(DrugSafetyFinding::warningMessage)
                .filter(message -> message != null && !message.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (warnings.isEmpty()) {
            return;
        }
        String deterministic = String.join("；", warnings);
        String existing = text(target.get("interactionWarnings"));
        String merged;
        if (existing.isBlank()) {
            merged = deterministic;
        } else if (existing.contains(deterministic)) {
            merged = existing;
        } else {
            merged = existing + "；" + deterministic;
        }
        if (merged.length() > MAX_INTERACTION_WARNINGS_LENGTH) {
            merged = merged.substring(0, MAX_INTERACTION_WARNINGS_LENGTH);
        }
        target.put("interactionWarnings", merged);
    }

    private List<Map<String, Object>> findingViews(List<DrugSafetyFinding> findings) {
        List<Map<String, Object>> views = new ArrayList<>();
        if (findings == null) {
            return views;
        }
        for (DrugSafetyFinding finding : findings) {
            if (finding == null) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            putIfPresent(view, "ruleCode", finding.ruleCode());
            putIfPresent(view, "ruleType", finding.ruleType());
            putIfPresent(view, "riskLevel", finding.riskLevel() == null ? null : finding.riskLevel().name());
            putIfPresent(view, "warningMessage", finding.warningMessage());
            putIfPresent(view, "clinicalAdvice", finding.clinicalAdvice());
            view.put("matchedMedicineCodes", finding.matchedMedicineCodes());
            view.put("matchedGenericNames", finding.matchedGenericNames());
            views.add(view);
        }
        return views;
    }

    private List<Map<String, Object>> filterFindings(List<DrugSafetyFinding> findings, boolean allergy) {
        if (findings == null) {
            return List.of();
        }
        return findings.stream()
                .filter(Objects::nonNull)
                .filter(finding -> allergy == "ALLERGY".equalsIgnoreCase(finding.ruleType()))
                .map(finding -> {
                    Map<String, Object> view = new LinkedHashMap<>();
                    putIfPresent(view, "ruleCode", finding.ruleCode());
                    putIfPresent(view, "ruleType", finding.ruleType());
                    putIfPresent(view, "riskLevel", finding.riskLevel() == null ? null : finding.riskLevel().name());
                    putIfPresent(view, "warningMessage", finding.warningMessage());
                    putIfPresent(view, "clinicalAdvice", finding.clinicalAdvice());
                    view.put("matchedMedicineCodes", finding.matchedMedicineCodes());
                    view.put("matchedGenericNames", finding.matchedGenericNames());
                    return view;
                })
                .toList();
    }

    private int severityOrder(DrugRiskLevel risk) {
        if (risk == null) {
            return 0;
        }
        return switch (risk) {
            case CRITICAL -> 5;
            case UNKNOWN -> 4;
            case HIGH -> 3;
            case MEDIUM -> 2;
            case LOW -> 1;
        };
    }

    private DrugRiskLevel higher(DrugRiskLevel first, DrugRiskLevel second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return severityOrder(first) >= severityOrder(second) ? first : second;
    }

    private DrugRiskLevel parseRisk(Object value) {
        if (value == null) {
            return null;
        }
        String normalized = value.toString().trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return null;
        }
        try {
            return DrugRiskLevel.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private Map<String, Object> nestedMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, entryValue) -> {
            if (key != null && entryValue != null) {
                copy.put(String.valueOf(key), entryValue);
            }
        });
        return copy;
    }

    private Long longValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Object firstNonNull(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private void addIfPresent(Set<String> target, String value) {
        if (value != null && !value.isBlank()) {
            target.add(value.trim());
        }
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof String text && text.isBlank()) {
            return;
        }
        target.put(key, value);
    }

    private String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record AllergyLookup(String history, boolean checked) {
    }
}
