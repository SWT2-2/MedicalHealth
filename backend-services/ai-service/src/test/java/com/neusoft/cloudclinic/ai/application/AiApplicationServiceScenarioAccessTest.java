package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.AiStreamStatus;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamSessionResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamFragmentRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamSessionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateVersionRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

class AiApplicationServiceScenarioAccessTest {

    private final AiInteractionRecordRepository recordRepository = mock(AiInteractionRecordRepository.class);
    private final PromptTemplateDefinitionRepository templateRepository = mock(PromptTemplateDefinitionRepository.class);
    private final PromptTemplateVersionRepository templateVersionRepository = mock(PromptTemplateVersionRepository.class);
    private final AiStreamSessionRepository streamSessionRepository = mock(AiStreamSessionRepository.class);
    private final AiStreamFragmentRepository streamFragmentRepository = mock(AiStreamFragmentRepository.class);
    private final KnowledgeApplicationService knowledgeApplicationService = mock(KnowledgeApplicationService.class);
    private final AiModelAdapter aiModelAdapter = mock(AiModelAdapter.class);
    private final AiOutboxEventPublisher outboxEventPublisher = mock(AiOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final AiApplicationService service = new AiApplicationService(
            recordRepository,
            templateRepository,
            templateVersionRepository,
            streamSessionRepository,
            streamFragmentRepository,
            knowledgeApplicationService,
            aiModelAdapter,
            outboxEventPublisher,
            idempotencyService,
            new ObjectMapper(),
            mock(TransactionTemplate.class),
            notificationPublishClient);

    @Test
    void degradedMedicalRecordReadsDoctorProvidedContent() {
        var request = new AiModelRequest(AiScenario.MEDICAL_RECORD_DRAFT, "prompt", "v1",
                Map.of("doctorProvidedContent", Map.of("chiefComplaint", "咳嗽三天")), Map.of());
        Map<String, Object> result = ReflectionTestUtils.invokeMethod(service, "degradedResult", request);
        assertThat(result).containsEntry("chiefComplaint", "咳嗽三天");
    }

    @Test
    void patientIsForbiddenFromClinicalScenariosOnInvoke() {
        CurrentUserInfo patient = user("PATIENT", 7L, null);
        for (AiScenario scenario : List.of(AiScenario.PRESCRIPTION_REVIEW, AiScenario.SCHEDULE_SUGGESTION,
                AiScenario.DIAGNOSTIC_ASSIST)) {
            AiSceneRequest request = new AiSceneRequest(scenario, "VISIT", "1", 7L, null, Map.of());
            assertForbidden(() -> service.invoke(patient, request, "idem-invoke-" + scenario),
                    "role PATIENT cannot access AI scenario " + scenario.name());
        }
        verifyNoInteractions(idempotencyService, knowledgeApplicationService, aiModelAdapter,
                recordRepository, notificationPublishClient);
    }

    @Test
    void patientIsForbiddenFromClinicalScenariosOnStreamCreation() {
        CurrentUserInfo patient = user("PATIENT", 7L, null);
        for (AiScenario scenario : List.of(AiScenario.PRESCRIPTION_REVIEW, AiScenario.SCHEDULE_SUGGESTION,
                AiScenario.DIAGNOSTIC_ASSIST)) {
            AiStreamCreateRequest request = streamRequest(scenario, 7L, null);
            assertForbidden(() -> service.createStreamSession(patient, request, "idem-stream-" + scenario),
                    "role PATIENT cannot access AI scenario " + scenario.name());
        }
        verifyNoInteractions(idempotencyService, knowledgeApplicationService, aiModelAdapter,
                recordRepository, streamSessionRepository);
    }

    @Test
    void anonymousUsersAreForbiddenOnBothEntryPoints() {
        AiSceneRequest invokeRequest = new AiSceneRequest(AiScenario.TRIAGE, "VISIT", "1", 7L, null, Map.of());
        AiStreamCreateRequest streamRequest = streamRequest(AiScenario.TRIAGE, 7L, null);

        assertForbidden(() -> service.invoke(null, invokeRequest, "idem-anonymous-invoke"),
                "current user is required to access AI scenario TRIAGE");
        assertForbidden(() -> service.createStreamSession(null, streamRequest, "idem-anonymous-stream"),
                "current user is required to access AI scenario TRIAGE");
        verifyNoInteractions(idempotencyService, knowledgeApplicationService, aiModelAdapter);
    }

    @Test
    void scenarioGuardEnforcesConfiguredRoleWhitelist() {
        Map<AiScenario, Set<String>> whitelist = Map.ofEntries(
                Map.entry(AiScenario.TRIAGE,
                        Set.of("PATIENT", "DOCTOR", "NURSE", "REGISTRATION_CLERK", "ADMIN", "ROOT")),
                Map.entry(AiScenario.PRE_CONSULTATION_CHAT,
                        Set.of("PATIENT", "DOCTOR", "NURSE", "REGISTRATION_CLERK", "ADMIN", "ROOT")),
                Map.entry(AiScenario.DIAGNOSTIC_ASSIST, Set.of("DOCTOR", "ADMIN", "ROOT")),
                Map.entry(AiScenario.ORDER_SUGGESTION, Set.of("DOCTOR", "ADMIN", "ROOT")),
                Map.entry(AiScenario.MEDICAL_RECORD_DRAFT, Set.of("DOCTOR", "ADMIN", "ROOT")),
                Map.entry(AiScenario.PRESCRIPTION_REVIEW, Set.of("DOCTOR", "PHARMACIST", "ADMIN", "ROOT")),
                Map.entry(AiScenario.EXAMINATION_REPORT_ASSIST,
                        Set.of("DOCTOR", "MEDICAL_TECH", "ADMIN", "ROOT")),
                Map.entry(AiScenario.LAB_REPORT_ASSIST, Set.of("DOCTOR", "MEDICAL_TECH", "ADMIN", "ROOT")),
                Map.entry(AiScenario.IMAGE_ANALYSIS, Set.of("DOCTOR", "MEDICAL_TECH", "ADMIN", "ROOT")),
                Map.entry(AiScenario.SCHEDULE_SUGGESTION, Set.of("ADMIN", "ROOT")),
                Map.entry(AiScenario.TRIAGE_AGENT,
                        Set.of("PATIENT", "DOCTOR", "NURSE", "REGISTRATION_CLERK", "ADMIN")),
                Map.entry(AiScenario.PRESCRIPTION_ASSISTANT, Set.of("DOCTOR", "ADMIN")),
                Map.entry(AiScenario.MEDICAL_RECORD_ASSISTANT, Set.of("DOCTOR", "ADMIN")));
        List<String> allRoles = List.of("PATIENT", "DOCTOR", "NURSE", "REGISTRATION_CLERK", "ADMIN", "ROOT",
                "PHARMACIST", "MEDICAL_TECH", "MARKETING");
        for (AiScenario scenario : AiScenario.values()) {
            Set<String> allowedRoles = whitelist.get(scenario);
            assertThat(allowedRoles).as("whitelist for %s", scenario).isNotNull();
            for (String role : allRoles) {
                CurrentUserInfo currentUser = user(role, null, null);
                if (allowedRoles.contains(role)) {
                    assertThatCode(() -> service.requireScenarioAccess(currentUser, scenario))
                            .doesNotThrowAnyException();
                } else {
                    assertForbidden(() -> service.requireScenarioAccess(currentUser, scenario),
                            "role " + role + " cannot access AI scenario " + scenario.name());
                }
            }
        }
    }

    @Test
    void legitimateRolesPassInvokeEntryPoint() {
        AiSceneResponse doctorResponse = sceneResponse(AiScenario.DIAGNOSTIC_ASSIST);
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(), eq(AiSceneResponse.class),
                ArgumentMatchers.<Supplier<AiSceneResponse>>any())).thenReturn(doctorResponse);
        AiSceneRequest doctorRequest = new AiSceneRequest(AiScenario.DIAGNOSTIC_ASSIST, "VISIT", "1", 7L, 41L,
                Map.of());
        assertThat(service.invoke(user("DOCTOR", null, 41L), doctorRequest, "idem-doctor"))
                .isSameAs(doctorResponse);

        AiSceneResponse pharmacistResponse = sceneResponse(AiScenario.PRESCRIPTION_REVIEW);
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(), eq(AiSceneResponse.class),
                ArgumentMatchers.<Supplier<AiSceneResponse>>any())).thenReturn(pharmacistResponse);
        AiSceneRequest pharmacistRequest = new AiSceneRequest(AiScenario.PRESCRIPTION_REVIEW, "PRESCRIPTION", "1",
                7L, 52L, Map.of());
        assertThat(service.invoke(user("PHARMACIST", null, 52L), pharmacistRequest, "idem-pharmacist"))
                .isSameAs(pharmacistResponse);

        AiSceneResponse patientResponse = sceneResponse(AiScenario.TRIAGE);
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(), eq(AiSceneResponse.class),
                ArgumentMatchers.<Supplier<AiSceneResponse>>any())).thenReturn(patientResponse);
        AiSceneRequest patientRequest = new AiSceneRequest(AiScenario.TRIAGE, "REGISTRATION", "1", 7L, null,
                Map.of());
        assertThat(service.invoke(user("PATIENT", 7L, null), patientRequest, "idem-patient"))
                .isSameAs(patientResponse);

        AiSceneResponse rootResponse = sceneResponse(AiScenario.SCHEDULE_SUGGESTION);
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(), eq(AiSceneResponse.class),
                ArgumentMatchers.<Supplier<AiSceneResponse>>any())).thenReturn(rootResponse);
        AiSceneRequest rootRequest = new AiSceneRequest(AiScenario.SCHEDULE_SUGGESTION, "SCHEDULE", "1", null, null,
                Map.of());
        assertThat(service.invoke(user("ROOT", null, null), rootRequest, "idem-root")).isSameAs(rootResponse);
    }

    @Test
    void legitimateRolesPassStreamCreationEntryPoint() {
        AiStreamSessionResponse streamResponse = streamResponse();
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(),
                eq(AiStreamSessionResponse.class),
                ArgumentMatchers.<Supplier<AiStreamSessionResponse>>any())).thenReturn(streamResponse);
        AiStreamCreateRequest patientRequest = streamRequest(AiScenario.TRIAGE, 7L, null);
        assertThat(service.createStreamSession(user("PATIENT", 7L, null), patientRequest, "idem-patient-stream"))
                .isSameAs(streamResponse);

        AiStreamSessionResponse pharmacistResponse = streamResponse();
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(),
                eq(AiStreamSessionResponse.class),
                ArgumentMatchers.<Supplier<AiStreamSessionResponse>>any())).thenReturn(pharmacistResponse);
        AiStreamCreateRequest pharmacistRequest = streamRequest(AiScenario.PRESCRIPTION_REVIEW, 7L, 52L);
        assertThat(service.createStreamSession(user("PHARMACIST", null, 52L), pharmacistRequest,
                "idem-pharmacist-stream")).isSameAs(pharmacistResponse);

        AiStreamSessionResponse doctorResponse = streamResponse();
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(),
                eq(AiStreamSessionResponse.class),
                ArgumentMatchers.<Supplier<AiStreamSessionResponse>>any())).thenReturn(doctorResponse);
        AiStreamCreateRequest doctorRequest = streamRequest(AiScenario.DIAGNOSTIC_ASSIST, 7L, 41L);
        assertThat(service.createStreamSession(user("DOCTOR", null, 41L), doctorRequest, "idem-doctor-stream"))
                .isSameAs(doctorResponse);
    }

    @Test
    void legitimateInvocationProducesGeneratedRecordNumber() {
        PromptTemplateDefinition template = new PromptTemplateDefinition();
        template.setScenario(AiScenario.TRIAGE);
        template.setTemplateVersion("triage-v1");
        template.setTemplateBody("triage prompt body");
        template.setActive(true);
        when(templateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(AiScenario.TRIAGE))
                .thenReturn(Optional.of(template));
        when(knowledgeApplicationService.query(eq(AiScenario.TRIAGE), anyString(), eq(3)))
                .thenReturn(new RagQueryResponse(AiScenario.TRIAGE, "咳嗽低热", false, List.of(), List.of(), Map.of()));
        when(aiModelAdapter.generate(any(AiModelRequest.class)))
                .thenReturn(new AiModelResult(Map.of("recommendedDepartment", "呼吸内科"), List.of(), Map.of(),
                        AiCallMode.SPRING_AI, AiCallStatus.COMPLETED));
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(), eq(AiSceneResponse.class),
                ArgumentMatchers.<Supplier<AiSceneResponse>>any()))
                .thenAnswer(invocation -> invocation.<Supplier<AiSceneResponse>>getArgument(5).get());
        when(recordRepository.save(any(AiInteractionRecord.class))).thenAnswer(invocation -> {
            AiInteractionRecord record = invocation.getArgument(0);
            ReflectionTestUtils.setField(record, "id", 99L);
            return record;
        });

        AiSceneRequest request = new AiSceneRequest(AiScenario.TRIAGE, "REGISTRATION", "REG-1", 7L, null,
                Map.of("symptomDescription", "咳嗽低热"));
        AiSceneResponse response = service.invoke(user("PATIENT", 7L, null), request, "idem-normal-path");

        assertThat(response.aiRecordId()).isEqualTo(99L);
        assertThat(response.aiRecordNo()).matches("AIR[0-9a-f]{29}");
        assertThat(response.scenario()).isEqualTo(AiScenario.TRIAGE);
        assertThat(response.status()).isEqualTo(AiCallStatus.COMPLETED);
        assertThat(response.result()).containsEntry("recommendedDepartment", "呼吸内科");
        verify(recordRepository).save(any(AiInteractionRecord.class));
        System.out.println("normal-path response: aiRecordId=" + response.aiRecordId()
                + ", aiRecordNo=" + response.aiRecordNo() + ", status=" + response.status());
    }

    private void assertForbidden(ThrowingCallable callable, String expectedMessage) {
        assertThatThrownBy(callable)
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(403);
                    assertThat(ex.getDetailMessage()).isEqualTo(expectedMessage);
                });
    }

    private CurrentUserInfo user(String role, Long patientId, Long staffId) {
        return new CurrentUserInfo(1L, role, Set.of(role), patientId, staffId, null, null, "default", 1L, 1L);
    }

    private AiStreamCreateRequest streamRequest(AiScenario scenario, Long patientId, Long operatorStaffId) {
        return new AiStreamCreateRequest(scenario, "VISIT", "1", patientId, operatorStaffId, Map.of(), "MANUAL",
                true, null, "client-" + scenario.name());
    }

    private AiSceneResponse sceneResponse(AiScenario scenario) {
        return new AiSceneResponse(1L, "AIR-test", scenario, AiCallStatus.COMPLETED, AiCallMode.SPRING_AI, "v1",
                false, Map.of(), List.of(), Map.of());
    }

    private AiStreamSessionResponse streamResponse() {
        return new AiStreamSessionResponse(1L, "AIR-test", 1L, "AIS-test", AiStreamStatus.OPEN,
                "/api/ai/stream-sessions/AIS-test/events", "token", "/api/ai/stream-sessions/AIS-test",
                "/api/ai/stream-sessions/AIS-test/final-result", null, 1, null, Map.of(), List.of());
    }
}
