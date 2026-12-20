package com.neusoft.cloudclinic.ai.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.LangChainSidecarProperties;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse;
import com.neusoft.cloudclinic.ai.dto.AiAnomalyDetectionResponse;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.CircuitBreakerStat;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.DepartmentItem;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.DepartmentSummary;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.DrugSafetyRiskDistribution;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.GovernanceStatus;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.ModeAndStatusSummary;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.RateLimiterStat;
import com.neusoft.cloudclinic.ai.dto.RagSidecarStatusResponse;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse.ScenarioStat;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Read-only aggregation behind the AI operations cockpit ({@code GET /api/ai/ops/dashboard}).
 *
 * <p>The service composes four already-existing sources and never invents a number:</p>
 * <ul>
 *   <li>every persisted {@code ai_interaction_record} for the mode/status, scenario and prescription
 *       risk counters;</li>
 *   <li>the enabled {@code ai_drug_safety_rule} rows for the DDI rule distribution;</li>
 *   <li>the live Resilience4j registries, the MCP tool callback providers and the LangGraph sidecar
 *       switch for the governance block;</li>
 *   <li>{@link AiCatalogClient#listDepartments(String)} for the department chart.</li>
 * </ul>
 *
 * <p>Two robustness rules are part of the contract: a zero-row database must yield {@code 0.0}
 * percentages instead of a division by zero, and an unreachable catalog-service must degrade to
 * {@code catalogAvailable=false} with an empty list instead of a 500.</p>
 */
@Service
public class AiOpsDashboardService {

    private static final Logger log = LoggerFactory.getLogger(AiOpsDashboardService.class);

    /** Circuit breakers the dashboard must always show, even before the first call is recorded. */
    private static final String DEEPSEEK_CIRCUIT_BREAKER = "deepseekAi";
    private static final String SIDECAR_CIRCUIT_BREAKER = "langchainSidecar";
    private static final String RAG_SIDECAR_CIRCUIT_BREAKER = "ragSidecar";

    /** Rate limiters the dashboard must always show, even before the first call is recorded. */
    private static final String DEEPSEEK_RATE_LIMITER = "deepseekAi";
    private static final String SIDECAR_RATE_LIMITER = "langchainSidecar";
    private static final String RAG_SIDECAR_RATE_LIMITER = "ragSidecar";

    /** Scenarios whose interaction records carry the prescription review {@code riskLevel}. */
    private static final Set<AiScenario> PRESCRIPTION_SCENARIOS =
            Set.of(AiScenario.PRESCRIPTION_ASSISTANT, AiScenario.PRESCRIPTION_REVIEW);

    private static final int PERCENT_SCALE = 1;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private static final Map<AiScenario, String> SCENARIO_LABELS = scenarioLabels();

    private final AiInteractionRecordRepository recordRepository;
    private final AiDrugSafetyRuleRepository drugSafetyRuleRepository;
    private final ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistryProvider;
    private final ObjectProvider<RateLimiterRegistry> rateLimiterRegistryProvider;
    private final ObjectProvider<ToolCallbackProvider> toolCallbackProvider;
    private final LangChainSidecarProperties langChainSidecarProperties;
    private final ObjectProvider<RagSidecarClient> ragSidecarClientProvider;
    private final boolean ragSidecarEnabled;
    private final String ragSidecarBaseUrl;
    private final boolean mcpServerEnabled;
    private final AiCatalogClient aiCatalogClient;
    private final ObjectMapper objectMapper;

    public AiOpsDashboardService(AiInteractionRecordRepository recordRepository,
            AiDrugSafetyRuleRepository drugSafetyRuleRepository,
            ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistryProvider,
            ObjectProvider<RateLimiterRegistry> rateLimiterRegistryProvider,
            ObjectProvider<ToolCallbackProvider> toolCallbackProvider,
            LangChainSidecarProperties langChainSidecarProperties,
            ObjectProvider<RagSidecarClient> ragSidecarClientProvider,
            @Value("${cloudclinic.ai.rag-sidecar.enabled:false}") boolean ragSidecarEnabled,
            @Value("${cloudclinic.ai.rag-sidecar.base-url:http://127.0.0.1:8121}") String ragSidecarBaseUrl,
            @Value("${spring.ai.mcp.server.enabled:false}") boolean mcpServerEnabled,
            AiCatalogClient aiCatalogClient,
            ObjectMapper objectMapper) {
        this.recordRepository = recordRepository;
        this.drugSafetyRuleRepository = drugSafetyRuleRepository;
        this.circuitBreakerRegistryProvider = circuitBreakerRegistryProvider;
        this.rateLimiterRegistryProvider = rateLimiterRegistryProvider;
        this.toolCallbackProvider = toolCallbackProvider;
        this.langChainSidecarProperties = langChainSidecarProperties;
        this.ragSidecarClientProvider = ragSidecarClientProvider;
        this.ragSidecarEnabled = ragSidecarEnabled;
        this.ragSidecarBaseUrl = ragSidecarBaseUrl;
        this.mcpServerEnabled = mcpServerEnabled;
        this.aiCatalogClient = aiCatalogClient;
        this.objectMapper = objectMapper;
    }

    public AiOpsDashboardResponse getDashboard(String traceId) {
        List<AiInteractionRecord> records = interactionRecords();
        return new AiOpsDashboardResponse(
                Instant.now().toString(),
                modeAndStatusSummary(records),
                scenarioDistribution(records),
                drugSafetyRiskDistribution(records),
                governanceStatus(traceId),
                departmentSummary(traceId));
    }

    /**
     * Medical-business anomaly detection over the existing AI interaction log, degradation rate,
     * circuit breaker state and high-risk prescription interception records.
     *
     * <p>The detector never throws for an empty database or an unavailable governance registry;
     * no evidence means no anomaly and an overall {@code LOW} risk. Anomalies are ordered from
     * call quality to prescription safety to infrastructure governance for stable tests/UI.</p>
     */
    public AiAnomalyDetectionResponse getAnomalyDetection() {
        List<AiInteractionRecord> records = interactionRecords();
        List<AiAnomalyDetectionResponse.Anomaly> anomalies = new ArrayList<>();

        if (!records.isEmpty()) {
            long totalCalls = records.size();
            long degradedCalls = countMode(records, AiCallMode.DEGRADED);
            long failedCalls = countStatus(records, AiCallStatus.FAILED);
            double degradedRate = percent(degradedCalls, totalCalls);
            double failedRate = percent(failedCalls, totalCalls);

            if (degradedRate >= 50.0) {
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "AI_DEGRADATION_RATE_HIGH", "HIGH",
                        "AI 调用降级率超过 50%，可能影响临床辅助结果质量",
                        "degradedRate", oneDecimal(degradedRate) + "%", ">= 50.0%"));
            } else if (degradedRate >= 30.0) {
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "AI_DEGRADATION_RATE_MEDIUM", "MEDIUM",
                        "AI 调用降级率达到 30%，需要关注模型与侧车可用性",
                        "degradedRate", oneDecimal(degradedRate) + "%", ">= 30.0%"));
            }

            if (failedRate >= 30.0) {
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "AI_FAILED_CALL_RATE_HIGH", "HIGH",
                        "AI 调用失败率超过 30%，业务连续性存在风险",
                        "failedRate", oneDecimal(failedRate) + "%", ">= 30.0%"));
            } else if (failedRate >= 10.0) {
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "AI_FAILED_CALL_RATE_MEDIUM", "MEDIUM",
                        "AI 调用失败率达到 10%，建议排查下游模型或业务服务",
                        "failedRate", oneDecimal(failedRate) + "%", ">= 10.0%"));
            }

            long prescriptionCalls = records.stream()
                    .filter(record -> PRESCRIPTION_SCENARIOS.contains(record.getScenario()))
                    .count();
            long highRiskInterceptions = records.stream()
                    .filter(record -> PRESCRIPTION_SCENARIOS.contains(record.getScenario()))
                    .filter(record -> {
                        DrugRiskLevel level = parseRiskLevel(record.getResultJson());
                        return level != null && level.rank() >= DrugRiskLevel.HIGH.rank();
                    })
                    .count();
            if (highRiskInterceptions > 0) {
                double ratio = percent(highRiskInterceptions, Math.max(1L, prescriptionCalls));
                String severity = highRiskInterceptions >= 3 || ratio >= 50.0 ? "HIGH" : "MEDIUM";
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "HIGH_RISK_PRESCRIPTION_INTERCEPTION", severity,
                        "检测到高危处方拦截记录，需要药师/医生复核用药安全",
                        "highRiskPrescriptionCount",
                        highRiskInterceptions + " (" + oneDecimal(ratio) + "%)", "> 0"));
            }
        }

        anomalies.addAll(circuitBreakerAnomalies());

        return new AiAnomalyDetectionResponse(Instant.now().toString(), overallRiskLevel(anomalies),
                anomalies.size(), List.copyOf(anomalies));
    }

    private List<AiAnomalyDetectionResponse.Anomaly> circuitBreakerAnomalies() {
        CircuitBreakerRegistry registry = circuitBreakerRegistryProvider == null ? null
                : circuitBreakerRegistryProvider.getIfAvailable();
        if (registry == null) {
            return List.of();
        }
        List<AiAnomalyDetectionResponse.Anomaly> anomalies = new ArrayList<>();
        for (CircuitBreaker breaker : registry.getAllCircuitBreakers()) {
            if (breaker == null) {
                continue;
            }
            CircuitBreaker.State state = breaker.getState();
            if (state == CircuitBreaker.State.OPEN || state == CircuitBreaker.State.FORCED_OPEN) {
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "AI_CIRCUIT_BREAKER_OPEN", "HIGH",
                        "AI 熔断器 " + breaker.getName() + " 已打开，调用正在降级",
                        "circuitBreaker." + breaker.getName() + ".state", state.name(), "OPEN"));
                continue;
            }
            if (state == CircuitBreaker.State.HALF_OPEN) {
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "AI_CIRCUIT_BREAKER_HALF_OPEN", "MEDIUM",
                        "AI 熔断器 " + breaker.getName() + " 处于半开探测状态",
                        "circuitBreaker." + breaker.getName() + ".state", state.name(), "HALF_OPEN"));
                continue;
            }
            CircuitBreaker.Metrics metrics = breaker.getMetrics();
            if (metrics.getNumberOfBufferedCalls() >= 3 && failureRate(metrics) >= 50.0) {
                anomalies.add(new AiAnomalyDetectionResponse.Anomaly(
                        "AI_CIRCUIT_BREAKER_FAILURE_RATE_HIGH", "HIGH",
                        "AI 熔断器 " + breaker.getName() + " 失败率达到 50%",
                        "circuitBreaker." + breaker.getName() + ".failureRate",
                        oneDecimal(failureRate(metrics)) + "%", ">= 50.0%"));
            }
        }
        return List.copyOf(anomalies);
    }

    private String overallRiskLevel(List<AiAnomalyDetectionResponse.Anomaly> anomalies) {
        int highest = 0;
        for (AiAnomalyDetectionResponse.Anomaly anomaly : anomalies) {
            if ("HIGH".equals(anomaly.severity())) {
                highest = Math.max(highest, 2);
            } else if ("MEDIUM".equals(anomaly.severity())) {
                highest = Math.max(highest, 1);
            }
        }
        if (highest >= 2) {
            return "HIGH";
        }
        return highest == 1 ? "MEDIUM" : "LOW";
    }

    private String oneDecimal(double value) {
        return BigDecimal.valueOf(value).setScale(PERCENT_SCALE, RoundingMode.HALF_UP).toPlainString();
    }

    private List<AiInteractionRecord> interactionRecords() {
        List<AiInteractionRecord> records = recordRepository.findAll();
        if (records == null) {
            return List.of();
        }
        // Confirmations have an audit record but do not call a model.
        return records.stream().filter(Objects::nonNull)
                .filter(record -> record.getMode() != AiCallMode.DIRECT_TOOL).toList();
    }

    private ModeAndStatusSummary modeAndStatusSummary(List<AiInteractionRecord> records) {
        long totalCalls = records.size();
        long springAiCalls = countMode(records, AiCallMode.SPRING_AI);
        long degradedCalls = countMode(records, AiCallMode.DEGRADED);
        long failedCalls = countStatus(records, AiCallStatus.FAILED);
        long ragHitCount = records.stream().filter(AiInteractionRecord::isRagHit).count();
        // A call that did not end in FAILED is a successful interaction; the degraded fallback is a
        // real answer to the clinician, so it is reported through degradedRate, not successRate.
        long successfulCalls = totalCalls - failedCalls;
        return new ModeAndStatusSummary(totalCalls, springAiCalls, degradedCalls, failedCalls, ragHitCount,
                percent(ragHitCount, totalCalls),
                percent(degradedCalls, totalCalls),
                percent(successfulCalls, totalCalls));
    }

    private long countMode(List<AiInteractionRecord> records, AiCallMode mode) {
        return records.stream().filter(record -> record.getMode() == mode).count();
    }

    private long countStatus(List<AiInteractionRecord> records, AiCallStatus status) {
        return records.stream().filter(record -> record.getStatus() == status).count();
    }

    /**
     * One entry per {@link AiScenario} in declaration order so the cockpit chart keeps a stable
     * legend and an empty database still renders a complete (all-zero) distribution.
     */
    private List<ScenarioStat> scenarioDistribution(List<AiInteractionRecord> records) {
        List<ScenarioStat> distribution = new ArrayList<>(AiScenario.values().length);
        for (AiScenario scenario : AiScenario.values()) {
            long count = records.stream().filter(record -> record.getScenario() == scenario).count();
            long degradedCount = records.stream()
                    .filter(record -> record.getScenario() == scenario)
                    .filter(record -> record.getMode() == AiCallMode.DEGRADED)
                    .count();
            distribution.add(new ScenarioStat(scenario.name(),
                    SCENARIO_LABELS.getOrDefault(scenario, scenario.name()), count, degradedCount));
        }
        return List.copyOf(distribution);
    }

    /**
     * Enabled DDI rules by risk level. {@code CRITICAL}/{@code UNKNOWN} share the HIGH rank of
     * {@link DrugRiskLevel}, so they are reported in the high bucket and the three buckets always
     * add up to {@code totalRuleCount}.
     */
    private DrugSafetyRiskDistribution drugSafetyRiskDistribution(List<AiInteractionRecord> records) {
        List<AiDrugSafetyRule> rules = drugSafetyRuleRepository.findByEnabledTrueOrderByRuleCodeAsc();
        List<AiDrugSafetyRule> enabledRules = rules == null ? List.of()
                : rules.stream().filter(Objects::nonNull).filter(AiDrugSafetyRule::isEnabled).toList();

        long highRuleCount = 0;
        long mediumRuleCount = 0;
        long lowRuleCount = 0;
        for (AiDrugSafetyRule rule : enabledRules) {
            DrugRiskLevel level = rule.getRiskLevel();
            if (level == null) {
                continue;
            }
            int rank = level.rank();
            if (rank >= DrugRiskLevel.HIGH.rank()) {
                highRuleCount++;
            } else if (rank >= DrugRiskLevel.MEDIUM.rank()) {
                mediumRuleCount++;
            } else {
                lowRuleCount++;
            }
        }

        long reviewHigh = 0;
        long reviewMedium = 0;
        long reviewLow = 0;
        for (AiInteractionRecord record : records) {
            if (!PRESCRIPTION_SCENARIOS.contains(record.getScenario())) {
                continue;
            }
            DrugRiskLevel level = parseRiskLevel(record.getResultJson());
            if (level == null) {
                continue;
            }
            int rank = level.rank();
            if (rank >= DrugRiskLevel.HIGH.rank()) {
                reviewHigh++;
            } else if (rank >= DrugRiskLevel.MEDIUM.rank()) {
                reviewMedium++;
            } else {
                reviewLow++;
            }
        }

        return new DrugSafetyRiskDistribution(highRuleCount, mediumRuleCount, lowRuleCount,
                highRuleCount + mediumRuleCount + lowRuleCount,
                reviewHigh, reviewMedium, reviewLow);
    }

    /**
     * Safely reads {@code riskLevel} out of a stored result JSON.
     *
     * <p>A free-text LLM answer, a truncated row or a JSON document without that key must never
     * break the dashboard, so any parse problem is treated as "no measurable risk level".</p>
     */
    private DrugRiskLevel parseRiskLevel(String resultJson) {
        if (resultJson == null || resultJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(resultJson);
            JsonNode riskLevel = node == null ? null : node.get("riskLevel");
            if (riskLevel == null || !riskLevel.isTextual()) {
                return null;
            }
            return riskLevel(riskLevel.asText());
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private DrugRiskLevel riskLevel(String value) {
        try {
            return DrugRiskLevel.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private GovernanceStatus governanceStatus(String traceId) {
        return new GovernanceStatus(circuitBreakers(), rateLimiters(), mcpServerEnabled, mcpToolCount(),
                langChainSidecarProperties.isEnabled(), ragSidecarEnabled, ragSidecarStatus(traceId));
    }

    private RagSidecarStatusResponse ragSidecarStatus(String traceId) {
        if (!ragSidecarEnabled) {
            return new RagSidecarStatusResponse(false, "DISABLED", ragSidecarBaseUrl, null, null, null,
                    null, null, "中医药 RAG 侧车未启用");
        }
        RagSidecarClient client = ragSidecarClientProvider == null ? null
                : ragSidecarClientProvider.getIfAvailable();
        if (client == null) {
            return new RagSidecarStatusResponse(true, "DOWN", ragSidecarBaseUrl, null, null, null, null,
                    null, "中医药 RAG 侧车客户端不可用");
        }
        Optional<RagSidecarClient.HealthResponse> health = client.health(traceId);
        if (health.isEmpty()) {
            return new RagSidecarStatusResponse(true, "DOWN", ragSidecarBaseUrl, null, null, null, null,
                    null, "中医药 RAG 侧车不可用，已降级");
        }
        RagSidecarClient.HealthResponse payload = health.get();
        return new RagSidecarStatusResponse(true,
                payload.status() == null ? "UP" : payload.status(), ragSidecarBaseUrl,
                payload.retrievalMode(), payload.corpusVersion(), payload.herbCount(), payload.sectionCount(),
                payload.bgeLoaded(), null);
    }

    private List<CircuitBreakerStat> circuitBreakers() {
        CircuitBreakerRegistry registry = circuitBreakerRegistryProvider.getIfAvailable();
        if (registry == null) {
            return List.of();
        }
        Map<String, CircuitBreaker> breakers = new LinkedHashMap<>();
        // Resolve the two governed AI clients up front so the cockpit always shows them, even on a
        // freshly started instance that has not served its first call yet.
        for (String name : List.of(DEEPSEEK_CIRCUIT_BREAKER, SIDECAR_CIRCUIT_BREAKER,
                RAG_SIDECAR_CIRCUIT_BREAKER)) {
            breakers.put(name, registry.circuitBreaker(name));
        }
        for (CircuitBreaker breaker : registry.getAllCircuitBreakers()) {
            breakers.putIfAbsent(breaker.getName(), breaker);
        }
        List<CircuitBreakerStat> stats = new ArrayList<>(breakers.size());
        for (CircuitBreaker breaker : breakers.values()) {
            CircuitBreaker.Metrics metrics = breaker.getMetrics();
            stats.add(new CircuitBreakerStat(breaker.getName(), breaker.getState().name(),
                    failureRate(metrics), metrics.getNumberOfBufferedCalls(),
                    metrics.getNumberOfFailedCalls()));
        }
        return List.copyOf(stats);
    }

    private List<RateLimiterStat> rateLimiters() {
        RateLimiterRegistry registry = rateLimiterRegistryProvider.getIfAvailable();
        if (registry == null) {
            return List.of();
        }
        Map<String, RateLimiter> limiters = new LinkedHashMap<>();
        for (String name : List.of(DEEPSEEK_RATE_LIMITER, SIDECAR_RATE_LIMITER, RAG_SIDECAR_RATE_LIMITER)) {
            limiters.put(name, registry.rateLimiter(name));
        }
        for (RateLimiter limiter : registry.getAllRateLimiters()) {
            limiters.putIfAbsent(limiter.getName(), limiter);
        }
        List<RateLimiterStat> stats = new ArrayList<>(limiters.size());
        for (RateLimiter limiter : limiters.values()) {
            RateLimiter.Metrics metrics = limiter.getMetrics();
            stats.add(new RateLimiterStat(limiter.getName(), metrics.getAvailablePermissions(),
                    metrics.getNumberOfWaitingThreads()));
        }
        return List.copyOf(stats);
    }

    /** Only the tools the MCP server really published are counted; a disabled server publishes none. */
    private int mcpToolCount() {
        if (!mcpServerEnabled) {
            return 0;
        }
        int count = 0;
        for (ToolCallbackProvider provider : toolCallbackProvider.orderedStream().toList()) {
            if (provider == null) {
                continue;
            }
            var toolCallbacks = provider.getToolCallbacks();
            if (toolCallbacks != null) {
                count += toolCallbacks.length;
            }
        }
        return count;
    }

    /**
     * Reads the department list from catalog-service and degrades to an empty, explicitly
     * unavailable summary on any downstream failure. This endpoint must never answer 500 because a
     * secondary catalog read is down.
     */
    private DepartmentSummary departmentSummary(String traceId) {
        try {
            List<AiCatalogClient.Department> departments = aiCatalogClient.listDepartments(traceId);
            List<DepartmentItem> items = departments == null ? List.of()
                    : departments.stream()
                            .filter(Objects::nonNull)
                            .map(department -> new DepartmentItem(department.id(), department.code(),
                                    department.name()))
                            .toList();
            return new DepartmentSummary(true, items.size(), items);
        } catch (RuntimeException ex) {
            log.warn("AI ops dashboard degraded: catalog-service departments unavailable traceId={}", traceId, ex);
            return new DepartmentSummary(false, 0, List.of());
        }
    }

    /** Failure rate in percent rounded to one decimal; an unmeasured window reports {@code 0.0}. */
    private double failureRate(CircuitBreaker.Metrics metrics) {
        float raw = metrics.getFailureRate();
        if (raw < 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(raw).setScale(PERCENT_SCALE, RoundingMode.HALF_UP).doubleValue();
    }

    /** Percentage of {@code part} in {@code total}, rounded to one decimal; empty means {@code 0.0}. */
    private double percent(long part, long total) {
        if (total <= 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(part)
                .multiply(HUNDRED)
                .divide(BigDecimal.valueOf(total), PERCENT_SCALE, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private static Map<AiScenario, String> scenarioLabels() {
        EnumMap<AiScenario, String> labels = new EnumMap<>(AiScenario.class);
        labels.put(AiScenario.TRIAGE, "智能分诊");
        labels.put(AiScenario.PRE_CONSULTATION_CHAT, "诊前咨询");
        labels.put(AiScenario.DIAGNOSTIC_ASSIST, "诊断辅助");
        labels.put(AiScenario.ORDER_SUGGESTION, "医嘱建议");
        labels.put(AiScenario.PRESCRIPTION_REVIEW, "处方审核");
        labels.put(AiScenario.MEDICAL_RECORD_DRAFT, "病历生成");
        labels.put(AiScenario.EXAMINATION_REPORT_ASSIST, "检查报告辅助");
        labels.put(AiScenario.LAB_REPORT_ASSIST, "检验报告辅助");
        labels.put(AiScenario.IMAGE_ANALYSIS, "影像分析");
        labels.put(AiScenario.SCHEDULE_SUGGESTION, "排班建议");
        labels.put(AiScenario.TRIAGE_AGENT, "分诊智能体");
        labels.put(AiScenario.PRESCRIPTION_ASSISTANT, "处方助手");
        labels.put(AiScenario.MEDICAL_RECORD_ASSISTANT, "病历助手");
        return Collections.unmodifiableMap(labels);
    }
}
