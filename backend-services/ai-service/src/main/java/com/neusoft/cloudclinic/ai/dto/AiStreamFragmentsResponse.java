package com.neusoft.cloudclinic.ai.dto;

import com.neusoft.cloudclinic.ai.domain.AiStreamStatus;
import java.util.List;

public record AiStreamFragmentsResponse(
        Long streamSessionId,
        String streamSessionNo,
        List<AiStreamChunkResponse> fragments,
        Integer nextSequence,
        Boolean hasMore,
        AiStreamStatus terminalStatus
) {
}
