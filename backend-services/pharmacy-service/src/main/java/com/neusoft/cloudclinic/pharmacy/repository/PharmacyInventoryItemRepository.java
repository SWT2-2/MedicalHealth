package com.neusoft.cloudclinic.pharmacy.repository;

import com.neusoft.cloudclinic.pharmacy.domain.PharmacyInventoryItem;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PharmacyInventoryItemRepository extends JpaRepository<PharmacyInventoryItem, Long> {
    Optional<PharmacyInventoryItem> findByDrugId(Long drugId);
    List<PharmacyInventoryItem> findByStatusOrderByDrugNameAsc(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from PharmacyInventoryItem i where i.drugId = :drugId")
    Optional<PharmacyInventoryItem> findByDrugIdForUpdate(@Param("drugId") Long drugId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from PharmacyInventoryItem i where i.id = :id")
    Optional<PharmacyInventoryItem> findByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PharmacyInventoryItem i SET i.lockedQuantity = i.lockedQuantity - :quantity, "
            + "i.stockQuantity = i.stockQuantity - :quantity, i.version = i.version + 1 "
            + "WHERE i.drugId = :drugId AND UPPER(i.status) = 'ACTIVE' "
            + "AND i.lockedQuantity >= :quantity AND i.stockQuantity >= :quantity")
    int consumeLockedStock(@Param("drugId") Long drugId, @Param("quantity") int quantity);
}
