package com.neusoft.cloudclinic.patient.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.patient.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.patient.domain.Gender;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;
import com.neusoft.cloudclinic.patient.dto.InternalPatientSummaryResponse;
import com.neusoft.cloudclinic.patient.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Guards the CDSS-facing extension of the internal patient summary: legacy constructor
 * compatibility, demographic population and the read-only PHARMACY permission grant.
 */
class PatientInternalSummaryDemographicsTest {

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
        profile.setGender(Gender.FEMALE);
        profile.setBirthDate(LocalDate.of(1990, 1, 1));
        profile.setStatus(PatientStatus.ACTIVE);
        profile.setProfileStatus(ProfileStatus.COMPLETE);
        profile.setAccountBindingStatus(AccountBindingStatus.BOUND);
        profile.setAllergyHistory("青霉素过敏");
        profile.setPastMedicalHistory("高血压 5 年");
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile));
    }

    @Test
    void fourArgumentLegacyConstructorDelegatesWithNullClinicalAndDemographicFields() {
        InternalPatientSummaryResponse response = new InternalPatientSummaryResponse(100L, "P202612180001", "张三",
                "13800000001");

        assertThat(response.patientId()).isEqualTo(100L);
        assertThat(response.patientNo()).isEqualTo("P202612180001");
        assertThat(response.realName()).isEqualTo("张三");
        assertThat(response.phone()).isEqualTo("13800000001");
        assertThat(response.allergyHistory()).isNull();
        assertThat(response.pastMedicalHistory()).isNull();
        assertThat(response.gender()).isNull();
        assertThat(response.birthDate()).isNull();
    }

    @Test
    void sixArgumentLegacyConstructorKeepsClinicalFieldsAndNullDemographics() {
        InternalPatientSummaryResponse response = new InternalPatientSummaryResponse(100L, "P202612180001", "张三",
                "13800000001", "青霉素过敏", "高血压 5 年");

        assertThat(response.allergyHistory()).isEqualTo("青霉素过敏");
        assertThat(response.pastMedicalHistory()).isEqualTo("高血压 5 年");
        assertThat(response.gender()).isNull();
        assertThat(response.birthDate()).isNull();
    }

    @Test
    void eightArgumentConstructorIsCanonicalAndCarriesDemographics() {
        InternalPatientSummaryResponse response = new InternalPatientSummaryResponse(100L, "P202612180001", "张三",
                "13800000001", "青霉素过敏", "高血压 5 年", "FEMALE", LocalDate.of(1990, 1, 1));

        assertThat(response.gender()).isEqualTo("FEMALE");
        assertThat(response.birthDate()).isEqualTo(LocalDate.of(1990, 1, 1));
        assertThat(InternalPatientSummaryResponse.class.getRecordComponents()).hasSize(8);
    }

    @Test
    void internalSummaryPopulatesGenderAndBirthDateFromProfile() {
        InternalPatientSummaryResponse response = service.getInternalSummary(100L);

        assertThat(response.gender()).isEqualTo("FEMALE");
        assertThat(response.birthDate()).isEqualTo(LocalDate.of(1990, 1, 1));
        assertThat(response.allergyHistory()).isEqualTo("青霉素过敏");
    }

    @Test
    void internalSummaryKeepsNullGenderWhenProfileGenderIsMissing() {
        profile.setGender(null);

        InternalPatientSummaryResponse response = service.getInternalSummary(100L);

        assertThat(response.gender()).isNull();
        assertThat(response.birthDate()).isEqualTo(LocalDate.of(1990, 1, 1));
    }

    @Test
    void pharmacyActorCanReadInternalSummaryReadOnly() {
        InternalPatientSummaryResponse response = service.getInternalSummary(100L,
                new InternalActorEnvelope(30L, "PHARMACY", 301L, null, 100L, null, "default"));

        assertThat(response.patientId()).isEqualTo(100L);
        assertThat(response.gender()).isEqualTo("FEMALE");
    }

    @Test
    void doctorAndAdminActorsKeepReadingInternalSummary() {
        assertThat(service.getInternalSummary(100L,
                new InternalActorEnvelope(10L, "DOCTOR", 101L, null, 100L, null, "default")).patientId())
                .isEqualTo(100L);
        assertThat(service.getInternalSummary(100L,
                new InternalActorEnvelope(1L, "ADMIN", null, null, 100L, null, "default")).patientId())
                .isEqualTo(100L);
    }

    @Test
    void cashierActorStillCannotReadInternalSummary() {
        assertThatThrownBy(() -> service.getInternalSummary(100L,
                new InternalActorEnvelope(40L, "CASHIER", 401L, null, 100L, null, "default")))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void patientActorCanOnlyReadOwnSummary() {
        assertThat(service.getInternalSummary(100L,
                new InternalActorEnvelope(20L, "PATIENT", null, 100L, 100L, null, "default")).patientId())
                .isEqualTo(100L);

        assertThatThrownBy(() -> service.getInternalSummary(100L,
                new InternalActorEnvelope(20L, "PATIENT", null, 200L, 200L, null, "default")))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
