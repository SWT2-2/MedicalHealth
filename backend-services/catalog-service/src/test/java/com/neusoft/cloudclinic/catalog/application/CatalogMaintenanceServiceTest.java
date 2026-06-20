package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicalItemType;
import com.neusoft.cloudclinic.catalog.domain.PrescriptionTemplate;
import com.neusoft.cloudclinic.catalog.domain.TemplateScope;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicineCatalogRequest;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateRequest;
import com.neusoft.cloudclinic.catalog.repository.MedicalItemRepository;
import com.neusoft.cloudclinic.catalog.repository.MedicineCatalogRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateItemRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CatalogMaintenanceServiceTest {

    private final MedicineCatalogRepository medicineRepository = mock(MedicineCatalogRepository.class);
    private final MedicalItemRepository medicalItemRepository = mock(MedicalItemRepository.class);
    private final PrescriptionTemplateRepository templateRepository = mock(PrescriptionTemplateRepository.class);
    private final PrescriptionTemplateItemRepository templateItemRepository =
            mock(PrescriptionTemplateItemRepository.class);
    private final CatalogMaintenanceService service = new CatalogMaintenanceService(medicineRepository,
            medicalItemRepository, templateRepository, templateItemRepository);

    @Test
    void nonAdminCannotMaintainMedicinesOrMedicalItemsBeforeRepositoryLookup() {
        assertForbidden(() -> service.createMedicine(medicineRequest(), doctorUser()));
        assertForbidden(() -> service.updateMedicine(10L, medicineRequest(), doctorUser()));
        assertForbidden(() -> service.disableMedicine(10L, doctorUser()));
        assertForbidden(() -> service.createMedicalItem(medicalItemRequest(), doctorUser()));
        assertForbidden(() -> service.updateMedicalItem(20L, medicalItemRequest(), doctorUser()));
        assertForbidden(() -> service.disableMedicalItem(20L, doctorUser()));

        verify(medicineRepository, never()).findById(10L);
        verify(medicineRepository, never()).save(org.mockito.ArgumentMatchers.any());
        verify(medicalItemRepository, never()).findById(20L);
        verify(medicalItemRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void doctorCanCreateOwnPrescriptionTemplate() {
        when(templateItemRepository.findByTemplateIdOrderBySortOrderAsc(null)).thenReturn(List.of());

        service.createTemplate(templateRequest(TemplateScope.DOCTOR, 20L), doctorUser());

        ArgumentCaptor<PrescriptionTemplate> templateCaptor = ArgumentCaptor.forClass(PrescriptionTemplate.class);
        verify(templateRepository).save(templateCaptor.capture());
        assertThat(templateCaptor.getValue().getScope()).isEqualTo(TemplateScope.DOCTOR);
        assertThat(templateCaptor.getValue().getDoctorProfileId()).isEqualTo(20L);
    }

    @Test
    void doctorCannotMaintainPublicOrAnotherDoctorsPrescriptionTemplate() {
        assertForbidden(() -> service.createTemplate(templateRequest(TemplateScope.PUBLIC, null), doctorUser()));
        assertForbidden(() -> service.createTemplate(templateRequest(TemplateScope.DOCTOR, 21L), doctorUser()));

        when(templateRepository.findById(1L))
                .thenReturn(Optional.of(template(TemplateScope.DOCTOR, 21L)));
        assertForbidden(() -> service.updateTemplate(1L, templateRequest(TemplateScope.DOCTOR, 21L), doctorUser()));
        assertForbidden(() -> service.disableTemplate(1L, doctorUser()));

        when(templateRepository.findById(2L))
                .thenReturn(Optional.of(template(TemplateScope.DOCTOR, 20L)));
        assertForbidden(() -> service.updateTemplate(2L, templateRequest(TemplateScope.PUBLIC, null), doctorUser()));

        verify(templateRepository, never()).save(any());
    }

    @Test
    void nonDoctorAndNonAdminCannotMaintainPrescriptionTemplates() {
        assertForbidden(() -> service.createTemplate(templateRequest(TemplateScope.DOCTOR, 20L), patientUser()));
        verify(templateRepository, never()).save(any());
    }

    @Test
    void adminCanMaintainAnyPrescriptionTemplate() {
        when(templateRepository.findById(1L))
                .thenReturn(Optional.of(template(TemplateScope.PUBLIC, null)));
        when(templateItemRepository.findByTemplateIdOrderBySortOrderAsc(null)).thenReturn(List.of());

        service.updateTemplate(1L, templateRequest(TemplateScope.PUBLIC, null), adminUser());

        verify(templateItemRepository).deleteAll(List.of());
    }

    private void assertForbidden(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    private MedicineCatalogRequest medicineRequest() {
        return new MedicineCatalogRequest("MED-001", "布洛芬片", null, "0.2g", "片剂", "盒",
                new BigDecimal("12.00"), "盒", CatalogStatus.ENABLED);
    }

    private MedicalItemRequest medicalItemRequest() {
        return new MedicalItemRequest("LAB-001", "血常规", MedicalItemType.LAB_TEST, new BigDecimal("48.00"),
                10L, "检验科", "静脉血", null, null, CatalogStatus.ENABLED);
    }

    private PrescriptionTemplateRequest templateRequest(TemplateScope scope, Long doctorProfileId) {
        return new PrescriptionTemplateRequest("TPL-001", "上呼吸道感染模板", scope, 10L, doctorProfileId,
                "常用模板", CatalogStatus.ENABLED, List.of());
    }

    private PrescriptionTemplate template(TemplateScope scope, Long doctorProfileId) {
        PrescriptionTemplate template = new PrescriptionTemplate();
        template.setTemplateCode("TPL-001");
        template.setName("上呼吸道感染模板");
        template.setScope(scope);
        template.setDepartmentId(10L);
        template.setDoctorProfileId(doctorProfileId);
        template.setStatus(CatalogStatus.ENABLED);
        return template;
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                30L, 10L, 20L, "default", 1L, 1L);
    }

    private CurrentUserInfo adminUser() {
        return new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"), null,
                30L, 10L, 20L, "default", 1L, 1L);
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(3L, "PATIENT", Set.of("PATIENT"), 100L,
                null, null, null, "default", 1L, 1L);
    }
}
