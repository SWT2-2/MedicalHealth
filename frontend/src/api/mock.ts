import type { LoginResponse, NotificationItem, RoleCode, WorkItem } from './types'

export const roleOptions: Array<{ code: RoleCode; label: string; account: string }> = [
  { code: 'PATIENT', label: '患者端', account: 'patient_demo' },
  { code: 'DOCTOR', label: '医生端', account: 'doctor_demo' },
  { code: 'EXAM_DOCTOR', label: '检查医生端', account: 'exam_doctor_demo' },
  { code: 'LAB_DOCTOR', label: '检验医生端', account: 'lab_doctor_demo' },
  { code: 'MEDICAL_TECH', label: '医技管理端', account: 'tech_demo' },
  { code: 'TREATMENT', label: '处置端', account: 'treatment_demo' },
  { code: 'PHARMACY', label: '药房端', account: 'pharmacy_demo' },
  { code: 'CASHIER', label: '收费员端', account: 'cashier_demo' },
  { code: 'ADMIN', label: '管理端', account: 'admin_demo' },
]

export function mockLogin(role: RoleCode): LoginResponse {
  const option = roleOptions.find((item) => item.code === role) ?? roleOptions[0]
  return {
    accessToken: `mock-token-${role.toLowerCase()}`,
    refreshToken: `mock-refresh-${role.toLowerCase()}`,
    tokenType: 'Bearer',
    expiresIn: 1800,
    activeRole: role,
    roles: roleOptions.map((item) => item.code),
    accountId: option.account,
    displayName: option.label.replace('端', '演示账号'),
    username: option.account,
    patientId: role === 'PATIENT' ? 'P20260617001' : undefined,
    staffId: role !== 'PATIENT' ? `S-${role}` : undefined,
    departmentId: role === 'DOCTOR' ? 'D-RESP' : undefined,
    profileId: role === 'PATIENT' ? 'PF-1001' : undefined,
    tenant: 'default',
    accountStatus: 'ACTIVE',
    permissions: ['auth.me', 'auth.permissions'],
    permissionsVersion: 1,
    tokenVersion: 0,
  }
}

const now = '2026-06-17 21:26'

export const workItems: Record<RoleCode, WorkItem[]> = {
  PATIENT: [
    { id: 'PRE-001', title: 'AI 预问诊会话', patient: '本人', status: 'TRIAGE_COMPLETED', priority: 'normal', department: '呼吸内科', updatedAt: now, summary: '咳嗽三天，AI 推荐呼吸内科；可继续挂号并查看候诊。' },
    { id: 'REG-8120', title: '线上挂号', patient: '本人', status: 'WAITING_PAYMENT', priority: 'high', owner: '李医生', amount: 36, updatedAt: now, summary: '待支付挂号费，支付后进入候诊队列。' },
    { id: 'BILL-9012', title: '检查缴费', patient: '本人', status: 'UNPAID', priority: 'normal', amount: 128, updatedAt: now, summary: '血常规和胸片待模拟支付。' },
  ],
  DOCTOR: [
    { id: 'VISIT-1208', title: '候诊接诊', patient: '陈晓', status: 'CALLED', priority: 'high', department: '呼吸内科', updatedAt: now, summary: '已叫号，预问诊摘要提示发热咳嗽。' },
    { id: 'CASE-4431', title: 'VisitCase 初诊', patient: '王琪', status: 'INITIAL_RECORDED', priority: 'normal', updatedAt: now, summary: '待生成 AI 诊断和医嘱建议。' },
    { id: 'RX-7781', title: '处方确认', patient: '赵明', status: 'AI_REVIEW_READY', priority: 'normal', updatedAt: now, summary: '处方审核通过，需医生确认后生成收费单。' },
  ],
  MEDICAL_TECH: [
    { id: 'MT-3001', title: '胸部 CT 检查', patient: '陈晓', status: 'PAID_WAITING', priority: 'high', owner: '影像室', updatedAt: now, summary: '可生成影像 AI 分析并录入最终结果。' },
    { id: 'LAB-8820', title: '血常规检验', patient: '王琪', status: 'SAMPLE_COLLECTED', priority: 'normal', owner: '检验科', updatedAt: now, summary: 'AI 初步报告已生成，待复核。' },
  ],
  EXAM_DOCTOR: [
    { id: 'MT-3001', title: '胸部 CT 检查', patient: '陈晓', status: 'PAID_WAITING', priority: 'high', owner: '影像室', updatedAt: now, summary: '检查医生复核影像 AI 分析并录入最终检查结果。' },
    { id: 'MT-3002', title: '头部 CT 检查', patient: '周敏', status: 'IN_PROGRESS', priority: 'normal', owner: '影像室', updatedAt: now, summary: '已开始检查，待完成采集并生成初步检查报告。' },
  ],
  LAB_DOCTOR: [
    { id: 'LAB-8820', title: '血常规检验', patient: '王琪', status: 'SAMPLE_COLLECTED', priority: 'normal', owner: '检验科', updatedAt: now, summary: '检验医生复核 AI 初步检验报告并录入最终检验结果。' },
    { id: 'LAB-8821', title: 'C 反应蛋白检验', patient: '赵明', status: 'PAID_WAITING', priority: 'high', owner: '检验科', updatedAt: now, summary: '待采样后进入检验执行，不触发影像 AI 分析。' },
  ],
  TREATMENT: [
    { id: 'TRT-0901', title: '雾化处置', patient: '赵明', status: 'ACCEPTED', priority: 'normal', owner: '处置室 A', updatedAt: now, summary: '待开始执行并记录药品批号。' },
    { id: 'TRT-0902', title: '换药处置', patient: '周敏', status: 'IN_PROGRESS', priority: 'high', owner: '处置室 B', updatedAt: now, summary: '执行中，完成后需要闭合处置记录。' },
  ],
  PHARMACY: [
    { id: 'DSP-6601', title: '待发药处方', patient: '陈晓', status: 'WAITING', priority: 'high', owner: '西药房', updatedAt: now, summary: '阿莫西林、布洛芬待配药。' },
    { id: 'RET-2101', title: '退药申请', patient: '王琪', status: 'RETURN_REQUESTED', priority: 'normal', owner: '西药房', updatedAt: now, summary: '未拆封药品待审核退药。' },
  ],
  CASHIER: [
    { id: 'CB-9012', title: '门诊收费单', patient: '陈晓', status: 'UNPAID', priority: 'high', amount: 164, updatedAt: now, summary: '挂号和检查费用待收。' },
    { id: 'RF-0302', title: '退款审核', patient: '王琪', status: 'APPLIED', priority: 'normal', amount: 86, updatedAt: now, summary: '处方撤回后申请退款。' },
    { id: 'ST-20260617', title: '收费日结', status: 'GENERATED', priority: 'normal', amount: 2840, updatedAt: now, summary: '待确认锁定并导出。' },
  ],
  ADMIN: [
    { id: 'DEP-100', title: '基础资料维护', status: 'ACTIVE', priority: 'normal', owner: '系统管理员', updatedAt: now, summary: '科室、医生、药品、检查检验和处置项目。' },
    { id: 'SCH-AI-17', title: 'AI 排班草案', status: 'DRAFT', priority: 'high', owner: '医务科', updatedAt: now, summary: '呼吸内科周末号源建议待应用。' },
    { id: 'KB-202606', title: 'RAG 知识库', status: 'INDEX_READY', priority: 'normal', owner: 'AI 管理员', updatedAt: now, summary: '常见呼吸道疾病知识索引已启用。' },
    { id: 'OPS-51', title: '运维事件聚合', status: 'DEAD_LETTER', priority: 'high', owner: '平台运维', updatedAt: now, summary: 'billing-service outbox 存在可重放事件。' },
  ],
}

export const notifications: NotificationItem[] = [
  { id: 'N-1', title: '候诊队列更新', content: '呼吸内科 3 号已叫号，请医生端接诊。', topic: 'department:D-RESP', read: false, cursor: '1718659560001', createdAt: now },
  { id: 'N-2', title: 'AI 高风险提示', content: '处方审核发现潜在相互作用，需医生复核。', topic: 'role:DOCTOR', read: false, cursor: '1718659560002', createdAt: now },
  { id: 'N-3', title: '收费状态变化', content: 'CB-9012 已生成，等待模拟支付。', topic: 'user:patient_demo', read: true, cursor: '1718659560003', createdAt: now },
]
