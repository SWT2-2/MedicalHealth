package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.config.LoginLockProperties;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Gentle Redis login brute-force lock keyed by username ({@code auth:login:fail:{username}}).
 *
 * <p>Only wrong passwords increment the counter, a successful login clears it, and every Redis
 * interaction is best-effort: when Redis is disabled, missing or throws, the login flow is never
 * blocked and falls back to the existing database account guard. A counter is retained for
 * {@code lock-minutes} and blocks further password attempts once it reaches
 * {@code max-attempts}.</p>
 */
@Service
public class LoginLockService {

    public static final String KEY_PREFIX = "auth:login:fail:";

    private static final Logger log = LoggerFactory.getLogger(LoginLockService.class);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final LoginLockProperties properties;

    public LoginLockService() {
        this(null, new LoginLockProperties());
    }

    @Autowired
    public LoginLockService(ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            LoginLockProperties properties) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.properties = properties == null ? new LoginLockProperties() : properties;
    }

    public static LoginLockService noop() {
        return new LoginLockService(null, new LoginLockProperties());
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    public int maxAttempts() {
        return Math.max(1, properties.getMaxAttempts());
    }

    public int lockMinutes() {
        return Math.max(1, properties.getLockMinutes());
    }

    public String keyPattern() {
        return KEY_PREFIX + "{username}";
    }

    public String keyFor(String username) {
        return KEY_PREFIX + (username == null ? "" : username.trim());
    }

    /** Returns true when the username currently has at least {@code max-attempts} failures. */
    public boolean isLocked(String username) {
        if (!isEnabled() || username == null || username.isBlank()) {
            return false;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return false;
        }
        try {
            String value = template.opsForValue().get(keyFor(username));
            if (value == null || value.isBlank()) {
                return false;
            }
            return Long.parseLong(value.trim()) >= maxAttempts();
        } catch (NumberFormatException ex) {
            log.warn("Ignoring malformed login failure counter for username [{}]", username);
            return false;
        } catch (RuntimeException ex) {
            log.warn("Redis login lock check unavailable for username [{}]; allowing login", username, ex);
            return false;
        }
    }

    /** Records one wrong-password attempt. Redis failures are logged and ignored. */
    public void recordFailure(String username) {
        if (!isEnabled() || username == null || username.isBlank()) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        String key = keyFor(username);
        try {
            Long attempts = template.opsForValue().increment(key);
            if (attempts == null) {
                return;
            }
            if (attempts == 1L || attempts >= maxAttempts()) {
                template.expire(key, Duration.ofMinutes(lockMinutes()));
            }
        } catch (RuntimeException ex) {
            log.warn("Redis login lock failure counter unavailable for username [{}]; failing open",
                    username, ex);
        }
    }

    /** Clears the consecutive-failure counter after a successful login. */
    public void reset(String username) {
        if (!isEnabled() || username == null || username.isBlank()) {
            return;
        }
        StringRedisTemplate template = template();
        if (template == null) {
            return;
        }
        try {
            template.delete(keyFor(username));
        } catch (RuntimeException ex) {
            log.warn("Redis login lock reset unavailable for username [{}]; ignoring", username, ex);
        }
    }

    private StringRedisTemplate template() {
        if (redisTemplateProvider == null) {
            return null;
        }
        try {
            return redisTemplateProvider.getIfAvailable();
        } catch (RuntimeException ex) {
            log.warn("Failed to resolve StringRedisTemplate; login lock degrades to allow", ex);
            return null;
        }
    }
}
