package com.neusoft.cloudclinic.medicaltech.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.medicaltech.application.MedicalTechApplicationService;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import com.neusoft.cloudclinic.medicaltech.dto.VisitFinalResultResponse;
import com.neusoft.cloudclinic.medicaltech.security.ServiceTokenGuard;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalMedicalTechControllerContractTest {

    private final MedicalTechApplicationService applicationService =
            mock(MedicalTechApplicationService.class);
    private ServiceTokenProvider tokenProvider;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("medical-tech-contract-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        InternalMedicalTechController controller = new InternalMedicalTechController(applicationService,
                new ServiceTokenGuard(tokenProvider));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void doctorOwnVisitReceivesFinalResultsWithJoinedTaskFields() throws Exception {
        InternalActorEnvelope actor = doctorActor(50L);
        when(applicationService.getVisitFinalResults(801L, actor))
                .thenReturn(List.of(new VisitFinalResultResponse(700L, "MT700", "血常规",
                        MedicalTechTaskType.LAB_TEST, "白细胞升高", "感染可能",
                        LocalDateTime.of(2026, 12, 18, 10, 30))));

        mockMvc.perform(get("/api/internal/medical-tech/visit-cases/801/final-results")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("medical-tech.result.read", "trace-m-1"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "DOCTOR")
                        .header(InternalActorHeaders.X_ACTOR_STAFF_ID, "50")
                        .header(InternalActorHeaders.X_ACTOR_TENANT_ID, "default"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data[0].taskId").value(700))
                .andExpect(jsonPath("$.data[0].itemName").value("血常规"))
                .andExpect(jsonPath("$.data[0].taskType").value("LAB_TEST"))
                .andExpect(jsonPath("$.data[0].resultContent").value("白细胞升高"))
                .andExpect(jsonPath("$.data[0].conclusion").value("感染可能"))
                .andExpect(jsonPath("$.data[0].abnormalFlag").doesNotExist());

        verify(applicationService).getVisitFinalResults(801L, actor);
    }

    @Test
    void finalResultsWithoutResultReadScopeReturns403() throws Exception {
        mockMvc.perform(get("/api/internal/medical-tech/visit-cases/801/final-results")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("medical-tech.task.apply-payment-succeeded", "trace-m-2"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "DOCTOR")
                        .header(InternalActorHeaders.X_ACTOR_STAFF_ID, "50"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(applicationService);
    }

    @Test
    void finalResultsWithoutActorHeadersReturns403() throws Exception {
        mockMvc.perform(get("/api/internal/medical-tech/visit-cases/801/final-results")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("medical-tech.result.read", "trace-m-3")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(applicationService);
    }

    @Test
    void crossDoctorFinalResultsReturns403() throws Exception {
        InternalActorEnvelope otherDoctor = doctorActor(51L);
        when(applicationService.getVisitFinalResults(eq(801L), eq(otherDoctor)))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "医生只能读取本人就诊的检查检验结果"));

        mockMvc.perform(get("/api/internal/medical-tech/visit-cases/801/final-results")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("medical-tech.result.read", "trace-m-4"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "DOCTOR")
                        .header(InternalActorHeaders.X_ACTOR_STAFF_ID, "51")
                        .header(InternalActorHeaders.X_ACTOR_TENANT_ID, "default"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("医生只能读取本人就诊的检查检验结果"));
    }

    @Test
    void patientActorFinalResultsReturns403() throws Exception {
        when(applicationService.getVisitFinalResults(eq(801L), any(InternalActorEnvelope.class)))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "仅医生或管理员可读取就诊最终结果"));

        mockMvc.perform(get("/api/internal/medical-tech/visit-cases/801/final-results")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("medical-tech.result.read", "trace-m-5"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "PATIENT")
                        .header(InternalActorHeaders.X_ACTOR_PATIENT_ID, "100")
                        .header(InternalActorHeaders.X_ACTOR_TARGET_PATIENT_ID, "100"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private InternalActorEnvelope doctorActor(Long staffId) {
        return new InternalActorEnvelope(null, "DOCTOR", staffId, null, null, null, "default");
    }

    private String bearer(String scope, String traceId) {
        return "Bearer " + tokenProvider.generateToken("ai-service", "medical-tech-service", scope, traceId,
                null);
    }
}
