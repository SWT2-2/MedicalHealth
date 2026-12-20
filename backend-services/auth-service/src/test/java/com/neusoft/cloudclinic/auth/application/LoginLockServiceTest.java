package com.neusoft.cloudclinic.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.auth.config.LoginLockProperties;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class LoginLockServiceTest {

    private static final String KEY = "auth:login:fail:doctor_demo";

    @Mock
    private ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private LoginLockProperties properties;
    private LoginLockService service;

    @BeforeEach
    void setUp() {
        properties = new LoginLockProperties();
        lenient().when(redisTemplateProvider.getIfAvailable()).thenReturn(redisTemplate);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        service = new LoginLockService(redisTemplateProvider, properties);
    }

    @Test
    void incrementsFailureCounterAndLocksAtThreshold() {
        when(valueOperations.increment(KEY)).thenReturn(1L);
        service.recordFailure("doctor_demo");
        verify(redisTemplate).expire(KEY, Duration.ofMinutes(5));

        when(valueOperations.increment(KEY)).thenReturn(10L);
        service.recordFailure("doctor_demo");
        verify(redisTemplate, org.mockito.Mockito.times(2)).expire(eq(KEY), any(Duration.class));

        when(valueOperations.get(KEY)).thenReturn("10");
        assertThat(service.isLocked("doctor_demo")).isTrue();
        when(valueOperations.get(KEY)).thenReturn("9");
        assertThat(service.isLocked("doctor_demo")).isFalse();
        assertThat(service.keyFor("doctor_demo")).isEqualTo(KEY);
        assertThat(service.keyPattern()).isEqualTo("auth:login:fail:{username}");
    }

    @Test
    void successfulLoginClearsCounter() {
        service.reset("doctor_demo");

        verify(redisTemplate).delete(KEY);
        verify(valueOperations, never()).increment(anyString());
    }

    @Test
    void redisUnavailableDegradesToAllow() {
        when(valueOperations.get(KEY)).thenThrow(new IllegalStateException("redis down"));
        when(valueOperations.increment(KEY)).thenThrow(new IllegalStateException("redis down"));
        when(redisTemplate.delete(KEY)).thenThrow(new IllegalStateException("redis down"));

        assertThat(service.isLocked("doctor_demo")).isFalse();
        service.recordFailure("doctor_demo");
        service.reset("doctor_demo");
    }

    @Test
    void disabledLockNeverTouchesRedisAndBlankUsernameIsIgnored() {
        properties.setEnabled(false);

        assertThat(service.isLocked("doctor_demo")).isFalse();
        service.recordFailure("doctor_demo");
        service.reset("doctor_demo");
        verifyNoInteractions(redisTemplate, valueOperations);

        properties.setEnabled(true);
        service = new LoginLockService(redisTemplateProvider, properties);
        service.recordFailure(" ");
        verifyNoInteractions(valueOperations);
    }
}
