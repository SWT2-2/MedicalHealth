package com.neusoft.cloudclinic.billing.repository;

import com.neusoft.cloudclinic.billing.domain.SettlementRecord;
import com.neusoft.cloudclinic.billing.domain.SettlementStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SettlementRecordRepository extends JpaRepository<SettlementRecord, Long> {

    Optional<SettlementRecord> findBySettlementDate(LocalDate settlementDate);

    @Query("""
            select settlement from SettlementRecord settlement
            where (:dateFrom is null or settlement.settlementDate >= :dateFrom)
              and (:dateTo is null or settlement.settlementDate <= :dateTo)
              and (:status is null or settlement.status = :status)
            order by settlement.settlementDate desc, settlement.id desc
            """)
    List<SettlementRecord> search(@Param("dateFrom") LocalDate dateFrom,
            @Param("dateTo") LocalDate dateTo,
            @Param("status") SettlementStatus status);
}
