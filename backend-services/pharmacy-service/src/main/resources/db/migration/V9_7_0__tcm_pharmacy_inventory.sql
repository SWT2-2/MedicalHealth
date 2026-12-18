-- Phase 1 TCM RAG Fusion: initial pharmacy inventory for the 16 packaged herbal decoction pieces.

INSERT INTO pharmacy_inventory_item (
    drug_id, drug_name, stock_quantity, locked_quantity, unit, auto_dispense_enabled, status,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.drug_id, seed.drug_name, seed.stock_quantity, 0, '袋', true, 'ACTIVE',
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1101 AS drug_id, '川贝母' AS drug_name, 160 AS stock_quantity
    UNION ALL SELECT 1102, '炮附片', 120
    UNION ALL SELECT 1103, '法半夏', 150
    UNION ALL SELECT 1104, '人参片', 100
    UNION ALL SELECT 1105, '甘草', 320
    UNION ALL SELECT 1106, '黄芪', 260
    UNION ALL SELECT 1107, '酒当归', 220
    UNION ALL SELECT 1108, '金银花', 280
    UNION ALL SELECT 1109, '连翘', 240
    UNION ALL SELECT 1110, '板蓝根', 300
    UNION ALL SELECT 1111, '陈皮', 280
    UNION ALL SELECT 1112, '茯苓', 260
    UNION ALL SELECT 1113, '麦冬', 220
    UNION ALL SELECT 1114, '枸杞子', 240
    UNION ALL SELECT 1115, '北柴胡', 200
    UNION ALL SELECT 1116, '醋延胡索', 180
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM pharmacy_inventory_item existing WHERE existing.drug_id = seed.drug_id
);
