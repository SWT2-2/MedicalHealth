package com.neusoft.cloudclinic.registration.repository;

import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;

public interface RegistrationRepository extends JpaRepository<Registration, Long> {

    Optional<Registration> findByRegistrationNo(String registrationNo);

    List<Registration> findByPatientIdOrderByCreatedAtDesc(Long patientId);

    List<Registration> findByDoctorProfileIdAndStatusOrderByAppointmentDateAsc(Long doctorProfileId,
            RegistrationStatus status);

    Optional<Registration> findByChargeBillId(Long chargeBillId);

    boolean existsByPatientIdAndScheduleIdAndStatusNotIn(Long patientId, Long scheduleId,
            List<RegistrationStatus> statuses);

    List<Registration> findByCompensationStatusAndNextCompensationRetryAtBefore(String compensationStatus,
            LocalDateTime before);
}
