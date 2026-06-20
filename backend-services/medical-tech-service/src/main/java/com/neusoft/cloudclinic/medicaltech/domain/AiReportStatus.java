package com.neusoft.cloudclinic.medicaltech.domain;

public enum AiReportStatus {
    GENERATING,
    READY_FOR_REVIEW,
    PARSE_FAILED_REVIEWABLE,
    ADOPTED,
    MODIFIED_ADOPTED,
    DEGRADED_READY_FOR_REVIEW,
    SUPERSEDED,
    // Legacy values are retained so existing demo data remains readable.
    PENDING_REVIEW,
    APPROVED,
    REJECTED
}
