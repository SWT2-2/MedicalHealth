package com.neusoft.cloudclinic.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Gentle Redis-backed login brute-force lock configuration.
 */
@ConfigurationProperties(prefix = "app.security.login-lock")
public class LoginLockProperties {

    private boolean enabled = true;
    private int maxAttempts = 10;
    private int lockMinutes = 5;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public int getLockMinutes() {
        return lockMinutes;
    }

    public void setLockMinutes(int lockMinutes) {
        this.lockMinutes = lockMinutes;
    }
}
