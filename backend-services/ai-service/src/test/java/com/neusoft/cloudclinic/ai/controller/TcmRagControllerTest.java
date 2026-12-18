package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.TcmCatalogMappingRegistry;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * HTTP acceptance test for the read-only {@code /api/ai/rag/**} endpoints: doctor/pharmacist
 * default sections, role-based denial, non-herb 404 and sidecar degradation.
 */
@WebMvcTest(TcmRagController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        TcmRagController.class,
        GlobalExceptionHandler.class,
        TcmRagControllerTest.CurrentUserResolverConfig.class,
        TcmRagControllerTest.MappingConfig.class
})
@ExtendWith(SpringExtension.class)
class TcmRagControllerTest {

    private static final String DOCTOR_TOKEN = "Bearer doctor-token";
    private static final String PHARMACIST_TOKEN = "Bearer pharmacist-token";
    private static final String PATIENT_TOKEN = "Bearer patient-token";
    private static final String ADMIN_TOKEN = "Bearer admin-token";
    private static final String ROOT_TOKEN = "Bearer root-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RagSidecarClient ragSidecarClient;

    @Test
    void doctorDefaultsToNoteAndUsageSections() throws Exception {
        when(ragSidecarClient.herbSections(eq("川贝母"), isNull(), eq(List.of("注意", "用法与用量")),
                eq("trace-rag-doctor"))).thenReturn(Optional.of(herbSectionsResponse()));

        String body = mockMvc.perform(get("/api/ai/rag/medicines/1101/monograph")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("X-Trace-Id", "trace-rag-doctor"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.medicineId").value(1101))
                .andExpect(jsonPath("$.data.medicineCode").value("MED-TCM-001"))
                .andExpect(jsonPath("$.data.role").value("DOCTOR"))
                .andExpect(jsonPath("$.data.requestedSections[0]").value("注意"))
                .andExpect(jsonPath("$.data.requestedSections[1]").value("用法与用量"))
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].citationId").value("section-0048-008"))
                .andExpect(jsonPath("$.data.items[0].section").value("注意"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        verify(ragSidecarClient).herbSections(eq("川贝母"), isNull(), eq(List.of("注意", "用法与用量")),
                eq("trace-rag-doctor"));
        System.out.println("tcm-rag doctor monograph: httpStatus=200, role=DOCTOR, sections="
                + List.of("注意", "用法与用量") + ", items=" + (body.contains("section-0048-008") ? 2 : 0));
    }

    @Test
    void pharmacistDefaultsToStorageAppearanceAndIdentificationSections() throws Exception {
        when(ragSidecarClient.herbSections(eq("川贝母"), isNull(), eq(List.of("贮藏", "性状", "鉴别")),
                eq("trace-rag-pharmacist"))).thenReturn(Optional.of(herbSectionsResponse()));

        mockMvc.perform(get("/api/ai/rag/medicines/1101/monograph")
                        .header("Authorization", PHARMACIST_TOKEN)
                        .header("X-Trace-Id", "trace-rag-pharmacist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("PHARMACIST"))
                .andExpect(jsonPath("$.data.requestedSections[0]").value("贮藏"))
                .andExpect(jsonPath("$.data.requestedSections[1]").value("性状"))
                .andExpect(jsonPath("$.data.requestedSections[2]").value("鉴别"));

        verify(ragSidecarClient).herbSections(eq("川贝母"), isNull(), eq(List.of("贮藏", "性状", "鉴别")),
                eq("trace-rag-pharmacist"));
        System.out.println("tcm-rag pharmacist monograph: httpStatus=200, role=PHARMACIST, sections="
                + List.of("贮藏", "性状", "鉴别"));
    }

    @Test
    void explicitRoleQuerySelectsTheDefaultSectionPreset() throws Exception {
        when(ragSidecarClient.herbSections(eq("川贝母"), isNull(), eq(List.of("贮藏", "性状", "鉴别")),
                eq("trace-rag-doctor-pharmacist-view"))).thenReturn(Optional.of(herbSectionsResponse()));

        mockMvc.perform(get("/api/ai/rag/medicines/1101/monograph")
                        .param("role", "PHARMACIST")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("X-Trace-Id", "trace-rag-doctor-pharmacist-view"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("PHARMACIST"))
                .andExpect(jsonPath("$.data.requestedSections[0]").value("贮藏"));
    }

    @Test
    void patientAndDoctorLosePrivilegeWith403() throws Exception {
        mockMvc.perform(get("/api/ai/rag/medicines/1101/monograph")
                        .header("Authorization", PATIENT_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value(TcmRagController.MONOGRAPH_FORBIDDEN_MESSAGE));

        // The status endpoint is admin-only; a doctor is a dirty caller too.
        mockMvc.perform(get("/api/ai/rag/status")
                        .header("Authorization", DOCTOR_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value(TcmRagController.STATUS_FORBIDDEN_MESSAGE));

        // No principal at all must never be read as a clinician.
        mockMvc.perform(get("/api/ai/rag/medicines/1101/monograph"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(ragSidecarClient);
        System.out.println("tcm-rag anomaly: PATIENT monograph -> 403, DOCTOR /status -> 403, "
                + "anonymous -> 403, message=" + TcmRagController.MONOGRAPH_FORBIDDEN_MESSAGE + " / "
                + TcmRagController.STATUS_FORBIDDEN_MESSAGE);
    }

    @Test
    void nonHerbMedicineIdReturnsExplicit404InsteadOf500() throws Exception {
        mockMvc.perform(get("/api/ai/rag/medicines/9999/monograph")
                        .header("Authorization", DOCTOR_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value(TcmRagController.NOT_HERB_MESSAGE_PREFIX + "9999"));

        verifyNoInteractions(ragSidecarClient);
        System.out.println("tcm-rag non-herb anomaly: medicineId=9999 -> httpStatus=404, code=NOT_FOUND, message="
                + TcmRagController.NOT_HERB_MESSAGE_PREFIX + "9999");
    }

    @Test
    void sidecarUnavailableDegradesTo200WithEmptyItemsAndHint() throws Exception {
        when(ragSidecarClient.herbSections(eq("川贝母"), isNull(), eq(List.of("注意", "用法与用量")), any()))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/api/ai/rag/medicines/1101/monograph")
                        .header("Authorization", DOCTOR_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.message").value(TcmRagController.SIDECAR_UNAVAILABLE_MESSAGE))
                .andExpect(jsonPath("$.data.items.length()").value(0));
        System.out.println("tcm-rag degradation: sidecar empty -> httpStatus=200, available=false, items=[]");
    }

    @Test
    void adminReadsSidecarStatusIncludingRetrievalModeAndHealth() throws Exception {
        when(ragSidecarClient.isEnabled()).thenReturn(true);
        when(ragSidecarClient.baseUrl()).thenReturn("http://127.0.0.1:8121");
        when(ragSidecarClient.health("trace-rag-status")).thenReturn(Optional.of(
                new RagSidecarClient.HealthResponse("UP", "BM25_ONLY", "中国药典 2025 年版一部", 613, 7408,
                        false)));

        String body = mockMvc.perform(get("/api/ai/rag/status")
                        .header("Authorization", ADMIN_TOKEN)
                        .header("X-Trace-Id", "trace-rag-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.retrievalMode").value("BM25_ONLY"))
                .andExpect(jsonPath("$.data.herbCount").value(613))
                .andExpect(jsonPath("$.data.sectionCount").value(7408))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).contains("BM25_ONLY");
        verify(ragSidecarClient).health("trace-rag-status");
        System.out.println("tcm-rag status: admin -> httpStatus=200, status=UP, retrievalMode=BM25_ONLY, "
                + "herbs=613, sections=7408");
    }

    private RagSidecarClient.HerbSectionsResponse herbSectionsResponse() {
        return new RagSidecarClient.HerbSectionsResponse("川贝母", null, "BM25_ONLY", 2, List.of(
                new RagSidecarClient.SectionItem("section-0048-008", "中国药典 2025 年版一部", "川贝母", null,
                        "药材", "注意", 60, "不宜与川附同用"),
                new RagSidecarClient.SectionItem("section-0048-007", "中国药典 2025 年版一部", "川贝母", null,
                        "药材", "用法与用量", 60, "3～9g")));
    }

    @Configuration
    static class CurrentUserResolverConfig implements WebMvcConfigurer {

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
                    if (request == null || request.getHeader("Authorization") == null) {
                        return null;
                    }
                    return switch (request.getHeader("Authorization")) {
                        case DOCTOR_TOKEN -> user(3001L, "DOCTOR");
                        case PHARMACIST_TOKEN -> user(3101L, "PHARMACIST");
                        case PATIENT_TOKEN -> user(2001L, "PATIENT");
                        case ADMIN_TOKEN -> user(1001L, "ADMIN");
                        case ROOT_TOKEN -> user(1002L, "ROOT");
                        default -> null;
                    };
                }

                private CurrentUserInfo user(Long accountId, String role) {
                    return new CurrentUserInfo(accountId, role, Set.of(role), null, null, null, null,
                            "default", 1L, 1L);
                }
            });
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MappingConfig {

        @Bean
        TcmCatalogMappingRegistry tcmCatalogMappingRegistry() {
            return new TcmCatalogMappingRegistry(new ObjectMapper());
        }
    }
}
