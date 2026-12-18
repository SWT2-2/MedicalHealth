package com.neusoft.cloudclinic.ai.client;

import com.neusoft.cloudclinic.ai.config.LangChainSidecarProperties;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Optional thin client for the Phase 2 Python LangGraph triage sidecar.
 *
 * <p>Resilience contract (Phase 1 baseline reused, no threshold override here):</p>
 * <ul>
 *   <li>{@code @CircuitBreaker(name = "langchainSidecar", fallbackMethod = "fallbackTriageGraph")}
 *       is the outer aspect and therefore counts every genuine HTTP 5xx / timeout.</li>
 *   <li>{@code @RateLimiter(name = "langchainSidecar")} must <strong>not</strong> declare a
 *       fallback: it is the inner aspect, so swallowing {@code RequestNotPermitted} there would
 *       hide the rejection from the breaker above it and the breaker would never see a failure.</li>
 *   <li>{@code enabled=false} returns an empty result without touching the network.</li>
 * </ul>
 *
 * <p>The sidecar is orchestration enrichment only. Every failure ends in
 * {@link Optional#empty()} through the fallback, so a broken sidecar can never fail a triage
 * conversation.</p>
 */
@Component
public class LangChainSidecarClient {

    private static final Logger log = LoggerFactory.getLogger(LangChainSidecarClient.class);

    /** Endpoint exposed by {@code ai-langchain-sidecar/app/main.py}. */
    static final String TRIAGE_GRAPH_PATH = "/v1/langchain/triage-graph";
    static final String TRACE_ID_HEADER = "X-Trace-Id";

    private final RestClient restClient;
    private final LangChainSidecarProperties properties;

    public LangChainSidecarClient(
            @Qualifier("langchainSidecarRestClient") RestClient restClient,
            LangChainSidecarProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    /**
     * Runs the LangGraph triage orchestration for one chat turn.
     *
     * @return the sidecar result, or {@link Optional#empty()} when the sidecar is disabled or the
     *         circuit breaker is open / the fallback already handled a provider failure
     */
    @CircuitBreaker(name = "langchainSidecar", fallbackMethod = "fallbackTriageGraph")
    @RateLimiter(name = "langchainSidecar")
    public Optional<LangChainTriageResult> triageGraph(TriageChatRequest request, String traceId) {
        if (!properties.isEnabled() || request == null) {
            return Optional.empty();
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        LangChainTriageResult result = restClient.post()
                .uri(TRIAGE_GRAPH_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .header(TRACE_ID_HEADER, effectiveTraceId)
                .body(triageGraphRequest(request, effectiveTraceId))
                .retrieve()
                .body(LangChainTriageResult.class);
        return Optional.ofNullable(result);
    }

    /**
     * Breaker fallback. HTTP 5xx, connection timeouts and open-breaker short circuits all land
     * here and stay invisible to the triage conversation.
     */
    private Optional<LangChainTriageResult> fallbackTriageGraph(TriageChatRequest request, String traceId,
            Throwable ex) {
        log.warn("LangGraph sidecar triage skipped traceId={} reason={}",
                ServiceTokenProvider.resolveTraceId(traceId), describe(ex));
        return Optional.empty();
    }

    /**
     * Mirrors the conversational fields of {@code TriageChatRequest}; server-side concerns (actor,
     * session, schedule, department ids) stay inside the ai-service because the sidecar is stateless
     * and read-only.
     */
    private Map<String, Object> triageGraphRequest(TriageChatRequest request, String effectiveTraceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", request.message());
        putIfPresent(body, "chiefComplaint", request.chiefComplaint());
        putIfPresent(body, "symptomDescription", request.symptomDescription());
        putIfPresent(body, "medicalHistory", request.medicalHistory());
        putIfPresent(body, "visitPurpose", request.visitPurpose());
        body.put("traceId", effectiveTraceId);
        return body;
    }

    private void putIfPresent(Map<String, Object> body, String key, Object value) {
        if (value != null && !value.toString().isBlank()) {
            body.put(key, value);
        }
    }

    private String describe(Throwable ex) {
        if (ex == null) {
            return "unknown";
        }
        String message = ex.getMessage();
        String name = ex.getClass().getSimpleName();
        if (message == null || message.isBlank()) {
            return name;
        }
        String singleLine = message.replace('\n', ' ').trim();
        return name + ": " + (singleLine.length() > 200 ? singleLine.substring(0, 200) : singleLine);
    }
}
