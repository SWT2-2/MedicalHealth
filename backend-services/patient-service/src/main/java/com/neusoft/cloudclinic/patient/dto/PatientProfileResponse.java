package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.patient.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.patient.domain.Gender;
import com.neusoft.cloudclinic.patient.domain.IdDocumentType;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;

import java.time.LocalDate;

public record PatientProfileResponse(Long patientId, String patientNo, String realName, Gender gender,
        LocalDate birthDate, String phone, String email, IdDocumentType idDocumentType, String idDocumentNo,
        String address, String emergencyContactName, String emergencyContactPhone, PatientStatus status,
        ProfileStatus profileStatus, AccountBindingStatus accountBindingStatus, Long profileVersion,
        String allergyHistory, String pastMedicalHistory) {

    public PatientProfileResponse(Long patientId, String patientNo, String realName, Gender gender,
            LocalDate birthDate, String phone, String email, IdDocumentType idDocumentType, String idDocumentNo,
            String address, String emergencyContactName, String emergencyContactPhone, PatientStatus status,
            ProfileStatus profileStatus, AccountBindingStatus accountBindingStatus, Long profileVersion) {
        this(patientId, patientNo, realName, gender, birthDate, phone, email, idDocumentType, idDocumentNo,
                address, emergencyContactName, emergencyContactPhone, status, profileStatus,
                accountBindingStatus, profileVersion, null, null);
    }
}
