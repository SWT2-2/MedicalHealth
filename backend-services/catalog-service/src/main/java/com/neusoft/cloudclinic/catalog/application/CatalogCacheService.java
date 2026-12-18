package com.neusoft.cloudclinic.catalog.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.dto.DepartmentResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.common.cache.RedisCacheKeys;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Redis backed cache-aside facade for the high read / low write catalog resources: the department
 * list, medicine details and medical item details.
 *
 * <p>Every Redis interaction is best-effort. Read, write, serialization and deserialization
 * failures are logged at WARN level and degrade into a cache miss (or a silent no-op for
 * invalidations) so that catalog traffic always falls back to MySQL instead of failing because the
 * cache is unavailable.</p>
 */
@Service
public class CatalogCacheService {

    private static final Logger log = LoggerFactory.getLogger(CatalogCacheService.class);

    /** Sentinel stored for a missing entity so repeated lookups do not hit the database. */
    static final String NULL_PLACEHOLDER = "__NULL__";

    private static final String DEPARTMENT_ALL_KEY = "ALL";
    private static final long DEPARTMENTS_BASE_TTL_SECONDS = 1800L;
    private static final int DEPARTMENTS_JITTER_SECONDS = 181;
    private static final long DETAIL_BASE_TTL_SECONDS = 900L;
    private static final int DETAIL_JITTER_SECONDS = 91;
    private static final long NULL_PLACEHOLDER_TTL_SECONDS = 60L;

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final RedisCacheProperties redisCacheProperties;

    public CatalogCacheService(ObjectProvider<StringRedisTemplate> redisTemplateProvider,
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
    public static CatalogCacheService noop() {
        return new CatalogCacheService(null, null, new RedisCacheProperties());
    }

    public List<DepartmentResponse> getDepartments(CatalogStatus status) {
        StringRedisTemplate template = template();
        if (template == null) {
            return null;
        }
        String key = RedisCacheKeys.catalogDepartments(departmentStatusKey(status));
        try {
            String payload = template.opsForValue().get(key);
            if (payload == null || payload.isBlank()) {
                return null;
            }
            return objectMapper.readValue(payload, new TypeReference<List<DepartmentResponse>>() {
            });
        } catch (JsonProcessingException ex) {
            log.warn("Failed to deserialize cached department list [{}]", key, ex);
            return null;
        } catch (RuntimeException ex) {
            log.warn("Failed to read cached department list [{}]", key, ex);
            return null;
        }
    }

    public void putDepartments(CatalogStatus status, List<DepartmentResponse> departments) {
        if (departments == null) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        String key = RedisCacheKeys.catalogDepartments(departmentStatusKey(status));
        try {
            String payload = objectMapper.writeValueAsString(departments);
            template.opsForValue().set(key, payload, departmentsTtl());
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize the department list [{}]; skipping cache write", key, ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to cache the department list [{}]", key, ex);
        }
    }

    public void evictAllDepartments() {
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        List<String> keys = List.of(
                RedisCacheKeys.catalogDepartments(DEPARTMENT_ALL_KEY),
                RedisCacheKeys.catalogDepartments(CatalogStatus.ENABLED.name()),
                RedisCacheKeys.catalogDepartments(CatalogStatus.DISABLED.name()));
        try {
            template.delete(keys);
        } catch (RuntimeException ex) {
            log.warn("Failed to evict the department list keys {}", keys, ex);
        }
    }

    public MedicineResponse getOrLoadNullableMedicine(Long medicineId, Supplier<MedicineResponse> loader) {
        if (medicineId == null) {
            return loader == null ? null : loader.get();
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return loader == null ? null : loader.get();
        }
        String key = RedisCacheKeys.catalogMedicine(medicineId);
        return getOrLoadNullable(template, key, MedicineResponse.class, "medicine [" + medicineId + "]", loader);
    }

    public void evictMedicine(Long medicineId) {
        if (medicineId == null) {
            return;
        }
        evict(RedisCacheKeys.catalogMedicine(medicineId));
    }

    public MedicalItemResponse getOrLoadNullableMedicalItem(Long itemId, Supplier<MedicalItemResponse> loader) {
        if (itemId == null) {
            return loader == null ? null : loader.get();
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return loader == null ? null : loader.get();
        }
        String key = RedisCacheKeys.catalogMedicalItem(itemId);
        return getOrLoadNullable(template, key, MedicalItemResponse.class, "medical item [" + itemId + "]", loader);
    }

    public void evictMedicalItem(Long itemId) {
        if (itemId == null) {
            return;
        }
        evict(RedisCacheKeys.catalogMedicalItem(itemId));
    }

    private <T> T getOrLoadNullable(StringRedisTemplate template, String key, Class<T> type, String label,
            Supplier<T> loader) {
        try {
            String payload = template.opsForValue().get(key);
            if (NULL_PLACEHOLDER.equals(payload)) {
                return null;
            }
            if (payload != null && !payload.isBlank()) {
                return objectMapper.readValue(payload, type);
            }
        } catch (JsonProcessingException ex) {
            log.warn("Failed to deserialize cached {}; falling back to the database", label, ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to read cached {}; falling back to the database", label, ex);
        }
        T loaded = loader == null ? null : loader.get();
        if (loaded == null) {
            writeNullPlaceholder(template, key, label);
        } else {
            writeDetail(template, key, loaded, label);
        }
        return loaded;
    }

    private void writeNullPlaceholder(StringRedisTemplate template, String key, String label) {
        try {
            template.opsForValue().set(key, NULL_PLACEHOLDER, Duration.ofSeconds(NULL_PLACEHOLDER_TTL_SECONDS));
        } catch (RuntimeException ex) {
            log.warn("Failed to cache the null placeholder for {}", label, ex);
        }
    }

    private void writeDetail(StringRedisTemplate template, String key, Object value, String label) {
        try {
            template.opsForValue().set(key, objectMapper.writeValueAsString(value), detailTtl());
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize {}; skipping cache write", label, ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to cache {}", label, ex);
        }
    }

    private void evict(String key) {
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        try {
            template.delete(key);
        } catch (RuntimeException ex) {
            log.warn("Failed to evict the cache key [{}]", key, ex);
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
            log.warn("Failed to resolve StringRedisTemplate; the catalog cache is disabled for this call", ex);
            return null;
        }
    }

    private String departmentStatusKey(CatalogStatus status) {
        return status == null ? DEPARTMENT_ALL_KEY : status.name();
    }

    private Duration departmentsTtl() {
        long jitter = ThreadLocalRandom.current().nextInt(DEPARTMENTS_JITTER_SECONDS);
        return Duration.ofSeconds(DEPARTMENTS_BASE_TTL_SECONDS + jitter);
    }

    private Duration detailTtl() {
        long jitter = ThreadLocalRandom.current().nextInt(DETAIL_JITTER_SECONDS);
        return Duration.ofSeconds(DETAIL_BASE_TTL_SECONDS + jitter);
    }
}
