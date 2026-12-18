package com.neusoft.cloudclinic.auth.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.cache.AccountAuthCacheSnapshot;
import com.neusoft.cloudclinic.common.cache.RedisCacheKeys;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Redis backed cache for authentication snapshots and role permissions.
 *
 * <p>Every Redis interaction is best-effort: failures are logged at WARN level and surfaced as a
 * cache miss or a no-op so that authentication traffic always falls back to MySQL instead of
 * failing because the cache is unavailable.</p>
 */
@Service
public class AuthCacheService {

    private static final Logger log = LoggerFactory.getLogger(AuthCacheService.class);
    private static final long ACCOUNT_SNAPSHOT_BASE_TTL_SECONDS = 300L;
    private static final int ACCOUNT_SNAPSHOT_JITTER_SECONDS = 31;
    private static final long ROLE_PERMISSIONS_BASE_TTL_SECONDS = 900L;
    private static final int ROLE_PERMISSIONS_JITTER_SECONDS = 91;
    private static final int EVICT_BATCH_SIZE = 500;

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final RedisCacheProperties redisCacheProperties;

    public AuthCacheService(ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            RedisCacheProperties redisCacheProperties) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
        this.redisCacheProperties = redisCacheProperties;
    }

    /**
     * Returns a cache facade that never touches Redis. Used by compatibility constructors and by
     * unit tests that do not exercise caching.
     */
    public static AuthCacheService noop() {
        return new AuthCacheService(null, null, new RedisCacheProperties());
    }

    public AccountAuthCacheSnapshot getAccountSnapshot(Long accountId) {
        if (accountId == null) {
            return null;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return null;
        }
        String key = RedisCacheKeys.authAccountVersion(accountId);
        try {
            String payload = template.opsForValue().get(key);
            if (payload == null || payload.isBlank()) {
                return null;
            }
            return objectMapper.readValue(payload, AccountAuthCacheSnapshot.class);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to deserialize cached account snapshot for account [{}]", accountId, ex);
            return null;
        } catch (RuntimeException ex) {
            log.warn("Failed to read cached account snapshot for account [{}]", accountId, ex);
            return null;
        }
    }

    public void putAccountSnapshot(AccountAuthCacheSnapshot snapshot) {
        if (snapshot == null || snapshot.accountId() == null) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        String key = RedisCacheKeys.authAccountVersion(snapshot.accountId());
        try {
            String payload = objectMapper.writeValueAsString(snapshot);
            template.opsForValue().set(key, payload, accountSnapshotTtl());
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize account snapshot for account [{}]", snapshot.accountId(), ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to cache account snapshot for account [{}]", snapshot.accountId(), ex);
        }
    }

    public void evictAccount(Long accountId) {
        if (accountId == null) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        try {
            template.delete(RedisCacheKeys.authAccountVersion(accountId));
        } catch (RuntimeException ex) {
            log.warn("Failed to evict cached account snapshot for account [{}]", accountId, ex);
        }
    }

    public void evictAccounts(Collection<Long> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        List<String> keys = accountIds.stream()
                .filter(Objects::nonNull)
                .map(RedisCacheKeys::authAccountVersion)
                .toList();
        for (int start = 0; start < keys.size(); start += EVICT_BATCH_SIZE) {
            int end = Math.min(start + EVICT_BATCH_SIZE, keys.size());
            List<String> batch = new ArrayList<>(keys.subList(start, end));
            try {
                template.delete(batch);
            } catch (RuntimeException ex) {
                log.warn("Failed to evict a batch of {} cached account snapshots", batch.size(), ex);
            }
        }
    }

    public List<String> getRolePermissions(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return null;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return null;
        }
        String key = RedisCacheKeys.authRolePermissions(roleCode);
        try {
            String payload = template.opsForValue().get(key);
            if (payload == null || payload.isBlank()) {
                return null;
            }
            return objectMapper.readValue(payload, new TypeReference<List<String>>() {
            });
        } catch (JsonProcessingException ex) {
            log.warn("Failed to deserialize cached permissions for role [{}]", roleCode, ex);
            return null;
        } catch (RuntimeException ex) {
            log.warn("Failed to read cached permissions for role [{}]", roleCode, ex);
            return null;
        }
    }

    public void putRolePermissions(String roleCode, List<String> permissionCodes) {
        if (roleCode == null || roleCode.isBlank() || permissionCodes == null) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        String key = RedisCacheKeys.authRolePermissions(roleCode);
        try {
            String payload = objectMapper.writeValueAsString(permissionCodes);
            template.opsForValue().set(key, payload, rolePermissionsTtl());
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize permissions for role [{}]", roleCode, ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to cache permissions for role [{}]", roleCode, ex);
        }
    }

    public void evictRolePermissions(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        try {
            template.delete(RedisCacheKeys.authRolePermissions(roleCode));
        } catch (RuntimeException ex) {
            log.warn("Failed to evict cached permissions for role [{}]", roleCode, ex);
        }
    }

    private StringRedisTemplate template() {
        if (redisCacheProperties == null || !redisCacheProperties.isEnabled()) {
            return null;
        }
        if (redisTemplateProvider == null) {
            return null;
        }
        try {
            return redisTemplateProvider.getIfAvailable();
        } catch (RuntimeException ex) {
            log.warn("Failed to resolve StringRedisTemplate; auth cache is disabled for this call", ex);
            return null;
        }
    }

    private Duration accountSnapshotTtl() {
        long jitter = ThreadLocalRandom.current().nextInt(ACCOUNT_SNAPSHOT_JITTER_SECONDS);
        return Duration.ofSeconds(ACCOUNT_SNAPSHOT_BASE_TTL_SECONDS + jitter);
    }

    private Duration rolePermissionsTtl() {
        long jitter = ThreadLocalRandom.current().nextInt(ROLE_PERMISSIONS_JITTER_SECONDS);
        return Duration.ofSeconds(ROLE_PERMISSIONS_BASE_TTL_SECONDS + jitter);
    }
}
