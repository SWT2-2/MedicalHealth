package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.patient.domain.Gender;
import com.neusoft.cloudclinic.patient.domain.IdDocumentType;
import jakarta.validation.constraints.NotBlank;

import java.time.LocalDate;

public record PatientRegisterRequest(@NotBlank String realName, @NotBlank String phone, Gender gender,
        @NotBlank String password, LocalDate birthDate, IdDocumentType idDocumentType, String idDocumentNo, String address,
        String emergencyContactName, String emergencyContactPhone, @NotBlank String captchaId,
        @NotBlank String captcha) {
}
