package com.neusoft.cloudclinic.outpatient.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "medical_order")
public class MedicalOrder extends BaseEntity {
    @Column(name = "visit_case_id", nullable = false)
    private Long visitCaseId;
    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, length = 32)
    private MedicalOrderType orderType;
    @Column(name = "item_id")
    private Long itemId;
    @Column(name = "item_name", nullable = false, length = 256)
    private String itemName;
    @Column(name = "quantity", nullable = false)
    private Integer quantity;
    @Column(name = "instructions", length = 1000)
    private String instructions;
    @Column(name = "confirmed_by_staff_id")
    private Long confirmedByStaffId;
    @Column(name = "charge_bill_id")
    private Long chargeBillId;

    public Long getVisitCaseId() { return visitCaseId; }
    public void setVisitCaseId(Long visitCaseId) { this.visitCaseId = visitCaseId; }
    public MedicalOrderType getOrderType() { return orderType; }
    public void setOrderType(MedicalOrderType orderType) { this.orderType = orderType; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public String getInstructions() { return instructions; }
    public void setInstructions(String instructions) { this.instructions = instructions; }
    public Long getConfirmedByStaffId() { return confirmedByStaffId; }
    public void setConfirmedByStaffId(Long confirmedByStaffId) { this.confirmedByStaffId = confirmedByStaffId; }
    public Long getChargeBillId() { return chargeBillId; }
    public void setChargeBillId(Long chargeBillId) { this.chargeBillId = chargeBillId; }
}
