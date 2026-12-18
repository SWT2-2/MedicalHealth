package com.neusoft.cloudclinic.catalog.controller;

import com.neusoft.cloudclinic.catalog.application.CatalogMaintenanceService;
import com.neusoft.cloudclinic.catalog.application.CatalogQueryService;
import com.neusoft.cloudclinic.catalog.application.DepartmentApplicationService;
import com.neusoft.cloudclinic.catalog.application.DoctorQueryService;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.dto.DepartmentResponse;
import com.neusoft.cloudclinic.catalog.dto.DoctorSummaryResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.security.ServiceTokenGuard;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/catalog")
public class InternalCatalogReadController {

    private final DepartmentApplicationService departmentApplicationService;
    private final DoctorQueryService doctorQueryService;
    private final CatalogMaintenanceService catalogMaintenanceService;
    private final CatalogQueryService catalogQueryService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalCatalogReadController(DepartmentApplicationService departmentApplicationService,
            DoctorQueryService doctorQueryService, CatalogMaintenanceService catalogMaintenanceService,
            CatalogQueryService catalogQueryService, ServiceTokenGuard serviceTokenGuard) {
        this.departmentApplicationService = departmentApplicationService;
        this.doctorQueryService = doctorQueryService;
        this.catalogMaintenanceService = catalogMaintenanceService;
        this.catalogQueryService = catalogQueryService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/departments")
    public Result<List<DepartmentResponse>> departments(
            @RequestParam(required = false) CatalogStatus status,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        serviceTokenGuard.requireScope(authorization, "catalog.read", traceId);
        return Result.success(departmentApplicationService.listDepartments(status));
    }

    @GetMapping("/medical-items/{itemId}")
    public Result<MedicalItemResponse> getMedicalItem(@PathVariable Long itemId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        serviceTokenGuard.requireScope(authorization, "catalog.read", traceId);
        return Result.success(catalogMaintenanceService.getMedicalItem(itemId));
    }

    @GetMapping("/medicines/lookup")
    public Result<MedicineResponse> lookupMedicine(
            @RequestParam(required = false) Long medicineId,
            @RequestParam(required = false) String name,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        serviceTokenGuard.requireScope(authorization, "catalog.read", traceId);
        if (medicineId != null) {
            return Result.success(catalogMaintenanceService.findMedicine(medicineId));
        }
        return Result.success(catalogMaintenanceService.findEnabledMedicineByName(name));
    }

    @GetMapping("/medicines/search")
    public Result<List<MedicineResponse>> searchMedicines(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String dosageForm,
            @RequestParam(required = false) Integer limit,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        serviceTokenGuard.requireScope(authorization, "catalog.read", traceId);
        return Result.success(catalogQueryService.searchEnabledMedicines(keyword, dosageForm, limit));
    }

    @GetMapping("/doctors")
    public Result<List<DoctorSummaryResponse>> doctors(
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Boolean canRegister,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        serviceTokenGuard.requireScope(authorization, "catalog.read", traceId);
        return Result.success(doctorQueryService.listDoctors(departmentId, canRegister, startDate, endDate));
    }
}
