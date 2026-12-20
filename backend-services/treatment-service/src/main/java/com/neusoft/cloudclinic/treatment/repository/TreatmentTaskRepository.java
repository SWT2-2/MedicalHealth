package com.neusoft.cloudclinic.treatment.repository;

import com.neusoft.cloudclinic.treatment.domain.TreatmentTask;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TreatmentTaskRepository extends JpaRepository<TreatmentTask, Long> {
    Optional<TreatmentTask> findByPaymentRecordId(Long paymentRecordId);
    Optional<TreatmentTask> findByChargeBillId(Long chargeBillId);
    List<TreatmentTask> findByPatientIdOrderByCreatedAtDesc(Long patientId);
    List<TreatmentTask> findByTaskTypeOrderByCreatedAtDesc(TreatmentTaskType taskType);
    List<TreatmentTask> findByVisitCaseIdOrderByCreatedAtDesc(Long visitCaseId);
    boolean existsByVisitCaseIdAndStatusNotIn(Long visitCaseId, Collection<TreatmentTaskStatus> statuses);
}
