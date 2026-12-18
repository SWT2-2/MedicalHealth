package com.neusoft.cloudclinic.common.security;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.springframework.http.HttpHeaders;

/**
 * Header names and conversion helpers for {@link InternalActorEnvelope}.
 */
public final class InternalActorHeaders {

    public static final String X_ACTOR_ACCOUNT_ID = "X-Actor-Account-Id";
    public static final String X_ACTOR_ROLE = "X-Actor-Role";
    public static final String X_ACTOR_STAFF_ID = "X-Actor-Staff-Id";
    public static final String X_ACTOR_PATIENT_ID = "X-Actor-Patient-Id";
    public static final String X_ACTOR_TARGET_PATIENT_ID = "X-Actor-Target-Patient-Id";
    public static final String X_ACTOR_TARGET_DOCTOR_STAFF_ID = "X-Actor-Target-Doctor-Staff-Id";
    public static final String X_ACTOR_TENANT_ID = "X-Actor-Tenant-Id";

    private InternalActorHeaders() {
    }

    public static HttpHeaders toHeaders(InternalActorEnvelope envelope) {
        HttpHeaders headers = new HttpHeaders();
        toHeaderMap(envelope).forEach(headers::set);
        return headers;
    }

    public static Map<String, String> toHeaderMap(InternalActorEnvelope envelope) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (envelope == null) {
            return headers;
        }
        putIfPresent(headers, X_ACTOR_ACCOUNT_ID, envelope.accountId());
        putIfPresent(headers, X_ACTOR_ROLE, envelope.role());
        putIfPresent(headers, X_ACTOR_STAFF_ID, envelope.staffId());
        putIfPresent(headers, X_ACTOR_PATIENT_ID, envelope.patientId());
        putIfPresent(headers, X_ACTOR_TARGET_PATIENT_ID, envelope.targetPatientId());
        putIfPresent(headers, X_ACTOR_TARGET_DOCTOR_STAFF_ID, envelope.targetDoctorStaffId());
        putIfPresent(headers, X_ACTOR_TENANT_ID, envelope.tenantId());
        return headers;
    }

    /**
     * Parses actor headers. Returns {@code null} when no {@code X-Actor-*} header is present,
     * which lets backwards-compatible optional-envelope endpoints keep serving legacy callers.
     */
    public static InternalActorEnvelope fromHeaders(HttpHeaders headers) {
        if (headers == null) {
            return null;
        }
        return fromHeaderLookup(headers::getFirst);
    }

    public static InternalActorEnvelope parse(HttpHeaders headers) {
        return fromHeaders(headers);
    }

    public static InternalActorEnvelope fromHeaderMap(Map<String, String> headers) {
        if (headers == null) {
            return null;
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        headers.forEach((key, value) -> {
            if (key != null) {
                normalized.put(key.trim().toLowerCase(Locale.ROOT), value);
            }
        });
        return fromHeaderLookup(name -> normalized.get(name.toLowerCase(Locale.ROOT)));
    }

    public static InternalActorEnvelope fromHeaderLookup(Function<String, String> lookup) {
        if (lookup == null) {
            return null;
        }
        String accountId = trimToNull(lookup.apply(X_ACTOR_ACCOUNT_ID));
        String role = trimToNull(lookup.apply(X_ACTOR_ROLE));
        String staffId = trimToNull(lookup.apply(X_ACTOR_STAFF_ID));
        String patientId = trimToNull(lookup.apply(X_ACTOR_PATIENT_ID));
        String targetPatientId = trimToNull(lookup.apply(X_ACTOR_TARGET_PATIENT_ID));
        String targetDoctorStaffId = trimToNull(lookup.apply(X_ACTOR_TARGET_DOCTOR_STAFF_ID));
        String tenantId = trimToNull(lookup.apply(X_ACTOR_TENANT_ID));
        if (accountId == null && role == null && staffId == null && patientId == null
                && targetPatientId == null && targetDoctorStaffId == null && tenantId == null) {
            return null;
        }
        return new InternalActorEnvelope(
                parseLong(accountId, X_ACTOR_ACCOUNT_ID),
                role == null ? null : role.toUpperCase(Locale.ROOT),
                parseLong(staffId, X_ACTOR_STAFF_ID),
                parseLong(patientId, X_ACTOR_PATIENT_ID),
                parseLong(targetPatientId, X_ACTOR_TARGET_PATIENT_ID),
                parseLong(targetDoctorStaffId, X_ACTOR_TARGET_DOCTOR_STAFF_ID),
                tenantId);
    }

    public static InternalActorEnvelope requireActor(HttpHeaders headers) {
        InternalActorEnvelope envelope = fromHeaders(headers);
        if (envelope == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少内部操作人身份信封（X-Actor-*）");
        }
        return envelope;
    }

    public static boolean hasActorHeaders(HttpHeaders headers) {
        return fromHeaders(headers) != null;
    }

    private static void putIfPresent(Map<String, String> headers, String name, Object value) {
        if (value == null) {
            return;
        }
        String text = value.toString().trim();
        if (!text.isEmpty()) {
            headers.put(name, text);
        }
    }

    private static Long parseLong(String value, String headerName) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    headerName + " 必须为数字");
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
