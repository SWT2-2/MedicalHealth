package com.neusoft.cloudclinic.common.cache;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Set;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AccountAuthCacheSnapshot(
        Long accountId,
        String accountStatus,
        String tenant,
        Set<String> roles,
        long tokenVersion,
        long permissionsVersion) {
}
