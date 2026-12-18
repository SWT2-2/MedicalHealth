package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Read-only catalog access for the triage assistant: department-agnostic medicine search and
 * available doctor schedules. These endpoints are public catalog resources, so no actor envelope is
 * required — only the {@code catalog.read} ServiceToken scope.
 */
@Component
public class AiCatalogClient extends AiDownstreamClient {

    public AiCatalogClient(RestClient restClient, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        super(restClient, serviceTokenProvider, objectMapper, "catalog-service");
    }

    public List<Department> listDepartments(String traceId) {
        JsonNode data = data(get("/api/internal/catalog/departments", "catalog.read", null, traceId));
        return toList(data, Department.class);
    }

    public List<Medicine> searchMedicines(String keyword, String dosageForm, Integer limit, String traceId) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("keyword", keyword);
        query.put("dosageForm", dosageForm);
        query.put("limit", limit);
        JsonNode data = data(get(uri("/api/internal/catalog/medicines/search", query), "catalog.read", null,
                traceId));
        return toList(data, Medicine.class);
    }

    public List<AvailableSchedule> findAvailableSchedules(Long departmentId, Long doctorProfileId,
            LocalDate startDate, LocalDate endDate, String traceId) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("departmentId", departmentId);
        query.put("doctorProfileId", doctorProfileId);
        query.put("startDate", startDate == null ? null : startDate.toString());
        query.put("endDate", endDate == null ? null : endDate.toString());
        JsonNode data = data(get(uri("/api/internal/catalog/schedules/available", query), "catalog.read", null,
                traceId));
        return toList(data, AvailableSchedule.class);
    }

    /** Fields strictly aligned with {@code MedicineResponse} of catalog-service. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Medicine(Long id, String medicineCode, String genericName, String tradeName,
            String specification, String dosageForm, String unit, BigDecimal price, String status) {
    }

    /** Fields strictly aligned with {@code DepartmentResponse} of catalog-service. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Department(Long id, String code, String name, String departmentType, String location,
            Boolean triageEnabled, String triageKeywords, String status) {
    }

    /** Fields strictly aligned with {@code ScheduleSnapshotResponse} of catalog-service. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AvailableSchedule(Long scheduleId, Long doctorProfileId, Long staffId, String doctorName,
            Long departmentId, String departmentName, LocalDate scheduleDate, String timeSlot,
            Integer totalQuota, Integer remainingQuota, BigDecimal registrationFee, String status) {
    }
}
