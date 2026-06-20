CREATE TABLE pharmacy_inventory_item (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    drug_id BIGINT NOT NULL,
    drug_name VARCHAR(128) NOT NULL,
    stock_quantity INT NOT NULL,
    locked_quantity INT NOT NULL,
    unit VARCHAR(32),
    auto_dispense_enabled BOOLEAN NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at DATETIME,
    updated_at DATETIME,
    created_by VARCHAR(64),
    updated_by VARCHAR(64),
    version BIGINT,
    CONSTRAINT uk_pharmacy_inventory_drug UNIQUE (drug_id),
    INDEX idx_pharmacy_inventory_status (status)
);

INSERT INTO pharmacy_inventory_item
(drug_id, drug_name, stock_quantity, locked_quantity, unit, auto_dispense_enabled, status, created_at, updated_at, version)
VALUES
(2, 'Ibuprofen Tablet', 420, 0, '盒', true, 'ACTIVE', NOW(), NOW(), 0),
(3, 'Amoxicillin Capsule', 280, 0, '盒', true, 'ACTIVE', NOW(), NOW(), 0),
(4, 'Nebulization Saline', 96, 0, '支', false, 'ACTIVE', NOW(), NOW(), 0);
