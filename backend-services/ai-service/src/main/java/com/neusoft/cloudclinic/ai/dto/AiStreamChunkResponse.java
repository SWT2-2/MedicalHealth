package com.neusoft.cloudclinic.ai.dto;

public record AiStreamChunkResponse(
        Integer sequenceNo,
        String eventType,
        String content,
        boolean finalChunk,
        String checksum
) {
}
