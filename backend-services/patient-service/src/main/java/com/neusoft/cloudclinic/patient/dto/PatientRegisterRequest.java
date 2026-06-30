package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.patient.domain.Gender;
import com.neusoft.cloudclinic.patient.domain.IdDocumentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;

public record PatientRegisterRequest(@NotBlank String realName,
        @NotBlank @Pattern(regexp = "^1[3-9]\\d{9}$", message = "请输入有效的患者手机号") String phone, Gender gender,
        @NotBlank String password, LocalDate birthDate, IdDocumentType idDocumentType, String idDocumentNo, String address,
        String emergencyContactName, String emergencyContactPhone, @NotBlank String captchaId,
        @NotBlank String captcha) {
}
