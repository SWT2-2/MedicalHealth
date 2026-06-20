package com.neusoft.cloudclinic.ai.dto;

import com.neusoft.cloudclinic.ai.domain.AiStreamStatus;
import java.util.Map;
import java.util.List;

public record AiStreamSessionResponse(
        Long aiRecordId,
        String aiRecordNo,
        Long streamSessionId,
        String streamSessionNo,
        AiStreamStatus status,
        String sseUrl,
        String streamAccessToken,
        String streamStatusUrl,
        String finalResultUrl,
        String finalResult,
        Integer nextSequence,
        String failureReason,
        Map<String, Object> streamAuthClaims,
        List<AiStreamChunkResponse> chunks
) {
}
