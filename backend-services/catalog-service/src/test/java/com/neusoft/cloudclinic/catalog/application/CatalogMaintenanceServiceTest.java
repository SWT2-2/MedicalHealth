package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicalItemType;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicineCatalogRequest;
import com.neusoft.cloudclinic.catalog.repository.MedicalItemRepository;
import com.neusoft.cloudclinic.catalog.repository.MedicineCatalogRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateItemRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.math.BigDecimal;
import java.util.Set;
import org.junit.jupiter.api.Test;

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

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                30L, 10L, 20L, "default", 1L, 1L);
    }
}
