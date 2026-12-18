package com.neusoft.cloudclinic.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.neusoft.cloudclinic.ai.config.LangChainSidecarProperties;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerAspect;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerConfigurationProperties;
import io.github.resilience4j.spring6.fallback.FallbackDecorators;
import io.github.resilience4j.spring6.fallback.FallbackExecutor;
import io.github.resilience4j.spring6.ratelimiter.configure.RateLimiterAspect;
import io.github.resilience4j.spring6.ratelimiter.configure.RateLimiterConfigurationProperties;
import io.github.resilience4j.spring6.spelresolver.SpelResolver;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.yaml.snakeyaml.Yaml;

/**
 * Phase 2 acceptance test for the optional LangGraph sidecar client.
 *
 * <p>The real Resilience4j aspects from {@code resilience4j-spring6} wrap the real client on top of
 * a {@link MockRestServiceServer}, so both the AOP ordering and the breaker behaviour are exercised
 * without contacting the Python sidecar. The instance thresholds are asserted against
 * {@code application.yml} in {@link #applicationYmlDeclaresTheSameInstanceThresholdsAsTheTest()} so
 * the test configuration can never silently drift from the production one.</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = LangChainSidecarClientTest.SidecarClientTestConfig.class)
class LangChainSidecarClientTest {

    /** Mirrors {@code resilience4j.circuitbreaker.instances.langchainSidecar} in application.yml. */
    static final int SLIDING_WINDOW_SIZE = 10;
    static final int MINIMUM_NUMBER_OF_CALLS = 3;
    static final float FAILURE_RATE_THRESHOLD = 50.0f;
    static final String BREAKER_NAME = "langchainSidecar";

    private static final String BASE_URL = "http://langchain-sidecar.test";
    private static final String TRACE_ID = "trace-sidecar-test-1";

    /** Counts real transport attempts so an open breaker can be proven to skip the sidecar. */
    private static final AtomicInteger HTTP_ATTEMPTS = new AtomicInteger();

    @Autowired
    private LangChainSidecarClient client;

    @Autowired
    private LangChainSidecarProperties properties;

    @Autowired
    private MockRestServiceServer server;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void resetCollaborators() {
        server.reset();
        properties.setEnabled(false);
        circuitBreakerRegistry.circuitBreaker(BREAKER_NAME).reset();
        HTTP_ATTEMPTS.set(0);
    }

    private TriageChatRequest request() {
        return new TriageChatRequest(null, null, "咳嗽三天，早上有痰", "咳嗽", "干咳三天，晨起黄痰", null,
                "门诊就诊", null, null);
    }

    @Test
    void disabledSidecarReturnsEmptyWithoutAnyHttpRequest() {
        properties.setEnabled(false);

        Optional<LangChainTriageResult> result = client.triageGraph(request(), TRACE_ID);

        assertThat(result).isEmpty();
        // No expectation was registered: any request would fail the mock server.
        server.verify();
        assertThat(AopUtils.isAopProxy(client))
                .as("the Resilience4j annotations must be proxied by Spring AOP")
                .isTrue();
        assertThat(AopUtils.getTargetClass(client)).isEqualTo(LangChainSidecarClient.class);
    }

    @Test
    void enabledSidecarForwardsTheConversationAndParsesTheGraphTrace() {
        properties.setEnabled(true);
        server.expect(requestTo(containsString("/v1/langchain/triage-graph")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("X-Trace-Id"))
                        .isEqualTo(TRACE_ID))
                .andExpect(content().json("""
                        {"message":"咳嗽三天，早上有痰","chiefComplaint":"咳嗽",
                         "symptomDescription":"干咳三天，晨起黄痰","visitPurpose":"门诊就诊",
                         "traceId":"trace-sidecar-test-1"}
                        """, false))
                .andRespond(withSuccess("""
                        {"engine":"langgraph","mode":"DETERMINISTIC",
                         "recommendedDepartments":["呼吸内科"],
                         "riskFlags":[],
                         "followUpQuestions":["症状从什么时候开始、已经持续多久了？"],
                         "summary":"LangGraph 导诊评估：建议首诊 呼吸内科。",
                         "graphTrace":[
                           {"node":"collect_intent","status":"OK","detail":"intent=SYMPTOM_CONSULTATION_INTENT","elapsedMs":1},
                           {"node":"symptom_analyze","status":"OK","detail":"symptomKeywords=咳嗽,痰","elapsedMs":2},
                           {"node":"dept_route","status":"OK","detail":"recommendedDepartments=呼吸内科","elapsedMs":1},
                           {"node":"safety_check","status":"OK","detail":"riskFlags=none","elapsedMs":1}]}
                        """, MediaType.APPLICATION_JSON));

        Optional<LangChainTriageResult> result = client.triageGraph(request(), TRACE_ID);

        assertThat(result).isPresent();
        LangChainTriageResult triage = result.get();
        assertThat(triage.engine()).isEqualTo("langgraph");
        assertThat(triage.mode()).isEqualTo("DETERMINISTIC");
        assertThat(triage.recommendedDepartments()).containsExactly("呼吸内科");
        assertThat(triage.riskFlags()).isEmpty();
        assertThat(triage.followUpQuestions()).hasSize(1);
        assertThat(triage.summary()).contains("呼吸内科");
        assertThat(triage.graphTrace()).extracting(LangChainTriageResult.NodeTrace::node)
                .containsExactly("collect_intent", "symptom_analyze", "dept_route", "safety_check");
        server.verify();
        System.out.println("[phase2-sidecar] enabled path parsed engine=" + triage.engine()
                + " mode=" + triage.mode()
                + " departments=" + triage.recommendedDepartments()
                + " nodes=" + triage.graphTrace().stream().map(LangChainTriageResult.NodeTrace::node).toList());
    }

    @Test
    void threeServerErrorsOpenTheBreakerAndTheFourthCallShortCircuits() {
        properties.setEnabled(true);
        CircuitBreaker breaker = circuitBreakerRegistry.circuitBreaker(BREAKER_NAME);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        // The mock server forbids adding expectations once a request was made, so all three
        // failure expectations are registered up front.
        for (int attempt = 1; attempt <= MINIMUM_NUMBER_OF_CALLS; attempt++) {
            server.expect(requestTo(containsString(LangChainSidecarClient.TRIAGE_GRAPH_PATH)))
                    .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        }
        for (int attempt = 1; attempt <= MINIMUM_NUMBER_OF_CALLS; attempt++) {
            Optional<LangChainTriageResult> result = client.triageGraph(request(), "trace-sidecar-5xx-" + attempt);

            assertThat(result)
                    .as("failure %s must be swallowed by the fallback", attempt)
                    .isEmpty();
        }

        assertThat(breaker.getState())
                .as("3 consecutive 5xx with minimumNumberOfCalls=3 and failureRateThreshold=50 must open")
                .isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(3);
        assertThat(HTTP_ATTEMPTS.get()).isEqualTo(MINIMUM_NUMBER_OF_CALLS);

        // The 4th call has no registered expectation: an HTTP request would fail the mock server,
        // so an empty result here can only come from the open breaker short-circuit.
        Optional<LangChainTriageResult> shortCircuited = client.triageGraph(request(), "trace-sidecar-open-4");

        assertThat(shortCircuited).isEmpty();
        assertThat(HTTP_ATTEMPTS.get())
                .as("the open breaker must short-circuit before any HTTP attempt")
                .isEqualTo(MINIMUM_NUMBER_OF_CALLS);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        server.verify();
        System.out.println("[phase2-sidecar] breaker state=" + breaker.getState()
                + " failedCalls=" + breaker.getMetrics().getNumberOfFailedCalls()
                + " shortCircuitedCalls=" + breaker.getMetrics().getNumberOfNotPermittedCalls()
                + " fourthCallResult=empty");
    }

    @Test
    void circuitBreakerKeepsTheFallbackWhileRateLimiterDeclaresNone() throws Exception {
        Method entryPoint = LangChainSidecarClient.class.getMethod("triageGraph", TriageChatRequest.class,
                String.class);

        // The annotation and the CircuitBreaker runtime interface share a simple name, so the
        // annotation is referenced by its fully-qualified name here.
        io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker circuitBreaker = entryPoint
                .getAnnotation(io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker.class);
        assertThat(circuitBreaker).isNotNull();
        assertThat(circuitBreaker.name()).isEqualTo(BREAKER_NAME);
        assertThat(circuitBreaker.fallbackMethod()).isEqualTo("fallbackTriageGraph");

        RateLimiter rateLimiter = entryPoint.getAnnotation(RateLimiter.class);
        assertThat(rateLimiter).isNotNull();
        assertThat(rateLimiter.name()).isEqualTo(BREAKER_NAME);
        assertThat(rateLimiter.fallbackMethod())
                .as("@RateLimiter must never declare a fallbackMethod: it would swallow the "
                        + "exception inside the outer breaker and the breaker would never count it")
                .isEmpty();

        Method fallback = LangChainSidecarClient.class.getDeclaredMethod("fallbackTriageGraph",
                TriageChatRequest.class, String.class, Throwable.class);
        assertThat(fallback.getReturnType()).isEqualTo(Optional.class);

        Constructor<LangChainSidecarClient> constructor = LangChainSidecarClient.class
                .getConstructor(RestClient.class, LangChainSidecarProperties.class);
        Parameter restClientParameter = constructor.getParameters()[0];
        assertThat(restClientParameter.getAnnotation(Qualifier.class))
                .as("the dedicated RestClient must be qualified to coexist with the 7 downstream beans")
                .isNotNull();
        assertThat(restClientParameter.getAnnotation(Qualifier.class).value())
                .isEqualTo("langchainSidecarRestClient");
    }

    @Test
    void propertiesDefaultsMatchTheDocumentedSidecarContract() {
        LangChainSidecarProperties defaults = new LangChainSidecarProperties();

        assertThat(defaults.isEnabled()).isFalse();
        assertThat(defaults.getBaseUrl()).isEqualTo("http://127.0.0.1:8120");
        assertThat(defaults.getConnectTimeoutMs()).isEqualTo(1500);
        assertThat(defaults.getReadTimeoutMs()).isEqualTo(5000);
    }

    @Test
    void applicationYmlDeclaresTheSameInstanceThresholdsAsTheTest() throws Exception {
        Map<String, Object> root = readApplicationYml();
        Map<String, Object> cloudclinic = asMap(root.get("cloudclinic"));
        Map<String, Object> sidecar = asMap(asMap(cloudclinic.get("ai")).get("langchain-sidecar"));

        assertThat(sidecar.get("enabled")).isEqualTo("${LANGCHAIN_SIDECAR_ENABLED:false}");
        assertThat(sidecar.get("base-url")).isEqualTo("${LANGCHAIN_SIDECAR_URL:http://127.0.0.1:8120}");
        assertThat(sidecar.get("connect-timeout-ms")).isEqualTo(1500);
        assertThat(sidecar.get("read-timeout-ms")).isEqualTo(5000);

        Map<String, Object> resilience4j = asMap(root.get("resilience4j"));
        Map<String, Object> breaker = asMap(asMap(asMap(resilience4j.get("circuitbreaker")).get("instances"))
                .get(BREAKER_NAME));
        assertThat(breaker.get("slidingWindowSize")).isEqualTo(SLIDING_WINDOW_SIZE);
        assertThat(breaker.get("minimumNumberOfCalls")).isEqualTo(MINIMUM_NUMBER_OF_CALLS);
        assertThat(((Number) breaker.get("failureRateThreshold")).floatValue())
                .isEqualTo(FAILURE_RATE_THRESHOLD);

        Map<String, Object> limiter = asMap(asMap(asMap(resilience4j.get("ratelimiter")).get("instances"))
                .get(BREAKER_NAME));
        assertThat(limiter).containsKeys("limitForPeriod", "limitRefreshPeriod", "timeoutDuration");
    }

    private Map<String, Object> readApplicationYml() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertThat(input).as("application.yml must be on the classpath").isNotNull();
            return new Yaml().load(input);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

    /**
     * Minimal context: the two genuine Resilience4j aspects (same ordering defaults as production),
     * the registries configured with the production thresholds, and a {@link RestClient} bound to a
     * {@link MockRestServiceServer}.
     */
    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class SidecarClientTestConfig {

        @Bean
        LangChainSidecarProperties langChainSidecarProperties() {
            LangChainSidecarProperties properties = new LangChainSidecarProperties();
            properties.setEnabled(false);
            properties.setBaseUrl(BASE_URL);
            return properties;
        }

        @Bean
        RestClient.Builder sidecarRestClientBuilder() {
            return RestClient.builder()
                    .baseUrl(BASE_URL)
                    .requestInterceptor((request, body, execution) -> {
                        HTTP_ATTEMPTS.incrementAndGet();
                        return execution.execute(request, body);
                    });
        }

        @Bean
        MockRestServiceServer sidecarMockServer(RestClient.Builder sidecarRestClientBuilder) {
            return MockRestServiceServer.bindTo(sidecarRestClientBuilder).build();
        }

        @Bean
        @Qualifier("langchainSidecarRestClient")
        RestClient langchainSidecarRestClient(RestClient.Builder sidecarRestClientBuilder,
                MockRestServiceServer sidecarMockServer) {
            return sidecarRestClientBuilder.build();
        }

        @Bean
        LangChainSidecarClient langChainSidecarClient(
                @Qualifier("langchainSidecarRestClient") RestClient restClient,
                LangChainSidecarProperties properties) {
            return new LangChainSidecarClient(restClient, properties);
        }

        @Bean
        CircuitBreakerRegistry circuitBreakerRegistry() {
            CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                    .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                    .slidingWindowSize(SLIDING_WINDOW_SIZE)
                    .minimumNumberOfCalls(MINIMUM_NUMBER_OF_CALLS)
                    .failureRateThreshold(FAILURE_RATE_THRESHOLD)
                    .waitDurationInOpenState(Duration.ofSeconds(20))
                    .permittedNumberOfCallsInHalfOpenState(3)
                    .ignoreExceptions(io.github.resilience4j.ratelimiter.RequestNotPermitted.class)
                    .build();
            // Explicit registration: the Map-based factory overload does not apply per-name
            // configs in resilience4j 2.2.0, which silently left the instance on the default
            // 100/100 window and never allowed the breaker to open.
            CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
            registry.circuitBreaker(BREAKER_NAME, config);
            return registry;
        }

        @Bean
        RateLimiterRegistry rateLimiterRegistry() {
            RateLimiterConfig config = RateLimiterConfig.custom()
                    .limitForPeriod(20)
                    .limitRefreshPeriod(Duration.ofMinutes(1))
                    .timeoutDuration(Duration.ofMillis(500))
                    .build();
            RateLimiterRegistry registry = RateLimiterRegistry.ofDefaults();
            registry.rateLimiter(BREAKER_NAME, config);
            return registry;
        }

        @Bean
        CircuitBreakerAspect circuitBreakerAspect(CircuitBreakerRegistry circuitBreakerRegistry) {
            SpelResolver spelResolver = (method, args, expression) -> expression;
            FallbackExecutor fallbackExecutor = new FallbackExecutor(spelResolver, new FallbackDecorators(List.of()));
            return new CircuitBreakerAspect(new CircuitBreakerConfigurationProperties(), circuitBreakerRegistry,
                    List.of(), fallbackExecutor, spelResolver);
        }

        @Bean
        RateLimiterAspect rateLimiterAspect(RateLimiterRegistry rateLimiterRegistry) {
            SpelResolver spelResolver = (method, args, expression) -> expression;
            FallbackExecutor fallbackExecutor = new FallbackExecutor(spelResolver, new FallbackDecorators(List.of()));
            return new RateLimiterAspect(rateLimiterRegistry, new RateLimiterConfigurationProperties(),
                    List.of(), fallbackExecutor, spelResolver);
        }
    }
}
