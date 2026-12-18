package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * outpatient-service access for the prescription and medical record assistants: the visit case
 * snapshot and the clinical bundle (initial consultation, diagnoses, medical orders).
 */
@Component
public class AiOutpatientClient extends AiDownstreamClient {

    public AiOutpatientClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        super(restClient, serviceTokenProvider, objectMapper, "outpatient-service");
    }

    public VisitCase getVisitCase(Long visitCaseId, String traceId) {
        JsonNode data = data(get("/api/internal/outpatient/visit-cases/" + visitCaseId, "outpatient.visit.read",
                null, traceId));
        return toObject(data, VisitCase.class);
    }

    public ClinicalBundle getVisitClinicalBundle(Long visitCaseId, InternalActorEnvelope actor, String traceId) {
        JsonNode data = data(get("/api/internal/outpatient/visit-cases/" + visitCaseId + "/clinical-bundle",
                "outpatient.clinical.read", actor, traceId));
        return toObject(data, ClinicalBundle.class);
    }

    /** Mirrors {@code VisitCaseResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VisitCase(Long id, String visitNo, Long registrationId, Long patientId, String patientName,
            Long departmentId, String departmentName, Long doctorProfileId, Long doctorStaffId,
            String doctorName, LocalDate appointmentDate, Long chargeBillId, String status, Long version) {
    }

    /** Mirrors {@code ClinicalBundleResponse}; no fabricated fields. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClinicalBundle(Long visitCaseId, Long patientId, String patientName, Long doctorStaffId,
            Long departmentId, String status, InitialConsultation initialConsultation,
            List<Diagnosis> diagnoses, List<MedicalOrder> medicalOrders) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InitialConsultation(String chiefComplaint, String presentIllness, String physicalExam) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Diagnosis(String diagnosisCode, String diagnosisName, boolean primaryDiagnosis) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MedicalOrder(String orderType, String itemName, Integer quantity, String instructions) {
    }
}