package com.neusoft.cloudclinic.catalog.controller;

import com.neusoft.cloudclinic.catalog.application.CatalogQueryService;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicalItemType;
import com.neusoft.cloudclinic.catalog.domain.TemplateScope;
import com.neusoft.cloudclinic.catalog.application.CatalogMaintenanceService;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicineCatalogRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateDetailResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateRequest;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateSummaryResponse;
import com.neusoft.cloudclinic.common.api.PageRequest;
import com.neusoft.cloudclinic.common.api.PageResult;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/catalog")
public class CatalogItemController {

    private final CatalogQueryService queryService;
    private final CatalogMaintenanceService maintenanceService;

    public CatalogItemController(CatalogQueryService queryService, CatalogMaintenanceService maintenanceService) {
        this.queryService = queryService;
        this.maintenanceService = maintenanceService;
    }

    @GetMapping("/medicines")
    public Result<PageResult<MedicineResponse>> listMedicines(@RequestParam(required = false) String keyword,
            @RequestParam(required = false) CatalogStatus status,
            PageRequest pageRequest) {
        return Result.success(queryService.listMedicines(keyword, status, pageRequest));
    }

    @PostMapping("/medicines")
    public Result<MedicineResponse> createMedicine(@Valid @RequestBody MedicineCatalogRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.createMedicine(request, currentUser));
    }

    @PutMapping("/medicines/{id}")
    public Result<MedicineResponse> updateMedicine(@PathVariable Long id,
            @Valid @RequestBody MedicineCatalogRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.updateMedicine(id, request, currentUser));
    }

    @PostMapping("/medicines/{id}/disable")
    public Result<MedicineResponse> disableMedicine(@PathVariable Long id,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.disableMedicine(id, currentUser));
    }

    @GetMapping("/medical-items")
    public Result<PageResult<MedicalItemResponse>> listMedicalItems(@RequestParam(required = false) MedicalItemType itemType,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) CatalogStatus status,
            PageRequest pageRequest) {
        return Result.success(queryService.listMedicalItems(itemType, keyword, status, pageRequest));
    }

    @PostMapping("/medical-items")
    public Result<MedicalItemResponse> createMedicalItem(@Valid @RequestBody MedicalItemRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.createMedicalItem(request, currentUser));
    }

    @PutMapping("/medical-items/{id}")
    public Result<MedicalItemResponse> updateMedicalItem(@PathVariable Long id,
            @Valid @RequestBody MedicalItemRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.updateMedicalItem(id, request, currentUser));
    }

    @PostMapping("/medical-items/{id}/disable")
    public Result<MedicalItemResponse> disableMedicalItem(@PathVariable Long id,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.disableMedicalItem(id, currentUser));
    }

    @GetMapping("/prescription-templates")
    public Result<PageResult<PrescriptionTemplateSummaryResponse>> listTemplates(@RequestParam(required = false) TemplateScope scope,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long doctorProfileId,
            @RequestParam(required = false) CatalogStatus status,
            PageRequest pageRequest) {
        return Result.success(queryService.listPrescriptionTemplates(scope, departmentId, doctorProfileId, status, pageRequest));
    }

    @PostMapping("/prescription-templates")
    public Result<PrescriptionTemplateDetailResponse> createTemplate(
            @Valid @RequestBody PrescriptionTemplateRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.createTemplate(request, currentUser));
    }

    @GetMapping("/prescription-templates/{id}")
    public Result<PrescriptionTemplateDetailResponse> templateDetail(@PathVariable Long id) {
        return Result.success(queryService.getPrescriptionTemplate(id));
    }

    @PutMapping("/prescription-templates/{id}")
    public Result<PrescriptionTemplateDetailResponse> updateTemplate(@PathVariable Long id,
            @Valid @RequestBody PrescriptionTemplateRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.updateTemplate(id, request, currentUser));
    }

    @PostMapping("/prescription-templates/{id}/disable")
    public Result<PrescriptionTemplateDetailResponse> disableTemplate(@PathVariable Long id,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(maintenanceService.disableTemplate(id, currentUser));
    }
}
