package com.neusoft.cloudclinic.kingbase.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record CreateVisitRecordRequest(
        @NotBlank String patientNo,
        @NotBlank String realName,
        String gender,
        LocalDate birthDate,
        @NotBlank String phone,
        String idDocumentNo,
        String address,
        @NotBlank String chiefComplaint,
        String symptomDescription,
        @NotBlank String recommendedDepartment,
        @NotBlank String recommendedDoctor,
        String urgencyLevel,
        String aiSummary,
        @NotBlank String registrationNo,
        @NotNull LocalDateTime appointmentTime,
        String queueNo,
        @PositiveOrZero BigDecimal registrationFee,
        String remark
) {
}

