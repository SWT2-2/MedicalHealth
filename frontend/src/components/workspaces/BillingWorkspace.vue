<script setup lang="ts">
import { computed, onMounted } from "vue";
import { Coin, Money, Printer, Refresh, Search, Wallet } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import dayjs from "dayjs";
import { billingApi, registrationApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const isRefund = computed(() => props.mode.includes("refund"));
const isCancel = computed(() => props.mode.includes("cancel"));
const total = computed(() => workflow.bills.reduce((sum, bill) => sum + Number(bill.amount || bill.totalAmount || 0), 0));

async function refresh() {
  await workflow.refreshBills(props.mode === "doctor-fees");
}

async function settleAll() {
  const pending = workflow.unpaidBills;
  for (const bill of pending) await workflow.payBill(bill, true);
  if (!pending.length) ElMessage.info("没有待收费项目");
}

async function refundFirst() {
  const target = workflow.paidBills[0];
  if (!target) {
    ElMessage.info("没有可退费项目");
    return;
  }
  await workflow.run(() => billingApi.refund(target.id), "已提交退费");
  await refresh();
}

async function cancelRegistration() {
  if (!workflow.registration) {
    ElMessage.info("当前没有挂号记录");
    return;
  }
  await workflow.run(() => registrationApi.cancel(workflow.registration!.id), "退号完成");
  await workflow.refreshPatientRegistrations();
}

async function invoiceAndSettlement() {
  await refresh();
  const paid = workflow.paidBills[0];
  if (!paid) {
    ElMessage.info("没有已缴费账单");
    return;
  }
  const invoice = await billingApi.invoice(paid.id);
  await billingApi.reprintInvoice(invoice.id);
  const settlement = await billingApi.createSettlement(dayjs().format("YYYY-MM-DD"));
  await billingApi.confirmSettlement(settlement.id);
  ElMessage.success("发票和日结已完成");
}

onMounted(refresh);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <el-input placeholder="请输入病历号" :prefix-icon="Search" style="max-width: 220px" />
        <el-input v-model="workflow.patient.realName" placeholder="患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refresh">搜索</el-button>
        <el-button v-if="isCancel" :icon="Money" type="warning" @click="cancelRegistration">退号</el-button>
        <el-button v-else-if="isRefund" :icon="Money" type="warning" @click="refundFirst">退费结算</el-button>
        <el-button v-else :icon="Wallet" type="primary" @click="settleAll">收费结算</el-button>
        <el-button :icon="Printer" @click="invoiceAndSettlement">发票/日结</el-button>
      </div>
    </section>

    <section class="surface section">
      <h2 class="section-title">患者信息确认</h2>
      <PatientSummary />
    </section>

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">费用项目</h2>
        <el-tag type="success">项目金额 {{ total.toFixed(2) }} 元</el-tag>
      </div>
      <DataTable
        :rows="workflow.bills"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'businessType', label: '类型' },
          { prop: 'businessId', label: '业务ID' },
          { prop: 'amount', label: '金额' },
          { prop: 'status', label: '状态' },
          { prop: 'createdAt', label: '开立时间' }
        ]"
      >
        <el-table-column label="操作" width="180">
          <template #default="{ row }">
            <el-button v-if="row.status === 'UNPAID'" size="small" type="primary" :icon="Coin" @click="workflow.payBill(row, true)">缴费</el-button>
            <el-button v-else size="small" :icon="Printer" @click="billingApi.invoice(row.id)">发票</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>
  </div>
</template>
