package com.neusoft.cloudclinic.medicaltech.infrastructure.ai;

import java.util.Map;

record AiSceneInvokeRequest(String scenario, String businessType, String businessId, Long patientId,
        Long operatorStaffId, Map<String, Object> input) {
}
