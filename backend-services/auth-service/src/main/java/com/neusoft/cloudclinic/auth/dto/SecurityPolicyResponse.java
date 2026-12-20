package com.neusoft.cloudclinic.auth.dto;

import java.util.List;

/**
 * Read-only manifest of the security capabilities currently offered by auth-service.
 */
public record SecurityPolicyResponse(
        String generatedAt,
        List<String> capabilities,
        LoginLockPolicy loginLock,
        List<String> maskingRules,
        String integrityDigestAlgorithm,
        String payloadCipherAlgorithm
) {

    public record LoginLockPolicy(
            boolean enabled,
            int maxAttempts,
            int lockMinutes,
            String keyPattern
    ) {
    }
}
