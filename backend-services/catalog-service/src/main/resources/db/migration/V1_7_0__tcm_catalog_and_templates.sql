-- Phase 1 TCM RAG Fusion: 16 packaged Chinese herbal decoction pieces (中药饮片)
-- and 2 editable public TCM prescription templates.

INSERT INTO medicine_catalog (id, medicine_code, generic_name, trade_name, specification, dosage_form, unit, price,
                              stock_unit, status, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.medicine_code, seed.generic_name, seed.trade_name, seed.specification, seed.dosage_form,
       seed.unit, seed.price, seed.stock_unit, 'ENABLED', NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 1101 AS id, 'MED-TCM-001' AS medicine_code, '川贝母' AS generic_name, '川贝母饮片' AS trade_name, '3g/袋' AS specification, '中药饮片' AS dosage_form, '袋' AS unit, 18.50 AS price, '袋' AS stock_unit
    UNION ALL SELECT 1102, 'MED-TCM-002', '炮附片', '附子饮片（炮附片）', '6g/袋', '中药饮片', '袋', 9.80, '袋'
    UNION ALL SELECT 1103, 'MED-TCM-003', '法半夏', '半夏饮片（法半夏）', '6g/袋', '中药饮片', '袋', 8.60, '袋'
    UNION ALL SELECT 1104, 'MED-TCM-004', '人参片', '人参饮片（人参片）', '3g/袋', '中药饮片', '袋', 22.00, '袋'
    UNION ALL SELECT 1105, 'MED-TCM-005', '甘草', '甘草饮片', '6g/袋', '中药饮片', '袋', 4.20, '袋'
    UNION ALL SELECT 1106, 'MED-TCM-006', '黄芪', '黄芪饮片', '15g/袋', '中药饮片', '袋', 7.50, '袋'
    UNION ALL SELECT 1107, 'MED-TCM-007', '酒当归', '当归饮片（酒当归）', '10g/袋', '中药饮片', '袋', 9.20, '袋'
    UNION ALL SELECT 1108, 'MED-TCM-008', '金银花', '金银花饮片', '10g/袋', '中药饮片', '袋', 11.40, '袋'
    UNION ALL SELECT 1109, 'MED-TCM-009', '连翘', '连翘饮片', '10g/袋', '中药饮片', '袋', 8.90, '袋'
    UNION ALL SELECT 1110, 'MED-TCM-010', '板蓝根', '板蓝根饮片', '15g/袋', '中药饮片', '袋', 6.40, '袋'
    UNION ALL SELECT 1111, 'MED-TCM-011', '陈皮', '陈皮饮片', '6g/袋', '中药饮片', '袋', 5.50, '袋'
    UNION ALL SELECT 1112, 'MED-TCM-012', '茯苓', '茯苓饮片', '15g/袋', '中药饮片', '袋', 6.80, '袋'
    UNION ALL SELECT 1113, 'MED-TCM-013', '麦冬', '麦冬饮片', '10g/袋', '中药饮片', '袋', 10.60, '袋'
    UNION ALL SELECT 1114, 'MED-TCM-014', '枸杞子', '枸杞子饮片', '10g/袋', '中药饮片', '袋', 7.20, '袋'
    UNION ALL SELECT 1115, 'MED-TCM-015', '北柴胡', '柴胡饮片（北柴胡）', '10g/袋', '中药饮片', '袋', 9.50, '袋'
    UNION ALL SELECT 1116, 'MED-TCM-016', '醋延胡索', '延胡索饮片（醋延胡索）', '10g/袋', '中药饮片', '袋', 8.80, '袋'
) seed
WHERE NOT EXISTS (SELECT 1 FROM medicine_catalog existing WHERE existing.id = seed.id OR existing.medicine_code = seed.medicine_code);

INSERT INTO prescription_template (id, template_code, name, scope, department_id, doctor_profile_id, description, status,
                                   created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.template_code, seed.name, 'PUBLIC', NULL, NULL, seed.description, 'ENABLED',
       NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 3101 AS id, 'TPL-TCM-COUGH' AS template_code, '中医止咳化痰样例方' AS name, '《中国药典》饮片实训样例：润肺化痰、理气和胃（可编辑）' AS description
    UNION ALL SELECT 3102, 'TPL-TCM-HEAT', '中医清热解毒样例方', '《中国药典》饮片实训样例：疏风散热、清热解毒（可编辑）'
) seed
WHERE NOT EXISTS (SELECT 1 FROM prescription_template existing WHERE existing.id = seed.id OR existing.template_code = seed.template_code);

INSERT INTO prescription_template_item (template_id, medicine_id, medicine_code, medicine_name, specification, dosage_form,
                                        unit_price, quantity, unit, dosage, frequency, usage_method, days, sort_order,
                                        created_at, updated_at, created_by, updated_by, version)
SELECT t.id, m.id, m.medicine_code, m.generic_name, m.specification, m.dosage_form, m.price,
       seed.quantity, m.unit, seed.dosage, seed.frequency, seed.usage_method, seed.days, seed.sort_order,
       NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 'TPL-TCM-COUGH' AS template_code, 'MED-TCM-001' AS medicine_code, 5.00 AS quantity, '1袋(3g)' AS dosage, '每日一剂分二次温服' AS frequency, '水煎服' AS usage_method, 5 AS days, 1 AS sort_order
    UNION ALL SELECT 'TPL-TCM-COUGH', 'MED-TCM-011', 5.00, '1袋(6g)', '每日一剂分二次温服', '水煎服', 5, 2
    UNION ALL SELECT 'TPL-TCM-COUGH', 'MED-TCM-013', 5.00, '1袋(10g)', '每日一剂分二次温服', '水煎服', 5, 3
    UNION ALL SELECT 'TPL-TCM-COUGH', 'MED-TCM-005', 5.00, '1袋(6g)', '每日一剂分二次温服', '水煎服', 5, 4
    UNION ALL SELECT 'TPL-TCM-HEAT', 'MED-TCM-008', 5.00, '1袋(10g)', '每日一剂分二次温服', '水煎服', 5, 1
    UNION ALL SELECT 'TPL-TCM-HEAT', 'MED-TCM-009', 5.00, '1袋(10g)', '每日一剂分二次温服', '水煎服', 5, 2
    UNION ALL SELECT 'TPL-TCM-HEAT', 'MED-TCM-010', 5.00, '1袋(15g)', '每日一剂分二次温服', '水煎服', 5, 3
    UNION ALL SELECT 'TPL-TCM-HEAT', 'MED-TCM-005', 5.00, '1袋(6g)', '每日一剂分二次温服', '水煎服', 5, 4
) seed
JOIN prescription_template t ON t.template_code = seed.template_code
JOIN medicine_catalog m ON m.medicine_code = seed.medicine_code
WHERE NOT EXISTS (
    SELECT 1 FROM prescription_template_item existing
    WHERE existing.template_id = t.id AND existing.medicine_code = m.medicine_code
);
