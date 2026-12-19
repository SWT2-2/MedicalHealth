package com.neusoft.cloudclinic.medicalrecord.dto;

import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveStatus;
import java.util.List;

/**
 * Pure read-only archive readiness preview used by the T4-3 medical record assistant.
 *
 * <p>The record state and the external blocking facts are reported separately so the agent can
 * explain exactly what is still missing. Calling this endpoint must never create or mutate a
 * {@code case_archive} row.</p>
 */
public record ArchiveReadinessPreviewResponse(
        Long visitCaseId,
        boolean recordConfirmed,
        Long recordId,
        String recordNo,
        String recordStatus,
        CaseArchiveStatus archiveStatus,
        Long archiveId,
        String archiveNo,
        List<ArchiveIssueResponse> externalBlocking,
        List<ArchiveIssueResponse> warnings,
        Long recordVersion) {
}
