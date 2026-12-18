package com.neusoft.cloudclinic.ai.repository;

import com.neusoft.cloudclinic.ai.domain.AiPendingAction;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionStatus;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AiPendingActionRepository extends JpaRepository<AiPendingAction, Long> {

    Optional<AiPendingAction> findByPendingActionId(String pendingActionId);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update AiPendingAction a
               set a.status = :executingStatus,
                   a.attemptId = :attemptId,
                   a.executingAt = :now,
                   a.leaseExpiresAt = :leaseExpiresAt,
                   a.updatedAt = :now,
                   a.version = a.version + 1
             where a.pendingActionId = :pendingActionId
               and a.status = :pendingStatus
               and a.expiresAt > :now
            """)
    int claimPending(@Param("pendingActionId") String pendingActionId,
            @Param("attemptId") String attemptId,
            @Param("now") LocalDateTime now,
            @Param("leaseExpiresAt") LocalDateTime leaseExpiresAt,
            @Param("pendingStatus") AiPendingActionStatus pendingStatus,
            @Param("executingStatus") AiPendingActionStatus executingStatus);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update AiPendingAction a
               set a.attemptId = :attemptId,
                   a.executingAt = :now,
                   a.leaseExpiresAt = :leaseExpiresAt,
                   a.updatedAt = :now,
                   a.version = a.version + 1
             where a.pendingActionId = :pendingActionId
               and a.status = :executingStatus
               and a.leaseExpiresAt < :now
               and a.expiresAt > :now
            """)
    int reclaimExpiredLease(@Param("pendingActionId") String pendingActionId,
            @Param("attemptId") String attemptId,
            @Param("now") LocalDateTime now,
            @Param("leaseExpiresAt") LocalDateTime leaseExpiresAt,
            @Param("executingStatus") AiPendingActionStatus executingStatus);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update AiPendingAction a
               set a.status = :terminalStatus,
                   a.resultJson = :resultJson,
                   a.consumedAt = :consumedAt,
                   a.updatedAt = :now,
                   a.version = a.version + 1
             where a.pendingActionId = :pendingActionId
               and a.status = :executingStatus
               and a.attemptId = :attemptId
            """)
    int finishFenced(@Param("pendingActionId") String pendingActionId,
            @Param("attemptId") String attemptId,
            @Param("terminalStatus") AiPendingActionStatus terminalStatus,
            @Param("resultJson") String resultJson,
            @Param("consumedAt") LocalDateTime consumedAt,
            @Param("now") LocalDateTime now,
            @Param("executingStatus") AiPendingActionStatus executingStatus);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update AiPendingAction a
               set a.status = :expiredStatus,
                   a.updatedAt = :now,
                   a.version = a.version + 1
             where a.status = :pendingStatus
               and a.expiresAt < :now
            """)
    int expireStalePending(@Param("now") LocalDateTime now,
            @Param("pendingStatus") AiPendingActionStatus pendingStatus,
            @Param("expiredStatus") AiPendingActionStatus expiredStatus);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update AiPendingAction a
               set a.status = :expiredStatus,
                   a.updatedAt = :now,
                   a.version = a.version + 1
             where a.status = :executingStatus
               and a.leaseExpiresAt < :now
               and a.expiresAt < :now
            """)
    int expireStaleExecuting(@Param("now") LocalDateTime now,
            @Param("executingStatus") AiPendingActionStatus executingStatus,
            @Param("expiredStatus") AiPendingActionStatus expiredStatus);
}
