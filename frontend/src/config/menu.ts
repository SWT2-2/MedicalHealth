import {
  Bell,
  Calendar,
  Coin,
  Collection,
  DataLine,
  Document,
  Files,
  FirstAidKit,
  Histogram,
  House,
  List,
  Memo,
  Money,
  Notebook,
  Operation,
  Search,
  Sell,
  SetUp,
  Tickets,
  User,
  Wallet
} from "@element-plus/icons-vue";
import type { MenuItemConfig, RoleOption } from "../types";

export const roleOptions: RoleOption[] = [
  { code: "PATIENT", label: "患者端", username: "", password: "password" },
  { code: "CASHIER", label: "挂号收费员", username: "cashier_demo", password: "password" },
  { code: "DOCTOR", label: "门诊医生", username: "doctor_resp_demo", password: "password" },
  { code: "EXAM_DOCTOR", label: "检查医生", username: "exam_doctor_demo", password: "password" },
  { code: "LAB_DOCTOR", label: "检验医生", username: "lab_doctor_demo", password: "password" },
  { code: "PHARMACY", label: "药房管理员", username: "pharmacy_demo", password: "password" },
  { code: "TREATMENT", label: "处置医生", username: "treatment_demo", password: "password" },
  { code: "ADMIN", label: "管理员", username: "admin_demo", password: "password" },
  { code: "ROOT", label: "全功能查看", username: "admin_demo", password: "password" }
];

export const menuItems: MenuItemConfig[] = [
  { key: "patient-portal", title: "患者门户", path: "/app/patient-portal", role: "PATIENT", permission: "menu.patient.portal", group: "患者端", icon: User, kind: "patient-portal" },

  { key: "cashier-register", title: "窗口挂号", path: "/app/cashier-register", role: "CASHIER", permission: "menu.cashier.registration", group: "挂号收费", icon: Tickets, kind: "cashier-registration", prototypeImage: "/prototype/image_010.png" },
  { key: "cashier-cancel", title: "窗口退号", path: "/app/cashier-cancel", role: "CASHIER", permission: "menu.cashier.cancel", group: "挂号收费", icon: Operation, kind: "cashier-billing", prototypeImage: "/prototype/image_037.png" },
  { key: "cashier-charge", title: "收费", path: "/app/cashier-charge", role: "CASHIER", permission: "menu.cashier.charge", group: "挂号收费", icon: Wallet, kind: "cashier-billing", prototypeImage: "/prototype/image_018.png" },
  { key: "cashier-refund", title: "退费", path: "/app/cashier-refund", role: "CASHIER", permission: "menu.cashier.refund", group: "挂号收费", icon: Money, kind: "cashier-billing", prototypeImage: "/prototype/image_036.png" },
  { key: "cashier-records", title: "费用记录查询", path: "/app/cashier-records", role: "CASHIER", permission: "menu.cashier.records", group: "挂号收费", icon: Search, kind: "cashier-billing", prototypeImage: "/prototype/image_038.png" },

  { key: "doctor-queue", title: "患者队列", path: "/app/doctor-queue", role: "DOCTOR", permission: "menu.doctor.queue", group: "门诊医生", icon: User, kind: "doctor-queue", prototypeImage: "/prototype/image_012.png" },
  { key: "doctor-home", title: "病历首页", path: "/app/doctor-home", role: "DOCTOR", permission: "menu.doctor.record", group: "医生诊疗", icon: Notebook, kind: "doctor-record", prototypeImage: "/prototype/image_014.png" },
  { key: "doctor-exam-order", title: "检查申请", path: "/app/doctor-exam-order", role: "DOCTOR", permission: "menu.doctor.order.exam", group: "医生诊疗", icon: FirstAidKit, kind: "doctor-order", orderType: "EXAMINATION", prototypeImage: "/prototype/image_016.png" },
  { key: "doctor-lab-order", title: "检验申请", path: "/app/doctor-lab-order", role: "DOCTOR", permission: "menu.doctor.order.lab", group: "医生诊疗", icon: DataLine, kind: "doctor-order", orderType: "LAB_TEST", prototypeImage: "/prototype/image_039.png" },
  { key: "doctor-visit-records", title: "看诊记录", path: "/app/doctor-visit-records", role: "DOCTOR", permission: "menu.doctor.queue", group: "门诊医生", icon: List, kind: "doctor-queue", prototypeImage: "/prototype/image_025.png" },
  { key: "doctor-exam-results", title: "检查结果", path: "/app/doctor-exam-results", role: "DOCTOR", permission: "menu.doctor.results", group: "医生诊疗", icon: Files, kind: "doctor-results", serviceMode: "EXAMINATION", prototypeImage: "/prototype/image_027.png" },
  { key: "doctor-lab-results", title: "检验结果", path: "/app/doctor-lab-results", role: "DOCTOR", permission: "menu.doctor.results", group: "医生诊疗", icon: Files, kind: "doctor-results", serviceMode: "LAB_TEST", prototypeImage: "/prototype/image_027.png" },
  { key: "doctor-diagnosis", title: "门诊确诊", path: "/app/doctor-diagnosis", role: "DOCTOR", permission: "menu.doctor.record", group: "医生诊疗", icon: Memo, kind: "doctor-record", prototypeImage: "/prototype/image_028.png" },
  { key: "doctor-prescription", title: "开立处方", path: "/app/doctor-prescription", role: "DOCTOR", permission: "menu.doctor.prescription", group: "医生诊疗", icon: Collection, kind: "doctor-prescription", prototypeImage: "/prototype/image_031.png" },
  { key: "doctor-treatment-order", title: "处置申请", path: "/app/doctor-treatment-order", role: "DOCTOR", permission: "menu.doctor.order.treatment", group: "医生诊疗", icon: SetUp, kind: "doctor-order", orderType: "TREATMENT", prototypeImage: "/prototype/image_040.png" },
  { key: "doctor-fees", title: "费用查询", path: "/app/doctor-fees", role: "DOCTOR", permission: "menu.doctor.fees", group: "医生诊疗", icon: Coin, kind: "cashier-billing", prototypeImage: "/prototype/image_038.png" },

  { key: "exam-queue", title: "检查申请", path: "/app/exam-queue", role: "EXAM_DOCTOR", permission: "menu.medical-tech.exam.queue", group: "检查管理", icon: Bell, kind: "tech-workspace", serviceMode: "EXAMINATION", prototypeImage: "/prototype/image_020.png" },
  { key: "exam-entry", title: "患者录入", path: "/app/exam-entry", role: "EXAM_DOCTOR", permission: "menu.medical-tech.exam.entry", group: "检查管理", icon: User, kind: "tech-workspace", serviceMode: "EXAMINATION", prototypeImage: "/prototype/image_022.png" },
  { key: "exam-result-entry", title: "检查结果录入", path: "/app/exam-result-entry", role: "EXAM_DOCTOR", permission: "menu.medical-tech.exam.result", group: "检查管理", icon: Document, kind: "tech-workspace", serviceMode: "EXAMINATION", prototypeImage: "/prototype/image_024.png" },
  { key: "exam-management", title: "检查管理", path: "/app/exam-management", role: "EXAM_DOCTOR", permission: "menu.medical-tech.exam.manage", group: "检查管理", icon: Histogram, kind: "tech-workspace", serviceMode: "EXAMINATION", prototypeImage: "/prototype/image_041.png" },

  { key: "lab-queue", title: "检验申请", path: "/app/lab-queue", role: "LAB_DOCTOR", permission: "menu.medical-tech.lab.queue", group: "检验管理", icon: Bell, kind: "tech-workspace", serviceMode: "LAB_TEST", prototypeImage: "/prototype/image_042.png" },
  { key: "lab-entry", title: "患者录入", path: "/app/lab-entry", role: "LAB_DOCTOR", permission: "menu.medical-tech.lab.entry", group: "检验管理", icon: User, kind: "tech-workspace", serviceMode: "LAB_TEST", prototypeImage: "/prototype/image_043.png" },
  { key: "lab-result-entry", title: "检验结果录入", path: "/app/lab-result-entry", role: "LAB_DOCTOR", permission: "menu.medical-tech.lab.result", group: "检验管理", icon: Document, kind: "tech-workspace", serviceMode: "LAB_TEST", prototypeImage: "/prototype/image_044.png" },
  { key: "lab-management", title: "检验管理", path: "/app/lab-management", role: "LAB_DOCTOR", permission: "menu.medical-tech.lab.manage", group: "检验管理", icon: Histogram, kind: "tech-workspace", serviceMode: "LAB_TEST", prototypeImage: "/prototype/image_045.png" },

  { key: "pharmacy-dispense", title: "药房发药", path: "/app/pharmacy-dispense", role: "PHARMACY", permission: "menu.pharmacy.dispense", group: "药房管理", icon: Sell, kind: "pharmacy-workspace", prototypeImage: "/prototype/image_034.png" },
  { key: "pharmacy-return", title: "药房退药", path: "/app/pharmacy-return", role: "PHARMACY", permission: "menu.pharmacy.return", group: "药房管理", icon: Operation, kind: "pharmacy-workspace", prototypeImage: "/prototype/image_046.png" },
  { key: "pharmacy-inventory", title: "药库管理", path: "/app/pharmacy-inventory", role: "PHARMACY", permission: "menu.pharmacy.inventory", group: "药房管理", icon: House, kind: "pharmacy-workspace", prototypeImage: "/prototype/image_047.png" },
  { key: "pharmacy-transactions", title: "交易记录", path: "/app/pharmacy-transactions", role: "PHARMACY", permission: "menu.pharmacy.transactions", group: "药房管理", icon: List, kind: "pharmacy-workspace", prototypeImage: "/prototype/image_048.png" },

  { key: "treatment-queue", title: "处置申请", path: "/app/treatment-queue", role: "TREATMENT", permission: "menu.treatment.queue", group: "处置管理", icon: Bell, kind: "treatment-workspace", prototypeImage: "/prototype/image_049.png" },
  { key: "treatment-entry", title: "患者录入", path: "/app/treatment-entry", role: "TREATMENT", permission: "menu.treatment.entry", group: "处置管理", icon: User, kind: "treatment-workspace", prototypeImage: "/prototype/image_050.png" },
  { key: "treatment-result-entry", title: "处置录入", path: "/app/treatment-result-entry", role: "TREATMENT", permission: "menu.treatment.result", group: "处置管理", icon: Document, kind: "treatment-workspace", prototypeImage: "/prototype/image_051.png" },
  { key: "treatment-management", title: "处置管理", path: "/app/treatment-management", role: "TREATMENT", permission: "menu.treatment.manage", group: "处置管理", icon: Histogram, kind: "treatment-workspace", prototypeImage: "/prototype/image_052.png" },

  { key: "admin-catalog", title: "基础资料", path: "/app/admin-catalog", role: "ADMIN", permission: "menu.admin.catalog", group: "管理端", icon: SetUp, kind: "catalog-workspace", serviceMode: "CATALOG_MASTER" },
  { key: "admin-doctors", title: "医生/排班", path: "/app/admin-doctors", role: "ADMIN", permission: "menu.admin.doctors", group: "管理端", icon: Calendar, kind: "catalog-workspace", serviceMode: "CATALOG_DOCTORS" },
  { key: "admin-access", title: "权限账号/岗位管理", path: "/app/admin-access", role: "ADMIN", permission: "menu.admin.access", group: "管理端", icon: User, kind: "catalog-workspace", serviceMode: "CATALOG_ACCESS" },
  { key: "admin-prescription-templates", title: "处方模板", path: "/app/admin-prescription-templates", role: "ADMIN", permission: "menu.admin.prescription-templates", group: "管理端", icon: Collection, kind: "catalog-workspace", serviceMode: "CATALOG_TEMPLATES" },
  { key: "admin-knowledge", title: "知识库/RAG", path: "/app/admin-knowledge", role: "ADMIN", permission: "menu.admin.knowledge", group: "管理端", icon: DataLine, kind: "ai-workspace", serviceMode: "AI_KNOWLEDGE" },
  { key: "admin-prompts", title: "Prompt 模板", path: "/app/admin-prompts", role: "ADMIN", permission: "menu.admin.prompts", group: "管理端", icon: Memo, kind: "ai-workspace", serviceMode: "AI_PROMPTS" },
  { key: "admin-ai-scheduling", title: "AI 排班", path: "/app/admin-ai-scheduling", role: "ADMIN", permission: "menu.admin.ai-scheduling", group: "管理端", icon: Calendar, kind: "catalog-workspace", serviceMode: "AI_SCHEDULING" },
  { key: "admin-ops", title: "运维事件", path: "/app/admin-ops", role: "ADMIN", permission: "menu.admin.ops", group: "管理端", icon: Operation, kind: "ops-workspace", serviceMode: "OPS" }
];

function hasMenuPermission(item: MenuItemConfig, permissions?: string[]) {
  if (!item.permission) return true;
  if (!permissions || permissions.length === 0) return false;
  return permissions.includes(item.permission);
}

export function visibleMenus(role: string, permissions?: string[]) {
  if (role === "ROOT") return menuItems;
  const normalizedRole = role === "MEDICAL_TECH" ? "EXAM_DOCTOR" : role;
  return menuItems.filter((item) => {
    const roleMatched = item.role === normalizedRole || (role === "ADMIN" && item.role === "ADMIN");
    return roleMatched && hasMenuPermission(item, permissions);
  });
}

export function findMenu(key: string) {
  return menuItems.find((item) => item.key === key) || menuItems[0];
}
