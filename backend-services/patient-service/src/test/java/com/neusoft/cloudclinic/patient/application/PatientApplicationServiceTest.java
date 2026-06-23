package com.neusoft.cloudclinic.patient.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.patient.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.patient.domain.Gender;
import com.neusoft.cloudclinic.patient.domain.IdDocumentType;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.PreConsultationSession;
import com.neusoft.cloudclinic.patient.domain.PreConsultationStatus;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;
import com.neusoft.cloudclinic.patient.dto.PatientInfoResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileUpdateRequest;
import com.neusoft.cloudclinic.patient.dto.PatientRegisterRequest;
import com.neusoft.cloudclinic.patient.dto.PatientRegisterResponse;
import com.neusoft.cloudclinic.patient.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import com.neusoft.cloudclinic.patient.repository.PreConsultationSessionRepository;
import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PatientApplicationServiceTest {

    private static final CurrentUserInfo TEST_USER = new CurrentUserInfo(
            1L, "PATIENT", Set.of("PATIENT"), 100L, null, null, null, "default", 0L, 0L);

    @Mock
    private PatientProfileRepository patientProfileRepository;
    @Mock
    private PreConsultationSessionRepository sessionRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private ObjectMapper objectMapper;
    @Mock
    private AuthServiceClient authServiceClient;

    private PatientApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        lenient().when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        lenient().when(authServiceClient.createPatientAccount(any(), any()))
                .thenReturn(new AuthServiceClient.AuthPatientAccountResponse(200001L, "13800000001", 1L,
                        "PATIENT", "default"));
        service = new PatientApplicationService(patientProfileRepository, sessionRepository,
                new PatientOutboxEventPublisher(outboxEventRepository, objectMapper), authServiceClient);
    }

    @Test
    void registerCreatesBoundProfileAndAuthAccount() {
        mockProfileSaveWithId(1L, 0L);

        PatientRegisterResponse response = service.register(registerRequest());

        assertThat(response.accountBindingStatus()).isEqualTo(AccountBindingStatus.BOUND);
        assertThat(response.bindingFailureReason()).isNull();
    }

    @Test
    void registerRejectsDuplicatePhone() {
        when(patientProfileRepository.existsByPhone("13800000001")).thenReturn(true);

        assertBusinessError(() -> service.register(registerRequest()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void registerRejectsDuplicateIdDocument() {
        when(patientProfileRepository.existsByPhone("13800000001")).thenReturn(false);
        when(patientProfileRepository.existsByIdDocumentTypeAndIdDocumentNo(
                IdDocumentType.ID_CARD, "110101199001011234")).thenReturn(true);

        assertBusinessError(() -> service.register(registerRequest()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void registerDoesNotIncludePasswordInDTO() {
        mockProfileSaveWithId(1L, 0L);

        service.register(registerRequest());

        ArgumentCaptor<PatientProfile> captor = ArgumentCaptor.forClass(PatientProfile.class);
        verify(patientProfileRepository).save(captor.capture());
        assertThat(Arrays.stream(captor.getValue().getClass().getDeclaredFields()).map(Field::getName))
                .noneMatch(name -> name.toLowerCase().contains("password"));
        verify(outboxEventRepository).save(any());
    }

    @Test
    void registerGeneratesNonCollidingPatientNumbers() {
        mockProfileSaveWithIncrementingIds();
        PatientRegisterRequest second = new PatientRegisterRequest("李四", "13800000002", Gender.FEMALE, "password",
                LocalDate.of(1991, 2, 2),
                IdDocumentType.ID_CARD, "110101199102021234", null, null, null);

        service.register(registerRequest());
        service.register(second);

        ArgumentCaptor<PatientProfile> captor = ArgumentCaptor.forClass(PatientProfile.class);
        verify(patientProfileRepository, times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(PatientProfile::getPatientNo)
                .doesNotHaveDuplicates()
                .allSatisfy(patientNo -> assertThat(patientNo).matches("P\\d{14}[A-F0-9]{8}"));
    }

    @Test
    void registerPublishesOutboxEvent() {
        mockProfileSaveWithId(1L, 0L);

        service.register(registerRequest());

        verify(outboxEventRepository).save(argThat(event -> event instanceof OutboxEvent
                && "PatientRegistered".equals(((OutboxEvent) event).getEventType())
                && "PatientProfile".equals(((OutboxEvent) event).getAggregateType())
                && "patient.registered".equals(((OutboxEvent) event).getRoutingKey())));
    }

    @Test
    void getProfileReturnsCurrentPatientProfile() {
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile(100L, 1L)));

        PatientProfileResponse response = service.getProfile(TEST_USER);

        assertThat(response.patientId()).isEqualTo(100L);
    }

    @Test
    void getProfileRejectsMissingPatientId() {
        CurrentUserInfo user = new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"),
                null, null, null, null, "default", 0L, 0L);

        assertBusinessError(() -> service.getProfile(user), ErrorCode.AUTH_REQUIRED);
    }

    @Test
    void updateProfileSucceedsWithMatchingVersion() {
        PatientProfile profile = profile(100L, 1L);
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile));
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.empty());
        when(patientProfileRepository.save(any(PatientProfile.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PatientProfileResponse response = service.updateProfile(TEST_USER, updateRequest(1L));

        assertThat(response.realName()).isEqualTo("李四");
    }

    @Test
    void updateProfileRejectsVersionMismatch() {
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile(100L, 2L)));

        assertBusinessError(() -> service.updateProfile(TEST_USER, updateRequest(1L)), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void getInfoReturnsPatientInfoWithPreConsultationHint() {
        PreConsultationSession session = new PreConsultationSession();
        setBaseField(session, "id", 1L);
        session.setStatus(PreConsultationStatus.COLLECTING);
        session.setConversationSummary("summary");
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile(100L, 1L)));
        when(sessionRepository.findFirstByPatientIdOrderByCreatedAtDesc(100L)).thenReturn(Optional.of(session));

        PatientInfoResponse response = service.getInfo(TEST_USER);

        assertThat(response.recentPreConsultation()).isNotNull();
    }

    @Test
    void getInfoDoesNotReturnAuthData() {
        when(patientProfileRepository.findById(100L)).thenReturn(Optional.of(profile(100L, 1L)));
        when(sessionRepository.findFirstByPatientIdOrderByCreatedAtDesc(100L)).thenReturn(Optional.empty());

        PatientInfoResponse response = service.getInfo(TEST_USER);

        assertThat(response).isNotNull();
        assertThat(Arrays.stream(PatientInfoResponse.class.getRecordComponents()).map(component -> component.getName()))
                .doesNotContain("accessToken", "refreshToken", "activeRole", "permissionsVersion");
    }

    @Test
    void getInfoRejectsMissingPatientId() {
        CurrentUserInfo user = new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"),
                null, null, null, null, "default", 0L, 0L);

        assertBusinessError(() -> service.getInfo(user), ErrorCode.AUTH_REQUIRED);
    }

    private PatientRegisterRequest registerRequest() {
        return new PatientRegisterRequest("张三", "13800000001", Gender.MALE, "password",
                LocalDate.of(1990, 1, 1),
                IdDocumentType.ID_CARD, "110101199001011234", null, null, null);
    }

    private PatientProfileUpdateRequest updateRequest(Long expectedVersion) {
        return new PatientProfileUpdateRequest("李四", null, null, "13800000001",
                null, null, null, null, null, null, expectedVersion);
    }

    private PatientProfile profile(Long id, Long version) {
        PatientProfile profile = new PatientProfile();
        setBaseField(profile, "id", id);
        setBaseField(profile, "version", version);
        profile.setPatientNo("P202606170001");
        profile.setRealName("张三");
        profile.setPhone("13800000001");
        profile.setStatus(PatientStatus.ACTIVE);
        profile.setProfileStatus(ProfileStatus.INCOMPLETE);
        profile.setAccountBindingStatus(AccountBindingStatus.UNBOUND);
        return profile;
    }

    private void mockProfileSaveWithId(Long id, Long version) {
        when(patientProfileRepository.save(any(PatientProfile.class))).thenAnswer(invocation -> {
            PatientProfile profile = invocation.getArgument(0);
            setBaseField(profile, "id", id);
            setBaseField(profile, "version", version);
            return profile;
        });
    }

    private void mockProfileSaveWithIncrementingIds() {
        AtomicLong ids = new AtomicLong(1L);
        when(patientProfileRepository.save(any(PatientProfile.class))).thenAnswer(invocation -> {
            PatientProfile profile = invocation.getArgument(0);
            if (profile.getId() == null) {
                setBaseField(profile, "id", ids.getAndIncrement());
            }
            setBaseField(profile, "version", 0L);
            return profile;
        });
    }

    private void assertBusinessError(ThrowingCall call, ErrorCode errorCode) {
        assertThatThrownBy(call::invoke)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private void setBaseField(Object entity, String fieldName, Object value) {
        try {
            Field field = entity.getClass().getSuperclass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(entity, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void invoke();
    }
}
