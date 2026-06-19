package com.neusoft.cloudclinic.outpatient.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.outpatient.application.OutpatientApplicationService;
import com.neusoft.cloudclinic.outpatient.domain.AiSuggestionStatus;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;
import com.neusoft.cloudclinic.outpatient.domain.SuggestionType;
import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import com.neusoft.cloudclinic.outpatient.dto.AiSuggestionDraftResponse;
import com.neusoft.cloudclinic.outpatient.dto.ConfirmMedicalOrderRequest;
import com.neusoft.cloudclinic.outpatient.dto.DiagnosisResponse;
import com.neusoft.cloudclinic.outpatient.dto.InitialConsultationResponse;
import com.neusoft.cloudclinic.outpatient.dto.MedicalOrderResponse;
import com.neusoft.cloudclinic.outpatient.dto.SaveDiagnosisRequest;
import com.neusoft.cloudclinic.outpatient.dto.SaveInitialConsultationRequest;
import com.neusoft.cloudclinic.outpatient.dto.VisitCaseResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@WebMvcTest(OutpatientController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        OutpatientController.class,
        OutpatientControllerTest.CurrentUserResolverConfig.class
})
class OutpatientControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private OutpatientApplicationService outpatientApplicationService;

    @Test
    void getVisitCaseBindsCurrentUser() throws Exception {
        when(outpatientApplicationService.getVisitCase(CurrentUserResolverConfig.DOCTOR_USER, 101L))
                .thenReturn(visitCase());

        mockMvc.perform(get("/api/outpatient/visit-cases/101")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(101));

        verify(outpatientApplicationService).getVisitCase(CurrentUserResolverConfig.DOCTOR_USER, 101L);
    }

    @Test
    void getByRegistrationBindsCurrentUser() throws Exception {
        when(outpatientApplicationService.getByRegistration(CurrentUserResolverConfig.DOCTOR_USER, 11L))
                .thenReturn(visitCase());

        mockMvc.perform(get("/api/outpatient/visit-cases/by-registration?registrationId=11")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registrationId").value(11));

        verify(outpatientApplicationService).getByRegistration(CurrentUserResolverConfig.DOCTOR_USER, 11L);
    }

    @Test
    void saveInitialBindsCurrentUser() throws Exception {
        when(outpatientApplicationService.saveInitial(eq(CurrentUserResolverConfig.DOCTOR_USER), eq(101L), any()))
                .thenReturn(new InitialConsultationResponse(201L, 101L, "头痛", "三天", "正常", 1L));

        mockMvc.perform(put("/api/outpatient/visit-cases/101/initial-consultation")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chiefComplaint\":\"头痛\",\"presentIllness\":\"三天\",\"physicalExam\":\"正常\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(201));

        verify(outpatientApplicationService).saveInitial(eq(CurrentUserResolverConfig.DOCTOR_USER), eq(101L),
                any(SaveInitialConsultationRequest.class));
    }

    @Test
    void saveDiagnosisBindsCurrentUser() throws Exception {
        when(outpatientApplicationService.saveDiagnosis(eq(CurrentUserResolverConfig.DOCTOR_USER), eq(101L), any()))
                .thenReturn(new DiagnosisResponse(301L, 101L, "R51", "头痛", true, 301L, 1L));

        mockMvc.perform(post("/api/outpatient/visit-cases/101/diagnoses")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"diagnosisCode\":\"R51\",\"diagnosisName\":\"头痛\",\"primaryDiagnosis\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(301));

        verify(outpatientApplicationService).saveDiagnosis(eq(CurrentUserResolverConfig.DOCTOR_USER), eq(101L),
                any(SaveDiagnosisRequest.class));
    }

    @Test
    void createAiSuggestionBindsCurrentUser() throws Exception {
        when(outpatientApplicationService.createAiSuggestionDraft(eq(CurrentUserResolverConfig.DOCTOR_USER),
                eq(101L), any())).thenReturn(new AiSuggestionDraftResponse(401L, 101L,
                        SuggestionType.MEDICAL_ORDER, "{\"orders\":[]}", "ai", AiSuggestionStatus.DRAFT, 1L));

        mockMvc.perform(post("/api/outpatient/visit-cases/101/ai-suggestions")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"suggestionType\":\"MEDICAL_ORDER\",\"contentJson\":\"{\\\"orders\\\":[]}\",\"source\":\"ai\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(401));

        verify(outpatientApplicationService).createAiSuggestionDraft(eq(CurrentUserResolverConfig.DOCTOR_USER),
                eq(101L), any());
    }

    @Test
    void confirmMedicalOrderBindsCurrentUser() throws Exception {
        when(outpatientApplicationService.confirmMedicalOrder(eq(CurrentUserResolverConfig.DOCTOR_USER), eq(101L),
                any(), eq("idem-order"))).thenReturn(new MedicalOrderResponse(501L, 101L, MedicalOrderType.EXAMINATION,
                        6001L, "胸部CT", 1, "必要时复查", 301L, 701L, 1L));

        mockMvc.perform(post("/api/outpatient/visit-cases/101/medical-orders/confirm")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderType\":\"EXAMINATION\",\"itemId\":6001,\"itemName\":\"胸部CT\",\"quantity\":1,\"instructions\":\"必要时复查\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(501));

        verify(outpatientApplicationService).confirmMedicalOrder(eq(CurrentUserResolverConfig.DOCTOR_USER),
                eq(101L), any(ConfirmMedicalOrderRequest.class), eq("idem-order"));
    }

    private VisitCaseResponse visitCase() {
        return new VisitCaseResponse(101L, "VIS101", 11L, 501L, 12L, "全科门诊",
                21L, 301L, "医生A", LocalDate.of(2026, 6, 17), 701L,
                VisitCaseStatus.WAITING, 1L);
    }

    @TestConfiguration
    static class CurrentUserResolverConfig implements WebMvcConfigurer {
        static final String DOCTOR_TOKEN = "Bearer doctor-token";
        static final CurrentUserInfo DOCTOR_USER = new CurrentUserInfo(
                2L, "DOCTOR", Set.of("DOCTOR"), null, 301L, 12L, 21L, "default", 0L, 0L);

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(CurrentUser.class)
                            && parameter.getParameterType().equals(CurrentUserInfo.class);
                }

                @Override
                public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                        NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                    HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
                    if (request != null && DOCTOR_TOKEN.equals(request.getHeader("Authorization"))) {
                        return DOCTOR_USER;
                    }
                    return null;
                }
            });
        }
    }
}
