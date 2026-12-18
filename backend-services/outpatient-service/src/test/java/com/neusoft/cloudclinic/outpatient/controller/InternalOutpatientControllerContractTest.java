package com.neusoft.cloudclinic.outpatient.controller;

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
import com.neusoft.cloudclinic.outpatient.application.OutpatientApplicationService;
import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import com.neusoft.cloudclinic.outpatient.dto.ClinicalBundleResponse;
import com.neusoft.cloudclinic.outpatient.security.ServiceTokenGuard;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalOutpatientControllerContractTest {

    private final OutpatientApplicationService outpatientApplicationService =
            mock(OutpatientApplicationService.class);
    private ServiceTokenProvider tokenProvider;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("outpatient-contract-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        InternalOutpatientController controller = new InternalOutpatientController(
                outpatientApplicationService, new ServiceTokenGuard(tokenProvider));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void doctorOwnVisitReceivesClinicalBundle() throws Exception {
        InternalActorEnvelope actor = doctorActor(50L);
        when(outpatientApplicationService.getClinicalBundle(1L, actor))
                .thenReturn(new ClinicalBundleResponse(1L, 100L, "张三", 50L, 30L,
                        VisitCaseStatus.IN_CONSULTATION,
                        new ClinicalBundleResponse.InitialConsultationSummary("咳嗽", "干咳三天", "咽部充血"),
                        List.of(new ClinicalBundleResponse.DiagnosisSummary("J06.900", "急性上呼吸道感染", true)),
                        List.of(new ClinicalBundleResponse.MedicalOrderSummary(
                                com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType.LAB_TEST,
                                "血常规", 1, "空腹"))));

        mockMvc.perform(get("/api/internal/outpatient/visit-cases/1/clinical-bundle")
                        .header(HttpHeaders.AUTHORIZATION, bearer("outpatient.clinical.read", "trace-o-1"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "DOCTOR")
                        .header(InternalActorHeaders.X_ACTOR_STAFF_ID, "50")
                        .header(InternalActorHeaders.X_ACTOR_TENANT_ID, "default"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.visitCaseId").value(1))
                .andExpect(jsonPath("$.data.patientName").value("张三"))
                .andExpect(jsonPath("$.data.initialConsultation.chiefComplaint").value("咳嗽"))
                .andExpect(jsonPath("$.data.diagnoses[0].diagnosisCode").value("J06.900"))
                .andExpect(jsonPath("$.data.medicalOrders[0].itemName").value("血常规"));

        verify(outpatientApplicationService).getClinicalBundle(1L, actor);
    }

    @Test
    void clinicalBundleWithoutClinicalReadScopeReturns403() throws Exception {
        mockMvc.perform(get("/api/internal/outpatient/visit-cases/1/clinical-bundle")
                        .header(HttpHeaders.AUTHORIZATION, bearer("outpatient.visit.read", "trace-o-2"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "DOCTOR")
                        .header(InternalActorHeaders.X_ACTOR_STAFF_ID, "50"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(outpatientApplicationService);
    }

    @Test
    void clinicalBundleWithoutActorHeadersReturns403() throws Exception {
        mockMvc.perform(get("/api/internal/outpatient/visit-cases/1/clinical-bundle")
                        .header(HttpHeaders.AUTHORIZATION, bearer("outpatient.clinical.read", "trace-o-3")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(outpatientApplicationService);
    }

    @Test
    void crossDoctorClinicalBundleReturns403() throws Exception {
        InternalActorEnvelope otherDoctor = doctorActor(51L);
        when(outpatientApplicationService.getClinicalBundle(eq(1L), eq(otherDoctor)))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "医生只能读取本人就诊的临床数据"));

        mockMvc.perform(get("/api/internal/outpatient/visit-cases/1/clinical-bundle")
                        .header(HttpHeaders.AUTHORIZATION, bearer("outpatient.clinical.read", "trace-o-4"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "DOCTOR")
                        .header(InternalActorHeaders.X_ACTOR_STAFF_ID, "51")
                        .header(InternalActorHeaders.X_ACTOR_TENANT_ID, "default"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("医生只能读取本人就诊的临床数据"));
    }

    @Test
    void patientActorReturns403() throws Exception {
        when(outpatientApplicationService.getClinicalBundle(eq(1L), any(InternalActorEnvelope.class)))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "仅医生或管理员可读取就诊临床数据"));

        mockMvc.perform(get("/api/internal/outpatient/visit-cases/1/clinical-bundle")
                        .header(HttpHeaders.AUTHORIZATION, bearer("outpatient.clinical.read", "trace-o-5"))
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "PATIENT")
                        .header(InternalActorHeaders.X_ACTOR_PATIENT_ID, "100")
                        .header(InternalActorHeaders.X_ACTOR_TARGET_PATIENT_ID, "100"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("仅医生或管理员可读取就诊临床数据"));
    }

    private InternalActorEnvelope doctorActor(Long staffId) {
        return new InternalActorEnvelope(null, "DOCTOR", staffId, null, null, null, "default");
    }

    private String bearer(String scope, String traceId) {
        return "Bearer " + tokenProvider.generateToken("ai-service", "outpatient-service", scope, traceId, null);
    }
}
