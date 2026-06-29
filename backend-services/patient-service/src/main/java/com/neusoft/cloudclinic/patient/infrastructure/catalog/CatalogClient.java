package com.neusoft.cloudclinic.patient.infrastructure.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.patient.config.CatalogClientProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Component
public class CatalogClient {

    private static final String CALLER_SERVICE = "patient-service";
    private static final String TARGET_SERVICE = "catalog-service";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final ServiceTokenProvider serviceTokenProvider;

    public CatalogClient(@Qualifier("catalogRestClient") RestClient catalogRestClient, CatalogClientProperties properties,
            ObjectMapper objectMapper, ServiceTokenProvider serviceTokenProvider) {
        this.restClient = catalogRestClient;
        this.objectMapper = objectMapper;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public List<CatalogDepartmentSnapshot> listDepartments(String traceId) {
        return fetchList("/api/internal/catalog/departments", traceId, CatalogDepartmentSnapshot.class);
    }

    public List<CatalogDoctorSnapshot> listDoctors(Long departmentId, String traceId) {
        String path = departmentId == null
                ? "/api/internal/catalog/doctors?canRegister=true"
                : "/api/internal/catalog/doctors?departmentId=" + departmentId + "&canRegister=true";
        return fetchList(path, traceId, CatalogDoctorSnapshot.class);
    }

    private <T> List<T> fetchList(String path, String traceId, Class<T> type) {
        String activeTraceId = traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "catalog.read",
                activeTraceId, "default");
        try {
            String response = restClient.get().uri(path)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, activeTraceId)
                    .header(SecurityConstants.X_CALLER_SERVICE, CALLER_SERVICE)
                    .header(SecurityConstants.X_SERVICE_SCOPE, "catalog.read")
                    .retrieve()
                    .body(String.class);
            return parseDataList(response, type);
        } catch (RestClientException | IOException | IllegalArgumentException e) {
            return Collections.emptyList();
        }
    }

    private <T> List<T> parseDataList(String responseBody, Class<T> type) throws IOException {
        if (responseBody == null || responseBody.isBlank()) {
            return Collections.emptyList();
        }
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode data = root.get("data");
        if (data == null || data.isNull()) {
            return Collections.emptyList();
        }
        JsonNode listNode = resolveListNode(data);
        if (listNode == null || !listNode.isArray()) {
            return Collections.emptyList();
        }
        return objectMapper.readerForListOf(type).readValue(listNode);
    }

    private JsonNode resolveListNode(JsonNode data) {
        if (data.isArray()) {
            return data;
        }
        for (String fieldName : List.of("records", "content", "items", "list")) {
            JsonNode node = data.get(fieldName);
            if (node != null && node.isArray()) {
                return node;
            }
        }
        return null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CatalogDepartmentSnapshot(@JsonAlias("id") Long departmentId, String name, String description,
            String triageKeywords) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CatalogDoctorSnapshot(Long doctorProfileId, Long staffId, String doctorName, Long departmentId,
            String departmentName, String title, String specialty, BigDecimal registrationFee, Boolean canRegister) {
    }
}
