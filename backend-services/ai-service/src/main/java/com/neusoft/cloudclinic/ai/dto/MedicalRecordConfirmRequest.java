package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Phase B request of the T4-3 AI medical record assistant.
 *
 * <p>{@code content} is the optional doctor adjustment of the eight record fields; every field the
 * doctor sends replaces the server-side draft value, fields left {@code null} keep the audited
 * draft. The confirmation token is one-time and bound to the doctor who owns the visit case.</p>
 */
public record MedicalRecordConfirmRequest(
        @NotBlank @Size(max = 64) String pendingActionId,
        @NotBlank @Size(max = 128) String confirmationToken,
        @Valid MedicalRecordContentRequest content,
        @Size(max = 8) List<@NotBlank String> clearFields
) {
    public MedicalRecordConfirmRequest(String pendingActionId, String confirmationToken,
            MedicalRecordContentRequest content) {
        this(pendingActionId, confirmationToken, content, null);
    }
}
