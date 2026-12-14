package com.neusoft.cloudclinic.billing.repository;

import com.neusoft.cloudclinic.billing.domain.PaymentRecord;
import com.neusoft.cloudclinic.billing.domain.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRecordRepository extends JpaRepository<PaymentRecord, Long> {

    Optional<PaymentRecord> findFirstByChargeBillIdOrderByPaidAtDesc(Long chargeBillId);

    List<PaymentRecord> findByPaidAtBetween(LocalDateTime start, LocalDateTime end);

    // Half-open range: [start, end) so a payment at 00:00:00 is counted exactly once.
    List<PaymentRecord> findByStatusAndPaidAtGreaterThanEqualAndPaidAtLessThan(PaymentStatus status,
            LocalDateTime start, LocalDateTime end);
}
