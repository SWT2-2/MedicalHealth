package com.neusoft.cloudclinic.catalog.repository;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicineCatalog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface MedicineCatalogRepository extends JpaRepository<MedicineCatalog, Long>, JpaSpecificationExecutor<MedicineCatalog> {
    Optional<MedicineCatalog> findByMedicineCode(String medicineCode);
    boolean existsByMedicineCode(String medicineCode);
    List<MedicineCatalog> findByGenericNameIgnoreCaseOrTradeNameIgnoreCase(String genericName, String tradeName);
}
