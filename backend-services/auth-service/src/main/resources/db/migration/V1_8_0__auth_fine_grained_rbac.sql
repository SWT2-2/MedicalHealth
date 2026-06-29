USE his_auth;

INSERT INTO permission_definition (permission_code, permission_name, description, permission_type, parent_code, sort_order, enabled, created_at, updated_at, created_by, updated_by, version)
SELECT seed.permission_code, seed.permission_name, seed.description, seed.permission_type, seed.parent_code, seed.sort_order, 1, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 'menu.patient.portal' AS permission_code, '患者门户' AS permission_name, '患者端查看问诊、挂号、缴费、处方、发药和电子病历' AS description, 'MENU' AS permission_type, 'menu.patient' AS parent_code, 11 AS sort_order
    UNION ALL SELECT 'patient.profile.maintain', '患者资料维护', '患者维护个人资料', 'OPERATION', 'menu.patient.portal', 1011
    UNION ALL SELECT 'patient.triage.create', '患者 AI 预问诊', '患者创建 AI 预问诊和分诊记录', 'OPERATION', 'menu.patient.portal', 1012
    UNION ALL SELECT 'patient.registration.manage', '患者挂号管理', '患者创建、查看和取消自己的挂号', 'OPERATION', 'menu.patient.portal', 1013
    UNION ALL SELECT 'patient.payment.pay', '患者模拟支付', '患者支付本人待缴费项目', 'OPERATION', 'menu.patient.portal', 1014
    UNION ALL SELECT 'patient.records.view', '患者就诊资料查看', '患者查看本人处方、取药、处置和电子病历', 'OPERATION', 'menu.patient.portal', 1015

    UNION ALL SELECT 'menu.cashier.registration', '窗口挂号', '收费员窗口挂号入口', 'MENU', 'menu.cashier', 61
    UNION ALL SELECT 'menu.cashier.cancel', '窗口退号', '收费员窗口退号入口', 'MENU', 'menu.cashier', 62
    UNION ALL SELECT 'menu.cashier.charge', '门诊收费', '收费员收费入口', 'MENU', 'menu.cashier', 63
    UNION ALL SELECT 'menu.cashier.refund', '退费复核', '收费员退费申请、复核、关闭入口', 'MENU', 'menu.cashier', 64
    UNION ALL SELECT 'menu.cashier.records', '费用记录', '收费员费用、发票和日结查询入口', 'MENU', 'menu.cashier', 65
    UNION ALL SELECT 'billing.registration.create', '窗口挂号办理', '收费员创建窗口挂号并生成收费单', 'OPERATION', 'menu.cashier.registration', 1061
    UNION ALL SELECT 'billing.registration.cancel', '窗口退号办理', '收费员取消挂号并处理相关费用', 'OPERATION', 'menu.cashier.cancel', 1062
    UNION ALL SELECT 'billing.charge.pay', '收费结算', '收费员完成门诊费用结算', 'OPERATION', 'menu.cashier.charge', 1063
    UNION ALL SELECT 'billing.refund.review', '退费复核', '收费员处理退费审批、拒绝和失败关闭', 'OPERATION', 'menu.cashier.refund', 1064
    UNION ALL SELECT 'billing.invoice.settlement', '发票日结', '收费员开具发票、补打和门诊日结', 'OPERATION', 'menu.cashier.records', 1065

    UNION ALL SELECT 'menu.doctor.queue', '患者队列', '医生患者队列和叫号入口', 'MENU', 'menu.doctor', 21
    UNION ALL SELECT 'menu.doctor.record', '病历首页', '医生病历首页、初诊和诊断入口', 'MENU', 'menu.doctor', 22
    UNION ALL SELECT 'menu.doctor.order.exam', '检查申请', '医生检查申请入口', 'MENU', 'menu.doctor', 23
    UNION ALL SELECT 'menu.doctor.order.lab', '检验申请', '医生检验申请入口', 'MENU', 'menu.doctor', 24
    UNION ALL SELECT 'menu.doctor.results', '结果查看', '医生查看检查检验结果入口', 'MENU', 'menu.doctor', 25
    UNION ALL SELECT 'menu.doctor.prescription', '开立处方', '医生处方和模板入口', 'MENU', 'menu.doctor', 26
    UNION ALL SELECT 'menu.doctor.order.treatment', '处置申请', '医生处置申请入口', 'MENU', 'menu.doctor', 27
    UNION ALL SELECT 'menu.doctor.fees', '费用查询', '医生查看本次就诊费用入口', 'MENU', 'menu.doctor', 28
    UNION ALL SELECT 'outpatient.queue.operate', '叫号接诊', '医生叫号、跳过、重呼、接诊和完成候诊票', 'OPERATION', 'menu.doctor.queue', 1021
    UNION ALL SELECT 'outpatient.record.maintain', '病历首页维护', '医生保存初诊、诊断和病案资料', 'OPERATION', 'menu.doctor.record', 1022
    UNION ALL SELECT 'outpatient.order.confirm', '医嘱确认', '医生确认检查、检验和处置申请', 'OPERATION', 'menu.doctor.order.exam', 1023
    UNION ALL SELECT 'prescription.create', '处方开立', '医生开立、撤回和确认处方', 'OPERATION', 'menu.doctor.prescription', 1024
    UNION ALL SELECT 'prescription.ai-review', 'AI 处方审核', '医生触发并确认 AI 处方审核意见', 'OPERATION', 'menu.doctor.prescription', 1025
    UNION ALL SELECT 'medical-record.archive', '病案归档', '医生生成病历并完成病案归档', 'OPERATION', 'menu.doctor.record', 1026

    UNION ALL SELECT 'menu.medical-tech.exam.queue', '检查申请队列', '检查医生查看已缴费检查任务', 'MENU', 'menu.medical-tech', 31
    UNION ALL SELECT 'menu.medical-tech.exam.entry', '检查患者录入', '检查医生录入患者执行信息', 'MENU', 'menu.medical-tech', 32
    UNION ALL SELECT 'menu.medical-tech.exam.result', '检查结果录入', '检查医生录入最终检查结果', 'MENU', 'menu.medical-tech', 33
    UNION ALL SELECT 'menu.medical-tech.exam.manage', '检查管理', '检查医生管理检查执行状态', 'MENU', 'menu.medical-tech', 34
    UNION ALL SELECT 'menu.medical-tech.lab.queue', '检验申请队列', '检验医生查看已缴费检验任务', 'MENU', 'menu.medical-tech', 35
    UNION ALL SELECT 'menu.medical-tech.lab.entry', '检验患者录入', '检验医生录入采样信息', 'MENU', 'menu.medical-tech', 36
    UNION ALL SELECT 'menu.medical-tech.lab.result', '检验结果录入', '检验医生录入最终检验结果', 'MENU', 'menu.medical-tech', 37
    UNION ALL SELECT 'menu.medical-tech.lab.manage', '检验管理', '检验医生管理检验执行状态', 'MENU', 'menu.medical-tech', 38
    UNION ALL SELECT 'medical-tech.exam.operate', '检查执行', '检查医生接收、执行、AI 初步报告和结果回流', 'OPERATION', 'menu.medical-tech.exam.queue', 1031
    UNION ALL SELECT 'medical-tech.lab.operate', '检验执行', '检验医生采样、执行、AI 初步报告和结果回流', 'OPERATION', 'menu.medical-tech.lab.queue', 1032
    UNION ALL SELECT 'medical-tech.image.review', '影像 AI 复核', '检查医生复核影像 AI 分析结果', 'OPERATION', 'menu.medical-tech.exam.result', 1033

    UNION ALL SELECT 'menu.treatment.queue', '处置申请队列', '处置人员查看处置任务入口', 'MENU', 'menu.treatment', 41
    UNION ALL SELECT 'menu.treatment.entry', '处置患者录入', '处置人员录入患者执行入口', 'MENU', 'menu.treatment', 42
    UNION ALL SELECT 'menu.treatment.result', '处置录入', '处置人员记录处置结果入口', 'MENU', 'menu.treatment', 43
    UNION ALL SELECT 'menu.treatment.manage', '处置管理', '处置人员管理处置任务入口', 'MENU', 'menu.treatment', 44
    UNION ALL SELECT 'treatment.task.operate', '处置执行', '处置人员接收、执行、复核、纠错和完成处置任务', 'OPERATION', 'menu.treatment.queue', 1041

    UNION ALL SELECT 'menu.pharmacy.dispense', '药房发药', '药房查看和完成发药入口', 'MENU', 'menu.pharmacy', 51
    UNION ALL SELECT 'menu.pharmacy.return', '药房退药', '药房退药和库存恢复入口', 'MENU', 'menu.pharmacy', 52
    UNION ALL SELECT 'menu.pharmacy.inventory', '药库管理', '药房库存维护入口', 'MENU', 'menu.pharmacy', 53
    UNION ALL SELECT 'menu.pharmacy.transactions', '药房交易记录', '药房交易查询入口', 'MENU', 'menu.pharmacy', 54
    UNION ALL SELECT 'pharmacy.dispense.operate', '发药操作', '药房备药、发药和重复提交保护', 'OPERATION', 'menu.pharmacy.dispense', 1051
    UNION ALL SELECT 'pharmacy.return.operate', '退药操作', '药房发起、完成退药并恢复库存', 'OPERATION', 'menu.pharmacy.return', 1052
    UNION ALL SELECT 'pharmacy.inventory.maintain', '库存维护', '药房维护库存和停用品项', 'OPERATION', 'menu.pharmacy.inventory', 1053

    UNION ALL SELECT 'menu.admin.catalog', '基础资料', '管理员基础字典入口', 'MENU', 'menu.admin', 71
    UNION ALL SELECT 'menu.admin.doctors', '医生排班', '管理员医生与排班入口', 'MENU', 'menu.admin', 72
    UNION ALL SELECT 'menu.admin.access', '权限账号岗位', '管理员 RBAC 权限入口', 'MENU', 'menu.admin', 73
    UNION ALL SELECT 'menu.admin.prescription-templates', '处方模板', '管理员处方模板入口', 'MENU', 'menu.admin', 74
    UNION ALL SELECT 'menu.admin.knowledge', '知识库 RAG', '管理员知识库入口', 'MENU', 'menu.admin', 75
    UNION ALL SELECT 'menu.admin.prompts', 'Prompt 模板', '管理员 Prompt 模板入口', 'MENU', 'menu.admin', 76
    UNION ALL SELECT 'menu.admin.ai-scheduling', 'AI 排班', '管理员 AI 排班入口', 'MENU', 'menu.admin', 77
    UNION ALL SELECT 'menu.admin.ops', '运维事件', '管理员运维事件入口', 'MENU', 'menu.admin', 78
    UNION ALL SELECT 'catalog.master.maintain', '基础资料维护', '管理员维护科室、药品、检查检验和处置项目', 'OPERATION', 'menu.admin.catalog', 1071
    UNION ALL SELECT 'catalog.schedule.maintain', '排班维护', '管理员维护医生和排班', 'OPERATION', 'menu.admin.doctors', 1072
    UNION ALL SELECT 'rbac.account.maintain', '账号岗位维护', '管理员维护账号角色绑定', 'OPERATION', 'menu.admin.access', 1073
    UNION ALL SELECT 'rbac.permission.maintain', '角色权限维护', '管理员维护角色权限绑定', 'OPERATION', 'menu.admin.access', 1074
    UNION ALL SELECT 'catalog.template.maintain', '处方模板维护', '管理员维护公共处方模板', 'OPERATION', 'menu.admin.prescription-templates', 1075
    UNION ALL SELECT 'ai.knowledge.maintain', '知识库维护', '管理员维护 AI 知识库、Embedding 和向量索引', 'OPERATION', 'menu.admin.knowledge', 1076
    UNION ALL SELECT 'ai.prompt.maintain', 'Prompt 维护', '管理员维护 Prompt 模板版本和发布', 'OPERATION', 'menu.admin.prompts', 1077
    UNION ALL SELECT 'ai.schedule.maintain', 'AI 排班维护', '管理员生成、冲突检测并应用 AI 排班草稿', 'OPERATION', 'menu.admin.ai-scheduling', 1078
    UNION ALL SELECT 'ops.event.view', '运维事件查看', '管理员查看 outbox、inbox 和服务健康状态', 'OPERATION', 'menu.admin.ops', 1079
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM permission_definition existing
    WHERE existing.permission_code = seed.permission_code
);

INSERT INTO role_permission_binding (role_code, permission_code, created_at, updated_at, created_by, updated_by, version)
SELECT seed.role_code, seed.permission_code, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 'PATIENT' AS role_code, permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.patient.portal',
        'patient.profile.maintain',
        'patient.triage.create',
        'patient.registration.manage',
        'patient.payment.pay',
        'patient.records.view'
    )

    UNION ALL
    SELECT 'CASHIER', permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.cashier.registration',
        'menu.cashier.cancel',
        'menu.cashier.charge',
        'menu.cashier.refund',
        'menu.cashier.records',
        'billing.registration.create',
        'billing.registration.cancel',
        'billing.charge.pay',
        'billing.refund.review',
        'billing.invoice.settlement'
    )

    UNION ALL
    SELECT 'DOCTOR', permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.doctor.queue',
        'menu.doctor.record',
        'menu.doctor.order.exam',
        'menu.doctor.order.lab',
        'menu.doctor.results',
        'menu.doctor.prescription',
        'menu.doctor.order.treatment',
        'menu.doctor.fees',
        'outpatient.queue.operate',
        'outpatient.record.maintain',
        'outpatient.order.confirm',
        'prescription.create',
        'prescription.ai-review',
        'medical-record.archive',
        'catalog.template.maintain'
    )

    UNION ALL
    SELECT 'EXAM_DOCTOR', permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.medical-tech.exam.queue',
        'menu.medical-tech.exam.entry',
        'menu.medical-tech.exam.result',
        'menu.medical-tech.exam.manage',
        'medical-tech.exam.operate',
        'medical-tech.image.review'
    )

    UNION ALL
    SELECT 'LAB_DOCTOR', permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.medical-tech.lab.queue',
        'menu.medical-tech.lab.entry',
        'menu.medical-tech.lab.result',
        'menu.medical-tech.lab.manage',
        'medical-tech.lab.operate'
    )

    UNION ALL
    SELECT 'MEDICAL_TECH', permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.medical-tech.exam.queue',
        'menu.medical-tech.exam.entry',
        'menu.medical-tech.exam.result',
        'menu.medical-tech.exam.manage',
        'menu.medical-tech.lab.queue',
        'menu.medical-tech.lab.entry',
        'menu.medical-tech.lab.result',
        'menu.medical-tech.lab.manage',
        'medical-tech.exam.operate',
        'medical-tech.lab.operate',
        'medical-tech.image.review'
    )

    UNION ALL
    SELECT 'TREATMENT', permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.treatment.queue',
        'menu.treatment.entry',
        'menu.treatment.result',
        'menu.treatment.manage',
        'treatment.task.operate'
    )

    UNION ALL
    SELECT 'PHARMACY', permission_code FROM permission_definition
    WHERE permission_code IN (
        'menu.pharmacy.dispense',
        'menu.pharmacy.return',
        'menu.pharmacy.inventory',
        'menu.pharmacy.transactions',
        'pharmacy.dispense.operate',
        'pharmacy.return.operate',
        'pharmacy.inventory.maintain'
    )

    UNION ALL
    SELECT 'ADMIN', permission_code FROM permission_definition
    WHERE permission_code LIKE 'menu.admin.%'
       OR permission_code IN (
           'catalog.master.maintain',
           'catalog.schedule.maintain',
           'rbac.account.maintain',
           'rbac.permission.maintain',
           'catalog.template.maintain',
           'ai.knowledge.maintain',
           'ai.prompt.maintain',
           'ai.schedule.maintain',
           'ops.event.view'
       )
) seed
WHERE NOT EXISTS (
    SELECT 1
    FROM role_permission_binding existing
    WHERE existing.role_code = seed.role_code
      AND existing.permission_code = seed.permission_code
);
