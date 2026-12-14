package com.neusoft.cloudclinic.billing.repository;

import com.neusoft.cloudclinic.billing.domain.InvoiceRecord;
import com.neusoft.cloudclinic.billing.domain.InvoiceStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface InvoiceRecordRepository extends JpaRepository<InvoiceRecord, Long> {

    Optional<InvoiceRecord> findFirstByChargeBillIdAndStatus(Long chargeBillId, InvoiceStatus status);

    List<InvoiceRecord> findByChargeBillIdOrderByCreatedAtDesc(Long chargeBillId);

    List<InvoiceRecord> findByChargeBillIdAndStatus(Long chargeBillId, InvoiceStatus status);

    List<InvoiceRecord> findByStatusAndIssuedAtBetween(InvoiceStatus status, LocalDateTime start,
            LocalDateTime end);
}
