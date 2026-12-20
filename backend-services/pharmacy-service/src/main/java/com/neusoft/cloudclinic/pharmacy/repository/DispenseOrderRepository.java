package com.neusoft.cloudclinic.pharmacy.repository;

import com.neusoft.cloudclinic.pharmacy.domain.DispenseOrder;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DispenseOrderRepository extends JpaRepository<DispenseOrder, Long> {
    Optional<DispenseOrder> findByPrescriptionId(Long prescriptionId);
    List<DispenseOrder> findByStatusOrderByCreatedAtAsc(DispenseStatus status);
    List<DispenseOrder> findByStatusInOrderByCreatedAtAsc(List<DispenseStatus> statuses);
    List<DispenseOrder> findByPatientIdOrderByCreatedAtDesc(Long patientId);
    boolean existsByVisitCaseIdAndStatusNotIn(Long visitCaseId, Collection<DispenseStatus> statuses);
}
