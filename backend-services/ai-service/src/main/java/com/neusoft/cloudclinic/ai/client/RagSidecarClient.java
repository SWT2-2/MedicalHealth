package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.neusoft.cloudclinic.ai.config.RagSidecarProperties;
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
 * Optional thin client for the read-only TCM pharmacopoeia RAG sidecar ({@code ai-rag-sidecar:8121}).
 *
 * <p>Resilience contract mirrors {@link LangChainSidecarClient}:</p>
 * <ul>
 *   <li>{@code @CircuitBreaker(name = "ragSidecar", fallbackMethod = ...)} is the outer aspect and
 *       counts every genuine HTTP 5xx / timeout.</li>
 *   <li>{@code @RateLimiter(name = "ragSidecar")} declares no fallback so a rate-limit rejection
 *       stays visible to the breaker and is ignored by it instead of hiding failures.</li>
 *   <li>{@code enabled=false} returns an empty result without touching the network.</li>
 * </ul>
 *
 * <p>The sidecar only contributes citable pharmacopoeia text. Every failure ends in an empty result
 * through the fallback, so an unreachable sidecar can never block a prescription review or an AI
 * prescription assist. The deterministic {@code DrugSafetyRuleService} remains the source of truth
 * for TCM eighteen-incompatibility warnings.</p>
 */
@Component
public class RagSidecarClient {

    private static final Logger log = LoggerFactory.getLogger(RagSidecarClient.class);

    static final String HEALTH_PATH = "/health";
    static final String SEARCH_PATH = "/v1/rag/search";
    static final String HERB_SECTIONS_PATH = "/v1/rag/herb-sections";
    static final String COMPATIBILITY_PATH = "/v1/rag/compatibility-evidence";
    static final String VERIFY_CITATIONS_PATH = "/v1/rag/verify-citations";
    static final String TRACE_ID_HEADER = "X-Trace-Id";
    static final String CALLER_SERVICE_HEADER = "X-Caller-Service";
    static final String CALLER_SERVICE = "ai-service";
    static final String INSTANCE = "ragSidecar";

    // Defensive clamps mirroring the Python Pydantic request contract so an unvalidated caller
    // cannot turn the whole enrichment call into a 422.
    static final int DEFAULT_SEARCH_TOP_K = 5;
    static final int MAX_SEARCH_TOP_K = 50;
    static final int MAX_SECTIONS = 20;
    static final int MAX_HERB_FILTER = 50;
    static final int MAX_COMPATIBILITY_HERBS = 50;
    static final int MAX_QUERY_LENGTH = 500;
    static final int MAX_HERB_NAME_LENGTH = 100;
    static final int MAX_VARIANT_LENGTH = 50;
    static final int MAX_CITATION_IDS = 100;
    static final int MAX_RECALLED_IDS = 500;

    private final RestClient restClient;
    private final RagSidecarProperties properties;

    public RagSidecarClient(@Qualifier("ragSidecarRestClient") RestClient restClient,
            RagSidecarProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    public boolean isEnabled() {
        return properties != null && properties.isEnabled();
    }

    public String baseUrl() {
        return properties == null ? null : properties.getBaseUrl();
    }

    @CircuitBreaker(name = INSTANCE, fallbackMethod = "fallbackHealth")
    @RateLimiter(name = INSTANCE)
    public Optional<HealthResponse> health(String traceId) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        HealthResponse result = restClient.get()
                .uri(HEALTH_PATH)
                .headers(headers -> applyHeaders(headers, effectiveTraceId))
                .retrieve()
                .body(HealthResponse.class);
        return Optional.ofNullable(result);
    }

    @CircuitBreaker(name = INSTANCE, fallbackMethod = "fallbackSearch")
    @RateLimiter(name = INSTANCE)
    public Optional<SearchResponse> search(String query, List<String> sections, Integer topK,
            List<String> herbFilter, String traceId) {
        if (!isEnabled() || query == null || query.isBlank()) {
            return Optional.empty();
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", truncate(query.trim(), MAX_QUERY_LENGTH));
        if (sections != null && !sections.isEmpty()) {
            body.put("sections", limitStrings(sections, MAX_SECTIONS));
        }
        int effectiveTopK = topK == null ? DEFAULT_SEARCH_TOP_K
                : Math.max(1, Math.min(topK, MAX_SEARCH_TOP_K));
        body.put("topK", effectiveTopK);
        if (herbFilter != null && !herbFilter.isEmpty()) {
            body.put("herbFilter", limitStrings(herbFilter, MAX_HERB_FILTER));
        }
        SearchResponse result = restClient.post()
                .uri(SEARCH_PATH)
                .headers(headers -> applyHeaders(headers, effectiveTraceId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(SearchResponse.class);
        return Optional.ofNullable(result);
    }

    @CircuitBreaker(name = INSTANCE, fallbackMethod = "fallbackHerbSections")
    @RateLimiter(name = INSTANCE)
    public Optional<HerbSectionsResponse> herbSections(String herbName, String variant, List<String> sections,
            String traceId) {
        if (!isEnabled() || herbName == null || herbName.isBlank()) {
            return Optional.empty();
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("herbName", truncate(herbName.trim(), MAX_HERB_NAME_LENGTH));
        if (variant != null && !variant.isBlank()) {
            body.put("variant", truncate(variant.trim(), MAX_VARIANT_LENGTH));
        }
        if (sections != null && !sections.isEmpty()) {
            body.put("sections", limitStrings(sections, MAX_SECTIONS));
        }
        HerbSectionsResponse result = restClient.post()
                .uri(HERB_SECTIONS_PATH)
                .headers(headers -> applyHeaders(headers, effectiveTraceId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(HerbSectionsResponse.class);
        return Optional.ofNullable(result);
    }

    @CircuitBreaker(name = INSTANCE, fallbackMethod = "fallbackCompatibilityEvidence")
    @RateLimiter(name = INSTANCE)
    public List<CompatibilityPair> compatibilityEvidence(List<String> herbs, String traceId) {
        if (!isEnabled() || herbs == null || herbs.isEmpty()) {
            return List.of();
        }
        List<String> requested = limitStrings(herbs.stream()
                .filter(herb -> herb != null && !herb.isBlank())
                .map(String::trim)
                .toList(), MAX_COMPATIBILITY_HERBS);
        if (requested.isEmpty()) {
            return List.of();
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("herbs", requested);
        CompatibilityResponse result = restClient.post()
                .uri(COMPATIBILITY_PATH)
                .headers(headers -> applyHeaders(headers, effectiveTraceId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(CompatibilityResponse.class);
        if (result == null || result.pairs() == null) {
            return List.of();
        }
        return result.pairs().stream().filter(java.util.Objects::nonNull).toList();
    }

    @CircuitBreaker(name = INSTANCE, fallbackMethod = "fallbackVerifyCitations")
    @RateLimiter(name = INSTANCE)
    public Optional<VerifyCitationsResponse> verifyCitations(List<String> citationIds, List<String> recalledIds,
            String traceId) {
        if (!isEnabled() || citationIds == null || citationIds.isEmpty()) {
            return Optional.empty();
        }
        List<String> requested = limitStrings(citationIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(String::trim)
                .toList(), MAX_CITATION_IDS);
        if (requested.isEmpty()) {
            return Optional.empty();
        }
        List<String> recalled = recalledIds == null ? List.of()
                : limitStrings(recalledIds.stream()
                        .filter(id -> id != null && !id.isBlank())
                        .map(String::trim)
                        .toList(), MAX_RECALLED_IDS);
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("citationIds", requested);
        body.put("recalledIds", recalled);
        VerifyCitationsResponse result = restClient.post()
                .uri(VERIFY_CITATIONS_PATH)
                .headers(headers -> applyHeaders(headers, effectiveTraceId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(VerifyCitationsResponse.class);
        return Optional.ofNullable(result);
    }

    // ------------------------------------------------------------------ fallbacks

    private Optional<HealthResponse> fallbackHealth(String traceId, Throwable ex) {
        logDegraded("health", traceId, ex);
        return Optional.empty();
    }

    private Optional<SearchResponse> fallbackSearch(String query, List<String> sections, Integer topK,
            List<String> herbFilter, String traceId, Throwable ex) {
        logDegraded("search", traceId, ex);
        return Optional.empty();
    }

    private Optional<HerbSectionsResponse> fallbackHerbSections(String herbName, String variant,
            List<String> sections, String traceId, Throwable ex) {
        logDegraded("herb-sections", traceId, ex);
        return Optional.empty();
    }

    private List<CompatibilityPair> fallbackCompatibilityEvidence(List<String> herbs, String traceId, Throwable ex) {
        logDegraded("compatibility-evidence", traceId, ex);
        return List.of();
    }

    private Optional<VerifyCitationsResponse> fallbackVerifyCitations(List<String> citationIds,
            List<String> recalledIds, String traceId, Throwable ex) {
        logDegraded("verify-citations", traceId, ex);
        return Optional.empty();
    }

    private void applyHeaders(org.springframework.http.HttpHeaders headers, String traceId) {
        headers.set(TRACE_ID_HEADER, traceId);
        headers.set(CALLER_SERVICE_HEADER, CALLER_SERVICE);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
    }

    private void logDegraded(String endpoint, String traceId, Throwable ex) {
        log.warn("TCM RAG sidecar {} skipped traceId={} reason={}", endpoint,
                ServiceTokenProvider.resolveTraceId(traceId), describe(ex));
    }

    private List<String> limitStrings(List<String> values, int max) {
        List<String> limited = new ArrayList<>();
        for (String value : values) {
            if (limited.size() >= max) {
                break;
            }
            if (value != null && !value.isBlank()) {
                limited.add(value.trim());
            }
        }
        return limited;
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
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

    // ------------------------------------------------------------------ DTOs

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HealthResponse(String status, String retrievalMode, String corpusVersion, Integer herbCount,
            Integer sectionCount, Boolean bgeLoaded) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SearchHit(String citationId, String source, String herbName, String variant, String part,
            String section, Integer page, String snippet, Double score) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SearchResponse(String retrievalMode, Integer elapsedMs, List<SearchHit> hits) {

        public SearchResponse {
            hits = hits == null ? List.of() : List.copyOf(hits);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SectionItem(String citationId, String source, String herbName, String variant, String part,
            String section, Integer page, String snippet) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HerbSectionsResponse(String herbName, String variant, String retrievalMode, Integer elapsedMs,
            List<SectionItem> items) {

        public HerbSectionsResponse {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CompatibilityPair(String herbA, String herbB, String severity, String citationId, String source,
            String section, Integer page, String snippet) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CompatibilityResponse(String retrievalMode, Integer elapsedMs, List<CompatibilityPair> pairs) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VerifyCitationsResponse(List<String> validIds, List<String> invalidIds, Boolean allValid) {
    }
}
