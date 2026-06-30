package com.neusoft.cloudclinic.auth.repository;

import com.neusoft.cloudclinic.auth.domain.LoginCaptchaChallenge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;

public interface LoginCaptchaChallengeRepository extends JpaRepository<LoginCaptchaChallenge, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<LoginCaptchaChallenge> findByCaptchaId(String captchaId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from LoginCaptchaChallenge challenge
            where challenge.expiresAt < :now or challenge.consumedAt is not null
            """)
    int deleteExpiredOrConsumed(LocalDateTime now);
}
