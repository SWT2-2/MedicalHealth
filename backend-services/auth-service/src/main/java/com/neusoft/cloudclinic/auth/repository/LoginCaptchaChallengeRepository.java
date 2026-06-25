package com.neusoft.cloudclinic.auth.repository;

import com.neusoft.cloudclinic.auth.domain.LoginCaptchaChallenge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface LoginCaptchaChallengeRepository extends JpaRepository<LoginCaptchaChallenge, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<LoginCaptchaChallenge> findByCaptchaId(String captchaId);
}
