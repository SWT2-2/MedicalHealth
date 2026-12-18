package com.neusoft.cloudclinic.patient.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "patient_profile", uniqueConstraints = {
        @UniqueConstraint(name = "uk_patient_no", columnNames = "patient_no"),
        @UniqueConstraint(name = "uk_patient_phone", columnNames = "phone"),
        @UniqueConstraint(name = "uk_patient_auth_username", columnNames = "auth_username"),
        @UniqueConstraint(name = "uk_patient_id_document", columnNames = {"id_document_type", "id_document_no"})
}, indexes = {
        @Index(name = "idx_patient_auth_account", columnList = "auth_account_id"),
        @Index(name = "idx_patient_status", columnList = "status")
})
public class PatientProfile extends BaseEntity {

    @Column(name = "patient_no", nullable = false, length = 32)
    private String patientNo;
    @Column(name = "real_name", nullable = false, length = 64)
    private String realName;
    @Enumerated(EnumType.STRING)
    @Column(name = "gender", length = 16)
    private Gender gender;
    @Column(name = "birth_date")
    private LocalDate birthDate;
    @Column(name = "phone", nullable = false, length = 32)
    private String phone;
    @Column(name = "email", length = 128)
    private String email;
    @Enumerated(EnumType.STRING)
    @Column(name = "id_document_type", length = 32)
    private IdDocumentType idDocumentType;
    @Column(name = "id_document_no", length = 18)
    private String idDocumentNo;
    @Column(name = "address", length = 255)
    private String address;
    @Column(name = "emergency_contact_name", length = 64)
    private String emergencyContactName;
    @Column(name = "emergency_contact_phone", length = 32)
    private String emergencyContactPhone;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private PatientStatus status;
    @Enumerated(EnumType.STRING)
    @Column(name = "profile_status", nullable = false, length = 32)
    private ProfileStatus profileStatus;
    @Column(name = "auth_account_id")
    private Long authAccountId;
    @Column(name = "auth_username", length = 64)
    private String authUsername;
    @Enumerated(EnumType.STRING)
    @Column(name = "account_binding_status", nullable = false, length = 32)
    private AccountBindingStatus accountBindingStatus;
    @Column(name = "binding_failure_reason", length = 255)
    private String bindingFailureReason;
    @Column(name = "allergy_history", length = 500)
    private String allergyHistory;
    @Column(name = "past_medical_history", length = 1000)
    private String pastMedicalHistory;
    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    public String getPatientNo() { return patientNo; }
    public void setPatientNo(String patientNo) { this.patientNo = patientNo; }
    public String getRealName() { return realName; }
    public void setRealName(String realName) { this.realName = realName; }
    public Gender getGender() { return gender; }
    public void setGender(Gender gender) { this.gender = gender; }
    public LocalDate getBirthDate() { return birthDate; }
    public void setBirthDate(LocalDate birthDate) { this.birthDate = birthDate; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public IdDocumentType getIdDocumentType() { return idDocumentType; }
    public void setIdDocumentType(IdDocumentType idDocumentType) { this.idDocumentType = idDocumentType; }
    public String getIdDocumentNo() { return idDocumentNo; }
    public void setIdDocumentNo(String idDocumentNo) { this.idDocumentNo = idDocumentNo; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getEmergencyContactName() { return emergencyContactName; }
    public void setEmergencyContactName(String emergencyContactName) { this.emergencyContactName = emergencyContactName; }
    public String getEmergencyContactPhone() { return emergencyContactPhone; }
    public void setEmergencyContactPhone(String emergencyContactPhone) { this.emergencyContactPhone = emergencyContactPhone; }
    public PatientStatus getStatus() { return status; }
    public void setStatus(PatientStatus status) { this.status = status; }
    public ProfileStatus getProfileStatus() { return profileStatus; }
    public void setProfileStatus(ProfileStatus profileStatus) { this.profileStatus = profileStatus; }
    public Long getAuthAccountId() { return authAccountId; }
    public void setAuthAccountId(Long authAccountId) { this.authAccountId = authAccountId; }
    public String getAuthUsername() { return authUsername; }
    public void setAuthUsername(String authUsername) { this.authUsername = authUsername; }
    public AccountBindingStatus getAccountBindingStatus() { return accountBindingStatus; }
    public void setAccountBindingStatus(AccountBindingStatus accountBindingStatus) { this.accountBindingStatus = accountBindingStatus; }
    public String getBindingFailureReason() { return bindingFailureReason; }
    public void setBindingFailureReason(String bindingFailureReason) { this.bindingFailureReason = bindingFailureReason; }
    public String getAllergyHistory() { return allergyHistory; }
    public void setAllergyHistory(String allergyHistory) { this.allergyHistory = allergyHistory; }
    public String getPastMedicalHistory() { return pastMedicalHistory; }
    public void setPastMedicalHistory(String pastMedicalHistory) { this.pastMedicalHistory = pastMedicalHistory; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
}
