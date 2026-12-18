package com.neusoft.cloudclinic.ai.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Read-only registry of the 16 catalog herbal pieces and their Pharmacopoeia identities.
 *
 * <p>The mapping file is the single bridge between the catalog's {@code drugId}/{@code medicineCode}
 * and the Pharmacopoeia's canonical herb name / processed variant. It is loaded once from the
 * classpath ({@code tcm_catalog_mapping.json}) and never written at runtime. A medicine that is not
 * part of the mapping is not a herbal piece: callers use that to enforce the pure-western zero
 * pollution rule and to answer 404 instead of 500 on a non-herb monograph lookup.</p>
 */
@Component
public class TcmCatalogMappingRegistry {

    static final String MAPPING_RESOURCE = "tcm_catalog_mapping.json";

    private final List<Entry> entries;

    @Autowired
    public TcmCatalogMappingRegistry(ObjectMapper objectMapper) {
        this.entries = load(objectMapper);
    }

    public TcmCatalogMappingRegistry() {
        this(new ObjectMapper());
    }

    private List<Entry> load(ObjectMapper objectMapper) {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(MAPPING_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("TCM catalog mapping not found on classpath: " + MAPPING_RESOURCE);
            }
            List<Entry> parsed = objectMapper.readValue(input, new TypeReference<List<Entry>>() {
            });
            if (parsed == null) {
                return List.of();
            }
            return parsed.stream().filter(java.util.Objects::nonNull).toList();
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load TCM catalog mapping: " + MAPPING_RESOURCE, ex);
        }
    }

    public List<Entry> entries() {
        return entries;
    }

    public Optional<Entry> findByMedicineId(Long medicineId) {
        if (medicineId == null) {
            return Optional.empty();
        }
        return entries.stream().filter(entry -> medicineId.equals(entry.drugId())).findFirst();
    }

    public Optional<Entry> findByDrugId(Long drugId) {
        return findByMedicineId(drugId);
    }

    public Optional<Entry> findByMedicineCode(String medicineCode) {
        String normalized = normalize(medicineCode);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        return entries.stream()
                .filter(entry -> normalized.equalsIgnoreCase(normalize(entry.medicineCode())))
                .findFirst();
    }

    public Optional<Entry> findByGenericName(String genericName) {
        return findByName(genericName);
    }

    public Optional<Entry> findByName(String name) {
        String normalized = normalize(name);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        Set<String> candidates = nameCandidates(normalized);
        for (Entry entry : entries) {
            Set<String> known = new LinkedHashSet<>();
            addCandidate(known, entry.genericName());
            addCandidate(known, entry.tradeName());
            addCandidate(known, entry.herbName());
            for (String candidate : candidates) {
                if (known.contains(candidate)) {
                    return Optional.of(entry);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves an item coming from a prescription/catalog snapshot. Prefers the real
     * {@code drugId}, then the medicine code and finally the generic/trade name.
     */
    public Optional<Entry> resolve(Long medicineId, String medicineCode, String genericName, String tradeName) {
        Optional<Entry> byId = findByMedicineId(medicineId);
        if (byId.isPresent()) {
            return byId;
        }
        Optional<Entry> byCode = findByMedicineCode(medicineCode);
        if (byCode.isPresent()) {
            return byCode;
        }
        Optional<Entry> byGeneric = findByName(genericName);
        if (byGeneric.isPresent()) {
            return byGeneric;
        }
        return findByName(tradeName);
    }

    public Optional<Entry> resolve(Long medicineId, String medicineCode, String name) {
        return resolve(medicineId, medicineCode, name, null);
    }

    public boolean isTcmDosageForm(String dosageForm) {
        return normal(dosageForm).contains("中药饮片");
    }

    public boolean isTcmMedicineCode(String medicineCode) {
        String normalized = normal(medicineCode);
        return normalized.startsWith("MED-TCM-") || findByMedicineCode(medicineCode).isPresent();
    }

    private Set<String> nameCandidates(String normalized) {
        Set<String> candidates = new LinkedHashSet<>();
        candidates.add(normalized);
        String stripped = normalized.replaceAll("[（(][^）)]*[）)]", "");
        if (!stripped.isBlank()) {
            candidates.add(stripped);
        }
        for (String suffix : List.of("饮片", "药材")) {
            if (stripped.endsWith(suffix) && stripped.length() > suffix.length()) {
                candidates.add(stripped.substring(0, stripped.length() - suffix.length()));
            }
        }
        return candidates;
    }

    private void addCandidate(Set<String> target, String value) {
        String normalized = normalize(value);
        if (!normalized.isEmpty()) {
            target.add(normalized);
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").trim();
    }

    private String normal(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    /** One mapped catalogue medicine. Field names mirror the JSON mapping file verbatim. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(Long drugId, String medicineCode, String genericName, String tradeName, String herbName,
            String variant, String specification, String dosageForm, String unit, BigDecimal price) {
    }
}
