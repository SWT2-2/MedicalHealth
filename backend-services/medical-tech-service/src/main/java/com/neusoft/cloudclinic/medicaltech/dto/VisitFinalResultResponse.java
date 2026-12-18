package com.neusoft.cloudclinic.medicaltech.dto;

import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import java.time.LocalDateTime;

/**
 * Final result row joined with its task metadata. Deliberately has no fabricated
 * {@code abnormalFlag}; interpretation is left to downstream models/frontends.
 */
public record VisitFinalResultResponse(Long taskId, String taskNo, String itemName,
        MedicalTechTaskType taskType, String resultContent, String conclusion, LocalDateTime confirmedAt) {
}
