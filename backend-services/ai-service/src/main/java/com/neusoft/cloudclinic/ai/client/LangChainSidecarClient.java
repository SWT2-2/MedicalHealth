package com.neusoft.cloudclinic.ai.client;

import com.neusoft.cloudclinic.ai.config.LangChainSidecarProperties;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Optional thin client for the Phase 2 Python LangGraph sidecars (triage + prescription).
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
 * <p>The prescription graph owns the fully separated {@code langchainSidecarPrescription}
 * breaker / rate limiter pair: a triage sidecar outage must never trip the prescription protection
 * open and vice versa, and the Prometheus / AiOps dashboard series stay independently
 * distinguishable.</p>
 *
 * <p>The sidecar is orchestration enrichment only. Every failure ends in
 * {@link Optional#empty()} through the fallback, so a broken sidecar can never fail a triage
 * conversation or a prescription draft / confirmation.</p>
 */
@Component
public class LangChainSidecarClient {

    private static final Logger log = LoggerFactory.getLogger(LangChainSidecarClient.class);

    /** Endpoint exposed by {@code ai-langchain-sidecar/app/main.py}. */
    static final String TRIAGE_GRAPH_PATH = "/v1/langchain/triage-graph";
    static final String PRESCRIPTION_GRAPH_PATH = "/v1/langchain/prescription-graph";
    static final String TRACE_ID_HEADER = "X-Trace-Id";

    /** Dedicated Resilience4j instance shared by the prescription breaker and rate limiter. */
    static final String PRESCRIPTION_INSTANCE = "langchainSidecarPrescription";

    /** Defensive clamps mirroring the Python {@code PrescriptionGraphRequest} contract. */
    static final int MAX_DRUG_NAME_LENGTH = 200;
    static final int MAX_DIAGNOSIS_SUMMARY_LENGTH = 2000;
    static final int MAX_CLINICAL_TEXT_LENGTH = 4000;
    static final int MAX_MEDICINE_CODE_LENGTH = 64;
    static final int MAX_DOSAGE_LENGTH = 100;
    static final int MAX_PRESCRIPTION_ITEMS = 50;
    static final int MIN_QUANTITY = 1;
    static final int MAX_QUANTITY = 10000;
    static final int MIN_DURATION_DAYS = 1;
    static final int MAX_DURATION_DAYS = 3650;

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
     * Runs the LangGraph prescription safety graph for one draft (or confirmed) item list.
     *
     * <p>The sidecar is enrichment only: every failure — disabled switch, HTTP 5xx, read timeout,
     * open breaker — ends in {@link Optional#empty()} through the dedicated fallback, so a broken
     * Python sidecar can never block a prescription assist or confirmation.</p>
     *
     * @return the sidecar result, or {@link Optional#empty()} when the sidecar is disabled, the
     *         request is {@code null} or the breaker / provider already degraded the call
     */
    @CircuitBreaker(name = PRESCRIPTION_INSTANCE, fallbackMethod = "fallbackPrescriptionGraph")
    @RateLimiter(name = PRESCRIPTION_INSTANCE)
    public Optional<LangChainPrescriptionResult> prescriptionGraph(LangChainPrescriptionRequest request,
            String traceId) {
        if (!properties.isEnabled() || request == null) {
            return Optional.empty();
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        LangChainPrescriptionResult result = restClient.post()
                .uri(PRESCRIPTION_GRAPH_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .header(TRACE_ID_HEADER, effectiveTraceId)
                .body(prescriptionGraphRequest(request, effectiveTraceId))
                .retrieve()
                .body(LangChainPrescriptionResult.class);
        return Optional.ofNullable(result);
    }

    /**
     * Dedicated prescription breaker fallback: a sidecar outage is logged and swallowed so the
     * ai-service keeps its own deterministic {@code DrugSafetyRuleService} verdict as the floor.
     */
    private Optional<LangChainPrescriptionResult> fallbackPrescriptionGraph(LangChainPrescriptionRequest request,
            String traceId, Throwable ex) {
        log.warn("LangGraph sidecar prescription skipped traceId={} reason={}",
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

    /**
     * Builds the prescription body with defensive truncation / clamping.
     *
     * <p>Model produced drafts reach this point unvalidated, so every string is truncated to the
     * documented Python field limit, the item list is capped and the numeric ranges are clamped.
     * Without this guard a single over-long {@code drugName} or an out-of-range {@code quantity}
     * would turn the whole enrichment call into a Python {@code 422}.</p>
     */
    private Map<String, Object> prescriptionGraphRequest(LangChainPrescriptionRequest request,
            String effectiveTraceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        putIfPresent(body, "diagnosisSummary",
                truncate(request.diagnosisSummary(), MAX_DIAGNOSIS_SUMMARY_LENGTH));
        putIfPresent(body, "doctorIntent", truncate(request.doctorIntent(), MAX_CLINICAL_TEXT_LENGTH));
        putIfPresent(body, "allergyHistory", truncate(request.allergyHistory(), MAX_CLINICAL_TEXT_LENGTH));
        putIfPresent(body, "pastMedicalHistory",
                truncate(request.pastMedicalHistory(), MAX_CLINICAL_TEXT_LENGTH));
        List<Map<String, Object>> items = new ArrayList<>();
        for (LangChainPrescriptionRequest.DraftItem item : request.items()) {
            if (items.size() >= MAX_PRESCRIPTION_ITEMS) {
                break;
            }
            if (item == null) {
                continue;
            }
            // A blank drugName would violate the Python min_length=1 contract, so the line is
            // dropped instead of poisoning the entire request.
            String drugName = truncate(blankToNull(item.drugName()), MAX_DRUG_NAME_LENGTH);
            if (drugName == null) {
                continue;
            }
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("drugName", drugName);
            putIfPresent(line, "genericName", truncate(blankToNull(item.genericName()), MAX_DRUG_NAME_LENGTH));
            putIfPresent(line, "medicineCode",
                    truncate(blankToNull(item.medicineCode()), MAX_MEDICINE_CODE_LENGTH));
            putIfPresent(line, "dosage", truncate(blankToNull(item.dosage()), MAX_DOSAGE_LENGTH));
            putIfPresent(line, "frequency", truncate(blankToNull(item.frequency()), MAX_DOSAGE_LENGTH));
            putIfPresent(line, "durationDays", clamp(item.durationDays(), MIN_DURATION_DAYS, MAX_DURATION_DAYS));
            putIfPresent(line, "quantity", clamp(item.quantity(), MIN_QUANTITY, MAX_QUANTITY));
            items.add(line);
        }
        body.put("items", items);
        body.put("traceId", effectiveTraceId);
        return body;
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private Integer clamp(Integer value, int min, int max) {
        if (value == null) {
            return null;
        }
        return Math.max(min, Math.min(max, value));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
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
