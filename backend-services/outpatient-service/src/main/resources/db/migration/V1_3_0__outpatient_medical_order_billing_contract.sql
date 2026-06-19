ALTER TABLE medical_order
    ADD COLUMN charge_bill_id BIGINT NULL;

CREATE INDEX idx_medical_order_charge_bill ON medical_order (charge_bill_id);
