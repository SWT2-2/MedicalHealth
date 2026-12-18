package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicineCatalog;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.repository.MedicalItemRepository;
import com.neusoft.cloudclinic.catalog.repository.MedicineCatalogRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateItemRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

class CatalogQueryServiceMedicineSearchTest {

    private final MedicineCatalogRepository medicineRepository = mock(MedicineCatalogRepository.class);
    private final CatalogQueryService service = new CatalogQueryService(medicineRepository,
            mock(MedicalItemRepository.class), mock(PrescriptionTemplateRepository.class),
            mock(PrescriptionTemplateItemRepository.class));

    @Test
    @SuppressWarnings("unchecked")
    void searchMapsRealPriceAndUsesRequestedLimit() {
        MedicineCatalog medicine = new MedicineCatalog();
        medicine.setMedicineCode("MED-AMOX-001");
        medicine.setGenericName("阿莫西林");
        medicine.setTradeName("阿莫仙");
        medicine.setSpecification("0.25g*24粒");
        medicine.setDosageForm("片剂");
        medicine.setUnit("盒");
        medicine.setPrice(new BigDecimal("23.50"));
        medicine.setStatus(CatalogStatus.ENABLED);
        when(medicineRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(medicine), PageRequest.of(0, 5), 1));

        List<MedicineResponse> results = service.searchEnabledMedicines(" 阿莫 ", " 片剂 ", 5);

        assertThat(results).hasSize(1);
        MedicineResponse response = results.get(0);
        assertThat(response.medicineCode()).isEqualTo("MED-AMOX-001");
        assertThat(response.dosageForm()).isEqualTo("片剂");
        assertThat(response.price()).isEqualByComparingTo("23.50");
        assertThat(response.status()).isEqualTo(CatalogStatus.ENABLED);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(medicineRepository).findAll(any(Specification.class), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageNumber()).isZero();
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(5);
        assertThat(pageableCaptor.getValue().getSort().getOrderFor("id")).isNotNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchDefaultsToTwentyAndRejectsOutOfRangeLimit() {
        when(medicineRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.searchEnabledMedicines(null, null, null);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(medicineRepository).findAll(any(Specification.class), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(20);

        assertThatThrownBy(() -> service.searchEnabledMedicines(null, null, 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> service.searchEnabledMedicines(null, null, 101))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
