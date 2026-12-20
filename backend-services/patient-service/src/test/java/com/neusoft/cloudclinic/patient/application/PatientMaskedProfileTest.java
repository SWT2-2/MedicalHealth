package com.neusoft.cloudclinic.patient.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.patient.domain.IdDocumentType;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.dto.PatientMaskedProfileResponse;
import com.neusoft.cloudclinic.patient.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PatientMaskedProfileTest {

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
        profile.setIdDocumentType(IdDocumentType.ID_CARD);
        profile.setIdDocumentNo("110101199003074567");
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile));
    }

    @Test
    void masksPhoneIdCardAndNameForCurrentPatient() {
        PatientMaskedProfileResponse response = service.getMaskedProfile(patientUser(100L));

        assertThat(response.patientId()).isEqualTo(100L);
        assertThat(response.patientNo()).isEqualTo("P202612180001");
        assertThat(response.maskedName()).isEqualTo("张*");
        assertThat(response.maskedPhone()).isEqualTo("138****0001");
        assertThat(response.maskedIdDocumentNo()).isEqualTo("110101********4567");
        assertThat(response.idDocumentType()).isEqualTo(IdDocumentType.ID_CARD);
    }

    @Test
    void missingOptionalPersonalFieldsMaskToEmptyStrings() {
        profile.setRealName(null);
        profile.setPhone(null);
        profile.setIdDocumentNo(null);

        PatientMaskedProfileResponse response = service.getMaskedProfile(patientUser(100L));

        assertThat(response.maskedName()).isEmpty();
        assertThat(response.maskedPhone()).isEmpty();
        assertThat(response.maskedIdDocumentNo()).isEmpty();
    }

    @Test
    void nonPatientCannotReadMaskedProfile() {
        CurrentUserInfo doctor = new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, 60L, 10L,
                20L, "default", 0L, 0L);

        assertThatThrownBy(() -> service.getMaskedProfile(doctor))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verifyNoInteractions(patientProfileRepository);
    }

    private CurrentUserInfo patientUser(Long patientId) {
        return new CurrentUserInfo(10L, "PATIENT", Set.of("PATIENT"), patientId, null, null, null,
                "default", 0L, 0L);
    }
}
