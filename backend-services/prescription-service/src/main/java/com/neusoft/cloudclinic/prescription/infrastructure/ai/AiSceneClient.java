package com.neusoft.cloudclinic.prescription.infrastructure.ai;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import java.util.List;
import java.util.Map;

public interface AiSceneClient {
    /**
     * Backwards-compatible overload for callers that do not have a trusted internal actor. It
     * delegates without inventing one.
     */
    default AiSceneInvokeResponse invoke(String scenario, String businessType, String businessId, Long patientId,
            Long operatorStaffId, Map<String, Object> input) {
        return invoke(scenario, businessType, businessId, patientId, operatorStaffId, input, null, null);
    }

    /**
     * Invokes one AI scene with the trusted actor envelope and trace id propagated as
     * {@code X-Actor-*} / {@code X-Trace-Id} headers, so the ai-service can read the real patient
     * allergy history and the TCM pharmacopoeia evidence with the correct identity.
     */
    AiSceneInvokeResponse invoke(String scenario, String businessType, String businessId, Long patientId,
            Long operatorStaffId, Map<String, Object> input, InternalActorEnvelope actor, String traceId);

    record AiSceneInvokeResponse(Long aiRecordId, String aiRecordNo, String scenario, String status, String mode,
            String promptVersion, boolean ragHit, Map<String, Object> result, List<String> warnings,
            Map<String, Object> metadata) {
    }
}
