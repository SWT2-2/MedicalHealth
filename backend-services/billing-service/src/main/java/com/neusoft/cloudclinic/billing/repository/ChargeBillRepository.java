package com.neusoft.cloudclinic.billing.repository;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChargeBillRepository extends JpaRepository<ChargeBill, Long>, JpaSpecificationExecutor<ChargeBill> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ChargeBill b where b.id = :id")
    Optional<ChargeBill> findByIdForUpdate(@Param("id") Long id);


    Optional<ChargeBill> findByBusinessTypeAndBusinessId(BillingBusinessType businessType, Long businessId);

    List<ChargeBill> findByPatientIdOrderByCreatedAtDesc(Long patientId);

    List<ChargeBill> findAllByOrderByCreatedAtDesc();

    boolean existsByVisitCaseIdAndStatus(Long visitCaseId, ChargeBillStatus status);
}
