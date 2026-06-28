package com.neusoft.cloudclinic.registration.dto;

import com.neusoft.cloudclinic.registration.domain.RegistrationPaymentStatus;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

public record RegistrationResponse(
        Long id,
        String registrationNo,
        Long patientId,
        Long preConsultationSessionId,
        Long scheduleId,
        Long departmentId,
        String departmentName,
        Long doctorProfileId,
        Long doctorStaffId,
        String doctorName,
        String doctorTitle,
        LocalDate appointmentDate,
        String timeSlot,
        BigDecimal registrationFee,
        RegistrationStatus status,
        RegistrationPaymentStatus paymentStatus,
        Long chargeBillId,
        Long queueTicketId,
        Long version,
        String compensationStatus,
        String compensationAction,
        Integer compensationRetryCount) {
}
