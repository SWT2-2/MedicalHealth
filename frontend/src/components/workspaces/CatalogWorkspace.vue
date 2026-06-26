<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import dayjs from "dayjs";
import { Calendar, Check, Edit, Plus, Refresh, Remove, Search, Switch, Warning } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { authApi, catalogApi } from "../../api/services";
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

const catalogTab = ref<"departments" | "medicines" | "medicalItems">("departments");
const dialogVisible = ref(false);
const dialogKind = ref<"department" | "medicine" | "medicalItem" | "staff" | "template">("department");
const editingId = ref<number | null>(null);
const form = reactive<Record<string, any>>({});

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

async function runAction(key: string, fn: () => Promise<void>, success?: string) {
  actionLoading.value = key;
  try {
    await fn();
    if (success) ElMessage.success(success);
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
      [roles.value, permissions.value] = await Promise.all([authApi.adminRoles(), authApi.adminPermissions()]);
    }
    if (activeMode.value === "CATALOG_TEMPLATES") {
      const templatePage = await catalogApi.prescriptionTemplates({ size: 100 });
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
    if (dialogKind.value === "department") {
      editingId.value ? await catalogApi.updateDepartment(editingId.value, form) : await catalogApi.createDepartment(form);
    } else if (dialogKind.value === "medicine") {
      editingId.value ? await catalogApi.updateMedicine(editingId.value, form) : await catalogApi.createMedicine(form);
    } else if (dialogKind.value === "medicalItem") {
      editingId.value ? await catalogApi.updateMedicalItem(editingId.value, form) : await catalogApi.createMedicalItem(form);
    } else if (dialogKind.value === "staff") {
      editingId.value ? await catalogApi.updateStaff(editingId.value, form) : await catalogApi.createStaff(form);
    } else if (dialogKind.value === "template") {
      editingId.value ? await catalogApi.updatePrescriptionTemplate(editingId.value, form) : await catalogApi.createPrescriptionTemplate(form);
    }
    dialogVisible.value = false;
    await load();
  }, editingId.value ? "已保存" : "已新增");
}

async function disableResource(kind: string, row: any) {
  const reason = kind === "staff"
    ? await ElMessageBox.prompt("请输入停用原因", "停用员工", { inputValue: "管理员停用", inputPattern: /.+/, inputErrorMessage: "原因必填" }).then((res) => res.value)
    : "";
  await ElMessageBox.confirm("该操作会写入后端状态，确认继续？", "确认操作", { type: "warning" });
  await runAction(`disable-${kind}-${row.id}`, async () => {
    if (kind === "medicine") await catalogApi.disableMedicine(row.id);
    if (kind === "medicalItem") await catalogApi.disableMedicalItem(row.id);
    if (kind === "template") await catalogApi.disablePrescriptionTemplate(row.id);
    if (kind === "staff") await catalogApi.disableStaff(row.id, reason);
    await load();
  }, "已提交后端停用");
}

async function bindRoles(row: StaffCatalogItem) {
  if (!row.authAccountId) {
    ElMessage.warning("该员工尚未绑定账号，请先在员工编辑中创建或绑定账号。");
    return;
  }
  const roleValues = form.roles?.length ? form.roles : [row.staffRole === "ADMIN" ? "ADMIN" : "DOCTOR"];
  await runAction(`bind-${row.id}`, async () => {
    await authApi.bindAccountRoles(row.authAccountId!, {
      roles: roleValues,
      defaultRole: form.defaultRole || roleValues[0],
      staffId: row.id,
      departmentId: row.departmentId,
      profileId: row.id,
      tenant: row.tenant || "default"
    });
    await load();
  }, "账号角色已更新");
}

async function generateDraft() {
  const doctorIds = staff.value.filter((item) => item.status === "ACTIVE").slice(0, 3).map((item) => item.id);
  if (!departments.value[0]?.id || doctorIds.length === 0) {
    ElMessage.error("缺少可用科室或医生，无法生成真实草案。");
    return;
  }
  await runAction("generate-draft", async () => {
    selectedDraft.value = await catalogApi.createScheduleSuggestion({
      departmentId: departments.value[0].id,
      startDate: dayjs().add(1, "day").format("YYYY-MM-DD"),
      endDate: dayjs().add(7, "day").format("YYYY-MM-DD"),
      doctorProfileIds: doctorIds,
      constraints: { targetDailyQuota: 30, source: "admin-workspace" },
      stream: false
    });
    drafts.value = await catalogApi.scheduleSuggestions();
  }, "AI 排班草案已由 catalog-service 创建");
}

async function checkConflicts(draft: ScheduleSuggestionDraft) {
  await runAction(`conflict-${draft.id}`, async () => {
    conflictResult.value = await catalogApi.checkScheduleConflicts(draft.id);
    selectedDraft.value = await catalogApi.scheduleSuggestion(draft.id);
  }, "冲突检查完成");
}

async function applyDraft(draft: ScheduleSuggestionDraft) {
  const { value } = await ElMessageBox.prompt("请输入应用原因", "应用正式排班", {
    inputValue: "管理员确认 AI 排班草案",
    inputPattern: /.+/,
    inputErrorMessage: "原因必填"
  });
  await runAction(`apply-${draft.id}`, async () => {
    selectedDraft.value = await catalogApi.applyScheduleSuggestion(draft.id, { applyReason: value, applyAll: true });
    drafts.value = await catalogApi.scheduleSuggestions();
  }, "正式排班已由 catalog-service 应用");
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
            <el-button :icon="Warning" link type="warning" @click="checkConflicts(row)">冲突检查</el-button>
            <el-button :icon="Check" link type="success" :disabled="row.status === 'APPLIED'" @click="applyDraft(row)">应用</el-button>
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
              <el-table-column label="药品"><template #default="{ row }"><el-input v-model="row.medicineName" /></template></el-table-column>
              <el-table-column label="剂量"><template #default="{ row }"><el-input v-model="row.dosage" /></template></el-table-column>
              <el-table-column label="频次"><template #default="{ row }"><el-input v-model="row.frequency" /></template></el-table-column>
              <el-table-column label="天数" width="120"><template #default="{ row }"><el-input-number v-model="row.days" :min="1" /></template></el-table-column>
            </el-table>
            <el-button class="mt-12" :icon="Plus" @click="form.items.push({ medicineName: '', quantity: 1, unit: '盒', days: 3 })">添加药品</el-button>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button v-if="dialogKind === 'staff' && editingId && form.authAccountId" :loading="actionLoading.startsWith('bind-')" @click="bindRoles(form as StaffCatalogItem)">仅更新账号角色</el-button>
        <el-button type="primary" :loading="actionLoading === 'submit'" @click="submitForm">提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mt-12 { margin-top: 12px; }
</style>
