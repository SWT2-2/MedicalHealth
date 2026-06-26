package com.neusoft.cloudclinic.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.auth.domain.LoginCaptchaChallenge;
import com.neusoft.cloudclinic.auth.dto.CaptchaChallengeResponse;
import com.neusoft.cloudclinic.auth.repository.LoginCaptchaChallengeRepository;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class CaptchaServiceTest {

    @Mock
    private LoginCaptchaChallengeRepository challengeRepository;

    private CaptchaService captchaService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        captchaService = new CaptchaService(challengeRepository);
    }

    @Test
    void createsSvgChallengeWithoutReturningPlainTextCode() {
        when(challengeRepository.save(any(LoginCaptchaChallenge.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CaptchaChallengeResponse response = captchaService.createChallenge();
        String svg = decodeSvg(response.imageDataUri());

        assertThat(response.captchaId()).isNotBlank();
        assertThat(response.imageDataUri()).startsWith("data:image/svg+xml;base64,");
        assertThat(response.expiresInSeconds()).isEqualTo(300);
        assertThat(response.imageDataUri()).doesNotContain("imageText");
        assertThat(svg).startsWith("<svg ");
        assertThat(svg).contains("xmlns=\"http://www.w3.org/2000/svg\"");
        assertThat(svg).contains("width=\"130\"");
        assertThat(svg).doesNotContain("+width=");
        verify(challengeRepository).save(any(LoginCaptchaChallenge.class));
    }

    @Test
    void consumesChallengeBeforeRejectingWrongCode() {
        when(challengeRepository.save(any(LoginCaptchaChallenge.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        CaptchaChallengeResponse response = captchaService.createChallenge();

        ArgumentCaptor<LoginCaptchaChallenge> challengeCaptor =
                ArgumentCaptor.forClass(LoginCaptchaChallenge.class);
        verify(challengeRepository).save(challengeCaptor.capture());
        LoginCaptchaChallenge challenge = challengeCaptor.getValue();
        when(challengeRepository.findByCaptchaId(response.captchaId())).thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> captchaService.verify(response.captchaId(), "WRONG"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("验证码错误或已失效");
        verify(challengeRepository).delete(challenge);
        verify(challengeRepository).flush();
    }

    @Test
    void rejectsExpiredChallenge() {
        LoginCaptchaChallenge challenge = new LoginCaptchaChallenge();
        challenge.setCaptchaId("captcha-id");
        challenge.setCaptchaCodeHash("hash");
        challenge.setExpiresAt(LocalDateTime.now().minusSeconds(1));
        when(challengeRepository.findByCaptchaId("captcha-id")).thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> captchaService.verify("captcha-id", "ABCD"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("验证码错误或已失效");
        verify(challengeRepository).delete(challenge);
        verify(challengeRepository).flush();
    }

    private String decodeSvg(String dataUri) {
        String prefix = "data:image/svg+xml;base64,";
        assertThat(dataUri).startsWith(prefix);
        return new String(Base64.getDecoder().decode(dataUri.substring(prefix.length())), StandardCharsets.UTF_8);
    }
}
