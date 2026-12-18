package com.neusoft.cloudclinic.patient.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.dto.InternalPatientSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileUpdateRequest;
import com.neusoft.cloudclinic.patient.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PatientApplicationServiceContractTest {

    private final PatientProfileRepository patientProfileRepository = mock(PatientProfileRepository.class);
    private final PreConsultationSessionRepository sessionRepository = mock(PreConsultationSessionRepository.class);
    private final PatientOutboxEventPublisher outboxEventPublisher = mock(PatientOutboxEventPublisher.class);
    private final AuthServiceClient authServiceClient = mock(AuthServiceClient.class);
    private final PatientApplicationService service = new PatientApplicationService(patientProfileRepository,
            sessionRepository, outboxEventPublisher, authServiceClient);

    private PatientProfile profile;

    @BeforeEach
    void setUp() {
        profile = new PatientProfile();
        ReflectionTestUtils.setField(profile, "id", 100L);
        profile.setPatientNo("P202612180001");
        profile.setRealName("张三");
        profile.setPhone("13800000001");
        profile.setGender(com.neusoft.cloudclinic.patient.domain.Gender.MALE);
        profile.setBirthDate(LocalDate.of(1990, 1, 1));
        profile.setStatus(com.neusoft.cloudclinic.patient.domain.PatientStatus.ACTIVE);
        profile.setProfileStatus(com.neusoft.cloudclinic.patient.domain.ProfileStatus.COMPLETE);
        profile.setAccountBindingStatus(com.neusoft.cloudclinic.patient.domain.AccountBindingStatus.BOUND);
        profile.setAllergyHistory("青霉素过敏");
        profile.setPastMedicalHistory("高血压 5 年");
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile));
    }

    @Test
    void updateProfilePersistsAllergyAndPastMedicalHistory() {
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.empty());
        when(patientProfileRepository.save(any(PatientProfile.class))).thenAnswer(invocation -> invocation.getArgument(0));
        CurrentUserInfo patient = patientUser(100L);
        PatientProfileUpdateRequest request = new PatientProfileUpdateRequest("张三",
                com.neusoft.cloudclinic.patient.domain.Gender.MALE, LocalDate.of(1990, 1, 1),
                "13800000001", "zhangsan@example.com", null, null, "北京市朝阳区", "李四", "13800000002",
                "磺胺过敏", "糖尿病 2 年", null);

        PatientProfileResponse response = service.updateProfile(patient, request);

        assertThat(profile.getAllergyHistory()).isEqualTo("磺胺过敏");
        assertThat(profile.getPastMedicalHistory()).isEqualTo("糖尿病 2 年");
        assertThat(response.allergyHistory()).isEqualTo("磺胺过敏");
        assertThat(response.pastMedicalHistory()).isEqualTo("糖尿病 2 年");
        verify(patientProfileRepository).save(profile);
    }

    @Test
    void internalSummaryWithoutActorStaysBackwardCompatibleAndIncludesClinicalHistory() {
        InternalPatientSummaryResponse response = service.getInternalSummary(100L);

        assertThat(response.patientId()).isEqualTo(100L);
        assertThat(response.realName()).isEqualTo("张三");
        assertThat(response.allergyHistory()).isEqualTo("青霉素过敏");
        assertThat(response.pastMedicalHistory()).isEqualTo("高血压 5 年");
    }

    @Test
    void internalSummaryAllowsOwnPatientDoctorAndAdminActors() {
        assertThat(service.getInternalSummary(100L, patientActor(100L, 100L)).allergyHistory())
                .isEqualTo("青霉素过敏");
        assertThat(service.getInternalSummary(100L,
                new InternalActorEnvelope(1L, "DOCTOR", 50L, null, null, null, "default")).realName())
                .isEqualTo("张三");
        assertThat(service.getInternalSummary(100L,
                new InternalActorEnvelope(1L, "ADMIN", null, null, 100L, null, "default")).realName())
                .isEqualTo("张三");
    }

    @Test
    void internalSummaryRejectsCrossPatientPatientActor() {
        assertThatThrownBy(() -> service.getInternalSummary(100L, patientActor(200L, 200L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("患者只能读取本人摘要")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void internalSummaryRejectsUnsupportedRoleActor() {
        assertThatThrownBy(() -> service.getInternalSummary(100L,
                new InternalActorEnvelope(1L, "NURSE", 60L, null, null, null, "default")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    private CurrentUserInfo patientUser(Long patientId) {
        return new CurrentUserInfo(10L, "PATIENT", Set.of("PATIENT"), patientId, null, null, null, "default", 0, 0);
    }

    private InternalActorEnvelope patientActor(Long patientId, Long targetPatientId) {
        return new InternalActorEnvelope(10L, "PATIENT", null, patientId, targetPatientId, null, "default");
    }
}
