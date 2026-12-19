package com.neusoft.cloudclinic.medicalrecord.dto;

import java.util.List;

/**
 * Result of the internal T4-3 save-and-archive call.
 *
 * <p>{@code status} is either {@code ARCHIVED} or {@code SAVED_PENDING_ARCHIVE} (when external
 * blocking facts remain). {@code savedNow} tells the agent whether this call created the formal
 * record, which lets it distinguish a fresh save from a state-driven continuation.</p>
 */
public record AiSaveAndArchiveResponse(
        String status,
        Long visitCaseId,
        Long recordId,
        String recordNo,
        Long archiveId,
        String archiveNo,
        List<ArchiveIssueResponse> blocking,
        List<ArchiveIssueResponse> warnings,
        boolean savedNow,
        Long recordVersion) {

    public static final String STATUS_ARCHIVED = "ARCHIVED";
    public static final String STATUS_SAVED_PENDING_ARCHIVE = "SAVED_PENDING_ARCHIVE";
}
