package com.neusoft.cloudclinic.catalog.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.catalog.application.CatalogMaintenanceService;
import com.neusoft.cloudclinic.catalog.application.CatalogQueryService;
import com.neusoft.cloudclinic.catalog.application.DepartmentApplicationService;
import com.neusoft.cloudclinic.catalog.application.DoctorQueryService;
import com.neusoft.cloudclinic.catalog.application.ScheduleApplicationService;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.ScheduleStatus;
import com.neusoft.cloudclinic.catalog.domain.ScheduleTimeSlot;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSnapshotResponse;
import com.neusoft.cloudclinic.catalog.security.ServiceTokenGuard;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalCatalogControllerContractTest {

    private final ScheduleApplicationService scheduleService = mock(ScheduleApplicationService.class);
    private final CatalogQueryService catalogQueryService = mock(CatalogQueryService.class);
    private ServiceTokenProvider tokenProvider;
    private MockMvc scheduleMvc;
    private MockMvc readMvc;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("catalog-contract-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        ServiceTokenGuard guard = new ServiceTokenGuard(tokenProvider);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

        InternalScheduleController scheduleController = new InternalScheduleController(scheduleService, guard);
        scheduleMvc = MockMvcBuilders.standaloneSetup(scheduleController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();

        InternalCatalogReadController readController = new InternalCatalogReadController(
                mock(DepartmentApplicationService.class), mock(DoctorQueryService.class),
                mock(CatalogMaintenanceService.class), catalogQueryService, guard);
        readMvc = MockMvcBuilders.standaloneSetup(readController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void availableSchedulesDelegatesToApplicationServiceWithCatalogReadScope() throws Exception {
        LocalDate start = LocalDate.of(2026, 12, 18);
        LocalDate end = LocalDate.of(2026, 12, 25);
        when(scheduleService.findAvailableSchedules(101L, null, start, end))
                .thenReturn(List.of(new ScheduleSnapshotResponse(500L, 20L, 30L, "王医生", 101L, "呼吸内科",
                        start, ScheduleTimeSlot.MORNING, 10, 4, new BigDecimal("15.00"),
                        ScheduleStatus.OPEN, 0L)));

        scheduleMvc.perform(get("/api/internal/catalog/schedules/available")
                        .param("departmentId", "101")
                        .param("startDate", "2026-12-18")
                        .param("endDate", "2026-12-25")
                        .header(HttpHeaders.AUTHORIZATION, bearer("catalog.read", "trace-catalog-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data[0].scheduleId").value(500))
                .andExpect(jsonPath("$.data[0].doctorName").value("王医生"))
                .andExpect(jsonPath("$.data[0].remainingQuota").value(4));

        org.mockito.Mockito.verify(scheduleService).findAvailableSchedules(101L, null, start, end);
    }

    @Test
    void availableSchedulesWithoutCatalogReadScopeReturns403() throws Exception {
        scheduleMvc.perform(get("/api/internal/catalog/schedules/available")
                        .header(HttpHeaders.AUTHORIZATION, bearer("catalog.schedule.reserve", "trace-catalog-2")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(scheduleService);
    }

    @Test
    void medicineSearchReturnsEnabledMedicineWithRealPrice() throws Exception {
        when(catalogQueryService.searchEnabledMedicines("阿莫", "片剂", 5))
                .thenReturn(List.of(new MedicineResponse(11L, "MED-AMOX-001", "阿莫西林", "阿莫仙",
                        "0.25g*24粒", "片剂", "盒", new BigDecimal("23.50"), "盒",
                        CatalogStatus.ENABLED, 0L)));

        readMvc.perform(get("/api/internal/catalog/medicines/search")
                        .param("keyword", "阿莫")
                        .param("dosageForm", "片剂")
                        .param("limit", "5")
                        .header(HttpHeaders.AUTHORIZATION, bearer("catalog.read", "trace-catalog-3")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data[0].id").value(11))
                .andExpect(jsonPath("$.data[0].medicineCode").value("MED-AMOX-001"))
                .andExpect(jsonPath("$.data[0].dosageForm").value("片剂"))
                .andExpect(jsonPath("$.data[0].price").value(23.5))
                .andExpect(jsonPath("$.data[0].status").value("ENABLED"));

        org.mockito.Mockito.verify(catalogQueryService).searchEnabledMedicines("阿莫", "片剂", 5);
    }

    @Test
    void medicineSearchWithoutCatalogReadScopeReturns403() throws Exception {
        readMvc.perform(get("/api/internal/catalog/medicines/search")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.summary.read", "trace-catalog-4")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(catalogQueryService);
    }

    private String bearer(String scope, String traceId) {
        return "Bearer " + tokenProvider.generateToken("ai-service", "catalog-service", scope, traceId, null);
    }
}
