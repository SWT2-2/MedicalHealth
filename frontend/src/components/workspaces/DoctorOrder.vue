<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { CirclePlus, Money, Refresh } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { useAuthStore } from "../../stores/auth";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ orderType: "EXAMINATION" | "LAB_TEST" | "TREATMENT" }>();
const auth = useAuthStore();
const workflow = useWorkflowStore();
const billsVisible = ref(false);
const title = computed(() => props.orderType === "EXAMINATION" ? "检查申请" : props.orderType === "LAB_TEST" ? "检验申请" : "处置申请");
const items = computed(() => workflow.medicalItems.filter((item) => item.itemType === props.orderType));
const currentOrders = computed(() => workflow.orders.filter((order) => {
  return order.orderType === props.orderType && (!workflow.visitCase?.id || order.visitCaseId === workflow.visitCase.id);
}));
const currentBills = computed(() => workflow.bills.filter((bill) => {
  const sameBusinessType = bill.businessType === props.orderType;
  const samePatient = !workflow.patient.patientId || bill.patientId === workflow.patient.patientId;
  const sameVisit = !workflow.visitCase?.id || bill.visitCaseId === workflow.visitCase.id || currentOrders.value.some((order) => order.chargeBillId === bill.id);
  return sameBusinessType && samePatient && sameVisit;
}));
const unpaidBills = computed(() => currentBills.value.filter((bill) => bill.status === "UNPAID"));
const unresolvedOrders = computed(() => currentOrders.value.filter((order) => {
  return order.chargeBillId && !currentBills.value.some((bill) => bill.id === order.chargeBillId);
}));
const canQueryBills = computed(() => Boolean(workflow.patientToken) || ["CASHIER", "ADMIN", "ROOT"].includes(auth.role));

onMounted(() => {
  if (!workflow.medicalItems.length) workflow.loadCatalogItems();
});

async function submitOrder() {
  if (!workflow.visitCase?.id) {
    ElMessage.warning("请先在门诊队列中接诊或选择患者");
    return;
  }
  const order = await workflow.createOrder(props.orderType);
  if (order?.chargeBillId) {
    ElMessage.success(`已生成收费单 ${order.chargeBillId}`);
  }
  billsVisible.value = true;
}

async function viewPendingBills() {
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
    ElMessage.warning("当前医生账号不能直接查询收费明细，请患者端或收费员端查看缴费单");
    return;
  }
  if (unpaidBills.value.length) {
    ElMessage.success(`已找到 ${unpaidBills.value.length} 条待缴费记录`);
  } else {
    ElMessage.info("当前患者暂无待缴费记录");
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
        <h2 class="section-title">{{ title }}</h2>
        <el-tag type="success">目录项目 {{ items.length }}</el-tag>
        <el-button :icon="Refresh" :loading="workflow.busy" @click="workflow.loadCatalogItems()">刷新目录</el-button>
        <el-button :icon="CirclePlus" type="primary" :loading="workflow.busy" @click="submitOrder">新增项目并提交</el-button>
        <el-button :icon="Money" type="success" :loading="workflow.busy" @click="viewPendingBills">查看待缴费</el-button>
      </div>
      <el-alert
        v-if="!canQueryBills"
        class="mt-12"
        type="warning"
        :closable="false"
        title="医生端当前只能确认医嘱并查看已返回的收费单号，收费明细查询请在患者端或收费员端完成。"
      />
      <DataTable
        :rows="items"
        :columns="[
          { prop: 'id', label: '编码', width: 90 },
          { prop: 'name', label: '项目名称' },
          { prop: 'itemType', label: '费用分类' },
          { prop: 'specification', label: '规格' },
          { prop: 'price', label: '单价' },
          { prop: 'status', label: '状态' }
        ]"
      />
      <el-form label-width="110px" class="order-form">
        <el-form-item label="目的要求">
          <el-input type="textarea" :rows="2" model-value="根据初诊情况完善辅助检查，结果回流门诊医生端。" />
        </el-form-item>
        <el-form-item label="部位">
          <el-input model-value="咽部/胸部/相关部位" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input model-value="医生审核后提交，患者缴费后进入执行科室。" />
        </el-form-item>
      </el-form>
    </section>

    <el-drawer v-model="billsVisible" size="58%" :title="`${title}待缴费`">
      <div class="page">
        <section class="surface section">
          <h2 class="section-title">已提交申请</h2>
          <DataTable
            :rows="currentOrders"
            :empty-text="`暂无${title}医嘱`"
            :columns="[
              { prop: 'id', label: '医嘱ID', width: 90 },
              { prop: 'itemName', label: '项目名称' },
              { prop: 'quantity', label: '数量', width: 90 },
              { prop: 'chargeBillId', label: '收费单', width: 120 }
            ]"
          />
        </section>

        <section class="surface section">
          <h2 class="section-title">待缴费记录</h2>
          <el-alert
            v-if="!canQueryBills && unresolvedOrders.length"
            class="billing-alert"
            type="warning"
            :closable="false"
            title="收费明细查询未就绪"
            description="当前医生账号没有收费单查询权限；已提交医嘱返回收费单号，患者端或收费员端可继续完成缴费。"
          />
          <DataTable
            :rows="unpaidBills"
            empty-text="暂无可直接读取的待缴费明细"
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
.order-form {
  margin-top: 16px;
}

.billing-alert {
  margin-bottom: 12px;
}
</style>
