<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { useRoute } from "vue-router";
import { CirclePlus, Delete, DocumentChecked, MagicStick, Money, Refresh, Remove } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { useAuthStore } from "../../stores/auth";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";
import type { MedicineItem, PrescriptionItemDraft } from "../../types";

const auth = useAuthStore();
const workflow = useWorkflowStore();
const route = useRoute();
const billsVisible = ref(false);
const selectedMedicineId = ref<number>();
const prescriptionAction = ref("");
const prescriptionItems = reactive<PrescriptionItemDraft[]>([]);
const draftTotal = computed(() => prescriptionItems.reduce((sum, item) => {
  return sum + Number(item.quantity || 0) * Number(item.unitPrice || 0);
}, 0));
const total = computed(() => workflow.prescription?.totalAmount || draftTotal.value);
const prescriptionEvidence = ref<string[]>([]);
const review = computed(() => workflow.prescriptionAiReview || workflow.prescription?.aiReview);
const canManagePrescription = computed(() => ["DOCTOR", "ADMIN", "ROOT"].includes(auth.role));
const canQueryBills = computed(() => Boolean(workflow.patientToken) || ["CASHIER", "ADMIN", "ROOT"].includes(auth.role));
const prescriptionBills = computed(() => workflow.bills.filter((bill) => {
  const sameBusinessType = bill.businessType === "PRESCRIPTION";
  const samePatient = !workflow.patient.patientId || bill.patientId === workflow.patient.patientId;
  const samePrescription = !workflow.prescription?.id
    || bill.businessId === workflow.prescription.id
    || bill.id === workflow.prescription.chargeBillId;
  return sameBusinessType && samePatient && samePrescription;
}));
const unpaidPrescriptionBills = computed(() => prescriptionBills.value.filter((bill) => bill.status === "UNPAID"));
const canWithdrawPrescription = computed(() => {
  const prescription = workflow.prescription;
  if (!prescription) return false;
  const paymentStatus = prescription.payment?.paymentStatus;
  return prescription.status === "CONFIRMED"
    && paymentStatus !== "PAID";
});

async function restoreRouteVisitContext() {
  const visitCaseId = Number(route.query.visitCaseId || 0);
  if (visitCaseId && workflow.visitCase?.id !== visitCaseId) {
    await workflow.loadVisitCaseById(visitCaseId);
  }
}

onMounted(async () => {
  await restoreRouteVisitContext().catch((error) => {
    const message = error instanceof Error && error.message ? error.message : "就诊上下文加载失败";
    ElMessage.warning(message);
  });
  if (!workflow.medicines.length) workflow.loadCatalogItems();
});

function ensureDoctorContext() {
  if (!canManagePrescription.value) {
    ElMessage.warning("当前账号没有门诊处方操作权限，请使用门诊医生或管理员身份");
    return false;
  }
  if (!workflow.visitCase?.id || !workflow.patient.patientId) {
    ElMessage.warning("请先在门诊队列中接诊或选择患者");
    return false;
  }
  return true;
}

function addMedicine() {
  const medicine = workflow.medicines.find((item) => item.id === selectedMedicineId.value);
  if (!medicine) {
    ElMessage.warning("请先选择药品");
    return;
  }
  prescriptionItems.push(toPrescriptionItem(medicine));
  selectedMedicineId.value = undefined;
}

function toPrescriptionItem(medicine: MedicineItem): PrescriptionItemDraft {
  return {
    drugId: medicine.id,
    drugName: medicine.genericName,
    dosage: "",
    usageMethod: "",
    frequency: "",
    durationDays: 1,
    quantity: 1,
    unitPrice: Number(medicine.price || 0),
    remarks: ""
  };
}

function removePrescriptionItem(index: number) {
  prescriptionItems.splice(index, 1);
}

function draftSummary() {
  return prescriptionItems
    .slice(0, 5)
    .map((item) => `${item.drugName || "未命名药品"} x${item.quantity || 0}，${item.dosage || "未填剂量"}，${item.usageMethod || "未填用法"}，${item.frequency || "未填频次"}`)
    .join("；");
}

async function createPrescription() {
  if (prescriptionAction.value || workflow.busy) {
    ElMessage.warning("处方操作正在处理中，请勿重复点击");
    return;
  }
  if (!ensureDoctorContext()) return;
  if (!prescriptionItems.length) {
    ElMessage.warning("请先新增处方药品明细");
    return;
  }
  const incomplete = prescriptionItems.filter((item) => {
    return !item.drugName?.trim() || !item.dosage?.trim() || !item.usageMethod?.trim() || !item.frequency?.trim();
  });
  if (incomplete.length) {
    ElMessage.warning("请补全药品名称、剂量、用法和频次后再开立处方");
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确认开立处方草稿？\n患者：${workflow.patient.realName}\n药品：${draftSummary()}\n预计金额：￥${draftTotal.value.toFixed(2)}`,
      "确认开立处方",
      { type: "warning", confirmButtonText: "确认开立", cancelButtonText: "取消" }
    );
    prescriptionAction.value = "create";
    const prescription = await workflow.createPrescription(prescriptionItems);
    pushPrescriptionEvidence(`处方开立：prescriptionId=${prescription.id}，items=${prescription.items?.length || prescriptionItems.length}，amount=${prescription.totalAmount || draftTotal.value}`);
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "处方开立失败";
    ElMessage.error(message);
  } finally {
    prescriptionAction.value = "";
  }
}

async function generateReview() {
  if (prescriptionAction.value || workflow.busy) {
    ElMessage.warning("处方操作正在处理中，请勿重复点击");
    return;
  }
  if (!ensureDoctorContext()) return;
  if (!workflow.prescription) {
    ElMessage.warning("请先开立处方草稿");
    return;
  }
  try {
    await ElMessageBox.confirm(
      "确认生成 AI 处方审核意见？AI 结果仅作为辅助，医生必须阅读后再确认处方。",
      "生成 AI 审核",
      { type: "warning", confirmButtonText: "确认生成", cancelButtonText: "取消" }
    );
    prescriptionAction.value = "review";
    const result = await workflow.generatePrescriptionAiReview();
    pushPrescriptionEvidence(`AI 审核生成：reviewId=${result.id || "-"}，risk=${result.riskLevel || "-"}，status=${result.reviewStatus || "-"}`);
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "AI 审核生成失败";
    ElMessage.error(message);
  } finally {
    prescriptionAction.value = "";
  }
}

async function confirmPrescription() {
  if (prescriptionAction.value || workflow.busy) {
    ElMessage.warning("处方操作正在处理中，请勿重复点击");
    return;
  }
  if (!ensureDoctorContext()) return;
  const currentReview = review.value;
  if (!currentReview?.id) {
    ElMessage.warning("请先生成 AI 审核意见");
    return;
  }
  let manualOverrideReason = "";
  const riskLevel = String(currentReview.riskLevel || "").toUpperCase();
  try {
    if (["HIGH", "CRITICAL"].includes(riskLevel)) {
      const result = await ElMessageBox.prompt("该处方存在高风险提示，请填写医生人工覆盖原因", "高风险处方确认", {
        inputValue: "已人工核对诊断、过敏史和用药禁忌，确认继续用药。",
        inputPattern: /\S{6,}/,
        inputErrorMessage: "请填写至少 6 个字符的覆盖原因",
        confirmButtonText: "继续确认",
        cancelButtonText: "取消"
      });
      manualOverrideReason = result.value.trim();
    }
    await ElMessageBox.confirm(
      `确认提交处方并生成收费单？\n处方：${workflow.prescription?.prescriptionNo || workflow.prescription?.id}\nAI 风险：${currentReview.riskLevel || "-"}\n医生已阅读审核意见并确认负责。`,
      "医生确认处方",
      { type: "warning", confirmButtonText: "确认提交", cancelButtonText: "取消" }
    );
    prescriptionAction.value = "confirm";
    const prescription = await workflow.confirmReviewedPrescription(manualOverrideReason);
    if (prescription?.chargeBillId) {
      ElMessage.success(`已生成处方收费单 ${prescription.chargeBillId}`);
    }
    pushPrescriptionEvidence(`处方确认：prescriptionId=${prescription.id}，billId=${prescription.chargeBillId || "-"}，risk=${currentReview.riskLevel || "-"}`);
    billsVisible.value = true;
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "医生确认处方失败";
    ElMessage.error(message);
  } finally {
    prescriptionAction.value = "";
  }
}

function pushPrescriptionEvidence(message: string) {
  prescriptionEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...prescriptionEvidence.value].slice(0, 8);
}

async function withdrawPrescription() {
  if (!ensureDoctorContext()) return;
  if (!workflow.prescription?.id) {
    ElMessage.warning("暂无可撤回处方");
    return;
  }
  try {
    const result = await ElMessageBox.prompt("请输入撤回原因", "撤回未支付处方", {
      inputValue: "发现处方需纠错，撤回后重新开立。",
      inputPattern: /\S{2,}/,
      inputErrorMessage: "请填写至少 2 个字符的撤回原因",
      confirmButtonText: "确认撤回",
      cancelButtonText: "取消"
    });
    const prescription = await workflow.withdrawPrescription(result.value.trim());
    pushPrescriptionEvidence(`处方撤回：prescriptionId=${prescription.id}，status=${prescription.status}，compensation=${prescription.compensationStatus || "-"}`);
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "处方撤回失败";
    pushPrescriptionEvidence(`撤回失败：prescriptionId=${workflow.prescription?.id || "-"}，${message}`);
    ElMessage.error(message);
  }
}

async function viewPrescriptionBills() {
  if (!workflow.visitCase?.id || !workflow.patient.patientId) {
    ElMessage.warning("请先在门诊队列中接诊或选择患者");
    return;
  }
  const loaded = await workflow.refreshCurrentVisitBills({
    usePatientToken: Boolean(workflow.patientToken),
    allowStaffQuery: ["CASHIER", "ADMIN", "ROOT"].includes(auth.role),
    status: "UNPAID"
  });
  billsVisible.value = true;
  if (!loaded) {
    return;
  }
  if (unpaidPrescriptionBills.value.length) {
    ElMessage.success(`已找到 ${unpaidPrescriptionBills.value.length} 条处方待缴费记录`);
  } else {
    ElMessage.info("当前处方暂无待缴费记录");
  }
}
</script>

<template>
  <div class="page">
    <section class="surface section">
      <h2 class="section-title">患者信息</h2>
      <PatientSummary />
    </section>

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">开设处方</h2>
        <el-tag type="success">处方金额 {{ Number(total || 0).toFixed(2) }} 元</el-tag>
        <el-button :icon="Refresh" :loading="workflow.busy" @click="workflow.loadCatalogItems()">搜索药品</el-button>
        <el-button :icon="CirclePlus" type="primary" :loading="prescriptionAction === 'create' || workflow.busy" :disabled="Boolean(prescriptionAction) || workflow.busy" @click="createPrescription">开立处方</el-button>
        <el-button :icon="MagicStick" type="warning" :loading="prescriptionAction === 'review' || workflow.busy" :disabled="Boolean(prescriptionAction) || workflow.busy" @click="generateReview">生成 AI 审核意见</el-button>
        <el-button :icon="DocumentChecked" type="primary" :loading="prescriptionAction === 'confirm' || workflow.busy" :disabled="Boolean(prescriptionAction) || workflow.busy" @click="confirmPrescription">医生确认处方</el-button>
        <el-button :icon="Remove" type="danger" plain :disabled="!canWithdrawPrescription" :loading="workflow.busy" @click="withdrawPrescription">撤回纠错</el-button>
        <el-button :icon="Money" type="success" :loading="workflow.busy" @click="viewPrescriptionBills">查看待缴费</el-button>
      </div>
      <el-alert
        v-if="!canManagePrescription"
        class="mt-12"
        type="warning"
        :closable="false"
        title="当前页面需要门诊医生或管理员权限；全功能查看账号需确认后端 token 的 activeRole 为 ADMIN。"
      />
      <el-alert
        v-else-if="!canQueryBills"
        class="mt-12"
        type="warning"
          :closable="false"
          title="医生端可开立并确认处方，但收费明细查询请在患者端或收费员端完成。"
      />
      <el-form label-width="100px" class="prescription-form">
        <el-form-item label="选择药品">
          <div class="medicine-picker">
            <el-select v-model="selectedMedicineId" filterable placeholder="请选择药品" class="medicine-select">
              <el-option
                v-for="item in workflow.medicines"
                :key="item.id"
                :label="`${item.genericName}${item.specification ? `（${item.specification}）` : ''}`"
                :value="item.id"
              >
                <span>{{ item.genericName }}</span>
                <span class="option-meta">{{ item.specification || item.dosageForm || "" }} {{ item.price ? `￥${Number(item.price).toFixed(2)}` : "" }}</span>
              </el-option>
            </el-select>
            <el-button :icon="CirclePlus" type="primary" plain @click="addMedicine">新增药品</el-button>
          </div>
        </el-form-item>
      </el-form>
      <el-table :data="prescriptionItems" border stripe empty-text="暂无处方明细，请先选择药品新增">
        <el-table-column label="药品" min-width="170">
          <template #default="{ row }">
            <el-input v-model="row.drugName" />
          </template>
        </el-table-column>
        <el-table-column label="剂量" min-width="110">
          <template #default="{ row }">
            <el-input v-model="row.dosage" placeholder="如 10ml" />
          </template>
        </el-table-column>
        <el-table-column label="用法" min-width="110">
          <template #default="{ row }">
            <el-input v-model="row.usageMethod" placeholder="口服/外用" />
          </template>
        </el-table-column>
        <el-table-column label="频次" min-width="120">
          <template #default="{ row }">
            <el-input v-model="row.frequency" placeholder="每日三次" />
          </template>
        </el-table-column>
        <el-table-column label="天数" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.durationDays" :min="1" :step="1" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="数量" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.quantity" :min="1" :step="1" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="单价" width="130">
          <template #default="{ row }">
            <el-input-number v-model="row.unitPrice" :min="0" :precision="2" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="150">
          <template #default="{ row }">
            <el-input v-model="row.remarks" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ $index }">
            <el-button :icon="Delete" circle text type="danger" @click="removePrescriptionItem($index)" />
          </template>
        </el-table-column>
      </el-table>
      <DataTable
        class="mt-12"
        :rows="workflow.medicines"
        :columns="[
          { prop: 'medicineCode', label: '药品编码', width: 120 },
          { prop: 'genericName', label: '药品名称' },
          { prop: 'specification', label: '药品规格' },
          { prop: 'dosageForm', label: '剂型' },
          { prop: 'unit', label: '单位' },
          { prop: 'price', label: '单价' }
        ]"
      />
    </section>

    <section v-if="workflow.prescription" class="surface section">
      <h2 class="section-title">处方状态</h2>
      <el-descriptions :column="4" border>
        <el-descriptions-item label="处方ID">{{ workflow.prescription.id }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ workflow.prescription.status }}</el-descriptions-item>
        <el-descriptions-item label="收费单">{{ workflow.prescription.chargeBillId || '-' }}</el-descriptions-item>
        <el-descriptions-item label="操作">
          <el-button size="small" :icon="MagicStick" :loading="prescriptionAction === 'review' || workflow.busy" :disabled="Boolean(prescriptionAction) || workflow.busy" @click="generateReview">AI 审核</el-button>
          <el-button size="small" :icon="DocumentChecked" type="primary" :loading="prescriptionAction === 'confirm' || workflow.busy" :disabled="Boolean(prescriptionAction) || workflow.busy" @click="confirmPrescription">医生确认</el-button>
          <el-button size="small" :icon="Remove" type="danger" plain :disabled="!canWithdrawPrescription" :loading="workflow.busy" @click="withdrawPrescription">撤回</el-button>
        </el-descriptions-item>
      </el-descriptions>
      <el-alert
        v-if="review"
        class="review-alert"
        type="warning"
        :closable="false"
        title="AI 审核意见仅供医生确认前参考"
        :description="`${review.riskLevel || '-'}：${review.medicationSuggestions || ''} ${review.interactionWarnings || ''}`"
      />
      <el-alert
        v-if="review && ['HIGH', 'CRITICAL'].includes(String(review.riskLevel || '').toUpperCase())"
        class="review-alert"
        type="error"
        :closable="false"
        title="高风险处方需医生人工覆盖确认"
        description="确认时必须填写人工覆盖原因；如需纠错，请先撤回未支付处方后重新开立。"
      />
    </section>

    <section v-if="prescriptionEvidence.length" class="surface section">
      <h2 class="section-title">处方异常处理证据</h2>
      <el-alert
        v-for="item in prescriptionEvidence"
        :key="item"
        :title="item"
        type="info"
        :closable="false"
        class="evidence-alert"
      />
    </section>

    <el-drawer v-model="billsVisible" size="58%" title="处方待缴费">
      <div class="page">
        <section class="surface section">
          <h2 class="section-title">处方状态</h2>
          <el-descriptions v-if="workflow.prescription" :column="4" border>
            <el-descriptions-item label="处方ID">{{ workflow.prescription.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ workflow.prescription.status }}</el-descriptions-item>
            <el-descriptions-item label="收费单">{{ workflow.prescription.chargeBillId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="AI审核">{{ review?.reviewStatus || '-' }}</el-descriptions-item>
          </el-descriptions>
          <el-empty v-else description="暂无处方" />
        </section>

        <section class="surface section">
          <h2 class="section-title">待缴费记录</h2>
          <el-alert
            v-if="!canQueryBills && workflow.prescription?.chargeBillId"
            class="billing-alert"
            type="warning"
            :closable="false"
            title="收费明细查询未就绪"
            description="当前医生账号没有收费单查询权限；处方已返回收费单号，患者端或收费员端可继续完成缴费。"
          />
          <DataTable
            :rows="unpaidPrescriptionBills"
            empty-text="暂无可直接读取的处方待缴费明细"
            :columns="[
              { prop: 'id', label: '收费单', width: 100 },
              { prop: 'billNo', label: '单据号' },
              { prop: 'itemName', label: '项目' },
              { prop: 'totalAmount', label: '金额', width: 100 },
              { prop: 'status', label: '状态', width: 100 }
            ]"
          />
        </section>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.review-alert {
  margin-top: 16px;
}

.billing-alert {
  margin-bottom: 12px;
}

.prescription-form {
  margin-top: 16px;
}

.medicine-picker {
  display: flex;
  gap: 8px;
  width: 100%;
}

.medicine-select {
  flex: 1;
}

.option-meta {
  float: right;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}
</style>
