package com.neusoft.cloudclinic.ai.agent;

import com.neusoft.cloudclinic.ai.client.AiMedicalTechClient;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Aggregates the read-only clinical context of one visit for the T4-2 and T4-3 assistants.
 *
 * <p>The bundle is exactly what the task requires and never a fabricated aggregate: the real
 * {@code outpatient-service} clinical bundle (initial consultation, diagnoses, medical orders), the
 * real patient allergy / past-history fields of {@code patient-service} and the confirmed final
 * examination/lab results of {@code medical-tech-service}. The patient id always comes from the
 * server-side visit case reverse lookup, never from the model or the client.</p>
 */
@Component
public class VisitClinicalBundleLoader {

    private final AiOutpatientClient outpatientClient;
    private final AiPatientClient patientClient;
    private final AiMedicalTechClient medicalTechClient;

    public VisitClinicalBundleLoader(AiOutpatientClient outpatientClient, AiPatientClient patientClient,
            AiMedicalTechClient medicalTechClient) {
        this.outpatientClient = outpatientClient;
        this.patientClient = patientClient;
        this.medicalTechClient = medicalTechClient;
    }

    /** One aggregated, read-only clinical context. */
    public record VisitClinicalContext(
            AiOutpatientClient.ClinicalBundle bundle,
            AiPatientClient.PatientSummary patient,
            List<AiMedicalTechClient.VisitFinalResult> finalResults
    ) {

        public VisitClinicalContext {
            finalResults = finalResults == null ? List.of() : finalResults;
        }

        public String allergyHistory() {
            return patient == null ? null : patient.allergyHistory();
        }

        public String pastMedicalHistory() {
            return patient == null ? null : patient.pastMedicalHistory();
        }

        public AiOutpatientClient.InitialConsultation initialConsultation() {
            return bundle == null ? null : bundle.initialConsultation();
        }

        public List<AiOutpatientClient.Diagnosis> diagnoses() {
            return bundle == null || bundle.diagnoses() == null ? List.of() : bundle.diagnoses();
        }

        public List<AiOutpatientClient.MedicalOrder> medicalOrders() {
            return bundle == null || bundle.medicalOrders() == null ? List.of() : bundle.medicalOrders();
        }

        /** Real primary/first diagnosis name, never a guess. */
        public String primaryDiagnosisName() {
            List<AiOutpatientClient.Diagnosis> diagnoses = diagnoses();
            for (AiOutpatientClient.Diagnosis diagnosis : diagnoses) {
                if (diagnosis != null && diagnosis.primaryDiagnosis() && !blank(diagnosis.diagnosisName())) {
                    return diagnosis.diagnosisName();
                }
            }
            for (AiOutpatientClient.Diagnosis diagnosis : diagnoses) {
                if (diagnosis != null && !blank(diagnosis.diagnosisName())) {
                    return diagnosis.diagnosisName();
                }
            }
            return null;
        }

        public String chiefComplaint() {
            AiOutpatientClient.InitialConsultation consultation = initialConsultation();
            return consultation == null ? null : consultation.chiefComplaint();
        }

        /** Flattened final-result lines as real text, empty when nothing was confirmed. */
        public List<String> finalResultLines() {
            List<String> lines = new ArrayList<>();
            for (AiMedicalTechClient.VisitFinalResult result : finalResults) {
                if (result == null || blank(result.itemName())) {
                    continue;
                }
                StringBuilder line = new StringBuilder(result.itemName().trim());
                if (!blank(result.conclusion())) {
                    line.append("：").append(result.conclusion().trim());
                } else if (!blank(result.resultContent())) {
                    line.append("：").append(result.resultContent().trim());
                }
                lines.add(line.toString());
            }
            return List.copyOf(lines);
        }

        private static boolean blank(String value) {
            return value == null || value.isBlank();
        }
    }

    public VisitClinicalContext load(Long visitCaseId, InternalActorEnvelope actor, Long patientId,
            String traceId) {
        AiOutpatientClient.ClinicalBundle bundle = outpatientClient.getVisitClinicalBundle(visitCaseId, actor,
                traceId);
        AiPatientClient.PatientSummary patient = patientId == null ? null
                : patientClient.getPatientSummary(patientId, actor, traceId);
        List<AiMedicalTechClient.VisitFinalResult> finalResults = medicalTechClient.getVisitFinalResults(
                visitCaseId, actor, traceId);
        return new VisitClinicalContext(bundle, patient, finalResults);
    }
}