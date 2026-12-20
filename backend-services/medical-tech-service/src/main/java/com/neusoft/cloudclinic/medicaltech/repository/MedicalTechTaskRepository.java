package com.neusoft.cloudclinic.medicaltech.repository;

import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTask;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MedicalTechTaskRepository extends JpaRepository<MedicalTechTask, Long> {
    Optional<MedicalTechTask> findByPaymentRecordId(Long paymentRecordId);
    Optional<MedicalTechTask> findByChargeBillId(Long chargeBillId);
    List<MedicalTechTask> findByPatientIdOrderByCreatedAtDesc(Long patientId);
    List<MedicalTechTask> findByVisitCaseIdOrderByCreatedAtDesc(Long visitCaseId);
    List<MedicalTechTask> findByTaskTypeOrderByCreatedAtDesc(MedicalTechTaskType taskType);
    boolean existsByVisitCaseIdAndStatusNotIn(Long visitCaseId, Collection<MedicalTechTaskStatus> statuses);
}
