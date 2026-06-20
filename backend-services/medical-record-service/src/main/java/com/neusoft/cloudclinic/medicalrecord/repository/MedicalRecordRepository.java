package com.neusoft.cloudclinic.medicalrecord.repository;

import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MedicalRecordRepository extends JpaRepository<MedicalRecord, Long> {
    Optional<MedicalRecord> findByVisitCaseId(Long visitCaseId);
    List<MedicalRecord> findByPatientIdOrderByCreatedAtDesc(Long patientId);
    List<MedicalRecord> findByPatientIdAndRecordNoContainingIgnoreCaseOrderByCreatedAtDesc(Long patientId, String recordNo);
    List<MedicalRecord> findByPatientNameContainingIgnoreCaseOrderByCreatedAtDesc(String patientName);
    List<MedicalRecord> findByVisitCaseIdOrderByCreatedAtDesc(Long visitCaseId);
}
