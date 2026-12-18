package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicalItem;
import com.neusoft.cloudclinic.catalog.domain.MedicineCatalog;
import com.neusoft.cloudclinic.catalog.domain.PrescriptionTemplate;
import com.neusoft.cloudclinic.catalog.domain.PrescriptionTemplateItem;
import com.neusoft.cloudclinic.catalog.domain.TemplateScope;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicineCatalogRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateDetailResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateItemResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateRequest;
import com.neusoft.cloudclinic.catalog.repository.MedicalItemRepository;
import com.neusoft.cloudclinic.catalog.repository.MedicineCatalogRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateItemRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogMaintenanceService {

    private final MedicineCatalogRepository medicineRepository;
    private final MedicalItemRepository medicalItemRepository;
    private final PrescriptionTemplateRepository templateRepository;
    private final PrescriptionTemplateItemRepository templateItemRepository;
    private final CatalogCacheService catalogCacheService;

    public CatalogMaintenanceService(MedicineCatalogRepository medicineRepository,
            MedicalItemRepository medicalItemRepository, PrescriptionTemplateRepository templateRepository,
            PrescriptionTemplateItemRepository templateItemRepository) {
        this(medicineRepository, medicalItemRepository, templateRepository, templateItemRepository,
                CatalogCacheService.noop());
    }

    @Autowired
    public CatalogMaintenanceService(MedicineCatalogRepository medicineRepository,
            MedicalItemRepository medicalItemRepository, PrescriptionTemplateRepository templateRepository,
            PrescriptionTemplateItemRepository templateItemRepository, CatalogCacheService catalogCacheService) {
        this.medicineRepository = medicineRepository;
        this.medicalItemRepository = medicalItemRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
        this.catalogCacheService = catalogCacheService;
    }

    @Transactional
    public MedicineResponse createMedicine(MedicineCatalogRequest request, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        MedicineCatalog medicine = new MedicineCatalog();
        applyMedicine(medicine, request);
        MedicineCatalog saved = medicineRepository.save(medicine);
        AfterCommitExecutor.run(() -> catalogCacheService.evictMedicine(saved.getId()));
        return CatalogMappingSupport.toMedicineResponse(saved);
    }

    @Transactional
    public MedicineResponse updateMedicine(Long medicineId, MedicineCatalogRequest request,
            CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        MedicineCatalog medicine = medicineRepository.findById(medicineId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        applyMedicine(medicine, request);
        AfterCommitExecutor.run(() -> catalogCacheService.evictMedicine(medicineId));
        return CatalogMappingSupport.toMedicineResponse(medicine);
    }

    @Transactional
    public MedicineResponse disableMedicine(Long medicineId, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        MedicineCatalog medicine = medicineRepository.findById(medicineId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        medicine.setStatus(CatalogStatus.DISABLED);
        AfterCommitExecutor.run(() -> catalogCacheService.evictMedicine(medicineId));
        return CatalogMappingSupport.toMedicineResponse(medicine);
    }

    @Transactional(readOnly = true)
    public MedicalItemResponse getMedicalItem(Long itemId) {
        MedicalItemResponse item = catalogCacheService.getOrLoadNullableMedicalItem(itemId,
                () -> medicalItemRepository.findById(itemId)
                        .map(CatalogMappingSupport::toMedicalItemResponse)
                        .orElse(null));
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return item;
    }

    @Transactional(readOnly = true)
    public MedicineResponse getMedicine(Long medicineId) {
        MedicineResponse medicine = catalogCacheService.getOrLoadNullableMedicine(medicineId,
                () -> medicineRepository.findById(medicineId)
                        .map(CatalogMappingSupport::toMedicineResponse)
                        .orElse(null));
        if (medicine == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return medicine;
    }

    @Transactional(readOnly = true)
    public MedicineResponse findMedicine(Long medicineId) {
        return catalogCacheService.getOrLoadNullableMedicine(medicineId,
                () -> medicineRepository.findById(medicineId)
                        .map(CatalogMappingSupport::toMedicineResponse)
                        .orElse(null));
    }

    @Transactional(readOnly = true)
    public MedicineResponse findEnabledMedicineByName(String medicineName) {
        if (medicineName == null || medicineName.isBlank()) {
            return null;
        }
        String trimmed = medicineName.trim();
        // Match both the generic name and the trade name; ambiguous matches are rejected instead of
        // silently picking an arbitrary specification/price.
        var enabledMatches = medicineRepository
                .findByGenericNameIgnoreCaseOrTradeNameIgnoreCase(trimmed, trimmed)
                .stream()
                .filter(medicine -> medicine.getStatus() == CatalogStatus.ENABLED)
                .toList();
        if (enabledMatches.size() != 1) {
            return null;
        }
        return CatalogMappingSupport.toMedicineResponse(enabledMatches.get(0));
    }

    @Transactional
    public MedicalItemResponse createMedicalItem(MedicalItemRequest request, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        MedicalItem item = new MedicalItem();
        applyMedicalItem(item, request);
        MedicalItem saved = medicalItemRepository.save(item);
        AfterCommitExecutor.run(() -> catalogCacheService.evictMedicalItem(saved.getId()));
        return CatalogMappingSupport.toMedicalItemResponse(saved);
    }

    @Transactional
    public MedicalItemResponse updateMedicalItem(Long itemId, MedicalItemRequest request,
            CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        MedicalItem item = medicalItemRepository.findById(itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        applyMedicalItem(item, request);
        AfterCommitExecutor.run(() -> catalogCacheService.evictMedicalItem(itemId));
        return CatalogMappingSupport.toMedicalItemResponse(item);
    }

    @Transactional
    public MedicalItemResponse disableMedicalItem(Long itemId, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        MedicalItem item = medicalItemRepository.findById(itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        item.setStatus(CatalogStatus.DISABLED);
        AfterCommitExecutor.run(() -> catalogCacheService.evictMedicalItem(itemId));
        return CatalogMappingSupport.toMedicalItemResponse(item);
    }

    @Transactional
    public PrescriptionTemplateDetailResponse createTemplate(PrescriptionTemplateRequest request,
            CurrentUserInfo operator) {
        requireTemplateMaintenanceAccess(operator, null, request);
        PrescriptionTemplate template = new PrescriptionTemplate();
        applyTemplate(template, request);
        templateRepository.save(template);
        replaceTemplateItems(template.getId(), request.items());
        return templateDetail(template);
    }

    @Transactional
    public PrescriptionTemplateDetailResponse updateTemplate(Long templateId, PrescriptionTemplateRequest request,
            CurrentUserInfo operator) {
        PrescriptionTemplate template = templateRepository.findById(templateId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireTemplateMaintenanceAccess(operator, template, request);
        applyTemplate(template, request);
        replaceTemplateItems(template.getId(), request.items());
        return templateDetail(template);
    }

    @Transactional
    public PrescriptionTemplateDetailResponse disableTemplate(Long templateId, CurrentUserInfo operator) {
        PrescriptionTemplate template = templateRepository.findById(templateId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireTemplateMaintenanceAccess(operator, template, null);
        template.setStatus(CatalogStatus.DISABLED);
        return templateDetail(template);
    }

    private void applyMedicine(MedicineCatalog medicine, MedicineCatalogRequest request) {
        medicine.setMedicineCode(request.medicineCode().trim());
        medicine.setGenericName(request.genericName().trim());
        medicine.setTradeName(trim(request.tradeName()));
        medicine.setSpecification(trim(request.specification()));
        medicine.setDosageForm(trim(request.dosageForm()));
        medicine.setUnit(trim(request.unit()));
        medicine.setPrice(request.price());
        medicine.setStockUnit(trim(request.stockUnit()));
        medicine.setStatus(request.status() == null ? CatalogStatus.ENABLED : request.status());
    }

    private void applyMedicalItem(MedicalItem item, MedicalItemRequest request) {
        item.setItemCode(request.itemCode().trim());
        item.setName(request.name().trim());
        item.setItemType(request.itemType());
        item.setPrice(request.price());
        item.setExecutionDepartmentId(request.executionDepartmentId());
        item.setExecutionDepartmentName(trim(request.executionDepartmentName()));
        item.setSampleRequirement(trim(request.sampleRequirement()));
        item.setBodyPart(trim(request.bodyPart()));
        item.setTreatmentInstruction(trim(request.treatmentInstruction()));
        item.setStatus(request.status() == null ? CatalogStatus.ENABLED : request.status());
    }

    private void applyTemplate(PrescriptionTemplate template, PrescriptionTemplateRequest request) {
        template.setTemplateCode(request.templateCode().trim());
        template.setName(request.name().trim());
        template.setScope(request.scope());
        template.setDepartmentId(request.departmentId());
        template.setDoctorProfileId(request.doctorProfileId());
        template.setDescription(trim(request.description()));
        template.setStatus(request.status() == null ? CatalogStatus.ENABLED : request.status());
    }

    private void requireTemplateMaintenanceAccess(CurrentUserInfo operator, PrescriptionTemplate currentTemplate,
            PrescriptionTemplateRequest request) {
        if (operator == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only doctors or administrators can maintain prescription templates");
        }
        if ("ADMIN".equals(operator.getActiveRole())) {
            return;
        }
        if (!"DOCTOR".equals(operator.getActiveRole()) || operator.getProfileId() == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only doctors or administrators can maintain prescription templates");
        }
        if (currentTemplate != null && !isOwnDoctorTemplate(operator, currentTemplate.getScope(),
                currentTemplate.getDoctorProfileId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "doctors can only maintain their own prescription templates");
        }
        if (request != null && !isOwnDoctorTemplate(operator, request.scope(), request.doctorProfileId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "doctors can only maintain their own prescription templates");
        }
    }

    private boolean isOwnDoctorTemplate(CurrentUserInfo operator, TemplateScope scope, Long doctorProfileId) {
        return scope == TemplateScope.DOCTOR
                && doctorProfileId != null
                && doctorProfileId.equals(operator.getProfileId());
    }

    private void replaceTemplateItems(Long templateId, List<PrescriptionTemplateRequest.Item> requestItems) {
        templateItemRepository.deleteAll(templateItemRepository.findByTemplateIdOrderBySortOrderAsc(templateId));
        if (requestItems == null || requestItems.isEmpty()) {
            return;
        }
        for (int index = 0; index < requestItems.size(); index++) {
            PrescriptionTemplateRequest.Item request = requestItems.get(index);
            PrescriptionTemplateItem item = new PrescriptionTemplateItem();
            item.setTemplateId(templateId);
            item.setMedicineId(request.medicineId());
            item.setMedicineCode(textOrDefault(request.medicineCode(), "CUSTOM-" + (index + 1)));
            item.setMedicineName(request.medicineName().trim());
            item.setSpecification(trim(request.specification()));
            item.setDosageForm(trim(request.dosageForm()));
            item.setUnitPrice(request.unitPrice());
            item.setQuantity(request.quantity());
            item.setUnit(trim(request.unit()));
            item.setDosage(trim(request.dosage()));
            item.setFrequency(trim(request.frequency()));
            item.setUsageMethod(trim(request.usageMethod()));
            item.setDays(request.days());
            item.setSortOrder(request.sortOrder() == null ? index + 1 : request.sortOrder());
            templateItemRepository.save(item);
        }
    }

    private PrescriptionTemplateDetailResponse templateDetail(PrescriptionTemplate template) {
        List<PrescriptionTemplateItemResponse> items = templateItemRepository
                .findByTemplateIdOrderBySortOrderAsc(template.getId()).stream()
                .map(CatalogMappingSupport::toTemplateItemResponse).toList();
        return CatalogMappingSupport.toTemplateDetail(template, items);
    }

    private String textOrDefault(String value, String defaultValue) {
        String trimmed = trim(value);
        return trimmed == null ? defaultValue : trimmed;
    }

    private String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
