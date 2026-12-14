package com.neusoft.cloudclinic.pharmacy.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Per-prescription dispense state row. Both the prescription-paid event and the refund-driven
 * cancellation take a pessimistic lock on this row before touching the dispense order, which
 * serializes the "late paid event" race. {@code state} is either LOCKED (active) or CANCELLED.
 */
@Entity
@Table(name = "prescription_dispense_cancellation")
public class PrescriptionDispenseCancellation extends BaseEntity {

    public static final String STATE_LOCKED = "LOCKED";
    public static final String STATE_CANCELLED = "CANCELLED";

    @Column(name = "prescription_id", nullable = false, unique = true)
    private Long prescriptionId;

    @Column(name = "reason", length = 512)
    private String reason;

    @Column(name = "state", nullable = false, length = 32)
    private String state = STATE_LOCKED;

    public Long getPrescriptionId() {
        return prescriptionId;
    }

    public void setPrescriptionId(Long prescriptionId) {
        this.prescriptionId = prescriptionId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }
}
