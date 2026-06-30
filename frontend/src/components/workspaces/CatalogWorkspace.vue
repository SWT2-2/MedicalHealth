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
  MedicalCatalogItem,
  MedicineCatalogItem,
  PrescriptionTemplateCatalogItem,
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
const roles = ref<AuthRoleDefinition[]>([]);
const permissions = ref<AuthPermissionDefinition[]>([]);
const drafts = ref<ScheduleSuggestionDraft[]>([]);
const selectedDraft = ref<ScheduleSuggestionDraft | null>(null);
const conflictResult = ref<any>(null);
const conflictDraftId = ref<number | null>(null);

const catalogTab = ref<"departments" | "medicines" | "medicalItems">("departments");
const dialogVisible = ref(false);
const dialogKind = ref<"department" | "medicine" | "medicalItem" | "staff" | "template">("department");
const editingId = ref<number | null>(null);
const form = reactive<Record<string, any>>({});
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
const authRoleOptions = computed(() => roles.value.filter((item) => item.enabled).map((item) => ({ label: item.roleName || item.roleCode, value: item.roleCode })));

function resetForm(data: Record<string, any>) {
  Object.keys(form).forEach((key) => delete form[key]);
  Object.assign(form, data);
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
  resetForm(row ? {
    ...row,
    roles: row.staffRole === "ADMIN" ? ["ADMIN"] : [],
    defaultRole: row.staffRole === "ADMIN" ? "ADMIN" : undefined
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
  const roleValues = form.roles?.length ? form.roles : [row.staffRole === "ADMIN" ? "ADMIN" : "DOCTOR"];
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
    const result = await authStore.bindAccountRoles(row.authAccountId!, {
      roles: roleValues,
      defaultRole: form.defaultRole || roleValues[0],
      staffId: row.id,
      departmentId: row.departmentId,
      profileId: row.id,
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
  const doctorIds = staff.value.filter((item) => item.status === "ACTIVE").slice(0, 3).map((item) => item.id);
  if (!departments.value[0]?.id || doctorIds.length === 0) {
    ElMessage.error("缺少可用科室或医生，无法生成真实草案。");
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
      `确认调用 catalog-service 创建 AI 排班草案？\n科室：${departments.value[0].name}\n周期：${startDate} 至 ${endDate}\n医生数：${doctorIds.length}\n原因：${reason.trim()}`,
      "排班草案生成终态确认",
      { type: "warning", confirmButtonText: "确认生成", cancelButtonText: "取消" }
    );
    selectedDraft.value = await catalogApi.createScheduleSuggestion({
      departmentId: departments.value[0].id,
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
  if (["ENABLED", "ACTIVE", "READY", "APPLIED", "PUBLISHED"].includes(status || "")) return "success";
  if (["DISABLED", "FAILED", "CONFLICT"].includes(status || "")) return "danger";
  if (["DRAFT", "CREATED", "RUNNING", "CHECKED"].includes(status || "")) return "warning";
  return "info";
}

watch(activeMode, load);
onMounted(load);
</script>

<template>
  <div class="page" v-loading="loading">
    <el-alert v-if="error" :title="error" type="error" show-icon class="mb-12" />

    <section v-if="activeMode === 'CATALOG_MASTER'" class="surface section">
      <div class="toolbar">
        <h2 class="section-title">基础资料</h2>
        <div class="toolbar">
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
            <el-table-column prop="departmentType" label="类型" width="130" />
            <el-table-column prop="location" label="位置" />
            <el-table-column prop="status" label="状态" width="110">
              <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag></template>
            </el-table-column>
            <el-table-column label="操作" width="120">
              <template #default="{ row }"><el-button :icon="Edit" link type="primary" @click="openDepartment(row)">编辑</el-button></template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="药品" name="medicines">
          <el-table :data="medicines" empty-text="暂无药品">
            <el-table-column prop="medicineCode" label="编码" width="130" />
            <el-table-column prop="genericName" label="通用名" />
            <el-table-column prop="specification" label="规格" />
            <el-table-column prop="price" label="价格" width="100" />
            <el-table-column prop="status" label="状态" width="110">
              <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag></template>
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
            <el-table-column prop="itemType" label="类型" width="130" />
            <el-table-column prop="executionDepartmentName" label="执行科室" />
            <el-table-column prop="price" label="价格" width="100" />
            <el-table-column prop="status" label="状态" width="110">
              <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag></template>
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

    <section v-else-if="activeMode === 'CATALOG_DOCTORS'" class="surface section">
      <div class="toolbar">
        <h2 class="section-title">医生/排班</h2>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </div>
      <el-table :data="staff" empty-text="暂无医生员工">
        <el-table-column prop="staffNo" label="工号" width="130" />
        <el-table-column prop="name" label="姓名" />
        <el-table-column prop="departmentName" label="科室" />
        <el-table-column prop="title" label="职称" />
        <el-table-column prop="accountBindingStatus" label="账号绑定" width="130">
          <template #default="{ row }"><el-tag :type="row.authAccountId ? 'success' : 'warning'">{{ row.accountBindingStatus || '未绑定' }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag></template>
        </el-table-column>
      </el-table>
      <el-alert title="正式排班维护使用 catalog-service 的 /api/catalog/schedules 接口；本页显示医生事实资料，AI 排班入口在单独导航中应用正式排班。" type="info" show-icon class="mt-12" />
    </section>

    <section v-else-if="activeMode === 'CATALOG_ACCESS'" class="surface section">
      <div class="toolbar">
        <h2 class="section-title">权限账号/岗位管理</h2>
        <div class="toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Plus" type="primary" @click="openStaff()">新增员工/账号</el-button>
        </div>
      </div>
      <el-table :data="staff" empty-text="暂无员工">
        <el-table-column prop="staffNo" label="工号" width="120" />
        <el-table-column prop="name" label="姓名" />
        <el-table-column prop="staffRole" label="岗位" width="150" />
        <el-table-column prop="departmentName" label="科室" />
        <el-table-column prop="authAccountId" label="账号ID" width="110" />
        <el-table-column prop="accountBindingStatus" label="绑定状态" width="150">
          <template #default="{ row }">
            <el-tag :type="row.authAccountId ? 'success' : 'warning'">{{ row.accountBindingStatus || '未绑定' }}</el-tag>
            <div v-if="row.bindingFailureReason" class="muted">{{ row.bindingFailureReason }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="员工状态" width="110">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button :icon="Edit" link type="primary" @click="openStaff(row)">编辑</el-button>
            <el-button :icon="Switch" link type="primary" :disabled="!row.authAccountId" @click="openStaff(row)">配置角色</el-button>
            <el-button :icon="Remove" link type="danger" :disabled="row.status === 'DISABLED'" @click="disableResource('staff', row)">停用</el-button>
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

    <section v-else-if="activeMode === 'CATALOG_TEMPLATES'" class="surface section">
      <div class="toolbar">
        <h2 class="section-title">处方模板</h2>
        <div class="toolbar">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button :icon="Plus" type="primary" @click="openTemplate()">新增模板</el-button>
        </div>
      </div>
      <el-table :data="templates" empty-text="暂无处方模板">
        <el-table-column prop="templateCode" label="编码" width="140" />
        <el-table-column prop="name" label="模板名称" />
        <el-table-column prop="scope" label="范围" width="120" />
        <el-table-column prop="departmentId" label="科室ID" width="100" />
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="260">
          <template #default="{ row }">
            <el-button :icon="Edit" link type="primary" @click="openTemplate(row)">编辑</el-button>
            <el-tooltip content="catalog-service 当前只有启停状态，没有发布语义">
              <el-button :icon="Check" link disabled>发布未就绪</el-button>
            </el-tooltip>
            <el-button :icon="Remove" link type="danger" :disabled="row.status === 'DISABLED'" @click="disableResource('template', row)">停用</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-else-if="activeMode === 'AI_SCHEDULING'" class="surface section">
      <div class="toolbar">
        <h2 class="section-title">AI 排班</h2>
        <div class="toolbar">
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
          <template #default="{ row }"><el-tag :type="statusTag(row.status)">{{ row.status }}</el-tag></template>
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
          <template #default="{ row }"><el-tag :type="statusTag(row.itemStatus)">{{ row.itemStatus }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="conflictReason" label="冲突/说明" />
      </el-table>
    </section>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑' : '新增'" width="720px">
      <el-form label-width="120px" :model="form">
        <template v-if="dialogKind === 'department'">
          <el-form-item label="编码"><el-input v-model="form.code" /></el-form-item>
          <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="类型"><el-select v-model="form.departmentType"><el-option label="临床" value="CLINICAL" /><el-option label="医技" value="MEDICAL_TECH" /><el-option label="管理" value="ADMINISTRATION" /></el-select></el-form-item>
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
          <el-form-item label="岗位"><el-select v-model="form.staffRole"><el-option v-for="item in roleOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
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
          <el-form-item label="药品明细">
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
            <el-button class="mt-12" :icon="Plus" @click="form.items.push({ medicineId: undefined, medicineName: '', quantity: 1, unit: '盒', days: 3 })">添加药品</el-button>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button v-if="dialogKind === 'staff' && editingId && form.authAccountId" :loading="actionLoading.startsWith('bind-')" @click="bindRoles(form as StaffCatalogItem)">仅更新账号角色</el-button>
        <el-button type="primary" :loading="actionLoading === 'submit'" @click="submitForm">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rolePermissionDialogVisible" :title="`配置权限 - ${rolePermissionForm.roleName}`" width="760px">
      <el-alert title="权限变更会写入 auth-service，并在刷新角色字典后才提示成功。" type="warning" show-icon class="mb-12" />
      <el-checkbox-group v-model="rolePermissionForm.permissionCodes" class="permission-grid">
        <el-checkbox v-for="item in permissions" :key="item.permissionCode" :label="item.permissionName || item.permissionCode" :value="item.permissionCode">
          <span>{{ item.permissionName || item.permissionCode }}</span>
          <span class="muted">{{ item.permissionCode }}</span>
        </el-checkbox>
      </el-checkbox-group>
      <template #footer>
        <el-button @click="rolePermissionDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionLoading.startsWith('permissions-')" @click="saveRolePermissions">保存权限</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mt-12 { margin-top: 12px; }
.permission-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 8px 16px;
  max-height: 420px;
  overflow: auto;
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
</style>
