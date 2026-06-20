package com.neusoft.cloudclinic.medicalrecord.infrastructure.ai;

import java.util.List;
import java.util.Map;

public interface AiSceneClient {
    AiSceneInvokeResponse invoke(String scenario, String businessType, String businessId, Long patientId,
            Long operatorStaffId, Map<String, Object> input, boolean forceDegraded);

    record AiSceneInvokeResponse(Long aiRecordId, String aiRecordNo, String scenario, String status, String mode,
            String promptVersion, boolean ragHit, Map<String, Object> result, List<String> warnings,
            Map<String, Object> metadata) {
    }
}
