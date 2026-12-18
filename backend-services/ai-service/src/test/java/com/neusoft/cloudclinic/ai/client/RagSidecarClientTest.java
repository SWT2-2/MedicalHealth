package com.neusoft.cloudclinic.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.neusoft.cloudclinic.ai.config.RagSidecarClientConfig;
import com.neusoft.cloudclinic.ai.config.RagSidecarProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerAspect;
import io.github.resilience4j.spring6.circuitbreaker.configure.CircuitBreakerConfigurationProperties;
import io.github.resilience4j.spring6.fallback.FallbackDecorators;
import io.github.resilience4j.spring6.fallback.FallbackExecutor;
import io.github.resilience4j.spring6.ratelimiter.configure.RateLimiterAspect;
import io.github.resilience4j.spring6.ratelimiter.configure.RateLimiterConfigurationProperties;
import io.github.resilience4j.spring6.spelresolver.SpelResolver;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
 * Offline acceptance test for the optional TCM pharmacopoeia RAG sidecar client.
 *
 * <p>The real Resilience4j aspects wrap the real client on top of a
 * {@link MockRestServiceServer}; a separate test binds the production
 * {@link RagSidecarClientConfig} to a local JDK HTTP server to prove that HTTP/1.1 is forced
 * (without an h2c upgrade header).</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = RagSidecarClientTest.SidecarClientTestConfig.class)
class RagSidecarClientTest {

    private static final String BASE_URL = "http://rag-sidecar.test";
    private static final String TRACE_ID = "trace-rag-sidecar-test-1";
    private static final String BREAKER_NAME = "ragSidecar";
    private static final int SLIDING_WINDOW_SIZE = 10;
    private static final int MINIMUM_NUMBER_OF_CALLS = 3;
    private static final float FAILURE_RATE_THRESHOLD = 50.0f;
    private static final AtomicInteger HTTP_ATTEMPTS = new AtomicInteger();

    @Autowired
    private RagSidecarClient client;

    @Autowired
    private RagSidecarProperties properties;

    @Autowired
    private MockRestServiceServer server;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void reset() {
        server.reset();
        properties.setEnabled(false);
        circuitBreakerRegistry.circuitBreaker(BREAKER_NAME).reset();
        HTTP_ATTEMPTS.set(0);
    }

    @Test
    void disabledSidecarReturnsEmptyWithoutAnyHttpRequest() {
        properties.setEnabled(false);

        assertThat(client.health(TRACE_ID)).isEmpty();
        assertThat(client.search("川贝母", null, 3, null, TRACE_ID)).isEmpty();
        assertThat(client.herbSections("川贝母", null, List.of("注意"), TRACE_ID)).isEmpty();
        assertThat(client.compatibilityEvidence(List.of("川贝母", "附子"), TRACE_ID)).isEmpty();
        assertThat(client.verifyCitations(List.of("section-0048-008"), List.of("section-0048-008"), TRACE_ID))
                .isEmpty();

        // No expectation was registered: any HTTP attempt would fail the mock server.
        server.verify();
        assertThat(HTTP_ATTEMPTS.get()).isZero();
        System.out.println("rag-sidecar disabled: health/search/herb-sections/compatibility/verify -> empty, "
                + "httpAttempts=0");
    }

    @Test
    void enabledSidecarParsesHerbSectionsAndCompatibilityEvidence() {
        properties.setEnabled(true);
        server.expect(requestTo(containsString(RagSidecarClient.HERB_SECTIONS_PATH)))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("X-Trace-Id"))
                        .isEqualTo(TRACE_ID))
                .andExpect(content().json("""
                        {"herbName":"川贝母","sections":["注意","用法与用量"]}
                        """, false))
                .andRespond(withSuccess("""
                        {"herbName":"川贝母","variant":null,"retrievalMode":"BM25_ONLY","elapsedMs":3,
                         "items":[{"citationId":"section-0048-008","source":"中国药典 2025 年版一部",
                           "herbName":"川贝母","variant":null,"part":"药材","section":"注意","page":60,
                           "snippet":"不宜与川乌、制川乌、草乌、制草乌、附子同用"}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString(RagSidecarClient.COMPATIBILITY_PATH)))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"retrievalMode":"BM25_ONLY","elapsedMs":1,
                         "pairs":[{"herbA":"川贝母","herbB":"附子","severity":"CRITICAL",
                           "citationId":"section-0048-008","source":"中国药典 2025 年版一部",
                           "section":"注意","page":60,"snippet":"不宜与附子同用"}]}
                        """, MediaType.APPLICATION_JSON));

        RagSidecarClient.HerbSectionsResponse sections = client.herbSections("川贝母", null,
                List.of("注意", "用法与用量"), TRACE_ID).orElseThrow();
        List<RagSidecarClient.CompatibilityPair> pairs = client.compatibilityEvidence(
                List.of("川贝母", "附子"), TRACE_ID);

        assertThat(sections.retrievalMode()).isEqualTo("BM25_ONLY");
        assertThat(sections.items()).extracting(RagSidecarClient.SectionItem::citationId)
                .containsExactly("section-0048-008");
        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).severity()).isEqualTo("CRITICAL");
        assertThat(pairs.get(0).citationId()).isEqualTo("section-0048-008");
        server.verify();
        System.out.println("rag-sidecar enabled: herbSections=" + sections.items().size()
                + " compatibilityPairs=" + pairs.size() + " citationId=" + pairs.get(0).citationId()
                + " severity=" + pairs.get(0).severity());
    }

    @Test
    void productionRestClientForcesHttp11WithoutH2cUpgrade() throws Exception {
        AtomicReference<String> requestProtocol = new AtomicReference<>();
        AtomicReference<String> upgradeHeader = new AtomicReference<>();
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext(RagSidecarClient.HERB_SECTIONS_PATH, exchange -> {
            requestProtocol.set(exchange.getProtocol());
            upgradeHeader.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            byte[] response = """
                    {"herbName":"川贝母","variant":null,"retrievalMode":"BM25_ONLY","elapsedMs":1,
                     "items":[{"citationId":"section-0048-008","source":"中国药典 2025 年版一部",
                       "herbName":"川贝母","variant":null,"part":"药材","section":"注意","page":60,
                       "snippet":"不宜与附子同用"}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        httpServer.start();
        try {
            RagSidecarProperties localProperties = new RagSidecarProperties();
            localProperties.setEnabled(true);
            localProperties.setBaseUrl("http://127.0.0.1:" + httpServer.getAddress().getPort());
            RestClient restClient = new RagSidecarClientConfig().ragSidecarRestClient(localProperties);
            RagSidecarClient localClient = new RagSidecarClient(restClient, localProperties);

            RagSidecarClient.HerbSectionsResponse response = localClient.herbSections("川贝母", null,
                    List.of("注意"), "trace-http11").orElseThrow();

            assertThat(response.items()).hasSize(1);
            assertThat(requestProtocol.get()).isEqualTo("HTTP/1.1");
            assertThat(upgradeHeader.get()).as("h2c upgrade would break the Python uvicorn POST body").isNull();
            System.out.println("rag-sidecar http-version: protocol=" + requestProtocol.get()
                    + " upgradeHeader=" + upgradeHeader.get());
        } finally {
            httpServer.stop(0);
        }
    }

    @Test
    void serverErrorsOpenTheBreakerAndTheFourthCallShortCircuits() {
        properties.setEnabled(true);
        CircuitBreaker breaker = circuitBreakerRegistry.circuitBreaker(BREAKER_NAME);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        for (int attempt = 1; attempt <= MINIMUM_NUMBER_OF_CALLS; attempt++) {
            server.expect(requestTo(containsString(RagSidecarClient.HERB_SECTIONS_PATH)))
                    .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        }
        for (int attempt = 1; attempt <= MINIMUM_NUMBER_OF_CALLS; attempt++) {
            assertThat(client.herbSections("川贝母", null, List.of("注意"), "trace-rag-5xx-" + attempt))
                    .as("failure %s must be swallowed by the fallback", attempt)
                    .isEmpty();
        }

        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(3);
        assertThat(HTTP_ATTEMPTS.get()).isEqualTo(MINIMUM_NUMBER_OF_CALLS);

        assertThat(client.herbSections("川贝母", null, List.of("注意"), "trace-rag-open-4")).isEmpty();
        assertThat(client.compatibilityEvidence(List.of("川贝母", "附子"), "trace-rag-open-4")).isEmpty();
        assertThat(HTTP_ATTEMPTS.get())
                .as("the open breaker must short-circuit before any HTTP attempt")
                .isEqualTo(MINIMUM_NUMBER_OF_CALLS);
        server.verify();
        System.out.println("rag-sidecar breaker: state=" + breaker.getState()
                + " failedCalls=" + breaker.getMetrics().getNumberOfFailedCalls()
                + " notPermitted=" + breaker.getMetrics().getNumberOfNotPermittedCalls()
                + " fourthCallResult=empty httpAttempts=" + HTTP_ATTEMPTS.get());
    }

    @Test
    void timeoutDegradesToEmptyWithoutBreakingTheCaller() {
        properties.setEnabled(true);
        server.expect(requestTo(containsString(RagSidecarClient.COMPATIBILITY_PATH)))
                .andRespond(request -> {
                    throw new SocketTimeoutException("Read timed out");
                });

        List<RagSidecarClient.CompatibilityPair> pairs = client.compatibilityEvidence(
                List.of("川贝母", "附子"), "trace-rag-timeout");

        assertThat(pairs).isEmpty();
        server.verify();
        System.out.println("rag-sidecar timeout: compatibilityEvidence -> empty without exception");
    }

    @Test
    void propertiesAndApplicationYmlMatchTheDocumentedContract() throws Exception {
        RagSidecarProperties defaults = new RagSidecarProperties();
        assertThat(defaults.isEnabled()).isFalse();
        assertThat(defaults.getBaseUrl()).isEqualTo("http://127.0.0.1:8121");
        assertThat(defaults.getConnectTimeoutMs()).isEqualTo(1000);
        assertThat(defaults.getReadTimeoutMs()).isEqualTo(2000);

        Map<String, Object> root = readApplicationYml();
        Map<String, Object> sidecar = asMap(asMap(asMap(root.get("cloudclinic")).get("ai")).get("rag-sidecar"));
        assertThat(sidecar.get("enabled")).isEqualTo("${RAG_SIDECAR_ENABLED:false}");
        assertThat(sidecar.get("base-url")).isEqualTo("${RAG_SIDECAR_URL:http://127.0.0.1:8121}");
        assertThat(sidecar.get("connect-timeout-ms")).isEqualTo(1000);
        assertThat(sidecar.get("read-timeout-ms")).isEqualTo(2000);

        Map<String, Object> breaker = asMap(asMap(asMap(asMap(root.get("resilience4j")).get("circuitbreaker"))
                .get("instances")).get(BREAKER_NAME));
        assertThat(breaker.get("slidingWindowSize")).isEqualTo(SLIDING_WINDOW_SIZE);
        assertThat(breaker.get("minimumNumberOfCalls")).isEqualTo(MINIMUM_NUMBER_OF_CALLS);
        assertThat(((Number) breaker.get("failureRateThreshold")).floatValue()).isEqualTo(FAILURE_RATE_THRESHOLD);
        List<Object> ignored = (List<Object>) breaker.get("ignoreExceptions");
        assertThat(ignored).contains("io.github.resilience4j.ratelimiter.RequestNotPermitted");
        Map<String, Object> limiter = asMap(asMap(asMap(asMap(root.get("resilience4j")).get("ratelimiter"))
                .get("instances")).get(BREAKER_NAME));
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

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class SidecarClientTestConfig {

        @Bean
        RagSidecarProperties ragSidecarProperties() {
            RagSidecarProperties properties = new RagSidecarProperties();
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
        @Qualifier("ragSidecarRestClient")
        RestClient ragSidecarRestClient(RestClient.Builder sidecarRestClientBuilder,
                MockRestServiceServer sidecarMockServer) {
            return sidecarRestClientBuilder.build();
        }

        @Bean
        RagSidecarClient ragSidecarClient(@Qualifier("ragSidecarRestClient") RestClient restClient,
                RagSidecarProperties properties) {
            return new RagSidecarClient(restClient, properties);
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
