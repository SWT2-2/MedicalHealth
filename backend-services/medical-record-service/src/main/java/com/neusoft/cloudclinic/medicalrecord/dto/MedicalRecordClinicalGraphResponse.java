package com.neusoft.cloudclinic.medicalrecord.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Read-only deterministic clinical knowledge graph response.
 *
 * <p>No field ever contains the full medical record text; evidence snippets are bounded. The
 * response is assembled from the deterministic dictionary only and never from an external LLM.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MedicalRecordClinicalGraphResponse(
        String source,
        Long recordId,
        String recordNo,
        String engine,
        String catalogVersion,
        String generatedAt,
        Summary summary,
        List<String> missingFields,
        List<IcdCandidate> icdCandidates,
        List<Node> nodes,
        List<Edge> edges,
        List<Conflict> conflicts) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Summary(
            int nodeCount,
            int edgeCount,
            int icdCandidateCount,
            Integer conflictCount,
            Integer warningCount,
            String consistencyLevel,
            Integer consistencyScore) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IcdCandidate(
            String code,
            String name,
            String category,
            boolean primary,
            boolean uncertain,
            String confidence,
            int score,
            List<String> matchedTerms,
            List<String> sourceFields,
            List<String> differentialDiagnoses) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Node(
            String id,
            String name,
            String shortLabel,
            String type,
            String sourceField,
            String evidenceSnippet,
            boolean negated,
            boolean uncertain) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Edge(
            String source,
            String target,
            String type,
            String label,
            boolean conflict) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Conflict(
            String code,
            String severity,
            String title,
            String detail,
            List<String> involvedFields) {
    }
}
