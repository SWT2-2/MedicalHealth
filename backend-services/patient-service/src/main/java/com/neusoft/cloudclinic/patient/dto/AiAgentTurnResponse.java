package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.patient.domain.PreConsultationStatus;
import java.util.List;

public record AiAgentTurnResponse(Long sessionId, String sessionNo, Long patientId,
        PreConsultationStatus status, String conversationSummary, List<PreConsultationMessageResponse> messages) {
}
