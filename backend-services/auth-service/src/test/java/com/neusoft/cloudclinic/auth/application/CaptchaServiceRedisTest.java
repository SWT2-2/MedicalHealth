package com.neusoft.cloudclinic.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.auth.domain.LoginCaptchaChallenge;
import com.neusoft.cloudclinic.auth.dto.CaptchaChallengeResponse;
import com.neusoft.cloudclinic.auth.repository.LoginCaptchaChallengeRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class CaptchaServiceRedisTest {

    @Mock
    private LoginCaptchaChallengeRepository challengeRepository;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private PlatformTransactionManager transactionManager;

    private RedisCacheProperties redisCacheProperties;
    private CaptchaService captchaService;

    @BeforeEach
    void setUp() {
        redisCacheProperties = new RedisCacheProperties();
        redisCacheProperties.setEnabled(true);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(transactionManager.getTransaction(any()))
                .thenReturn(new SimpleTransactionStatus());
        captchaService = new CaptchaService(challengeRepository, providerOf(redisTemplate),
                redisCacheProperties, providerOf(transactionManager));
    }

    @Test
    void createChallengeStoresHashInRedisWithoutOpeningDatabaseTransaction() {
        CaptchaChallengeResponse response = captchaService.createChallenge();

        assertThat(response.captchaId()).isNotBlank();
        assertThat(response.expiresInSeconds()).isEqualTo(300);
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(keyCaptor.capture(), hashCaptor.capture(), ttlCaptor.capture());
        assertThat(keyCaptor.getValue())
                .isEqualTo("cloudclinic:auth:captcha:" + response.captchaId());
        assertThat(hashCaptor.getValue()).isNotBlank();
        assertThat(ttlCaptor.getValue()).isEqualTo(Duration.ofSeconds(300));
        verifyNoInteractions(challengeRepository);
        verify(transactionManager, never()).getTransaction(any());
        verify(transactionManager, never()).commit(any());
        System.out.println("[Task11] captchaId=" + response.captchaId()
                + ", redisKey=" + keyCaptor.getValue()
                + ", ttl=" + ttlCaptor.getValue().toSeconds() + "s");
    }

    @Test
    void createChallengeFallsBackToDatabaseWhenRedisSetFails() {
        doThrow(new RuntimeException("redis down"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
        when(challengeRepository.save(any(LoginCaptchaChallenge.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CaptchaChallengeResponse response = captchaService.createChallenge();

        assertThat(response.captchaId()).isNotBlank();
        verify(challengeRepository).deleteExpiredOrConsumed(any(LocalDateTime.class));
        ArgumentCaptor<LoginCaptchaChallenge> challengeCaptor =
                ArgumentCaptor.forClass(LoginCaptchaChallenge.class);
        verify(challengeRepository).save(challengeCaptor.capture());
        assertThat(challengeCaptor.getValue().getCaptchaId()).isEqualTo(response.captchaId());
        assertThat(challengeCaptor.getValue().getCaptchaCodeHash()).isNotBlank();
        verify(transactionManager).getTransaction(any());
        verify(transactionManager).commit(any(TransactionStatus.class));
    }

    @Test
    void verifyConsumesRedisHashWithGetAndDeleteAndSkipsDatabase() {
        String captchaId = "captcha-123";
        when(valueOperations.getAndDelete("cloudclinic:auth:captcha:" + captchaId))
                .thenReturn(hash(captchaId, "AB12"));

        captchaService.verify("  " + captchaId + "  ", " ab12 ");

        verify(valueOperations).getAndDelete("cloudclinic:auth:captcha:" + captchaId);
        verifyNoInteractions(challengeRepository);
    }

    @Test
    void verifyRedisMissThrowsWithoutFallingBackToDatabase() {
        when(valueOperations.getAndDelete("cloudclinic:auth:captcha:missing-captcha")).thenReturn(null);

        assertThatThrownBy(() -> captchaService.verify("missing-captcha", "AB12"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("验证码错误或已失效")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CAPTCHA_INVALID);

        verify(valueOperations).getAndDelete("cloudclinic:auth:captcha:missing-captcha");
        verifyNoInteractions(challengeRepository);
    }

    @Test
    void verifyRedisWrongCodeThrowsAfterConsumingChallenge() {
        String captchaId = "captcha-456";
        when(valueOperations.getAndDelete("cloudclinic:auth:captcha:" + captchaId))
                .thenReturn(hash(captchaId, "ZZZZ"));

        assertThatThrownBy(() -> captchaService.verify(captchaId, "AB12"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CAPTCHA_INVALID);

        verify(valueOperations).getAndDelete("cloudclinic:auth:captcha:" + captchaId);
        verifyNoInteractions(challengeRepository);
    }

    @Test
    void verifyRedisFailureFallsBackToDatabaseInsideRequiresNewTransaction() {
        String captchaId = "db-captcha";
        LoginCaptchaChallenge challenge = validChallenge(captchaId, "ABCD");
        when(valueOperations.getAndDelete("cloudclinic:auth:captcha:" + captchaId))
                .thenThrow(new RuntimeException("redis down"));
        when(challengeRepository.findByCaptchaId(captchaId)).thenReturn(Optional.of(challenge));

        captchaService.verify(captchaId, "abcd");

        InOrder inOrder = inOrder(challengeRepository);
        inOrder.verify(challengeRepository).findByCaptchaId(captchaId);
        inOrder.verify(challengeRepository).delete(challenge);
        inOrder.verify(challengeRepository).flush();
        ArgumentCaptor<TransactionDefinition> definitionCaptor =
                ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(definitionCaptor.capture());
        assertThat(definitionCaptor.getValue().getPropagationBehavior())
                .isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        verify(transactionManager).commit(any(TransactionStatus.class));
        verify(transactionManager, never()).rollback(any());
    }

    @Test
    void verifyInvalidDatabaseChallengeCommitsConsumptionBeforeThrowing() {
        String captchaId = "db-expired-captcha";
        LoginCaptchaChallenge challenge = validChallenge(captchaId, "ABCD");
        challenge.setExpiresAt(LocalDateTime.now().minusSeconds(1));
        when(valueOperations.getAndDelete("cloudclinic:auth:captcha:" + captchaId))
                .thenThrow(new RuntimeException("redis down"));
        when(challengeRepository.findByCaptchaId(captchaId)).thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> captchaService.verify(captchaId, "ABCD"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CAPTCHA_INVALID);

        verify(challengeRepository).delete(challenge);
        verify(challengeRepository).flush();
        verify(transactionManager).commit(any(TransactionStatus.class));
        verify(transactionManager, never()).rollback(any());
    }

    @Test
    void verifyDisabledRedisUsesDatabaseWithoutRedisInteractions() {
        redisCacheProperties.setEnabled(false);
        String captchaId = "legacy-captcha";
        LoginCaptchaChallenge challenge = validChallenge(captchaId, "ABCD");
        when(challengeRepository.findByCaptchaId(captchaId)).thenReturn(Optional.of(challenge));

        captchaService.verify(captchaId, "ABCD");

        verifyNoInteractions(redisTemplate, valueOperations);
        verify(challengeRepository).delete(challenge);
        verify(challengeRepository).flush();
        verify(transactionManager).commit(any(TransactionStatus.class));
    }

    private LoginCaptchaChallenge validChallenge(String captchaId, String code) {
        LoginCaptchaChallenge challenge = new LoginCaptchaChallenge();
        challenge.setCaptchaId(captchaId);
        challenge.setCaptchaCodeHash(hash(captchaId, code));
        challenge.setExpiresAt(LocalDateTime.now().plusSeconds(300));
        return challenge;
    }

    private String hash(String captchaId, String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((captchaId + ":" + code).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hashed);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                return value;
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getIfUnique() {
                return value;
            }
        };
    }
}
