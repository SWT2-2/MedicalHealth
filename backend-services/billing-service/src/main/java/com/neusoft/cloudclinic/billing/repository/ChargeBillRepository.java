package com.neusoft.cloudclinic.billing.repository;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChargeBillRepository extends JpaRepository<ChargeBill, Long>, JpaSpecificationExecutor<ChargeBill> {

    Optional<ChargeBill> findByBusinessTypeAndBusinessId(BillingBusinessType businessType, Long businessId);

    List<ChargeBill> findByPatientIdOrderByCreatedAtDesc(Long patientId);

    List<ChargeBill> findAllByOrderByCreatedAtDesc();
}
