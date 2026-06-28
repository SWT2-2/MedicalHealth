<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { CirclePlus, DocumentChecked, MagicStick, Money, Refresh } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { useAuthStore } from "../../stores/auth";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const auth = useAuthStore();
const workflow = useWorkflowStore();
const billsVisible = ref(false);
const total = computed(() => workflow.prescription?.totalAmount || workflow.medicines.slice(0, 1).reduce((sum, item) => sum + Number(item.price || 0), 0));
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

onMounted(() => {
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

async function createPrescription() {
  if (!ensureDoctorContext()) return;
  await workflow.createPrescription();
}

async function generateReview() {
  if (!ensureDoctorContext()) return;
  await workflow.generatePrescriptionAiReview();
}

async function confirmPrescription() {
  if (!ensureDoctorContext()) return;
  const prescription = await workflow.confirmReviewedPrescription();
  if (prescription?.chargeBillId) {
    ElMessage.success(`已生成处方收费单 ${prescription.chargeBillId}`);
  }
  billsVisible.value = true;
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
    ElMessage.warning("当前医生账号不能直接查询收费明细，请患者端或收费员端查看处方缴费单");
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
        <el-button :icon="CirclePlus" type="primary" :loading="workflow.busy" @click="createPrescription">开立处方</el-button>
        <el-button :icon="MagicStick" type="warning" :loading="workflow.busy" @click="generateReview">生成 AI 审核意见</el-button>
        <el-button :icon="DocumentChecked" type="primary" :loading="workflow.busy" @click="confirmPrescription">医生确认处方</el-button>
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
      <DataTable
        :rows="workflow.medicines"
        :columns="[
          { prop: 'id', label: '药品编码', width: 100 },
          { prop: 'genericName', label: '药品名称' },
          { prop: 'specification', label: '药品规格' },
          { prop: 'packageUnit', label: '包装单位' },
          { prop: 'manufacturer', label: '生产厂家' },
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
          <el-button size="small" :icon="MagicStick" :loading="workflow.busy" @click="generateReview">AI 审核</el-button>
          <el-button size="small" :icon="DocumentChecked" type="primary" :loading="workflow.busy" @click="confirmPrescription">医生确认</el-button>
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
</style>
