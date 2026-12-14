package com.neusoft.cloudclinic.billing.repository;

import com.neusoft.cloudclinic.billing.domain.RefundRecord;
import com.neusoft.cloudclinic.billing.domain.RefundStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RefundRecordRepository extends JpaRepository<RefundRecord, Long> {

    List<RefundRecord> findByChargeBillIdOrderByCreatedAtDesc(Long chargeBillId);

    Optional<RefundRecord> findFirstByChargeBillIdAndStatusIn(Long chargeBillId,
            Collection<RefundStatus> statuses);

    List<RefundRecord> findByStatusAndProcessedAtBetween(RefundStatus status, LocalDateTime start,
            LocalDateTime end);

    List<RefundRecord> findByStatusAndClosedAtBetween(RefundStatus status, LocalDateTime start,
            LocalDateTime end);

    List<RefundRecord> findByStatusAndProcessedAtGreaterThanEqualAndProcessedAtLessThan(RefundStatus status,
            LocalDateTime start, LocalDateTime end);

    List<RefundRecord> findByStatusAndClosedAtGreaterThanEqualAndClosedAtLessThan(RefundStatus status,
            LocalDateTime start, LocalDateTime end);
}
