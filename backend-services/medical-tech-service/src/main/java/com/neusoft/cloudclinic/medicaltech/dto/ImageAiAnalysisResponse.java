package com.neusoft.cloudclinic.medicaltech.dto;

import com.neusoft.cloudclinic.medicaltech.domain.AiReportStatus;
import java.time.LocalDateTime;

public record ImageAiAnalysisResponse(
        Long id,
        Long taskId,
        String imageId,
        String findingText,
        String riskLevel,
        String confidence,
        String overlayJson,
        String overlaySchemaVersion,
        String overlayCoordinateSystem,
        String source,
        AiReportStatus reviewStatus,
        Long aiRecordId,
        String aiRecordNo,
        String structuredResultJson,
        String reviewComment,
        Long reviewedByStaffId,
        LocalDateTime reviewedAt,
        Long version) {
}
