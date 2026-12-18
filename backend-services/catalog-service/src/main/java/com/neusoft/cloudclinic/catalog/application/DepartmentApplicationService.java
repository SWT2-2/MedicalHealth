package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.dto.DepartmentRequest;
import com.neusoft.cloudclinic.catalog.dto.DepartmentResponse;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
public class DepartmentApplicationService {

    private final DepartmentRepository departmentRepository;
    private final CatalogCacheService catalogCacheService;

    public DepartmentApplicationService(DepartmentRepository departmentRepository) {
        this(departmentRepository, CatalogCacheService.noop());
    }

    @Autowired
    public DepartmentApplicationService(DepartmentRepository departmentRepository,
            CatalogCacheService catalogCacheService) {
        this.departmentRepository = departmentRepository;
        this.catalogCacheService = catalogCacheService;
    }

    public List<DepartmentResponse> listDepartments(CatalogStatus status) {
        List<DepartmentResponse> cached = catalogCacheService.getDepartments(status);
        if (cached != null) {
            return cached;
        }
        List<Department> departments = status == null
                ? departmentRepository.findAll()
                : departmentRepository.findByStatusOrderBySortOrderAscNameAsc(status);
        List<DepartmentResponse> responses = departments.stream()
                .sorted(Comparator.comparing((Department d) -> d.getSortOrder() == null ? 0 : d.getSortOrder())
                        .thenComparing(Department::getName))
                .map(CatalogMappingSupport::toDepartmentResponse)
                .toList();
        catalogCacheService.putDepartments(status, responses);
        return responses;
    }

    @Transactional
    public DepartmentResponse createDepartment(DepartmentRequest request, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        if (departmentRepository.existsByCode(request.getCode())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "科室编码已存在");
        }
        Department department = new Department();
        apply(department, request);
        Department saved = departmentRepository.save(department);
        AfterCommitExecutor.run(catalogCacheService::evictAllDepartments);
        return CatalogMappingSupport.toDepartmentResponse(saved);
    }

    @Transactional
    public DepartmentResponse updateDepartment(Long id, DepartmentRequest request, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        Department department = departmentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        departmentRepository.findByCode(request.getCode())
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new BusinessException(ErrorCode.STATE_CONFLICT, "科室编码已存在");
                });
        apply(department, request);
        AfterCommitExecutor.run(catalogCacheService::evictAllDepartments);
        return CatalogMappingSupport.toDepartmentResponse(department);
    }

    private void apply(Department department, DepartmentRequest request) {
        department.setCode(request.getCode());
        department.setName(request.getName());
        department.setDepartmentType(request.getDepartmentType());
        department.setLocation(request.getLocation());
        department.setTriageEnabled(request.getTriageEnabled() == null ? Boolean.FALSE : request.getTriageEnabled());
        department.setTriageKeywords(request.getTriageKeywords());
        department.setDescription(request.getDescription());
        department.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        department.setStatus(request.getStatus() == null ? CatalogStatus.ENABLED : request.getStatus());
    }
}
