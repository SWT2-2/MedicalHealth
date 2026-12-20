package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.LangChainSidecarProperties;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiAnomalyDetectionResponse;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class AiOpsAnomalyDetectionServiceTest {

    @Mock
    private AiInteractionRecordRepository recordRepository;
    @Mock
    private AiDrugSafetyRuleRepository drugSafetyRuleRepository;
    @Mock
    private ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistryProvider;
    @Mock
    private ObjectProvider<RateLimiterRegistry> rateLimiterRegistryProvider;
    @Mock
    private ObjectProvider<ToolCallbackProvider> toolCallbackProvider;
    @Mock
    private ObjectProvider<RagSidecarClient> ragSidecarClientProvider;
    @Mock
    private AiCatalogClient aiCatalogClient;

    private AiOpsDashboardService service;

    @BeforeEach
    void setUp() {
        service = new AiOpsDashboardService(recordRepository, drugSafetyRuleRepository,
                circuitBreakerRegistryProvider, rateLimiterRegistryProvider, toolCallbackProvider,
                new LangChainSidecarProperties(), ragSidecarClientProvider, false,
                "http://127.0.0.1:8121", false, aiCatalogClient, new ObjectMapper());
    }

    @Test
    void emptyDatabaseFallsBackToLowRiskWithNoAnomalies() {
        when(recordRepository.findAll()).thenReturn(List.of());

        AiAnomalyDetectionResponse response = service.getAnomalyDetection();

        assertThat(Instant.parse(response.generatedAt())).isNotNull();
        assertThat(response.overallRiskLevel()).isEqualTo("LOW");
        assertThat(response.anomalyCount()).isZero();
        assertThat(response.anomalies()).isEmpty();
        verifyNoInteractions(aiCatalogClient);
    }

    @Test
    void degradedCallsAndHighRiskPrescriptionsAreDetected() {
        when(recordRepository.findAll()).thenReturn(List.of(
                record(AiScenario.PRESCRIPTION_REVIEW, AiCallMode.DEGRADED, AiCallStatus.DEGRADED,
                        "{\"riskLevel\":\"HIGH\"}"),
                record(AiScenario.PRESCRIPTION_REVIEW, AiCallMode.DEGRADED, AiCallStatus.DEGRADED,
                        "{\"riskLevel\":\"CRITICAL\"}"),
                record(AiScenario.TRIAGE, AiCallMode.SPRING_AI, AiCallStatus.FAILED, null),
                record(AiScenario.TRIAGE, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED, null)));

        AiAnomalyDetectionResponse response = service.getAnomalyDetection();

        assertThat(response.overallRiskLevel()).isEqualTo("HIGH");
        assertThat(response.anomalyCount()).isEqualTo(response.anomalies().size()).isGreaterThanOrEqualTo(3);
        assertThat(response.anomalies())
                .extracting(AiAnomalyDetectionResponse.Anomaly::code)
                .contains("AI_DEGRADATION_RATE_HIGH", "AI_FAILED_CALL_RATE_MEDIUM",
                        "HIGH_RISK_PRESCRIPTION_INTERCEPTION");
        assertThat(response.anomalies())
                .filteredOn(anomaly -> anomaly.code().equals("AI_DEGRADATION_RATE_HIGH"))
                .singleElement()
                .satisfies(anomaly -> {
                    assertThat(anomaly.severity()).isEqualTo("HIGH");
                    assertThat(anomaly.observedValue()).isEqualTo("50.0%");
                });
    }

    @Test
    void openCircuitBreakerIsReportedAsHighRiskEvenWithoutCalls() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
        registry.circuitBreaker("deepseekAi").transitionToOpenState();
        when(circuitBreakerRegistryProvider.getIfAvailable()).thenReturn(registry);
        when(recordRepository.findAll()).thenReturn(List.of());

        AiAnomalyDetectionResponse response = service.getAnomalyDetection();

        assertThat(response.overallRiskLevel()).isEqualTo("HIGH");
        assertThat(response.anomalies())
                .extracting(AiAnomalyDetectionResponse.Anomaly::code)
                .containsExactly("AI_CIRCUIT_BREAKER_OPEN");
    }

    private AiInteractionRecord record(AiScenario scenario, AiCallMode mode, AiCallStatus status,
            String resultJson) {
        AiInteractionRecord record = new AiInteractionRecord();
        record.setRecordNo("AIR-ANOMALY");
        record.setScenario(scenario);
        record.setMode(mode);
        record.setStatus(status);
        record.setResultJson(resultJson);
        return record;
    }
}
