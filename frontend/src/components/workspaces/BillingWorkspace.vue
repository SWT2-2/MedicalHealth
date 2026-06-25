<script setup lang="ts">
import { computed, onMounted, reactive } from "vue";
import { Coin, Money, Printer, Refresh, Wallet } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import dayjs from "dayjs";
import { billingApi, registrationApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { ChargeBill } from "../../types";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const isRefund = computed(() => props.mode.includes("refund"));
const isCancel = computed(() => props.mode.includes("cancel"));
const isRecords = computed(() => props.mode.includes("records") || props.mode.includes("fees"));
const total = computed(() => workflow.bills.reduce((sum, bill) => sum + billAmount(bill), 0));
const query = reactive<{
  patientId?: number;
  status?: string;
  businessType?: string;
  dateRange: string[];
}>({
  patientId: undefined,
  status: isRefund.value ? "PAID" : undefined,
  businessType: undefined,
  dateRange: []
});

function billAmount(bill: ChargeBill) {
  return Number(bill.totalAmount ?? bill.amount ?? 0);
}

function remainingRefundAmount(bill: ChargeBill) {
  return Math.max(0, Number(bill.paidAmount ?? billAmount(bill)) - Number(bill.refundedAmount ?? 0));
}

function queryParams() {
  return {
    patientId: query.patientId || undefined,
    status: query.status || undefined,
    businessType: query.businessType || undefined,
    dateFrom: query.dateRange?.[0],
    dateTo: query.dateRange?.[1]
  };
}

async function refresh() {
  await workflow.refreshBills(props.mode === "doctor-fees", queryParams());
}

async function settleAll() {
  const pending = workflow.unpaidBills;
  for (const bill of pending) await workflow.payBill(bill, false);
  if (!pending.length) ElMessage.info("没有待收费项目");
  await refresh();
}

async function refundBill(row?: ChargeBill, defaultReason = "窗口退费") {
  const target = row || workflow.paidBills[0];
  if (!target) {
    ElMessage.info("没有可退费项目");
    return;
  }
  const remaining = remainingRefundAmount(target);
  if (remaining <= 0) {
    ElMessage.info("该项目没有可退金额");
    return;
  }
  let result;
  try {
    result = await ElMessageBox.prompt("请输入退费金额", "退费结算", {
      inputValue: remaining.toFixed(2),
      inputPattern: /^(?:[1-9]\d*|0)(?:\.\d{1,2})?$/,
      inputErrorMessage: "请输入有效金额"
    });
  } catch {
    return;
  }
  const amount = Number(result.value);
  if (!Number.isFinite(amount) || amount <= 0 || amount > remaining) {
    ElMessage.error("退费金额超出可退范围");
    return;
  }
  const refund = await workflow.run(() => billingApi.refund(target.id, amount, defaultReason), "已提交退费");
  await workflow.run(() => billingApi.approveRefund(refund.id), "退费结算完成");
  await refresh();
}

async function cancelRegistration(row?: ChargeBill) {
  const registrationId = row?.registrationId || (row?.businessType === "REGISTRATION" ? row.businessId : undefined)
    || workflow.registration?.id;
  if (!registrationId) {
    ElMessage.info("当前没有挂号记录");
    return;
  }
  await workflow.run(() => registrationApi.cancel(registrationId), "退号完成");
  if (row?.status === "PAID") {
    await refundBill(row, "窗口退号退费");
  }
  await workflow.refreshPatientRegistrations();
  await refresh();
}

async function issueInvoice(row?: ChargeBill) {
  const target = row || workflow.paidBills[0];
  if (!target) {
    ElMessage.info("没有可开票账单");
    return;
  }
  const invoice = await workflow.run(() => billingApi.invoice(target.id), "发票已开具");
  ElMessage.success(`发票号 ${invoice.invoiceNo}`);
}

async function reprintInvoice(row: ChargeBill) {
  let invoices = await billingApi.invoices(row.id);
  if (!invoices.length) {
    const invoice = await billingApi.invoice(row.id);
    invoices = [invoice];
  }
  const invoice = await workflow.run(() => billingApi.reprintInvoice(invoices[0].id), "发票已重打");
  ElMessage.success(`打印次数 ${invoice.printedCount}`);
}

async function createDailySettlement() {
  const settlement = await billingApi.createSettlement(dayjs().format("YYYY-MM-DD"));
  await billingApi.confirmSettlement(settlement.id);
  ElMessage.success("日结已完成");
}

onMounted(refresh);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <el-input-number v-model="query.patientId" :min="1" placeholder="患者ID" style="max-width: 180px" />
        <el-select v-model="query.status" clearable placeholder="状态" style="max-width: 160px">
          <el-option label="待收费" value="UNPAID" />
          <el-option label="已收费" value="PAID" />
          <el-option label="退费中" value="REFUNDING" />
          <el-option label="已退费" value="REFUNDED" />
          <el-option label="已取消" value="CANCELLED" />
        </el-select>
        <el-select v-model="query.businessType" clearable placeholder="类型" style="max-width: 180px">
          <el-option label="挂号" value="REGISTRATION" />
          <el-option label="检查" value="EXAMINATION" />
          <el-option label="检验" value="LAB_TEST" />
          <el-option label="处置" value="TREATMENT" />
          <el-option label="处方" value="PRESCRIPTION" />
        </el-select>
        <el-date-picker v-model="query.dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
        <el-input v-model="workflow.patient.realName" placeholder="患者姓名" style="max-width: 180px" />
        <el-button :icon="Refresh" @click="refresh">搜索</el-button>
        <el-button v-if="isCancel" :icon="Money" type="warning" @click="cancelRegistration()">退号</el-button>
        <el-button v-else-if="isRefund" :icon="Money" type="warning" @click="refundBill()">退费结算</el-button>
        <el-button v-else :icon="Wallet" type="primary" @click="settleAll">收费结算</el-button>
        <el-button :icon="Printer" @click="issueInvoice()">发票</el-button>
        <el-button v-if="isRecords" :icon="Coin" @click="createDailySettlement">日结</el-button>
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
          { prop: 'billNo', label: '账单号' },
          { prop: 'patientId', label: '患者ID', width: 90 },
          { prop: 'businessType', label: '类型' },
          { prop: 'itemName', label: '项目' },
          { prop: 'departmentName', label: '科室' },
          { prop: 'totalAmount', label: '金额' },
          { prop: 'paidAmount', label: '已收' },
          { prop: 'refundedAmount', label: '已退' },
          { prop: 'status', label: '状态' },
          { prop: 'createdAt', label: '开立时间' }
        ]"
      >
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'UNPAID'" size="small" type="primary" :icon="Coin" @click="workflow.payBill(row, false).then(refresh)">缴费</el-button>
            <el-button v-if="row.status === 'PAID'" size="small" type="warning" :icon="Money" @click="refundBill(row)">退费</el-button>
            <el-button v-if="row.status === 'PAID' || row.status === 'REFUNDED'" size="small" :icon="Printer" @click="issueInvoice(row)">开票</el-button>
            <el-button v-if="row.status === 'PAID' || row.status === 'REFUNDED'" size="small" :icon="Printer" @click="reprintInvoice(row)">重打</el-button>
            <el-button v-if="row.businessType === 'REGISTRATION' && row.status !== 'CANCELLED' && row.status !== 'REFUNDED'" size="small" type="danger" @click="cancelRegistration(row)">退号</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>
  </div>
</template>
