package com.neusoft.cloudclinic.pharmacy.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "pharmacy_inventory_item",
        uniqueConstraints = @UniqueConstraint(name = "uk_pharmacy_inventory_drug", columnNames = "drug_id"))
public class PharmacyInventoryItem extends BaseEntity {

    @Column(name = "drug_id", nullable = false)
    private Long drugId;
    @Column(name = "drug_name", nullable = false, length = 128)
    private String drugName;
    @Column(name = "stock_quantity", nullable = false)
    private Integer stockQuantity;
    @Column(name = "locked_quantity", nullable = false)
    private Integer lockedQuantity;
    @Column(name = "unit", length = 32)
    private String unit;
    @Column(name = "auto_dispense_enabled", nullable = false)
    private Boolean autoDispenseEnabled;
    @Column(name = "status", nullable = false, length = 32)
    private String status;

    public Long getDrugId() { return drugId; }
    public void setDrugId(Long drugId) { this.drugId = drugId; }
    public String getDrugName() { return drugName; }
    public void setDrugName(String drugName) { this.drugName = drugName; }
    public Integer getStockQuantity() { return stockQuantity; }
    public void setStockQuantity(Integer stockQuantity) { this.stockQuantity = stockQuantity; }
    public Integer getLockedQuantity() { return lockedQuantity; }
    public void setLockedQuantity(Integer lockedQuantity) { this.lockedQuantity = lockedQuantity; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public Boolean getAutoDispenseEnabled() { return autoDispenseEnabled; }
    public void setAutoDispenseEnabled(Boolean autoDispenseEnabled) { this.autoDispenseEnabled = autoDispenseEnabled; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
