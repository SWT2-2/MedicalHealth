package com.neusoft.cloudclinic.pharmacy.repository;

import com.neusoft.cloudclinic.pharmacy.domain.PrescriptionDispenseCancellation;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PrescriptionDispenseCancellationRepository
        extends JpaRepository<PrescriptionDispenseCancellation, Long> {

    Optional<PrescriptionDispenseCancellation> findByPrescriptionId(Long prescriptionId);

    @Modifying
    @Query(value = "INSERT INTO prescription_dispense_cancellation "
            + "(prescription_id, reason, state, created_at, updated_at, created_by, updated_by, version) "
            + "VALUES (:prescriptionId, :reason, 'LOCKED', NOW(), NOW(), 'system', 'system', 0) "
            + "ON DUPLICATE KEY UPDATE prescription_id = prescription_id", nativeQuery = true)
    void ensureStateRow(@Param("prescriptionId") Long prescriptionId, @Param("reason") String reason);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PrescriptionDispenseCancellation c where c.prescriptionId = :prescriptionId")
    Optional<PrescriptionDispenseCancellation> lockByPrescriptionId(@Param("prescriptionId") Long prescriptionId);
}
