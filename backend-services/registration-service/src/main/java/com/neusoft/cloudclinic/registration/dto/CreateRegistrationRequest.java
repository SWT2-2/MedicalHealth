package com.neusoft.cloudclinic.registration.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CreateRegistrationRequest(
        Long patientId,
        Long preConsultationSessionId,
        @NotNull Long scheduleId,
        Long departmentId,
        String departmentName,
        Long doctorProfileId,
        Long doctorStaffId,
        String doctorName,
        String doctorTitle,
        LocalDate appointmentDate,
        String timeSlot,
        BigDecimal registrationFee) {
}
