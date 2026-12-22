package com.neusoft.cloudclinic.medicalrecord.application.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalKnowledgeGraphCatalog.Icd10Entry;
import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalKnowledgeGraphCatalog.SymptomEntry;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClinicalKnowledgeGraphCatalogTest {

    @Test
    void catalogDeclaresVersionAndExactlyFortyTwoUniqueOrderedIcd10Entries() {
        assertThat(ClinicalKnowledgeGraphCatalog.CATALOG_VERSION).isEqualTo("ICD10-CLINICAL-42-V1");
        assertThat(ClinicalKnowledgeGraphCatalog.ICD10_ENTRY_COUNT).isEqualTo(42);
        assertThat(ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES).hasSize(42);
        assertThat(ClinicalKnowledgeGraphCatalog.ICD10_BY_CODE).hasSize(42);
        assertThat(ClinicalKnowledgeGraphCatalog.ICD10_BY_CODE.keySet())
                .containsExactlyElementsOf(ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES.stream()
                        .map(Icd10Entry::code).toList());

        Set<String> codes = new LinkedHashSet<>();
        List<Map.Entry<String, Icd10Entry>> indexed = List.copyOf(
                ClinicalKnowledgeGraphCatalog.ICD10_BY_CODE.entrySet());
        for (int i = 0; i < ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES.size(); i++) {
            Icd10Entry entry = ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES.get(i);
            assertThat(codes.add(entry.code())).as("unique code %s", entry.code()).isTrue();
            assertThat(entry.code()).matches(ClinicalKnowledgeGraphCatalog.ICD10_CODE_PATTERN);
            assertThat(entry.name()).isNotBlank();
            assertThat(entry.category()).isNotBlank();
            assertThat(entry.differentialCodes()).isNotEmpty();
            assertThat(indexed.get(i).getKey()).isEqualTo(entry.code());
            assertThat(indexed.get(i).getValue()).isSameAs(entry);
        }
    }

    @Test
    void aliasesNeverMapToOneTermForTwoDifferentIcd10Codes() {
        Set<String> seen = new HashSet<>();
        for (Icd10Entry entry : ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES) {
            Set<String> ownTerms = new HashSet<>();
            ownTerms.add(entry.name());
            ownTerms.addAll(entry.aliases());
            assertThat(ownTerms).hasSize(1 + entry.aliases().size());
            for (String term : ownTerms) {
                assertThat(term).isNotBlank();
                assertThat(seen.add(term)).as("term %s must not be shared across entries", term).isTrue();
            }
        }
    }

    @Test
    void crossReferencesOnlyPointToCatalogCodesAndKnownSymptoms() {
        Set<String> symptomNames = new HashSet<>();
        for (SymptomEntry symptom : ClinicalKnowledgeGraphCatalog.SYMPTOMS) {
            assertThat(symptom.key()).isNotBlank();
            assertThat(symptom.name()).isNotBlank();
            assertThat(symptomNames.add(symptom.name())).as("unique symptom %s", symptom.name()).isTrue();
            Set<String> ownTerms = new HashSet<>();
            ownTerms.add(symptom.name());
            ownTerms.addAll(symptom.aliases());
            assertThat(ownTerms).hasSize(1 + symptom.aliases().size());
        }
        assertThat(ClinicalKnowledgeGraphCatalog.SYMPTOMS_BY_KEY)
                .hasSize(ClinicalKnowledgeGraphCatalog.SYMPTOMS.size());

        for (Icd10Entry entry : ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES) {
            assertThat(symptomNames)
                    .as("typical symptoms of %s", entry.code())
                    .containsAll(entry.typicalSymptoms());
            for (String differential : entry.differentialCodes()) {
                assertThat(ClinicalKnowledgeGraphCatalog.ICD10_BY_CODE)
                        .as("differential %s of %s", differential, entry.code())
                        .containsKey(differential);
                assertThat(differential).isNotEqualTo(entry.code());
            }
        }
    }

    @Test
    void catalogCoversRequiredOutpatientDepartmentsAndVitalPatterns() {
        List<String> categories = ClinicalKnowledgeGraphCatalog.ICD10_ENTRIES.stream()
                .map(Icd10Entry::category).toList();
        assertThat(categories).anyMatch(category -> category.contains("呼吸"));
        assertThat(categories).anyMatch(category -> category.contains("消化"));
        assertThat(categories).anyMatch(category -> category.contains("循环"));
        assertThat(categories).anyMatch(category -> category.contains("内分泌"));
        assertThat(categories).anyMatch(category -> category.contains("神经"));
        assertThat(categories).anyMatch(category -> category.contains("泌尿"));
        assertThat(categories).anyMatch(category -> category.contains("骨科"));
        assertThat(categories).anyMatch(category -> category.contains("皮肤"));
        assertThat(categories).anyMatch(category -> category.contains("五官"));
        assertThat(categories).anyMatch(category -> category.contains("儿科"));
        assertThat(categories).anyMatch(category -> category.contains("急症"));

        assertThat(ClinicalKnowledgeGraphCatalog.TEMPERATURE_PATTERN.matcher("体温 38.6℃").find()).isTrue();
        assertThat(ClinicalKnowledgeGraphCatalog.TEMPERATURE_PATTERN.matcher("T 38.6℃").find()).isTrue();
        assertThat(ClinicalKnowledgeGraphCatalog.TEMPERATURE_PATTERN.matcher("体温正常").find()).isFalse();
        assertThat(ClinicalKnowledgeGraphCatalog.BLOOD_PRESSURE_PATTERN.matcher("血压 160/95 mmHg").find()).isTrue();
        assertThat(ClinicalKnowledgeGraphCatalog.GLUCOSE_PATTERN.matcher("空腹血糖 8.2 mmol/L").find()).isTrue();
        assertThat(ClinicalKnowledgeGraphCatalog.INFLAMMATORY_PATTERN.matcher("WBC 12.5").find()).isTrue();
    }
}
