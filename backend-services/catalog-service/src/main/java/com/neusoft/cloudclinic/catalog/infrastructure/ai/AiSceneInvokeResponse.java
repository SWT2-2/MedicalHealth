package com.neusoft.cloudclinic.catalog.infrastructure.ai;

import java.util.List;
import java.util.Map;

public record AiSceneInvokeResponse(Long aiRecordId, String aiRecordNo, String scenario, String status,
        String mode, String promptVersion, boolean ragHit, Map<String, Object> result, List<String> warnings,
        Map<String, Object> metadata) {
}
