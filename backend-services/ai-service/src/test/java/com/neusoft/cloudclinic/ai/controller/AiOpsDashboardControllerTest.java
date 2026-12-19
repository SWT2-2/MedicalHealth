package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.neusoft.cloudclinic.ai.application.AiOpsDashboardService;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.config.LangChainSidecarProperties;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * HTTP + aggregation acceptance test for {@code GET /api/ai/ops/dashboard}.
 *
 * <p>The controller is served by the real {@link AiOpsDashboardService}: only the two JPA
 * repositories, the catalog client and the MCP tool provider are replaced, so the complete
 * aggregation structure, the catalog degradation and the zero-row rate math are produced by the
 * production code path and not by a stubbed response.</p>
 */
@WebMvcTest(AiOpsDashboardController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        AiOpsDashboardController.class,
        AiOpsDashboardService.class,
        GlobalExceptionHandler.class,
        AiOpsDashboardControllerTest.CurrentUserResolverConfig.class,
        AiOpsDashboardControllerTest.GovernanceBeansConfig.class
})
@TestPropertySource(properties = {
        "spring.ai.mcp.server.enabled=true",
        "cloudclinic.ai.langchain-sidecar.enabled=true"
})
@ExtendWith(OutputCaptureExtension.class)
class AiOpsDashboardControllerTest {

    private static final String ADMIN_TOKEN = "Bearer admin-token";
    private static final String ROOT_TOKEN = "Bearer root-token";
    private static final String PATIENT_TOKEN = "Bearer patient-token";
    private static final String DOCTOR_TOKEN = "Bearer doctor-token";

    private static final String FORBIDDEN_MESSAGE = "only ADMIN or ROOT roles can read the AI ops dashboard";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AiInteractionRecordRepository recordRepository;

    @MockitoBean
    private AiDrugSafetyRuleRepository drugSafetyRuleRepository;

    @MockitoBean
    private AiCatalogClient aiCatalogClient;

    @MockitoBean
    private ToolCallbackProvider toolCallbackProvider;

    @BeforeEach
    void mcpServerPublishesTwoReadOnlyTools() {
        when(toolCallbackProvider.getToolCallbacks())
                .thenReturn(new ToolCallback[] {mock(ToolCallback.class), mock(ToolCallback.class)});
    }

    @Test
    void adminReceivesTheCompleteAggregatedDashboard() throws Exception {
        when(recordRepository.findAll()).thenReturn(seededRecords());
        when(drugSafetyRuleRepository.findByEnabledTrueOrderByRuleCodeAsc()).thenReturn(seededRules());
        when(aiCatalogClient.listDepartments("trace-ops-admin")).thenReturn(List.of(
                new AiCatalogClient.Department(2L, "DEP-002", "儿科", "CLINICAL", "门诊二楼", true, "小儿", "ACTIVE"),
                new AiCatalogClient.Department(5L, "DEP-005", "呼吸内科", "CLINICAL", null, true, null, "ACTIVE")));

        String body = mockMvc.perform(get("/api/ai/ops/dashboard")
                        .header("Authorization", ADMIN_TOKEN)
                        .header("X-Trace-Id", "trace-ops-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                // mode / status summary: 7 records, 4 SPRING_AI, 3 DEGRADED, 1 FAILED, 2 RAG hits
                .andExpect(jsonPath("$.data.modeAndStatusSummary.totalCalls").value(7))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.springAiCalls").value(4))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.degradedCalls").value(3))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.failedCalls").value(1))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.ragHitCount").value(2))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.ragHitRate").value(28.6))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.degradedRate").value(42.9))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.successRate").value(85.7))
                // every AiScenario is always present, with its Chinese label and real counters
                .andExpect(jsonPath("$.data.scenarioDistribution.length()")
                        .value(AiScenario.values().length))
                .andExpect(jsonPath("$.data.scenarioDistribution[?(@.scenario == 'TRIAGE')].label")
                        .value(contains("智能分诊")))
                .andExpect(jsonPath("$.data.scenarioDistribution[?(@.scenario == 'TRIAGE')].count")
                        .value(contains(2)))
                .andExpect(jsonPath("$.data.scenarioDistribution[?(@.scenario == 'TRIAGE')].degradedCount")
                        .value(contains(1)))
                .andExpect(jsonPath("$.data.scenarioDistribution[?(@.scenario == 'PRESCRIPTION_REVIEW')].count")
                        .value(contains(3)))
                .andExpect(jsonPath(
                        "$.data.scenarioDistribution[?(@.scenario == 'PRESCRIPTION_REVIEW')].degradedCount")
                        .value(contains(1)))
                .andExpect(jsonPath(
                        "$.data.scenarioDistribution[?(@.scenario == 'MEDICAL_RECORD_ASSISTANT')].degradedCount")
                        .value(contains(1)))
                // enabled drug safety rules by level (HIGH + CRITICAL share the high bucket)
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.highRuleCount").value(2))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.mediumRuleCount").value(1))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.lowRuleCount").value(1))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.totalRuleCount").value(4))
                // prescription review riskLevel parsed out of resultJson, broken JSON ignored
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.prescriptionReviewHighCount").value(1))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.prescriptionReviewMediumCount").value(1))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.prescriptionReviewLowCount").value(1))
                // live governance state: both AI clients are always visible
                .andExpect(jsonPath("$.data.governanceStatus.circuitBreakers[?(@.name == 'deepseekAi')].state")
                        .value(contains("CLOSED")))
                .andExpect(jsonPath("$.data.governanceStatus.circuitBreakers[?(@.name == 'deepseekAi')].failureRate")
                        .value(contains(0.0)))
                .andExpect(jsonPath("$.data.governanceStatus.circuitBreakers[?(@.name == 'deepseekAi')].bufferedCalls")
                        .value(contains(0)))
                .andExpect(jsonPath("$.data.governanceStatus.circuitBreakers[?(@.name == 'langchainSidecar')].state")
                        .value(contains("CLOSED")))
                .andExpect(jsonPath("$.data.governanceStatus.rateLimiters[?(@.name == 'deepseekAi')].name")
                        .value(contains("deepseekAi")))
                .andExpect(jsonPath("$.data.governanceStatus.rateLimiters[?(@.name == 'langchainSidecar')].name")
                        .value(contains("langchainSidecar")))
                .andExpect(jsonPath("$.data.governanceStatus.mcpServerEnabled").value(true))
                .andExpect(jsonPath("$.data.governanceStatus.mcpToolCount").value(2))
                .andExpect(jsonPath("$.data.governanceStatus.langchainSidecarEnabled").value(true))
                // catalog-service departments mapped onto the chart contract
                .andExpect(jsonPath("$.data.departmentSummary.catalogAvailable").value(true))
                .andExpect(jsonPath("$.data.departmentSummary.totalDepartments").value(2))
                .andExpect(jsonPath("$.data.departmentSummary.departments[0].id").value(2))
                .andExpect(jsonPath("$.data.departmentSummary.departments[0].code").value("DEP-002"))
                .andExpect(jsonPath("$.data.departmentSummary.departments[0].name").value("儿科"))
                .andExpect(jsonPath("$.data.departmentSummary.departments[1].name").value("呼吸内科"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        // generatedAt is a real ISO instant, not an empty placeholder
        assertThat(Instant.parse(JsonPath.read(body, "$.data.generatedAt"))).isNotNull();
        verify(aiCatalogClient).listDepartments("trace-ops-admin");
        System.out.println("ai-ops-dashboard admin normal-path: totalCalls=7 springAi=4 degraded=3 failed=1 "
                + "ragHitRate=28.6 degradedRate=42.9 successRate=85.7 mcpToolCount=2 departments=2");
    }

    @Test
    void rootReceivesTheSameAggregatedDashboard() throws Exception {
        when(recordRepository.findAll()).thenReturn(List.of(
                record(AiScenario.MEDICAL_RECORD_ASSISTANT, AiCallMode.DIRECT_TOOL, AiCallStatus.SUCCEEDED, false, null),
                record(AiScenario.TRIAGE, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED, true, null)));

        mockMvc.perform(get("/api/ai/ops/dashboard")
                        .header("Authorization", ROOT_TOKEN)
                        .header("X-Trace-Id", "trace-ops-root"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.totalCalls").value(1))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.springAiCalls").value(1))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.ragHitRate").value(100.0))
                .andExpect(jsonPath("$.data.departmentSummary.catalogAvailable").value(true));

        verify(aiCatalogClient).listDepartments("trace-ops-root");
        System.out.println("ai-ops-dashboard root normal-path: totalCalls=1 ragHitRate=100.0");
    }

    @Test
    void patientDoctorAndAnonymousAreRejectedWith403() throws Exception {
        for (String token : List.of(PATIENT_TOKEN, DOCTOR_TOKEN)) {
            mockMvc.perform(get("/api/ai/ops/dashboard").header("Authorization", token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
        }
        // Dirty input: no principal at all must not be read as an administrator.
        mockMvc.perform(get("/api/ai/ops/dashboard"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));

        verifyNoInteractions(recordRepository, drugSafetyRuleRepository, aiCatalogClient);
        System.out.println("ai-ops-dashboard anomaly: PATIENT/DOCTOR/anon -> httpStatus=403, code=FORBIDDEN, "
                + "message=" + FORBIDDEN_MESSAGE);
    }

    @Test
    void unreachableCatalogServiceDegradesToCatalogAvailableFalse(CapturedOutput output) throws Exception {
        when(recordRepository.findAll()).thenReturn(List.of(
                record(AiScenario.TRIAGE, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED, false, null)));
        when(drugSafetyRuleRepository.findByEnabledTrueOrderByRuleCodeAsc()).thenReturn(List.of());
        when(aiCatalogClient.listDepartments("trace-ops-down"))
                .thenThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                        "catalog-service 调用失败：HTTP 500"));

        mockMvc.perform(get("/api/ai/ops/dashboard")
                        .header("Authorization", ADMIN_TOKEN)
                        .header("X-Trace-Id", "trace-ops-down"))
                // the dashboard still answers 200 instead of propagating a 503
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.totalCalls").value(1))
                .andExpect(jsonPath("$.data.departmentSummary.catalogAvailable").value(false))
                .andExpect(jsonPath("$.data.departmentSummary.totalDepartments").value(0))
                .andExpect(jsonPath("$.data.departmentSummary.departments.length()").value(0));

        assertThat(output).contains("AI ops dashboard degraded")
                .contains("trace-ops-down");
        System.out.println("ai-ops-dashboard degradation: catalogService unreachable -> httpStatus=200, "
                + "catalogAvailable=false, totalDepartments=0, departments=[]");
    }

    @Test
    void emptyDatabaseYieldsZeroRatesWithoutDivisionByZero() throws Exception {
        when(recordRepository.findAll()).thenReturn(List.of());
        when(drugSafetyRuleRepository.findByEnabledTrueOrderByRuleCodeAsc()).thenReturn(List.of());
        when(aiCatalogClient.listDepartments("trace-ops-empty")).thenReturn(List.of());

        mockMvc.perform(get("/api/ai/ops/dashboard")
                        .header("Authorization", ADMIN_TOKEN)
                        .header("X-Trace-Id", "trace-ops-empty"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.totalCalls").value(0))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.springAiCalls").value(0))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.degradedCalls").value(0))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.failedCalls").value(0))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.ragHitCount").value(0))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.ragHitRate").value(0.0))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.degradedRate").value(0.0))
                .andExpect(jsonPath("$.data.modeAndStatusSummary.successRate").value(0.0))
                .andExpect(jsonPath("$.data.scenarioDistribution.length()")
                        .value(AiScenario.values().length))
                .andExpect(jsonPath("$.data.scenarioDistribution[?(@.count == 0)]").isNotEmpty())
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.highRuleCount").value(0))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.mediumRuleCount").value(0))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.lowRuleCount").value(0))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.totalRuleCount").value(0))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.prescriptionReviewHighCount").value(0))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.prescriptionReviewMediumCount").value(0))
                .andExpect(jsonPath("$.data.drugSafetyRiskDistribution.prescriptionReviewLowCount").value(0))
                .andExpect(jsonPath("$.data.departmentSummary.catalogAvailable").value(true))
                .andExpect(jsonPath("$.data.departmentSummary.totalDepartments").value(0));

        System.out.println("ai-ops-dashboard empty database: totalCalls=0 ragHitRate=0.0 degradedRate=0.0 "
                + "successRate=0.0 (no ArithmeticException)");
    }

    /** Seven real interaction rows covering every aggregation branch. */
    private static List<AiInteractionRecord> seededRecords() {
        List<AiInteractionRecord> records = new ArrayList<>();
        records.add(record(AiScenario.TRIAGE, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED, true, null));
        records.add(record(AiScenario.TRIAGE, AiCallMode.DEGRADED, AiCallStatus.DEGRADED, false, null));
        records.add(record(AiScenario.PRESCRIPTION_REVIEW, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED, true,
                "{\"riskLevel\":\"HIGH\"}"));
        // A truncated / non-JSON result must not break the dashboard.
        records.add(record(AiScenario.PRESCRIPTION_REVIEW, AiCallMode.SPRING_AI, AiCallStatus.FAILED, false,
                "not-a-json-document"));
        records.add(record(AiScenario.PRESCRIPTION_ASSISTANT, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED, false,
                "{\"riskLevel\":\"MEDIUM\"}"));
        // A HIGH risk on a non-prescription scenario must never enter the prescription counters.
        records.add(record(AiScenario.MEDICAL_RECORD_ASSISTANT, AiCallMode.DEGRADED, AiCallStatus.DEGRADED, false,
                "{\"riskLevel\":\"HIGH\"}"));
        records.add(record(AiScenario.PRESCRIPTION_REVIEW, AiCallMode.DEGRADED, AiCallStatus.DEGRADED, false,
                "{\"riskLevel\":\"LOW\"}"));
        return records;
    }

    private static List<AiDrugSafetyRule> seededRules() {
        return List.of(
                rule("DS-ALLERGY-001", DrugRiskLevel.CRITICAL, true),
                rule("DS-DDI-001", DrugRiskLevel.HIGH, true),
                rule("DS-ALLERGY-002", DrugRiskLevel.MEDIUM, true),
                rule("DS-DDI-002", DrugRiskLevel.LOW, true),
                // Disabled rules must not be counted as active governance surface.
                rule("DS-DDI-DISABLED", DrugRiskLevel.HIGH, false));
    }

    private static AiInteractionRecord record(AiScenario scenario, AiCallMode mode, AiCallStatus status,
            boolean ragHit, String resultJson) {
        AiInteractionRecord record = new AiInteractionRecord();
        record.setRecordNo("AIR-TEST-" + scenario.name());
        record.setScenario(scenario);
        record.setPromptVersion("v-test");
        record.setMode(mode);
        record.setStatus(status);
        record.setRagHit(ragHit);
        record.setResultJson(resultJson);
        return record;
    }

    private static AiDrugSafetyRule rule(String ruleCode, DrugRiskLevel riskLevel, boolean enabled) {
        AiDrugSafetyRule rule = new AiDrugSafetyRule();
        rule.setRuleCode(ruleCode);
        rule.setRuleType("DUPLICATE_THERAPY");
        rule.setGenericNameA("测试药品");
        rule.setRiskLevel(riskLevel);
        rule.setWarningMessage("测试规则");
        rule.setEnabled(enabled);
        return rule;
    }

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
                        case ADMIN_TOKEN -> user(1001L, "ADMIN");
                        case ROOT_TOKEN -> user(1002L, "ROOT");
                        case PATIENT_TOKEN -> user(2001L, "PATIENT");
                        case DOCTOR_TOKEN -> user(3001L, "DOCTOR");
                        default -> null;
                    };
                }
            });
        }

        private CurrentUserInfo user(Long accountId, String role) {
            return new CurrentUserInfo(accountId, role, Set.of(role), null, null, null, null, "default", 1L, 1L);
        }
    }

    /** Real Resilience4j registries so the governance block reflects genuine metrics. */
    @Configuration
    @EnableConfigurationProperties(LangChainSidecarProperties.class)
    static class GovernanceBeansConfig {

        @Bean
        CircuitBreakerRegistry circuitBreakerRegistry() {
            return CircuitBreakerRegistry.ofDefaults();
        }

        @Bean
        RateLimiterRegistry rateLimiterRegistry() {
            return RateLimiterRegistry.ofDefaults();
        }
    }
}
