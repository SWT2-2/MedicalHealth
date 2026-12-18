package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicalItemType;
import com.neusoft.cloudclinic.catalog.domain.MedicineCatalog;
import com.neusoft.cloudclinic.catalog.domain.PrescriptionTemplate;
import com.neusoft.cloudclinic.catalog.domain.PrescriptionTemplateItem;
import com.neusoft.cloudclinic.catalog.domain.TemplateScope;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateDetailResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateItemResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateSummaryResponse;
import com.neusoft.cloudclinic.catalog.repository.MedicalItemRepository;
import com.neusoft.cloudclinic.catalog.repository.MedicineCatalogRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateItemRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateRepository;
import com.neusoft.cloudclinic.common.api.PageRequest;
import com.neusoft.cloudclinic.common.api.PageResult;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class CatalogQueryService {

    private final MedicineCatalogRepository medicineCatalogRepository;
    private final MedicalItemRepository medicalItemRepository;
    private final PrescriptionTemplateRepository templateRepository;
    private final PrescriptionTemplateItemRepository templateItemRepository;

    public CatalogQueryService(MedicineCatalogRepository medicineCatalogRepository,
            MedicalItemRepository medicalItemRepository,
            PrescriptionTemplateRepository templateRepository,
            PrescriptionTemplateItemRepository templateItemRepository) {
        this.medicineCatalogRepository = medicineCatalogRepository;
        this.medicalItemRepository = medicalItemRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
    }

    public PageResult<MedicineResponse> listMedicines(String keyword, CatalogStatus status, PageRequest pageRequest) {
        CatalogStatus effectiveStatus = status == null ? CatalogStatus.ENABLED : status;
        Page<MedicineCatalog> page = medicineCatalogRepository.findAll((root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(cb.equal(root.get("status"), effectiveStatus));
            if (keyword != null && !keyword.isBlank()) {
                String like = "%" + keyword.trim() + "%";
                predicates.add(cb.or(
                        cb.like(root.get("medicineCode"), like),
                        cb.like(root.get("genericName"), like),
                        cb.like(root.get("tradeName"), like)));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, PageSupport.toPageable(pageRequest));
        return PageResult.of(page.map(CatalogMappingSupport::toMedicineResponse).getContent(), page.getTotalElements(),
                pageRequest == null ? 1 : pageRequest.getPage(), pageRequest == null ? 20 : pageRequest.getSize());
    }

    /**
     * Internal read-side medicine search. Only enabled medicines are returned, and every item is
     * mapped through {@link CatalogMappingSupport#toMedicineResponse} so the real catalog
     * {@code price} is kept intact for downstream prescription tooling.
     */
    public List<MedicineResponse> searchEnabledMedicines(String keyword, String dosageForm, Integer limit) {
        int effectiveLimit = limit == null ? 20 : limit;
        if (effectiveLimit < 1 || effectiveLimit > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "limit 需在 1-100 之间");
        }
        String trimmedKeyword = keyword == null ? null : keyword.trim();
        String trimmedDosageForm = dosageForm == null ? null : dosageForm.trim();
        Page<MedicineCatalog> page = medicineCatalogRepository.findAll((root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(cb.equal(root.get("status"), CatalogStatus.ENABLED));
            if (trimmedKeyword != null && !trimmedKeyword.isEmpty()) {
                String like = "%" + trimmedKeyword.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("medicineCode")), like),
                        cb.like(cb.lower(root.get("genericName")), like),
                        cb.like(cb.lower(root.get("tradeName")), like)));
            }
            if (trimmedDosageForm != null && !trimmedDosageForm.isEmpty()) {
                predicates.add(cb.equal(cb.lower(root.get("dosageForm")),
                        trimmedDosageForm.toLowerCase(Locale.ROOT)));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, org.springframework.data.domain.PageRequest.of(0, effectiveLimit,
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.ASC, "id")));
        return page.getContent().stream().map(CatalogMappingSupport::toMedicineResponse).toList();
    }

    public PageResult<MedicalItemResponse> listMedicalItems(MedicalItemType itemType, String keyword,
            CatalogStatus status, PageRequest pageRequest) {
        CatalogStatus effectiveStatus = status == null ? CatalogStatus.ENABLED : status;
        Page<com.neusoft.cloudclinic.catalog.domain.MedicalItem> page = medicalItemRepository.findAll((root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(cb.equal(root.get("status"), effectiveStatus));
            if (itemType != null) {
                predicates.add(cb.equal(root.get("itemType"), itemType));
            }
            if (keyword != null && !keyword.isBlank()) {
                String like = "%" + keyword.trim() + "%";
                predicates.add(cb.or(cb.like(root.get("itemCode"), like), cb.like(root.get("name"), like)));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, PageSupport.toPageable(pageRequest));
        return PageResult.of(page.map(CatalogMappingSupport::toMedicalItemResponse).getContent(),
                page.getTotalElements(), pageRequest == null ? 1 : pageRequest.getPage(),
                pageRequest == null ? 20 : pageRequest.getSize());
    }

    public PageResult<PrescriptionTemplateSummaryResponse> listPrescriptionTemplates(TemplateScope scope,
            Long departmentId, Long doctorProfileId, CatalogStatus status, PageRequest pageRequest) {
        CatalogStatus effectiveStatus = status == null ? CatalogStatus.ENABLED : status;
        Page<PrescriptionTemplate> page = templateRepository.findAll((root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(cb.equal(root.get("status"), effectiveStatus));
            if (scope != null) {
                predicates.add(cb.equal(root.get("scope"), scope));
            }
            if (departmentId != null) {
                predicates.add(cb.equal(root.get("departmentId"), departmentId));
            }
            if (doctorProfileId != null) {
                predicates.add(cb.equal(root.get("doctorProfileId"), doctorProfileId));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, PageSupport.toPageable(pageRequest));
        return PageResult.of(page.map(CatalogMappingSupport::toTemplateSummary).getContent(),
                page.getTotalElements(), pageRequest == null ? 1 : pageRequest.getPage(),
                pageRequest == null ? 20 : pageRequest.getSize());
    }

    public PrescriptionTemplateDetailResponse getPrescriptionTemplate(Long id) {
        PrescriptionTemplate template = templateRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        List<PrescriptionTemplateItemResponse> items = templateItemRepository.findByTemplateIdOrderBySortOrderAsc(id)
                .stream().map(CatalogMappingSupport::toTemplateItemResponse).toList();
        return CatalogMappingSupport.toTemplateDetail(template, items);
    }
}
