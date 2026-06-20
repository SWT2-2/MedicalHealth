package com.neusoft.cloudclinic.pharmacy.repository;

import com.neusoft.cloudclinic.pharmacy.domain.PharmacyInventoryItem;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PharmacyInventoryItemRepository extends JpaRepository<PharmacyInventoryItem, Long> {
    Optional<PharmacyInventoryItem> findByDrugId(Long drugId);
    List<PharmacyInventoryItem> findByStatusOrderByDrugNameAsc(String status);
}
