<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import dayjs from "dayjs";
import { Calendar, Check, Edit, Plus, Refresh, Remove, Search, Switch, Warning } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { catalogApi } from "../../api/services";
import { useAuthStore } from "../../stores/auth";
import type {
  AuthPermissionDefinition,
  AuthRoleDefinition,
  DepartmentCatalogItem,
  DoctorCatalogItem,
  MedicalCatalogItem,
  MedicineCatalogItem,
  PrescriptionTemplateCatalogItem,
  ScheduleItem,
  ScheduleSuggestionDraft,
  StaffCatalogItem
} from "../../types";

const props = defineProps<{ mode?: string }>();
const authStore = useAuthStore();

const activeMode = computed(() => props.mode || "CATALOG_MASTER");
const loading = ref(false);
const actionLoading = ref("");
const error = ref("");

const departments = ref<DepartmentCatalogItem[]>([]);
const medicines = ref<MedicineCatalogItem[]>([]);
const medicalItems = ref<MedicalCatalogItem[]>([]);
const templates = ref<PrescriptionTemplateCatalogItem[]>([]);
const staff = ref<StaffCatalogItem[]>([]);
const doctors = ref<DoctorCatalogItem[]>([]);
const schedules = ref<ScheduleItem[]>([]);
const roles = ref<AuthRoleDefinition[]>([]);
const permissions = ref<AuthPermissionDefinition[]>([]);
const drafts = ref<ScheduleSuggestionDraft[]>([]);
const selectedDraft = ref<ScheduleSuggestionDraft | null>(null);
const conflictResult = ref<any>(null);
const conflictDraftId = ref<number | null>(null);

const catalogTab = ref<"departments" | "medicines" | "medicalItems">("departments");
const onlyTcmCatalog = ref(false);
const filteredCatalogMedicines = computed(() => {
  if (!onlyTcmCatalog.value) return medicines.value;
  return medicines.value.filter(
    (item) => item.dosageForm === "中药饮片" || String(item.medicineCode || "").startsWith("MED-TCM-")
  );
});
const dialogVisible = ref(false);
const dialogKind = ref<"department" | "medicine" | "medicalItem" | "staff" | "template">("department");
const editingId = ref<number | null>(null);
const form = reactive<Record<string, any>>({});
const scheduleDialogVisible = ref(false);
const editingScheduleId = ref<number | null>(null);
const scheduleForm = reactive<Record<string, any>>({});
const scheduleFilters = reactive({
  startDate: dayjs().format("YYYY-MM-DD"),
  endDate: dayjs().add(14, "day").format("YYYY-MM-DD")
});
const rolePermissionDialogVisible = ref(false);
const rolePermissionForm = reactive<{ roleCode: string; roleName: string; permissionCodes: string[] }>({
  roleCode: "",
  roleName: "",
  permissionCodes: []
});

const roleOptions = [
  { label: "医生", value: "DOCTOR" },
  { label: "护士", value: "NURSE" },
  { label: "收费员", value: "CASHIER" },
  { label: "药师", value: "PHARMACIST" },
  { label: "医技人员", value: "MEDICAL_TECHNICIAN" },
  { label: "处置人员", value: "TREATMENT_OPERATOR" },
  { label: "管理员", value: "ADMIN" }
];

const departmentOptions = computed(() => departments.value.map((item) => ({ label: item.name, value: item.id })));
const doctorOptions = computed(() => doctors.value
  .filter((item) => item.status === "ACTIVE" && item.canRegister !== false)
  .map((item) => ({
    label: `${item.doctorName} · ${item.departmentName || "-"}${item.title ? ` · ${item.title}` : ""}`,
    value: item.doctorProfileId
  })));
const authRoleOptions = computed(() => roles.value.filter((item) => item.enabled).map((item) => ({ label: item.roleName || item.roleCode, value: item.roleCode })));
const activeSchedules = computed(() => schedules.value.filter((item) => item.status === "OPEN"));
const pageMeta = computed(() => {
  const map: Record<string, { kicker: string; title: string; description: string; focus: string }> = {
    CATALOG_MASTER: {
      kicker: "基础治理",
      title: "基础资料维护",
      description: "维护科室、药品和检查检验处置项目，保证挂号、医嘱、药房和医技流程使用同一套主数据。",
      focus: "主数据一致性"
    },
    CATALOG_DOCTORS: {
      kicker: "人员排班",
      title: "医生与排班资料",
      description: "查看医生员工、科室归属、职称和账号绑定状态，为排班、挂号和接诊分配提供基础数据。",
      focus: "医生资料完整"
    },
    CATALOG_ACCESS: {
      kicker: "权限治理",
      title: "权限账号与岗位管理",
      description: "维护员工账号、岗位角色和菜单权限，让各角色只进入自己应该操作的业务页面。",
      focus: "账号角色闭环"
    },
    CATALOG_TEMPLATES: {
      kicker: "处方治理",
      title: "处方模板管理",
      description: "维护常用处方模板和药品明细，辅助门诊医生快速开立标准处方。",
      focus: "模板可复用"
    },
    AI_SCHEDULING: {
      kicker: "智能排班",
      title: "AI 排班草案",
      description: "生成、检查并应用 AI 排班草案，正式写入前保留冲突检查和人工确认。",
      focus: "先检查再应用"
    }
  };
  return map[activeMode.value] || map.CATALOG_MASTER;
});
const pageMetrics = computed(() => {
  if (activeMode.value === "CATALOG_MASTER") {
    return [
      { label: "科室", value: departments.value.length, note: "组织架构" },
      { label: "药品", value: medicines.value.length, note: "药品目录" },
      { label: "项目", value: medicalItems.value.length, note: "医技/处置" },
      { label: "当前标签", value: catalogTab.value === "departments" ? "科室" : catalogTab.value === "medicines" ? "药品" : "项目", note: pageMeta.value.focus }
    ];
  }
  if (activeMode.value === "CATALOG_ACCESS") {
    return [
      { label: "员工", value: staff.value.length, note: "账号主体" },
      { label: "已绑定", value: staff.value.filter((item) => item.authAccountId).length, note: "可登录账号" },
      { label: "角色", value: roles.value.length, note: "权限角色" },
      { label: "权限点", value: permissions.value.length, note: "菜单/动作权限" }
    ];
  }
  if (activeMode.value === "CATALOG_TEMPLATES") {
    return [
      { label: "模板", value: templates.value.length, note: pageMeta.value.focus },
      { label: "启用", value: templates.value.filter((item) => item.status !== "DISABLED").length, note: "可用于医生端" },
      { label: "药品目录", value: medicines.value.length, note: "可选药品" },
      { label: "当前模式", value: "模板", note: "处方复用" }
    ];
  }
  if (activeMode.value === "AI_SCHEDULING") {
    return [
      { label: "医生", value: staff.value.length, note: "参与排班" },
      { label: "草案", value: drafts.value.length, note: pageMeta.value.focus },
      { label: "已应用", value: drafts.value.filter((item) => item.status === "APPLIED").length, note: "正式排班" },
      { label: "冲突草案", value: conflictDraftId.value || "-", note: "最近检查" }
    ];
  }
  return [
    { label: "医生", value: doctors.value.length || staff.value.length, note: pageMeta.value.focus },
    { label: "可挂号", value: doctors.value.filter((item) => item.canRegister !== false && item.status === "ACTIVE").length, note: "可排班医生" },
    { label: "开放排班", value: activeSchedules.value.length, note: "患者可见" },
    { label: "剩余号源", value: activeSchedules.value.reduce((sum, item) => sum + Number(item.remainingQuota || 0), 0), note: "可预约" }
  ];
});

function resetForm(data: Record<string, any>) {
  Object.keys(form).forEach((key) => delete form[key]);
  Object.assign(form, data);
}

function inferredAuthRoleForStaff(data: Partial<StaffCatalogItem> & Record<string, any>) {
  if (data.staffRole === "ADMIN") return "ADMIN";
  if (data.staffRole === "CASHIER") return "CASHIER";
  if (data.staffRole === "PHARMACIST") return "PHARMACY";
  if (data.staffRole === "TREATMENT_OPERATOR") return "TREATMENT";
  if (data.staffRole === "MEDICAL_TECHNICIAN") {
    const text = `${data.departmentName || ""}${data.staffNo || ""}${data.name || ""}`;
    if (text.includes("检验") || String(data.staffNo || "").startsWith("LAB")) return "LAB_DOCTOR";
    if (text.includes("影像") || text.includes("检查") || String(data.staffNo || "").startsWith("RAD")) return "EXAM_DOCTOR";
    return "MEDICAL_TECH";
  }
  return "DOCTOR";
}

function defaultStaffAuthRoles(data: Partial<StaffCatalogItem> & Record<string, any>) {
  return [inferredAuthRoleForStaff(data)];
}

function applyStaffRoleDefaults() {
  const inferred = defaultStaffAuthRoles(form);
  form.roles = inferred;
  form.defaultRole = inferred[0];
}

function normalizePage<T>(page: any): T[] {
  return Array.isArray(page) ? page : page?.items || [];
}

function isCancelled(error: unknown) {
  return error === "cancel" || error === "close";
}

function dialogKindLabel() {
  const map: Record<typeof dialogKind.value, string> = {
    department: "科室",
    medicine: "药品",
    medicalItem: "检查/检验/处置项目",
    staff: "员工/账号",
    template: "处方模板"
  };
  return map[dialogKind.value];
}

function dialogResourceName() {
  if (dialogKind.value === "department") return form.name || form.code || "未命名科室";
  if (dialogKind.value === "medicine") return form.genericName || form.medicineCode || "未命名药品";
  if (dialogKind.value === "medicalItem") return form.name || form.itemCode || "未命名项目";
  if (dialogKind.value === "staff") return form.name || form.staffNo || "未命名员工";
  return form.name || form.templateCode || "未命名模板";
}

function dialogDescription() {
  const map: Record<typeof dialogKind.value, string> = {
    department: "维护科室编码、类型、位置和启停状态，作为挂号、排班与医嘱流转的组织基础。",
    medicine: "维护药品通用名、规格、价格和状态，供处方模板、处方开立和药房库存共同引用。",
    medicalItem: "维护检查、检验、处置项目及执行科室，保证医嘱申请与医技执行口径一致。",
    staff: "维护员工岗位、所属科室、登录账号和角色，确保各岗位只进入授权业务页面。",
    template: "维护常用处方模板和药品明细，医生开方时可直接复用并由药事审核兜底。"
  };
  return map[dialogKind.value];
}

function pickPayload(keys: string[]) {
  return keys.reduce<Record<string, any>>((payload, key) => {
    if (form[key] !== undefined) payload[key] = form[key];
    return payload;
  }, {});
}

function enabledMedicines() {
  return medicines.value.filter((item) => item.status === "ENABLED");
}

function templateItemMedicineChanged(row: Record<string, any>) {
  const medicine = medicines.value.find((item) => item.id === row.medicineId);
  if (!medicine) return;
  row.medicineCode = medicine.medicineCode;
  row.medicineName = medicine.genericName;
  row.specification = medicine.specification;
  row.dosageForm = medicine.dosageForm;
  row.unitPrice = Number(medicine.price || 0);
  row.unit = medicine.unit || "盒";
  row.quantity = row.quantity || 1;
}

function normalizedTemplateItems() {
  return (Array.isArray(form.items) ? form.items : []).map((item: Record<string, any>, index: number) => {
    const medicine = medicines.value.find((row) => row.id === item.medicineId)
      || medicines.value.find((row) => row.medicineCode === item.medicineCode)
      || medicines.value.find((row) => row.genericName === item.medicineName);
    return {
      medicineId: item.medicineId || medicine?.id,
      medicineCode: item.medicineCode || medicine?.medicineCode,
      medicineName: item.medicineName || medicine?.genericName,
      specification: item.specification || medicine?.specification,
      dosageForm: item.dosageForm || medicine?.dosageForm,
      unitPrice: item.unitPrice ?? medicine?.price,
      quantity: item.quantity || 1,
      unit: item.unit || medicine?.unit || "盒",
      dosage: item.dosage,
      frequency: item.frequency,
      usageMethod: item.usageMethod,
      days: item.days || 3,
      sortOrder: item.sortOrder || index + 1
    };
  });
}

function catalogPayload() {
  if (dialogKind.value === "department") {
    return pickPayload(["code", "name", "departmentType", "location", "triageEnabled", "triageKeywords", "description", "sortOrder", "status"]);
  }
  if (dialogKind.value === "medicine") {
    const payload = pickPayload(["medicineCode", "genericName", "tradeName", "specification", "dosageForm", "unit", "price", "stockUnit", "status"]);
    payload.unit = payload.unit || "盒";
    payload.stockUnit = payload.stockUnit || payload.unit;
    return payload;
  }
  if (dialogKind.value === "medicalItem") {
    return pickPayload(["itemCode", "name", "itemType", "price", "executionDepartmentId", "executionDepartmentName", "sampleRequirement", "bodyPart", "treatmentInstruction", "status"]);
  }
  if (dialogKind.value === "staff") {
    return pickPayload(["staffNo", "name", "staffRole", "departmentId", "title", "phone", "status", "authAccountId", "accountUsername", "accountPassword", "roles", "defaultRole", "tenant"]);
  }
  return {
    ...pickPayload(["templateCode", "name", "scope", "departmentId", "doctorProfileId", "description", "status"]),
    items: normalizedTemplateItems()
  };
}

async function runAction(key: string, fn: () => Promise<void>, success?: string) {
  if (actionLoading.value) {
    ElMessage.warning("操作正在处理中，请勿重复提交");
    return;
  }
  actionLoading.value = key;
  try {
    await fn();
    if (success) ElMessage.success(success);
  } catch (error) {
    if (isCancelled(error)) return;
    const message = error instanceof Error && error.message ? error.message : "操作失败";
    ElMessage.error(message);
  } finally {
    actionLoading.value = "";
  }
}

async function load() {
  loading.value = true;
  error.value = "";
  try {
    departments.value = await catalogApi.departments();
    if (activeMode.value === "CATALOG_MASTER") {
      const [medicinePage, itemPage] = await Promise.all([
        catalogApi.medicines({ size: 100 }),
        catalogApi.medicalItems({ size: 100 })
      ]);
      medicines.value = normalizePage<MedicineCatalogItem>(medicinePage);
      medicalItems.value = normalizePage<MedicalCatalogItem>(itemPage);
    }
    if (["CATALOG_ACCESS", "CATALOG_DOCTORS"].includes(activeMode.value)) {
      const staffPage = await catalogApi.staff(activeMode.value === "CATALOG_DOCTORS" ? { role: "DOCTOR" } : {});
      staff.value = normalizePage<StaffCatalogItem>(staffPage);
    }
    if (activeMode.value === "CATALOG_DOCTORS") {
      [doctors.value, schedules.value] = await Promise.all([
        catalogApi.doctors({ startDate: scheduleFilters.startDate, endDate: scheduleFilters.endDate }),
        catalogApi.schedules({ startDate: scheduleFilters.startDate, endDate: scheduleFilters.endDate })
      ]);
    }
    if (activeMode.value === "CATALOG_ACCESS") {
      [roles.value, permissions.value] = await Promise.all([authStore.adminRoles(), authStore.adminPermissions()]);
    }
    if (activeMode.value === "CATALOG_TEMPLATES") {
      const [medicinePage, templatePage] = await Promise.all([
        catalogApi.medicines({ size: 200 }),
        catalogApi.prescriptionTemplates({ size: 100 })
      ]);
      medicines.value = normalizePage<MedicineCatalogItem>(medicinePage);
      templates.value = normalizePage<PrescriptionTemplateCatalogItem>(templatePage);
    }
    if (activeMode.value === "AI_SCHEDULING") {
      [staff.value, drafts.value] = await Promise.all([
        catalogApi.staff({ role: "DOCTOR", status: "ACTIVE" }).then(normalizePage<StaffCatalogItem>),
        catalogApi.scheduleSuggestions()
      ]);
    }
  } catch (err: any) {
    error.value = err?.response?.data?.message || err?.message || "加载失败";
  } finally {
    loading.value = false;
  }
}

function openDepartment(row?: DepartmentCatalogItem) {
  dialogKind.value = "department";
  editingId.value = row?.id || null;
  resetForm(row ? { ...row } : { code: "", name: "", departmentType: "CLINICAL", status: "ENABLED", triageEnabled: true, sortOrder: 0 });
  dialogVisible.value = true;
}

function openMedicine(row?: MedicineCatalogItem) {
  dialogKind.value = "medicine";
  editingId.value = row?.id || null;
  resetForm(row ? { ...row } : { medicineCode: "", genericName: "", unit: "盒", stockUnit: "盒", price: 0, status: "ENABLED" });
  dialogVisible.value = true;
}

function openMedicalItem(row?: MedicalCatalogItem) {
  dialogKind.value = "medicalItem";
  editingId.value = row?.id || null;
  resetForm(row ? { ...row } : { itemCode: "", name: "", itemType: "EXAMINATION", price: 0, status: "ENABLED" });
  dialogVisible.value = true;
}

function openStaff(row?: StaffCatalogItem) {
  dialogKind.value = "staff";
  editingId.value = row?.id || null;
  const authRoles = defaultStaffAuthRoles(row || { staffRole: "DOCTOR" });
  resetForm(row ? {
    ...row,
    roles: authRoles,
    defaultRole: authRoles[0]
  } : {
    staffNo: "",
    name: "",
    staffRole: "DOCTOR",
    departmentId: departments.value[0]?.id,
    status: "ACTIVE",
    roles: ["DOCTOR"],
    defaultRole: "DOCTOR",
    tenant: "default",
    accountPassword: "password"
  });
  dialogVisible.value = true;
}

function openTemplate(row?: PrescriptionTemplateCatalogItem) {
  dialogKind.value = "template";
  editingId.value = row?.id || null;
  resetForm(row ? {
    ...row,
    items: row.items?.length ? row.items : [{ medicineName: "示例药品", quantity: 1, unit: "盒", dosage: "按医嘱", frequency: "BID", days: 3 }]
  } : {
    templateCode: `TPL-${Date.now().toString().slice(-6)}`,
    name: "",
    scope: "PUBLIC",
    status: "ENABLED",
    description: "",
    items: [{ medicineName: "", quantity: 1, unit: "盒", dosage: "", frequency: "", days: 3, sortOrder: 1 }]
  });
  dialogVisible.value = true;
}

function selectedScheduleDoctor() {
  return doctors.value.find((item) => item.doctorProfileId === scheduleForm.doctorProfileId);
}

function scheduleDoctorChanged() {
  const doctor = selectedScheduleDoctor();
  if (!doctor) return;
  scheduleForm.departmentId = doctor.departmentId;
  scheduleForm.registrationFee = Number(doctor.registrationFee || scheduleForm.registrationFee || 0);
}

function openSchedule(row?: ScheduleItem) {
  editingScheduleId.value = row?.scheduleId || null;
  if (row) {
    Object.keys(scheduleForm).forEach((key) => delete scheduleForm[key]);
    Object.assign(scheduleForm, {
      doctorProfileId: row.doctorProfileId,
      departmentId: row.departmentId,
      scheduleDate: row.scheduleDate,
      timeSlot: row.timeSlot,
      totalQuota: row.totalQuota || row.remainingQuota || 1,
      remainingQuota: row.remainingQuota,
      registrationFee: row.registrationFee,
      status: row.status || "OPEN"
    });
  } else {
    const doctor = doctors.value.find((item) => item.status === "ACTIVE" && item.canRegister !== false);
    Object.keys(scheduleForm).forEach((key) => delete scheduleForm[key]);
    Object.assign(scheduleForm, {
      doctorProfileId: doctor?.doctorProfileId,
      departmentId: doctor?.departmentId || departments.value[0]?.id,
      scheduleDate: dayjs().add(1, "day").format("YYYY-MM-DD"),
      timeSlot: "MORNING",
      totalQuota: 8,
      remainingQuota: 8,
      registrationFee: Number(doctor?.registrationFee || 0),
      status: "OPEN"
    });
  }
  scheduleDialogVisible.value = true;
}

function schedulePayload() {
  const totalQuota = Number(scheduleForm.totalQuota || 0);
  const remainingQuota = Number(scheduleForm.remainingQuota ?? totalQuota);
  return {
    doctorProfileId: scheduleForm.doctorProfileId,
    departmentId: scheduleForm.departmentId,
    scheduleDate: scheduleForm.scheduleDate,
    timeSlot: scheduleForm.timeSlot,
    totalQuota,
    remainingQuota,
    registrationFee: Number(scheduleForm.registrationFee || 0),
    status: scheduleForm.status || "OPEN"
  };
}

async function submitSchedule() {
  const doctor = selectedScheduleDoctor();
  if (!doctor) {
    ElMessage.error("请选择可挂号的医生档案");
    return;
  }
  await runAction("submit-schedule", async () => {
    const actionText = editingScheduleId.value ? "保存排班" : "新增排班";
    const { value: reason } = await ElMessageBox.prompt(`请输入${actionText}原因`, actionText, {
      inputValue: `${actionText}：${doctor.doctorName} ${scheduleForm.scheduleDate} ${displayTimeSlot(scheduleForm.timeSlot)}。`,
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的变更原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认${actionText}？\n医生：${doctor.doctorName}\n科室：${doctor.departmentName || "-"}\n日期：${scheduleForm.scheduleDate}\n时段：${displayTimeSlot(scheduleForm.timeSlot)}\n号源：${scheduleForm.remainingQuota}/${scheduleForm.totalQuota}\n原因：${reason.trim()}`,
      "正式排班终态确认",
      { type: "warning", confirmButtonText: "确认提交", cancelButtonText: "取消" }
    );
    const payload = schedulePayload();
    editingScheduleId.value
      ? await catalogApi.updateSchedule(editingScheduleId.value, payload)
      : await catalogApi.createSchedule(payload);
    scheduleDialogVisible.value = false;
    await load();
  }, editingScheduleId.value ? "排班已保存" : "排班已新增");
}

async function submitForm() {
  await runAction("submit", async () => {
    const actionText = editingId.value ? "保存" : "新增";
    const kindLabel = dialogKindLabel();
    const resourceName = dialogResourceName();
    const { value: reason } = await ElMessageBox.prompt(`请输入${actionText}${kindLabel}原因`, `${actionText}${kindLabel}`, {
      inputValue: editingId.value ? `管理员维护${kindLabel}基础信息。` : `管理员新增${kindLabel}基础信息。`,
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的变更原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认${actionText}${kindLabel}？\n对象：${resourceName}\n原因：${reason.trim()}`,
      `${kindLabel}变更终态确认`,
      { type: "warning", confirmButtonText: "确认提交", cancelButtonText: "取消" }
    );
    const payload = catalogPayload();
    if (dialogKind.value === "template") {
      const invalidItems = (payload.items || []).filter((item: any) => !item.medicineId || !item.medicineName);
      if (invalidItems.length) {
        ElMessage.error("处方模板药品必须从药品目录选择，不能只手填名称。");
        throw new Error("处方模板药品必须选择目录药品");
      }
    }
    if (dialogKind.value === "department") {
      editingId.value ? await catalogApi.updateDepartment(editingId.value, payload) : await catalogApi.createDepartment(payload);
    } else if (dialogKind.value === "medicine") {
      editingId.value ? await catalogApi.updateMedicine(editingId.value, payload) : await catalogApi.createMedicine(payload);
    } else if (dialogKind.value === "medicalItem") {
      editingId.value ? await catalogApi.updateMedicalItem(editingId.value, payload) : await catalogApi.createMedicalItem(payload);
    } else if (dialogKind.value === "staff") {
      editingId.value ? await catalogApi.updateStaff(editingId.value, payload) : await catalogApi.createStaff(payload);
    } else if (dialogKind.value === "template") {
      editingId.value ? await catalogApi.updatePrescriptionTemplate(editingId.value, payload) : await catalogApi.createPrescriptionTemplate(payload);
    }
    dialogVisible.value = false;
    await load();
  }, editingId.value ? "已保存" : "已新增");
}

async function disableResource(kind: string, row: any) {
  try {
    const title = kind === "staff" ? "停用员工" : "停用基础资料";
    const reason = await ElMessageBox.prompt("请输入停用原因", title, {
      inputValue: kind === "staff" ? "管理员停用" : "管理员停用基础资料",
      inputPattern: /.+/,
      inputErrorMessage: "原因必填"
    }).then((res) => res.value);
    await ElMessageBox.confirm("该操作会写入后端状态，确认继续？", "确认操作", { type: "warning" });
    await runAction(`disable-${kind}-${row.id}`, async () => {
      if (kind === "medicine") await catalogApi.disableMedicine(row.id);
      if (kind === "medicalItem") await catalogApi.disableMedicalItem(row.id);
      if (kind === "template") await catalogApi.disablePrescriptionTemplate(row.id);
      if (kind === "staff") await catalogApi.disableStaff(row.id, reason);
      await load();
    }, "已提交后端停用");
  } catch (error) {
    if (!isCancelled(error)) {
      const message = error instanceof Error && error.message ? error.message : "停用失败";
      ElMessage.error(message);
    }
  }
}

async function bindRoles(row: StaffCatalogItem) {
  if (!row.authAccountId) {
    ElMessage.warning("该员工尚未绑定账号，请先在员工编辑中创建或绑定账号。");
    return;
  }
  const roleValues = form.roles?.length ? form.roles : defaultStaffAuthRoles(row);
  await runAction(`bind-${row.id}`, async () => {
    const { value: reason } = await ElMessageBox.prompt("请输入账号角色变更原因", "账号角色变更", {
      inputValue: `管理员调整员工 ${row.name || row.staffNo} 的账号角色。`,
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的变更原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认将账号 ${row.authAccountId} 的角色更新为 ${roleValues.join("、")}？\n默认角色：${form.defaultRole || roleValues[0]}\n原因：${reason.trim()}`,
      "确认账号角色变更",
      { type: "warning" }
    );
    const doctorProfile = doctors.value.find((doctor) => doctor.staffId === row.id);
    const doctorProfileId = row.doctorProfileId ?? doctorProfile?.doctorProfileId ?? null;
    if (roleValues.includes("DOCTOR") && !doctorProfileId) {
      ElMessage.error("未找到该员工的医生档案，无法绑定医生角色，请先完善医生档案");
      return;
    }
    const result = await authStore.bindAccountRoles(row.authAccountId!, {
      roles: roleValues,
      defaultRole: form.defaultRole || roleValues[0],
      staffId: row.id,
      departmentId: row.departmentId,
      // profileId is the doctor-profile id, not the staff id: passing the staff id makes the
      // doctor's token carry a profile that owns no visits and locks them out of their queue.
      profileId: doctorProfileId,
      tenant: row.tenant || "default",
      reason: reason.trim()
    });
    await load();
    ElMessage.success(`账号角色已由 auth-service 更新，影响账号 ${result?.affectedAccountCount ?? 1} 个`);
  });
}

function openRolePermissions(row: AuthRoleDefinition) {
  rolePermissionForm.roleCode = row.roleCode;
  rolePermissionForm.roleName = row.roleName || row.roleCode;
  rolePermissionForm.permissionCodes = [...(row.permissions || [])];
  rolePermissionDialogVisible.value = true;
}

function sameCodes(left: string[], right: string[]) {
  const leftSorted = [...left].sort();
  const rightSorted = [...right].sort();
  return leftSorted.length === rightSorted.length && leftSorted.every((item, index) => item === rightSorted[index]);
}

async function saveRolePermissions() {
  if (!rolePermissionForm.permissionCodes.length) {
    ElMessage.error("至少保留一个权限，后端不接受空权限集合。");
    return;
  }
  try {
    const { value: reason } = await ElMessageBox.prompt("请输入权限变更原因", "确认角色权限变更", {
      inputValue: `管理员调整 ${rolePermissionForm.roleName} 权限`,
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的权限变更原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    const original = roles.value.find((item) => item.roleCode === rolePermissionForm.roleCode)?.permissions || [];
    const added = rolePermissionForm.permissionCodes.filter((item) => !original.includes(item));
    const removed = original.filter((item) => !rolePermissionForm.permissionCodes.includes(item));
    await runAction(`permissions-${rolePermissionForm.roleCode}`, async () => {
      await ElMessageBox.confirm(
        `确认更新 ${rolePermissionForm.roleName} 权限？\n当前权限数：${original.length}\n调整后权限数：${rolePermissionForm.permissionCodes.length}\n新增：${added.length} 项，移除：${removed.length} 项\n原因：${reason.trim()}`,
        "权限终态确认",
        { type: "warning", confirmButtonText: "确认保存", cancelButtonText: "取消" }
      );
      const result = await authStore.replaceRolePermissions(rolePermissionForm.roleCode, rolePermissionForm.permissionCodes, reason);
      await load();
      const refreshedRole = roles.value.find((item) => item.roleCode === rolePermissionForm.roleCode);
      if (!refreshedRole || !sameCodes(refreshedRole.permissions || [], rolePermissionForm.permissionCodes)) {
        ElMessage.error("权限已提交，但刷新后的角色权限与提交内容不一致。");
        throw new Error("Refreshed role permissions do not match submitted permissions");
      }
      rolePermissionDialogVisible.value = false;
      ElMessage.success(`角色权限已由 auth-service 更新，影响账号 ${result?.affectedAccountCount ?? 0} 个`);
    });
  } catch (error) {
    if (!isCancelled(error)) {
      const message = error instanceof Error && error.message ? error.message : "权限保存失败";
      ElMessage.error(message);
    }
  }
}

async function generateDraft() {
  const targetDepartment = departments.value.find((item) => item.status === "ENABLED") || departments.value[0];
  if (!targetDepartment?.id) {
    ElMessage.error("缺少可用科室，无法生成真实草案。");
    return;
  }
  let doctorIds: number[] = [];
  try {
    const deptDoctors = await catalogApi.doctors({ departmentId: targetDepartment.id });
    doctorIds = (deptDoctors || [])
      .map((item: any) => Number(item.doctorProfileId ?? item.id))
      .filter((id: number) => Number.isFinite(id) && id > 0)
      .slice(0, 3);
  } catch {
    doctorIds = [];
  }
  if (doctorIds.length === 0) {
    doctorIds = staff.value
      .filter((item: any) => item.status === "ACTIVE" && item.departmentId === targetDepartment.id && Number(item.doctorProfileId) > 0)
      .slice(0, 3)
      .map((item: any) => Number(item.doctorProfileId));
  }
  if (doctorIds.length === 0) {
    ElMessage.error("当前科室缺少可用医生档案，无法生成真实草案。");
    return;
  }
  await runAction("generate-draft", async () => {
    const startDate = dayjs().add(1, "day").format("YYYY-MM-DD");
    const endDate = dayjs().add(7, "day").format("YYYY-MM-DD");
    const { value: reason } = await ElMessageBox.prompt("请输入生成排班草案原因", "生成排班草案", {
      inputValue: "管理员根据近期门诊量生成未来一周 AI 排班草案。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的生成原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认调用 catalog-service 创建 AI 排班草案？\n科室：${targetDepartment.name}\n周期：${startDate} 至 ${endDate}\n医生数：${doctorIds.length}\n原因：${reason.trim()}`,
      "排班草案生成终态确认",
      { type: "warning", confirmButtonText: "确认生成", cancelButtonText: "取消" }
    );
    selectedDraft.value = await catalogApi.createScheduleSuggestion({
      departmentId: targetDepartment.id,
      startDate,
      endDate,
      doctorProfileIds: doctorIds,
      constraints: { targetDailyQuota: 30, source: "admin-workspace", operationReason: reason.trim() },
      stream: false
    });
    drafts.value = await catalogApi.scheduleSuggestions();
  }, "AI 排班草案已由 catalog-service 创建");
}

async function checkConflicts(draft: ScheduleSuggestionDraft) {
  await runAction(`conflict-${draft.id}`, async () => {
    conflictResult.value = await catalogApi.checkScheduleConflicts(draft.id);
    conflictDraftId.value = draft.id;
    selectedDraft.value = await catalogApi.scheduleSuggestion(draft.id);
  }, "冲突检查完成");
}

async function applyDraft(draft: ScheduleSuggestionDraft) {
  if (draft.status === "APPLIED") {
    ElMessage.info("该草案已应用，无需重复提交");
    return;
  }
  if (!conflictResult.value || conflictDraftId.value !== draft.id || selectedDraft.value?.id !== draft.id) {
    ElMessage.warning("请先完成该草案的冲突检查，再应用正式排班");
    return;
  }
  try {
    const { value } = await ElMessageBox.prompt("请输入应用原因", "应用正式排班", {
      inputValue: "管理员确认 AI 排班草案",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的应用原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await runAction(`apply-${draft.id}`, async () => {
      const conflictCount = Number(conflictResult.value?.conflictCount || 0);
      const applicableCount = Number(conflictResult.value?.applicableItemCount || draft.items?.length || 0);
      await ElMessageBox.confirm(
        `确认应用 AI 排班草案？\n草案：${draft.draftNo || draft.id}\n冲突：${conflictCount} 项\n可应用：${applicableCount} 项\n原因：${value.trim()}`,
        conflictCount > 0 ? "冲突排班应用确认" : "排班应用确认",
        { type: conflictCount > 0 ? "warning" : "info", confirmButtonText: "确认应用", cancelButtonText: "取消" }
      );
      selectedDraft.value = await catalogApi.applyScheduleSuggestion(draft.id, { applyReason: value.trim(), applyAll: conflictCount === 0 });
      drafts.value = await catalogApi.scheduleSuggestions();
    }, "正式排班已由 catalog-service 应用");
  } catch (error) {
    if (!isCancelled(error)) {
      const message = error instanceof Error && error.message ? error.message : "排班应用失败";
      ElMessage.error(message);
    }
  }
}

function statusTag(status?: string) {
  if (["ENABLED", "ACTIVE", "READY", "APPLIED", "PUBLISHED", "OPEN"].includes(status || "")) return "success";
  if (["DISABLED", "INACTIVE", "FAILED", "CONFLICT", "FULL", "CANCELLED"].includes(status || "")) return "danger";
  if (["DRAFT", "CREATED", "RUNNING", "CHECKED", "SUSPENDED"].includes(status || "")) return "warning";
  return "info";
}

function displayStatus(status?: string) {
  const map: Record<string, string> = {
    ENABLED: "启用",
    ACTIVE: "启用",
    INACTIVE: "停用",
    READY: "就绪",
    APPLIED: "已应用",
    PUBLISHED: "已发布",
    DISABLED: "停用",
    FAILED: "失败",
    CONFLICT: "冲突",
    DRAFT: "草案",
    CREATED: "已创建",
    RUNNING: "运行中",
    CHECKED: "已检查",
    READY_FOR_REVIEW: "待审核",
    PARTIAL_APPLIED: "部分应用",
    PARTIALLY_APPLIED: "部分应用",
    PENDING_CONFLICT_CHECK: "待冲突检查",
    PUBLIC: "全院通用",
    DEPARTMENT: "科室专用",
    DOCTOR: "医生私有",
    OPEN: "开放",
    SUSPENDED: "暂停",
    FULL: "满号",
    CANCELLED: "取消"
  };
  return map[status || ""] || status || "-";
}

function displayTimeSlot(slot?: string) {
  const map: Record<string, string> = {
    MORNING: "上午",
    AFTERNOON: "下午",
    EVENING: "晚间"
  };
  return map[slot || ""] || slot || "-";
}

function displayDepartmentType(type?: string) {
  const map: Record<string, string> = {
    CLINICAL: "临床科室",
    MEDICAL_TECH: "医技科室",
    ADMINISTRATION: "行政管理",
    ADMIN: "行政管理",
    PHARMACY: "药房",
    TREATMENT: "处置"
  };
  return map[type || ""] || type || "-";
}

function displayMedicalItemType(type?: string) {
  const map: Record<string, string> = {
    EXAMINATION: "检查",
    LAB_TEST: "检验",
    TREATMENT: "处置"
  };
  return map[type || ""] || type || "-";
}

function displayStaffRole(role?: string) {
  const match = roleOptions.find((item) => item.value === role);
  return match?.label || role || "-";
}

function displayBindingStatus(status?: string, accountId?: number) {
  const map: Record<string, string> = {
    BOUND: "已绑定",
    UNBOUND: "未绑定",
    FAILED: "绑定失败"
  };
  return map[status || ""] || (accountId ? "已绑定" : "未绑定");
}

watch(activeMode, load);
onMounted(load);
</script>

<template>
  <div class="page admin-catalog-page" v-loading="loading">
    <el-alert v-if="error" :title="error" type="error" show-icon class="mb-12" />

    <section class="admin-command surface">
      <div>
        <span class="admin-kicker">{{ pageMeta.kicker }}</span>
        <h2>{{ pageMeta.title }}</h2>
        <p>{{ pageMeta.description }}</p>
      </div>
      <div class="admin-metrics" aria-label="管理端统计">
        <article v-for="metric in pageMetrics" :key="metric.label" class="admin-metric">
          <span>{{ metric.label }}</span>
          <strong>{{ metric.value }}</strong>
          <small>{{ metric.note }}</small>
        </article>
      </div>
    </section>

    <section v-if="activeMode === 'CATALOG_MASTER'" class="surface section admin-panel">
      <div class="admin-section-head">
        <div>
          <span class="admin-kicker">主数据</span>
          <h2 class="section-title">基础资料</h2>
        </div>
        <div class="toolbar admin-toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button v-if="catalogTab === 'departments'" :icon="Plus" type="primary" @click="openDepartment()">新增科室</el-button>
          <el-button v-if="catalogTab === 'medicines'" :icon="Plus" type="primary" @click="openMedicine()">新增药品</el-button>
          <el-button v-if="catalogTab === 'medicalItems'" :icon="Plus" type="primary" @click="openMedicalItem()">新增项目</el-button>
        </div>
      </div>
      <el-tabs v-model="catalogTab">
        <el-tab-pane label="科室" name="departments">
          <el-table :data="departments" empty-text="暂无科室">
            <el-table-column prop="code" label="编码" width="120" />
            <el-table-column prop="name" label="科室名称" />
            <el-table-column prop="departmentType" label="类型" width="130">
              <template #default="{ row }">{{ displayDepartmentType(row.departmentType) }}</template>
            </el-table-column>
            <el-table-column prop="location" label="位置" />
            <el-table-column prop="status" label="状态" width="110">
              <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
            </el-table-column>
            <el-table-column label="操作" width="120">
              <template #default="{ row }"><el-button :icon="Edit" link type="primary" @click="openDepartment(row)">编辑</el-button></template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="药品" name="medicines">
          <div style="margin-bottom: 10px">
            <el-checkbox v-model="onlyTcmCatalog" border size="small">仅看中药饮片（《中国药典》关联）</el-checkbox>
          </div>
          <el-table :data="filteredCatalogMedicines" empty-text="暂无药品">
            <el-table-column prop="medicineCode" label="编码" width="130" />
            <el-table-column prop="genericName" label="通用名" />
            <el-table-column prop="specification" label="规格" width="120" />
            <el-table-column prop="dosageForm" label="剂型" width="100" />
            <el-table-column prop="unit" label="单位" width="70" />
            <el-table-column label="药典关联" width="120">
              <template #default="{ row }">
                <el-tag
                  v-if="row.dosageForm === '中药饮片' || String(row.medicineCode || '').startsWith('MED-TCM-')"
                  type="success"
                  size="small"
                  effect="plain"
                >
                  已关联药典
                </el-tag>
                <span v-else style="color: #94a3b8; font-size: 12px">-</span>
              </template>
            </el-table-column>
            <el-table-column prop="price" label="价格" width="100" />
            <el-table-column prop="status" label="状态" width="110">
              <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
            </el-table-column>
            <el-table-column label="操作" width="170">
              <template #default="{ row }">
                <el-button :icon="Edit" link type="primary" @click="openMedicine(row)">编辑</el-button>
                <el-button :icon="Remove" link type="danger" :disabled="row.status === 'DISABLED'" @click="disableResource('medicine', row)">禁用</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="检查/检验/处置项目" name="medicalItems">
          <el-table :data="medicalItems" empty-text="暂无项目">
            <el-table-column prop="itemCode" label="编码" width="130" />
            <el-table-column prop="name" label="项目名称" />
            <el-table-column prop="itemType" label="类型" width="130">
              <template #default="{ row }">{{ displayMedicalItemType(row.itemType) }}</template>
            </el-table-column>
            <el-table-column prop="executionDepartmentName" label="执行科室" />
            <el-table-column prop="price" label="价格" width="100" />
            <el-table-column prop="status" label="状态" width="110">
              <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
            </el-table-column>
            <el-table-column label="操作" width="170">
              <template #default="{ row }">
                <el-button :icon="Edit" link type="primary" @click="openMedicalItem(row)">编辑</el-button>
                <el-button :icon="Remove" link type="danger" :disabled="row.status === 'DISABLED'" @click="disableResource('medicalItem', row)">禁用</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </section>

    <section v-else-if="activeMode === 'CATALOG_DOCTORS'" class="surface section admin-panel">
      <div class="admin-section-head">
        <div>
          <span class="admin-kicker">人员资料</span>
          <h2 class="section-title">医生/排班</h2>
        </div>
        <div class="toolbar admin-toolbar">
          <el-date-picker v-model="scheduleFilters.startDate" value-format="YYYY-MM-DD" type="date" placeholder="开始日期" />
          <el-date-picker v-model="scheduleFilters.endDate" value-format="YYYY-MM-DD" type="date" placeholder="结束日期" />
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Plus" type="primary" :disabled="!doctorOptions.length" @click="openSchedule()">新增排班</el-button>
        </div>
      </div>
      <el-table :data="doctors" empty-text="暂无医生档案">
        <el-table-column prop="staffNo" label="工号" width="130" />
        <el-table-column prop="doctorName" label="姓名" />
        <el-table-column prop="departmentName" label="科室" />
        <el-table-column prop="title" label="职称" />
        <el-table-column prop="specialty" label="专长" />
        <el-table-column prop="registrationFee" label="挂号费" width="100" />
        <el-table-column label="可挂号" width="100">
          <template #default="{ row }"><el-tag :type="row.canRegister !== false && row.status === 'ACTIVE' ? 'success' : 'warning'">{{ row.canRegister !== false && row.status === 'ACTIVE' ? '可排班' : '不可排班' }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
        </el-table-column>
      </el-table>
      <el-divider />
      <el-table :data="schedules" empty-text="当前日期范围暂无开放排班">
        <el-table-column prop="scheduleDate" label="日期" width="120" />
        <el-table-column label="时段" width="100">
          <template #default="{ row }">{{ displayTimeSlot(row.timeSlot) }}</template>
        </el-table-column>
        <el-table-column prop="doctorName" label="医生" />
        <el-table-column prop="departmentName" label="科室" />
        <el-table-column label="号源" width="110">
          <template #default="{ row }">{{ row.remainingQuota }}/{{ row.totalQuota || row.remainingQuota }}</template>
        </el-table-column>
        <el-table-column prop="registrationFee" label="挂号费" width="100" />
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button :icon="Edit" link type="primary" @click="openSchedule(row)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-else-if="activeMode === 'CATALOG_ACCESS'" class="surface section admin-panel">
      <div class="admin-section-head">
        <div>
          <span class="admin-kicker">权限账号</span>
          <h2 class="section-title">权限账号/岗位管理</h2>
        </div>
        <div class="toolbar admin-toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Plus" type="primary" @click="openStaff()">新增员工/账号</el-button>
        </div>
      </div>
      <el-table :data="staff" empty-text="暂无员工">
        <el-table-column prop="staffNo" label="工号" width="120" />
        <el-table-column prop="name" label="姓名" />
        <el-table-column prop="staffRole" label="岗位" width="150">
          <template #default="{ row }">{{ displayStaffRole(row.staffRole) }}</template>
        </el-table-column>
        <el-table-column prop="departmentName" label="科室" />
        <el-table-column prop="authAccountId" label="账号ID" width="110" />
        <el-table-column prop="accountBindingStatus" label="绑定状态" width="150">
          <template #default="{ row }">
            <el-tag :type="row.authAccountId ? 'success' : 'warning'">{{ displayBindingStatus(row.accountBindingStatus, row.authAccountId) }}</el-tag>
            <div v-if="row.bindingFailureReason" class="muted">{{ row.bindingFailureReason }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="员工状态" width="110">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button :icon="Edit" link type="primary" @click="openStaff(row)">编辑</el-button>
            <el-button :icon="Switch" link type="primary" :disabled="!row.authAccountId" @click="openStaff(row)">配置角色</el-button>
            <el-button :icon="Remove" link type="danger" :disabled="row.status === 'INACTIVE'" @click="disableResource('staff', row)">停用</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-divider />
      <el-table :data="roles" empty-text="暂无角色定义">
        <el-table-column prop="roleCode" label="角色编码" width="150" />
        <el-table-column prop="roleName" label="角色名称" />
        <el-table-column prop="enabled" label="状态" width="100">
          <template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'danger'">{{ row.enabled ? '启用' : '停用' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="权限数" width="100">
          <template #default="{ row }">{{ row.permissions?.length || 0 }}</template>
        </el-table-column>
        <el-table-column label="操作" width="140">
          <template #default="{ row }">
            <el-button :icon="Edit" link type="primary" @click="openRolePermissions(row)">配置权限</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-else-if="activeMode === 'CATALOG_TEMPLATES'" class="surface section admin-panel">
      <div class="admin-section-head">
        <div>
          <span class="admin-kicker">处方模板</span>
          <h2 class="section-title">处方模板</h2>
        </div>
        <div class="toolbar admin-toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Plus" type="primary" @click="openTemplate()">新增模板</el-button>
        </div>
      </div>
      <el-table :data="templates" empty-text="暂无处方模板">
        <el-table-column prop="templateCode" label="编码" width="160" show-overflow-tooltip />
        <el-table-column prop="name" label="模板名称" min-width="160" />
        <el-table-column label="适用范围" width="120">
          <template #default="{ row }">{{ displayStatus(row.scope) }}</template>
        </el-table-column>
        <el-table-column label="归属科室" width="140">
          <template #default="{ row }">{{ departments.find((d) => d.id === row.departmentId)?.name || (row.departmentId ? `科室 #${row.departmentId}` : "全院通用") }}</template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="180">
          <template #default="{ row }">
            <el-button :icon="Edit" link type="primary" @click="openTemplate(row)">编辑</el-button>
            <el-button :icon="Remove" link type="danger" :disabled="row.status === 'DISABLED'" @click="disableResource('template', row)">停用</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-else-if="activeMode === 'AI_SCHEDULING'" class="surface section admin-panel">
      <div class="admin-section-head">
        <div>
          <span class="admin-kicker">智能排班</span>
          <h2 class="section-title">AI 排班</h2>
        </div>
        <div class="toolbar admin-toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Calendar" type="primary" :loading="actionLoading === 'generate-draft'" @click="generateDraft">生成草案</el-button>
        </div>
      </div>
      <el-alert title="ai-service 只生成建议，catalog-service 保存草案并负责冲突检查和正式排班应用。" type="info" show-icon class="mb-12" />
      <el-table :data="drafts" empty-text="暂无 AI 排班草案">
        <el-table-column prop="draftNo" label="草案号" width="150" />
        <el-table-column prop="departmentName" label="科室" />
        <el-table-column prop="startDate" label="开始" width="120" />
        <el-table-column prop="endDate" label="结束" width="120" />
        <el-table-column label="条目" width="90"><template #default="{ row }">{{ row.items?.length || 0 }}</template></el-table-column>
        <el-table-column prop="status" label="状态" width="120">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ displayStatus(row.status) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="260">
          <template #default="{ row }">
            <el-button :icon="Search" link type="primary" @click="selectedDraft = row">详情</el-button>
            <el-button :icon="Warning" link type="warning" :loading="actionLoading === `conflict-${row.id}`" :disabled="Boolean(actionLoading)" @click="checkConflicts(row)">冲突检查</el-button>
            <el-button :icon="Check" link type="success" :loading="actionLoading === `apply-${row.id}`" :disabled="Boolean(actionLoading) || row.status === 'APPLIED'" @click="applyDraft(row)">应用</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-alert v-if="conflictResult" class="mt-12" :title="`冲突 ${conflictResult.conflictCount || 0} 项，可应用 ${conflictResult.applicableItemCount || 0} 项`" type="warning" show-icon />
      <el-table v-if="selectedDraft" class="mt-12" :data="selectedDraft.items || []" empty-text="草案无明细">
        <el-table-column prop="doctorName" label="医生" />
        <el-table-column prop="scheduleDate" label="日期" width="120" />
        <el-table-column prop="timeSlot" label="时段" width="120" />
        <el-table-column prop="totalQuota" label="号源" width="90" />
        <el-table-column prop="itemStatus" label="状态" width="120">
          <template #default="{ row }"><el-tag :type="statusTag(row.itemStatus)">{{ displayStatus(row.itemStatus) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="conflictReason" label="冲突/说明" />
      </el-table>
    </section>

    <el-dialog v-model="dialogVisible" class="admin-form-dialog admin-resource-dialog" width="min(780px, 94vw)" align-center>
      <template #header>
        <div class="admin-dialog-head">
          <span>{{ pageMeta.kicker }}</span>
          <h3>{{ editingId ? "编辑" : "新增" }}{{ dialogKindLabel() }}</h3>
          <p>{{ dialogDescription() }}</p>
        </div>
      </template>
      <el-form class="admin-dialog-form" label-width="120px" :model="form">
        <template v-if="dialogKind === 'department'">
          <el-form-item label="编码"><el-input v-model="form.code" /></el-form-item>
          <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="类型"><el-select v-model="form.departmentType"><el-option label="临床" value="CLINICAL" /><el-option label="医技" value="MEDICAL_TECH" /><el-option label="药房" value="PHARMACY" /><el-option label="处置" value="TREATMENT" /><el-option label="管理" value="ADMIN" /></el-select></el-form-item>
          <el-form-item label="位置"><el-input v-model="form.location" /></el-form-item>
          <el-form-item label="状态"><el-select v-model="form.status"><el-option label="启用" value="ENABLED" /><el-option label="停用" value="DISABLED" /></el-select></el-form-item>
        </template>
        <template v-else-if="dialogKind === 'medicine'">
          <el-form-item label="编码"><el-input v-model="form.medicineCode" /></el-form-item>
          <el-form-item label="通用名"><el-input v-model="form.genericName" /></el-form-item>
          <el-form-item label="商品名"><el-input v-model="form.tradeName" /></el-form-item>
          <el-form-item label="规格"><el-input v-model="form.specification" /></el-form-item>
          <el-form-item label="价格"><el-input-number v-model="form.price" :min="0" /></el-form-item>
          <el-form-item label="状态"><el-select v-model="form.status"><el-option label="启用" value="ENABLED" /><el-option label="停用" value="DISABLED" /></el-select></el-form-item>
        </template>
        <template v-else-if="dialogKind === 'medicalItem'">
          <el-form-item label="编码"><el-input v-model="form.itemCode" /></el-form-item>
          <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="类型"><el-select v-model="form.itemType"><el-option label="检查" value="EXAMINATION" /><el-option label="检验" value="LAB_TEST" /><el-option label="处置" value="TREATMENT" /></el-select></el-form-item>
          <el-form-item label="执行科室"><el-select v-model="form.executionDepartmentId" clearable><el-option v-for="item in departmentOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
          <el-form-item label="价格"><el-input-number v-model="form.price" :min="0" /></el-form-item>
          <el-form-item label="状态"><el-select v-model="form.status"><el-option label="启用" value="ENABLED" /><el-option label="停用" value="DISABLED" /></el-select></el-form-item>
        </template>
        <template v-else-if="dialogKind === 'staff'">
          <el-form-item label="工号"><el-input v-model="form.staffNo" /></el-form-item>
          <el-form-item label="姓名"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="岗位"><el-select v-model="form.staffRole" @change="applyStaffRoleDefaults"><el-option v-for="item in roleOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
          <el-form-item label="科室"><el-select v-model="form.departmentId"><el-option v-for="item in departmentOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
          <el-form-item label="账号ID"><el-input-number v-model="form.authAccountId" :min="1" controls-position="right" /></el-form-item>
          <el-form-item label="新账号用户名"><el-input v-model="form.accountUsername" placeholder="后端支持时创建账号；留空则不创建" /></el-form-item>
          <el-form-item label="新账号密码"><el-input v-model="form.accountPassword" type="password" show-password /></el-form-item>
          <el-form-item label="角色"><el-select v-model="form.roles" multiple><el-option v-for="item in authRoleOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
          <el-form-item label="默认角色"><el-select v-model="form.defaultRole"><el-option v-for="item in authRoleOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
        </template>
        <template v-else-if="dialogKind === 'template'">
          <el-form-item label="编码"><el-input v-model="form.templateCode" /></el-form-item>
          <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="范围"><el-select v-model="form.scope"><el-option label="公共" value="PUBLIC" /><el-option label="科室" value="DEPARTMENT" /><el-option label="医生" value="DOCTOR" /></el-select></el-form-item>
          <el-form-item label="科室"><el-select v-model="form.departmentId" clearable><el-option v-for="item in departmentOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
          <el-form-item label="说明"><el-input v-model="form.description" type="textarea" /></el-form-item>
          <el-form-item label="药品明细" class="admin-form-wide">
            <div class="admin-inline-table">
              <div class="inline-table-head">
                <div>
                  <strong>药品明细</strong>
                  <span>维护医生端可复用的模板药品、剂量和疗程</span>
                </div>
                <el-button class="compact-add" :icon="Plus" @click="form.items.push({ medicineId: undefined, medicineName: '', quantity: 1, unit: '盒', days: 3 })">添加药品</el-button>
              </div>
              <el-table :data="form.items" size="small">
              <el-table-column label="药品" min-width="180">
                <template #default="{ row }">
                  <el-select
                    v-model="row.medicineId"
                    filterable
                    placeholder="选择药品"
                    @change="templateItemMedicineChanged(row)"
                  >
                    <el-option
                      v-for="item in enabledMedicines()"
                      :key="item.id"
                      :label="`${item.genericName} · ${item.medicineCode}`"
                      :value="item.id"
                    />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="剂量"><template #default="{ row }"><el-input v-model="row.dosage" /></template></el-table-column>
              <el-table-column label="频次"><template #default="{ row }"><el-input v-model="row.frequency" /></template></el-table-column>
              <el-table-column label="天数" width="120"><template #default="{ row }"><el-input-number v-model="row.days" :min="1" /></template></el-table-column>
              </el-table>
            </div>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <div class="admin-dialog-footer">
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button v-if="dialogKind === 'staff' && editingId && form.authAccountId" :loading="actionLoading.startsWith('bind-')" @click="bindRoles(form as StaffCatalogItem)">仅更新账号角色</el-button>
        <el-button type="primary" :loading="actionLoading === 'submit'" @click="submitForm">提交</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="scheduleDialogVisible" class="admin-form-dialog admin-resource-dialog" width="min(700px, 94vw)" align-center>
      <template #header>
        <div class="admin-dialog-head">
          <span>正式排班</span>
          <h3>{{ editingScheduleId ? "编辑正式排班" : "新增正式排班" }}</h3>
          <p>维护医生、科室、时段、号源和挂号费，患者端挂号列表会按开放排班展示。</p>
        </div>
      </template>
      <el-form class="admin-dialog-form" label-width="110px" :model="scheduleForm">
        <el-form-item label="医生">
          <el-select v-model="scheduleForm.doctorProfileId" filterable placeholder="请选择可挂号医生" @change="scheduleDoctorChanged">
            <el-option v-for="item in doctorOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="科室">
          <el-select v-model="scheduleForm.departmentId" disabled>
            <el-option v-for="item in departmentOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期">
          <el-date-picker v-model="scheduleForm.scheduleDate" value-format="YYYY-MM-DD" type="date" placeholder="请选择排班日期" />
        </el-form-item>
        <el-form-item label="时段">
          <el-segmented v-model="scheduleForm.timeSlot" :options="[
            { label: '上午', value: 'MORNING' },
            { label: '下午', value: 'AFTERNOON' },
            { label: '晚间', value: 'EVENING' }
          ]" />
        </el-form-item>
        <el-form-item label="总号源">
          <el-input-number v-model="scheduleForm.totalQuota" :min="1" :max="200" controls-position="right" />
        </el-form-item>
        <el-form-item label="剩余号源">
          <el-input-number v-model="scheduleForm.remainingQuota" :min="0" :max="scheduleForm.totalQuota || 200" controls-position="right" />
        </el-form-item>
        <el-form-item label="挂号费">
          <el-input-number v-model="scheduleForm.registrationFee" :min="0" :precision="2" controls-position="right" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="scheduleForm.status">
            <el-option label="开放" value="OPEN" />
            <el-option label="暂停" value="SUSPENDED" />
            <el-option label="满号" value="FULL" />
            <el-option label="取消" value="CANCELLED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="admin-dialog-footer">
        <el-button @click="scheduleDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionLoading === 'submit-schedule'" @click="submitSchedule">提交</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="rolePermissionDialogVisible" class="admin-form-dialog admin-permission-dialog" width="min(820px, 94vw)" align-center>
      <template #header>
        <div class="admin-dialog-head">
          <span>权限治理</span>
          <h3>配置权限 · {{ rolePermissionForm.roleName }}</h3>
          <p>调整菜单和动作权限后会写入 auth-service，并影响已绑定该角色的工作人员账号。</p>
        </div>
      </template>
      <el-alert title="权限变更会写入 auth-service，并在刷新角色字典后才提示成功。" type="warning" show-icon class="mb-12" />
      <el-checkbox-group v-model="rolePermissionForm.permissionCodes" class="permission-grid">
        <el-checkbox v-for="item in permissions" :key="item.permissionCode" :label="item.permissionName || item.permissionCode" :value="item.permissionCode">
          <span>{{ item.permissionName || item.permissionCode }}</span>
          <span class="muted">{{ item.permissionCode }}</span>
        </el-checkbox>
      </el-checkbox-group>
      <template #footer>
        <div class="admin-dialog-footer">
        <el-button @click="rolePermissionDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionLoading.startsWith('permissions-')" @click="saveRolePermissions">保存权限</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-catalog-page {
  gap: 16px;
  color: #203243;
}

.admin-command {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(520px, 0.95fr);
  gap: 18px;
  align-items: center;
  padding: 22px;
  border-radius: 8px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.98), rgba(244, 249, 252, 0.98) 55%, rgba(252, 249, 243, 0.96));
  box-shadow: 0 18px 40px rgba(22, 45, 68, 0.07);
}

.admin-kicker {
  color: #27756e;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0;
}

.admin-command h2 {
  margin: 8px 0 10px;
  color: #1f2d3d;
  font-size: 24px;
  line-height: 1.2;
}

.admin-command p {
  max-width: 760px;
  margin: 0;
  color: #667587;
  line-height: 1.7;
}

.admin-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.admin-metric {
  min-width: 0;
  padding: 14px;
  border: 1px solid rgba(214, 228, 238, 0.9);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.8);
}

.admin-metric span,
.admin-metric small {
  display: block;
  color: #6e7b8d;
}

.admin-metric strong {
  display: block;
  overflow: hidden;
  margin: 7px 0 4px;
  color: #1f2d3d;
  font-size: 22px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.admin-panel {
  overflow: hidden;
}

.admin-section-head {
  display: flex;
  justify-content: space-between;
  gap: 14px;
  align-items: center;
  margin-bottom: 16px;
}

.admin-section-head .section-title {
  margin: 4px 0 0;
}

.toolbar.admin-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 0;
}

.admin-catalog-page :deep(.el-tabs__nav-wrap::after) {
  height: 1px;
  background: rgba(217, 229, 238, 0.8);
}

.admin-catalog-page :deep(.el-table) {
  overflow: hidden;
  border: 1px solid rgba(207, 224, 236, 0.86);
  border-radius: 8px;
  --el-table-header-bg-color: #f3f8fb;
  --el-table-row-hover-bg-color: #f5fafc;
  --el-table-border-color: rgba(217, 229, 238, 0.74);
  color: #263646;
}

.admin-catalog-page :deep(.el-table__inner-wrapper::before) {
  display: none;
}

.admin-catalog-page :deep(th.el-table__cell) {
  height: 46px;
  color: #667788;
  font-size: 13px;
  font-weight: 800;
}

.admin-catalog-page :deep(td.el-table__cell) {
  height: 54px;
}

.admin-catalog-page :deep(.el-button) {
  border-radius: 999px;
  font-weight: 700;
}

.admin-catalog-page :deep(.el-input__wrapper),
.admin-catalog-page :deep(.el-textarea__inner) {
  border-radius: 8px;
  box-shadow: 0 0 0 1px rgba(217, 229, 238, 0.95) inset;
}

:global(.admin-form-dialog) {
  --dialog-line: rgba(212, 225, 236, 0.86);
  --dialog-soft: #f6f9fb;
  overflow: hidden;
  border: 1px solid var(--dialog-line);
  border-radius: 14px;
  background: #ffffff;
  box-shadow: 0 26px 80px rgba(22, 45, 68, 0.18);
}

:global(.admin-form-dialog .el-dialog__header) {
  margin: 0;
  padding: 0;
}

:global(.admin-form-dialog .el-dialog__headerbtn) {
  top: 18px;
  right: 18px;
  width: 34px;
  height: 34px;
  border-radius: 999px;
}

:global(.admin-form-dialog .el-dialog__headerbtn:hover) {
  background: rgba(15, 46, 71, 0.06);
}

:global(.admin-dialog-head) {
  padding: 22px 28px 18px;
  border-bottom: 1px solid var(--dialog-line);
  background:
    linear-gradient(180deg, rgba(247, 250, 252, 0.98), rgba(255, 255, 255, 0.98));
}

:global(.admin-dialog-head span) {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 10px;
  border: 1px solid rgba(29, 115, 109, 0.16);
  border-radius: 999px;
  background: rgba(238, 248, 246, 0.9);
  color: #22756e;
  font-size: 12px;
  font-weight: 800;
}

:global(.admin-dialog-head h3) {
  margin: 12px 0 6px;
  color: #1e2d3d;
  font-size: 22px;
  font-weight: 850;
  line-height: 1.25;
}

:global(.admin-dialog-head p) {
  max-width: 640px;
  margin: 0;
  color: #6a7888;
  font-size: 13px;
  line-height: 1.65;
}

:global(.admin-form-dialog .el-dialog__body) {
  max-height: min(68vh, 720px);
  overflow: auto;
  padding: 22px 28px 8px;
  background: #ffffff;
}

:global(.admin-form-dialog .el-dialog__footer) {
  padding: 16px 28px 20px;
  border-top: 1px solid var(--dialog-line);
  background: linear-gradient(180deg, #ffffff, #f8fbfd);
}

:global(.admin-dialog-footer) {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

:global(.admin-form-dialog .el-form-item) {
  margin-bottom: 16px;
}

:global(.admin-form-dialog .el-form-item__label) {
  color: #526273;
  font-weight: 750;
}

:global(.admin-form-dialog .el-input__wrapper),
:global(.admin-form-dialog .el-select__wrapper),
:global(.admin-form-dialog .el-textarea__inner),
:global(.admin-form-dialog .el-input-number .el-input__wrapper) {
  min-height: 42px;
  border-radius: 9px;
  background: #fbfdfe;
  box-shadow: 0 0 0 1px rgba(205, 220, 232, 0.9) inset;
}

:global(.admin-form-dialog .el-input__wrapper:hover),
:global(.admin-form-dialog .el-select__wrapper:hover),
:global(.admin-form-dialog .el-textarea__inner:hover) {
  box-shadow: 0 0 0 1px rgba(121, 154, 180, 0.8) inset;
}

:global(.admin-form-dialog .el-input__wrapper.is-focus),
:global(.admin-form-dialog .el-select__wrapper.is-focused),
:global(.admin-form-dialog .el-textarea__inner:focus) {
  background: #ffffff;
  box-shadow:
    0 0 0 1px #2f8ab2 inset,
    0 0 0 3px rgba(47, 138, 178, 0.12);
}

:global(.admin-form-dialog .el-button) {
  min-height: 38px;
  border-radius: 999px;
  font-weight: 760;
}

:global(.admin-form-dialog .el-button--primary) {
  border-color: #1e7fa8;
  background: #1e7fa8;
}

:global(.admin-form-dialog .el-button--primary:hover) {
  border-color: #176a8e;
  background: #176a8e;
}

:global(.admin-inline-table) {
  overflow: hidden;
  width: 100%;
  border: 1px solid rgba(205, 220, 232, 0.9);
  border-radius: 12px;
  background: #fbfdfe;
}

:global(.inline-table-head) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 13px 14px;
  border-bottom: 1px solid rgba(214, 226, 236, 0.9);
  background: #f5f9fb;
}

:global(.inline-table-head strong),
:global(.inline-table-head span) {
  display: block;
}

:global(.inline-table-head strong) {
  color: #24384a;
  font-size: 14px;
}

:global(.inline-table-head span) {
  margin-top: 2px;
  color: #718092;
  font-size: 12px;
}

:global(.admin-inline-table .el-table) {
  border: 0;
  border-radius: 0;
}

:global(.admin-inline-table .el-table__inner-wrapper::before) {
  display: none;
}

:global(.admin-inline-table .el-table th.el-table__cell) {
  background: #fbfdfe;
}

:global(.admin-inline-table .compact-add) {
  flex-shrink: 0;
  background: #ffffff;
}

:global(.admin-permission-dialog .el-alert) {
  border-radius: 10px;
}

.mb-12 { margin-bottom: 12px; }
.mt-12 { margin-top: 12px; }
.permission-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 8px 16px;
  max-height: 420px;
  overflow: auto;
}

:global(.admin-permission-dialog .permission-grid) {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(230px, 1fr));
  gap: 10px;
  max-height: 440px;
  overflow: auto;
  padding: 4px;
}

:global(.admin-permission-dialog .permission-grid .el-checkbox) {
  align-items: flex-start;
  height: auto;
  margin: 0;
  padding: 11px 12px;
  border: 1px solid rgba(211, 224, 235, 0.92);
  border-radius: 10px;
  background: #fbfdfe;
  white-space: normal;
}

:global(.admin-permission-dialog .permission-grid .el-checkbox.is-checked) {
  border-color: rgba(30, 127, 168, 0.45);
  background: rgba(235, 247, 252, 0.96);
}

:global(.admin-permission-dialog .permission-grid .el-checkbox__label) {
  display: grid;
  gap: 2px;
  color: #25384a;
  line-height: 1.35;
}

:global(.admin-permission-dialog .permission-grid .muted) {
  color: #718092;
  font-size: 12px;
}
.permission-grid :deep(.el-checkbox) {
  align-items: flex-start;
  height: auto;
  margin-right: 0;
  white-space: normal;
}
.permission-grid :deep(.el-checkbox__label) {
  display: grid;
  gap: 2px;
  line-height: 1.35;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

@media (max-width: 1180px) {
  .admin-command {
    grid-template-columns: 1fr;
  }

  .admin-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .admin-metrics {
    grid-template-columns: 1fr;
  }

  .admin-section-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
