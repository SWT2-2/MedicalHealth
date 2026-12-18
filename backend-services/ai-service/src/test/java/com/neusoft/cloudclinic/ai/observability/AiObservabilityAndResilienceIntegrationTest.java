package com.neusoft.cloudclinic.ai.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.neusoft.cloudclinic.ai.agent.DegradedAgentToolOrchestrator;
import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * Phase 1 acceptance test for the Resilience4j + Prometheus observability baseline.
 *
 * <p>The full ai-service application context is started against an H2 in-memory schema (Flyway
 * disabled) and a local stub of the DeepSeek chat-completions API. The stub lets the test drive a
 * genuine success path (for the CGLIB-free audit metadata) and a genuine provider failure path (for
 * the circuit breaker) without ever contacting a real provider or weakening the production
 * Resilience4j thresholds.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
// The Spring Boot test framework disables MeterRegistry export by default; the Prometheus registry
// and /actuator/prometheus endpoint must be live for this observability acceptance test.
@AutoConfigureObservability
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai_obs_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.show-sql=false",
        // Both secrets satisfy SecuritySecretPolicy: 64 bytes, no documented demo/default fragment.
        "cloudclinic.jwt.signing-secret=9f2b7c4e1a8d5f3b6c0e9a2d7f4b1c8e5a3d0f6b9c2e7a4d1f8b5c3e0a6d9f2c",
        "cloudclinic.service-token.secret=4c1e8b5d2f9a6c3e0b7d4a1f8c5e2b9d6a3f0c7e4b1d8a5f2c9e6b3d0a7f4c1e"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AiObservabilityAndResilienceIntegrationTest {

    /** Local stand-in for the DeepSeek chat-completions endpoint; no outbound network is used. */
    private static final StubChatCompletions STUB = StubChatCompletions.start();

    @DynamicPropertySource
    static void deepSeekStubProperties(DynamicPropertyRegistry registry) {
        registry.add("cloudclinic.ai.deepseek.base-url", STUB::baseUrl);
        registry.add("cloudclinic.ai.deepseek.api-key", () -> "sk-cloudclinic-observability-test");
    }

    @Autowired
    private AiModelAdapter aiModelAdapter;

    @Autowired
    private DegradedAgentToolOrchestrator degradedAgentToolOrchestrator;

    @Autowired
    private AiApplicationService aiApplicationService;

    @Autowired
    private PromptTemplateDefinitionRepository templateRepository;

    @Autowired
    private AiInteractionRecordRepository recordRepository;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    private TestRestTemplate restTemplate;

    @AfterAll
    static void stopStub() {
        STUB.close();
    }

    private static AiModelRequest triageRequest() {
        return new AiModelRequest(AiScenario.TRIAGE, "分诊提示词", "v1",
                Map.of("message", "咳嗽三天伴低热"), Map.of("hit", false));
    }

    @Test
    @Order(1)
    @DisplayName("a real TRIAGE invocation persists an AIR record with CGLIB-free audit metadata")
    void sceneInvocationPersistsCglibFreeAuditMetadata() {
        PromptTemplateDefinition template = new PromptTemplateDefinition();
        template.setScenario(AiScenario.TRIAGE);
        template.setTemplateVersion("v-observability-1");
        template.setTitle("观测试用分诊模板");
        template.setActive(true);
        template.setTemplateBody("请根据患者主诉给出分诊建议，只返回 JSON object。");
        template.setOwner("observability-integration-test");
        PromptTemplateDefinition seeded = templateRepository.saveAndFlush(template);
        try {
            AiSceneResponse response = aiApplicationService.invoke(new AiSceneRequest(AiScenario.TRIAGE,
                    "VISIT", "obs-visit-1", 9001L, 8001L, Map.of("message", "咳嗽三天伴低热")),
                    "obs-integration-" + UUID.randomUUID());

            // Real persisted business identifiers, produced by the live adapter-backed invocation.
            assertThat(response.aiRecordId()).isNotNull();
            assertThat(response.aiRecordNo()).startsWith("AIR");
            assertThat(response.mode()).isEqualTo(AiCallMode.SPRING_AI);
            assertThat(response.metadata().toString()).doesNotContain("SpringCGLIB");
            assertThat(response.metadata().get("springAiBoundary")).isInstanceOf(Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> boundary = (Map<String, Object>) response.metadata().get("springAiBoundary");
            assertThat(boundary.get("adapter")).isEqualTo("DeepSeekSpringAiModelAdapter");

            System.out.println("[phase1-observability] TRIAGE aiRecordId=" + response.aiRecordId()
                    + " aiRecordNo=" + response.aiRecordNo()
                    + " mode=" + response.mode() + " status=" + response.status()
                    + " adapter=" + boundary.get("adapter"));

            // Leave the in-memory schema exactly as it was found.
            recordRepository.deleteById(response.aiRecordId());
        } finally {
            templateRepository.deleteById(seeded.getId());
        }
    }

    @Test
    @Order(2)
    @DisplayName("audit metadata reports the target adapter class, never a CGLIB proxy name")
    void auditMetadataDoesNotLeakCglibProxyClassName() {
        // The Resilience4j annotations force a CGLIB proxy, which is exactly why the metadata must
        // resolve the target class instead of getClass().getSimpleName().
        assertThat(AopUtils.isAopProxy(aiModelAdapter)).isTrue();

        AiModelResult result = aiModelAdapter.generate(triageRequest());

        assertThat(result.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(result.metadata().toString()).doesNotContain("SpringCGLIB");
        assertThat(result.metadata().get("springAiBoundary")).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> boundary = (Map<String, Object>) result.metadata().get("springAiBoundary");
        assertThat(boundary.get("adapter")).isEqualTo("DeepSeekSpringAiModelAdapter");

        // AiApplicationService.springAiBoundaryMetadata() resolves the very same injected proxy.
        assertThat(AopUtils.getTargetClass(aiModelAdapter).getSimpleName())
                .isEqualTo("DeepSeekSpringAiModelAdapter")
                .doesNotContain("SpringCGLIB");
    }

    @Test
    @Order(3)
    @DisplayName("five provider failures open the deepseekAi breaker and the 6th call degrades")
    void circuitBreakerOpensAndDegradedPathIsUsed() {
        CircuitBreaker deepSeekBreaker = circuitBreakerRegistry.circuitBreaker("deepseekAi");
        // Start from a clean sliding window: the success in test 1 must not mask the failure rate.
        deepSeekBreaker.reset();
        assertThat(deepSeekBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        STUB.failWithServerError(true);
        try {
            for (int attempt = 1; attempt <= 5; attempt++) {
                assertThatThrownBy(() -> aiModelAdapter.generate(triageRequest()))
                        .as("provider failure %s must propagate to the caller", attempt)
                        .isInstanceOf(RuntimeException.class);
            }
            assertThat(deepSeekBreaker.getState())
                    .as("5 consecutive failures with failureRateThreshold=50 must open the breaker")
                    .isEqualTo(CircuitBreaker.State.OPEN);

            // 6th call: the breaker short-circuits before any HTTP request, and the orchestrator
            // still performs the deterministic degraded tool plan.
            int requestsBeforeDegradedCall = STUB.requestCount();
            AiModelResult degraded = degradedAgentToolOrchestrator.generateWithTools(triageRequest(),
                    List.of(), new ToolExecutionContext(null, "trace-obs", null, null), List.of());

            assertThat(degraded.mode()).isEqualTo(AiCallMode.DEGRADED);
            assertThat(degraded.result().get("degraded")).isEqualTo(true);
            assertThat(STUB.requestCount())
                    .as("an open breaker must not reach the provider")
                    .isEqualTo(requestsBeforeDegradedCall);
            System.out.println("[phase1-observability] deepseekAi state=" + deepSeekBreaker.getState()
                    + " degradedMode=" + degraded.mode()
                    + " failureReason=" + degraded.metadata().get("fallbackReason"));
        } finally {
            STUB.failWithServerError(false);
            deepSeekBreaker.reset();
        }
    }

    @Test
    @Order(4)
    @DisplayName("/actuator/prometheus exposes circuit breaker, HTTP histogram and AI call counters")
    void prometheusEndpointExposesRealObservabilityMetrics() {
        // One prior HTTP request is needed so the histogram bucket exists before this scrape.
        ResponseEntity<String> health = restTemplate.getForEntity("/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> prometheus = restTemplate.getForEntity("/actuator/prometheus", String.class);

        assertThat(prometheus.getStatusCode()).isEqualTo(HttpStatus.OK);
        String body = prometheus.getBody();
        assertThat(body).isNotNull();
        assertThat(body).contains("resilience4j_circuitbreaker_state");
        assertThat(body).contains("resilience4j_circuitbreaker_state{");
        assertThat(body).contains("name=\"deepseekAi\"");
        assertThat(body).contains("http_server_requests_seconds_bucket");
        assertThat(body).contains("cloudclinic_ai_calls_total");
        assertThat(body).contains("mode=\"DEGRADED\"");
        assertThat(body).contains("application=\"ai-service\"");

        body.lines()
                .filter(line -> line.startsWith("resilience4j_circuitbreaker_state")
                        || line.startsWith("cloudclinic_ai_calls_total"))
                .forEach(line -> System.out.println("[phase1-observability] prometheus " + line));
    }

    @Test
    @Order(5)
    @DisplayName("permitAll on the scrape endpoint does not weaken the authenticated API boundary")
    void anonymousApiRequestIsStillRejected() {
        // Dirty input: an anonymous call to a protected business endpoint must keep failing with
        // the AUTH_REQUIRED business error, proving /actuator/prometheus is the only new opening.
        ResponseEntity<String> rejected = restTemplate.getForEntity("/api/ai/records/1", String.class);

        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(rejected.getBody()).contains("未登录或登录已过期");
        System.out.println("[phase1-observability] anonymous /api/ai/records/1 -> "
                + rejected.getStatusCode().value() + " " + rejected.getBody());
    }

    /**
     * Minimal HTTP stub for {@code POST /chat/completions}. Returns a valid OpenAI-compatible
     * completion, or a 500 error once {@link #failWithServerError(boolean)} is switched on.
     */
    private static final class StubChatCompletions implements AutoCloseable {

        private static final String COMPLETION_BODY = """
                {"id":"chatcmpl-observability","object":"chat.completion","created":1734566400,
                 "model":"deepseek-chat",
                 "choices":[{"index":0,"message":{"role":"assistant",
                 "content":"{\\"summary\\":\\"分诊建议已生成，请结合主诉与查体结果复核。\\"}"},
                 "finish_reason":"stop"}],
                 "usage":{"prompt_tokens":12,"completion_tokens":8,"total_tokens":20}}
                """.replace("\n ", "");

        private static final String ERROR_BODY =
                "{\"error\":{\"message\":\"stub provider failure\",\"type\":\"server_error\"}}";

        private final HttpServer server;
        private final AtomicBoolean failingWithServerError = new AtomicBoolean(false);
        private final AtomicInteger requests = new AtomicInteger();

        private StubChatCompletions(HttpServer server) {
            this.server = server;
        }

        static StubChatCompletions start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                StubChatCompletions stub = new StubChatCompletions(server);
                server.createContext("/chat/completions", stub::handle);
                server.start();
                return stub;
            } catch (IOException ex) {
                throw new IllegalStateException("Unable to start the DeepSeek stub server", ex);
            }
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        void failWithServerError(boolean fail) {
            failingWithServerError.set(fail);
        }

        int requestCount() {
            return requests.get();
        }

        private void handle(HttpExchange exchange) throws IOException {
            requests.incrementAndGet();
            boolean fail = failingWithServerError.get();
            byte[] payload = (fail ? ERROR_BODY : COMPLETION_BODY).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(fail ? 500 : 200, payload.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(payload);
            }
            exchange.close();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
