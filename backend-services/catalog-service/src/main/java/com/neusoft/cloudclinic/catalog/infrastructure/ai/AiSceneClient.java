package com.neusoft.cloudclinic.catalog.infrastructure.ai;

import java.util.Map;

public interface AiSceneClient {
    AiSceneInvokeResponse invoke(String scenario, String businessType, String businessId, Long operatorStaffId,
            Map<String, Object> input, boolean forceDegraded);
}
