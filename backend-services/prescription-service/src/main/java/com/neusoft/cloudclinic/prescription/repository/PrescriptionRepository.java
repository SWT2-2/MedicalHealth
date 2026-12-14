package com.neusoft.cloudclinic.prescription.repository;

import com.neusoft.cloudclinic.prescription.domain.Prescription;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PrescriptionRepository extends JpaRepository<Prescription, Long> {
    List<Prescription> findByPatientIdOrderByCreatedAtDesc(Long patientId);
    List<Prescription> findByDoctorStaffIdOrderByCreatedAtDesc(Long doctorStaffId);
    List<Prescription> findByDoctorStaffIdAndPatientIdOrderByCreatedAtDesc(Long doctorStaffId, Long patientId);
    List<Prescription> findByDoctorStaffIdAndVisitCaseIdOrderByCreatedAtDesc(Long doctorStaffId, Long visitCaseId);
    List<Prescription> findByVisitCaseIdOrderByCreatedAtDesc(Long visitCaseId);
    List<Prescription> findAllByOrderByCreatedAtDesc();

    List<Prescription> findByCompensationStatusAndNextCompensationRetryAtBefore(
            String compensationStatus, LocalDateTime before);
}
