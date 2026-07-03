USE his_catalog;

UPDATE medical_item item
JOIN department dept ON dept.code = 'DEPT-RAD'
SET item.execution_department_id = dept.id,
    item.execution_department_name = dept.name,
    item.updated_at = NOW(6),
    item.updated_by = 'system'
WHERE item.item_code = 'ITEM-EXAM-001'
  AND item.item_type = 'EXAMINATION'
  AND item.execution_department_name = '检验科';

