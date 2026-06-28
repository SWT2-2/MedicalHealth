<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { Coin, Money, Printer, Refresh, Wallet } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import dayjs from "dayjs";
import { billingApi, registrationApi } from "../../api/services";
import { useAuthStore } from "../../stores/auth";
import { useWorkflowStore } from "../../stores/workflow";
import type { ChargeBill, InvoiceRecord, PaymentRecord, RefundRecord, SettlementRecord } from "../../types";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const auth = useAuthStore();
const isRefund = computed(() => props.mode.includes("refund"));
const isCancel = computed(() => props.mode.includes("cancel"));
const isRecords = computed(() => props.mode.includes("records") || props.mode.includes("fees"));
const isReadOnly = computed(() => props.mode === "doctor-fees");
const canQueryBilling = computed(() => Boolean(workflow.patientToken) || ["CASHIER", "ADMIN", "ROOT"].includes(auth.role));
const total = computed(() => workflow.bills.reduce((sum, bill) => sum + billAmount(bill), 0));
const latestInvoices = ref<InvoiceRecord[]>([]);
const settlements = ref<SettlementRecord[]>([]);
const evidence = ref<string[]>([]);
const coordinationItems = ref<string[]>([]);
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
  if (isReadOnly.value && !canQueryBilling.value) {
    workflow.bills = [];
    latestInvoices.value = [];
    settlements.value = [];
    return;
  }
  await workflow.refreshBills(props.mode === "doctor-fees", queryParams());
  await refreshBillingEvidence();
}

async function refreshBillingEvidence() {
  const paidBills = workflow.bills.filter((bill) => bill.status === "PAID" || bill.status === "REFUNDED").slice(0, 10);
  const invoiceResults = await Promise.allSettled(paidBills.map((bill) => billingApi.invoices(bill.id)));
  latestInvoices.value = invoiceResults
    .flatMap((result) => result.status === "fulfilled" ? result.value : [])
    .sort((left, right) => String(right.issuedAt || "").localeCompare(String(left.issuedAt || "")));
  if (isRecords.value) {
    settlements.value = await billingApi.settlements({
      dateFrom: query.dateRange?.[0],
      dateTo: query.dateRange?.[1]
    });
  }
}

function pushEvidence(message: string) {
  evidence.value = [message, ...evidence.value].slice(0, 6);
}

function assertPaymentSucceeded(payment: PaymentRecord) {
  if (payment.status !== "SUCCEEDED" || !payment.paymentRecordId) {
    throw new Error("后端未返回成功支付流水");
  }
}

function reportOperationError(error: unknown, fallback: string) {
  if (error === "cancel") return;
  const message = error instanceof Error && error.message ? error.message : fallback;
  ElMessage.error(message);
}

async function refreshAfterBillingAction(warning: string) {
  try {
    await refresh();
  } catch (error) {
    const message = error instanceof Error && error.message ? `：${error.message}` : "";
    ElMessage.warning(`${warning}${message}`);
  }
}

async function paySingleBill(row: ChargeBill) {
  const payment = await workflow.payBill(row, false);
  if (!payment) return;
  assertPaymentSucceeded(payment);
  pushEvidence(`缴费成功：billId=${payment.chargeBillId}，paymentRecordId=${payment.paymentRecordId}，paymentNo=${payment.paymentNo}`);
  await refreshAfterBillingAction("收费已完成，但列表刷新失败，请手动搜索确认");
}

async function settleAll() {
  const pending = [...workflow.unpaidBills];
  if (!pending.length) {
    ElMessage.info("没有待收费项目");
    return;
  }
  await ElMessageBox.confirm(`确认结算 ${pending.length} 笔待收费项目？`, "收费结算", {
    type: "warning"
  });
  const payments: PaymentRecord[] = [];
  for (const bill of pending) {
    const payment = await workflow.payBill(bill, false);
    if (payment) {
      assertPaymentSucceeded(payment);
      payments.push(payment);
    }
  }
  pushEvidence(`批量缴费成功：${payments.length} 笔，流水 ${payments.map((item) => item.paymentNo).join("、")}`);
  await refreshAfterBillingAction("批量收费已完成，但列表刷新失败，请手动搜索确认");
}

async function refundBill(row?: ChargeBill, defaultReason = "窗口退费"): Promise<RefundRecord | undefined> {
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
  const refund = await workflow.run(() => billingApi.refund(target.id, amount, defaultReason));
  if (!refund?.id || refund.status !== "APPLIED") {
    throw new Error("后端未返回退费申请记录");
  }
  const approved = await workflow.run(() => billingApi.approveRefund(refund.id));
  if (approved.status !== "SUCCEEDED") {
    throw new Error(`退费未成功，当前状态 ${approved.status}`);
  }
  ElMessage.success(`退费结算完成，退费单 ${approved.refundNo}`);
  pushEvidence(`退费成功：billId=${approved.chargeBillId}，refundId=${approved.id}，refundNo=${approved.refundNo}，amount=${approved.amount}`);
  await refreshAfterBillingAction("退费已完成，但列表刷新失败，请手动搜索确认");
  return approved;
}

async function cancelRegistration(row?: ChargeBill) {
  try {
    const registrationId = row?.registrationId || (row?.businessType === "REGISTRATION" ? row.businessId : undefined)
      || workflow.registration?.id;
    if (!registrationId) {
      ElMessage.info("当前没有挂号记录");
      return;
    }
    if (row?.status === "PAID") {
      await ElMessageBox.confirm("已支付挂号退号将先完成后端退费；挂号退款终态仍需主 Agent 串行协调验证。", "已支付退号", {
        type: "warning"
      });
      const refund = await refundBill(row, "窗口退号退费");
      if (!refund) return;
      const cancelled = await workflow.run(() => registrationApi.cancel(registrationId));
      pushEvidence(`已支付退号已提交：registrationId=${cancelled.id}，status=${cancelled.status}，paymentStatus=${cancelled.paymentStatus}，refundNo=${refund.refundNo}`);
      coordinationItems.value = Array.from(new Set([
        "需主 Agent 协调：billing 退款终态分发当前未覆盖 REGISTRATION，已支付退号不能仅靠收费员前端声明闭环。",
        ...coordinationItems.value
      ]));
    } else {
      const cancelled = await workflow.run(() => registrationApi.cancel(registrationId));
      if (cancelled.status !== "CANCELLED" && cancelled.paymentStatus !== "CANCELLED") {
        throw new Error(`退号未进入取消终态，当前状态 ${cancelled.status}/${cancelled.paymentStatus}`);
      }
      ElMessage.success(`退号完成，挂号单 ${cancelled.registrationNo}`);
      pushEvidence(`未支付退号成功：registrationId=${cancelled.id}，status=${cancelled.status}，paymentStatus=${cancelled.paymentStatus}`);
    }
    await refreshAfterBillingAction("退号已完成，但列表刷新失败，请手动搜索确认");
  } catch (error) {
    reportOperationError(error, "退号失败");
  }
}

async function issueInvoice(row?: ChargeBill) {
  try {
    const target = row || workflow.paidBills[0];
    if (!target) {
      ElMessage.info("没有可开票账单");
      return;
    }
    const invoice = await workflow.run(() => billingApi.invoice(target.id));
    if (!invoice.id || invoice.status !== "ISSUED") {
      throw new Error("后端未返回已开具发票");
    }
    ElMessage.success(`发票号 ${invoice.invoiceNo}`);
    pushEvidence(`发票开具：billId=${invoice.chargeBillId}，invoiceId=${invoice.id}，invoiceNo=${invoice.invoiceNo}`);
    await refreshBillingEvidence();
  } catch (error) {
    reportOperationError(error, "开票失败");
  }
}

async function reprintInvoice(row: ChargeBill) {
  try {
    let invoices = await billingApi.invoices(row.id);
    if (!invoices.length) {
      const invoice = await billingApi.invoice(row.id);
      invoices = [invoice];
    }
    const invoice = await workflow.run(() => billingApi.reprintInvoice(invoices[0].id), "发票已重打");
    ElMessage.success(`打印次数 ${invoice.printedCount}`);
    pushEvidence(`发票重打：invoiceId=${invoice.id}，invoiceNo=${invoice.invoiceNo}，printedCount=${invoice.printedCount}`);
    await refreshBillingEvidence();
  } catch (error) {
    reportOperationError(error, "发票重打失败");
  }
}

async function createDailySettlement() {
  try {
    const settlement = await workflow.run(() => billingApi.createSettlement(dayjs().format("YYYY-MM-DD")));
    const confirmed = settlement.status === "CONFIRMED"
      ? settlement
      : await workflow.run(() => billingApi.confirmSettlement(settlement.id));
    if (confirmed.status !== "CONFIRMED") {
      throw new Error(`日结未确认，当前状态 ${confirmed.status}`);
    }
    ElMessage.success(`日结已完成，日结单 ${confirmed.id}`);
    pushEvidence(`日结确认：settlementId=${confirmed.id}，date=${confirmed.settlementDate}，paid=${confirmed.totalPaidAmount}，refund=${confirmed.totalRefundedAmount}，invoice=${confirmed.totalInvoiceAmount}`);
    await refreshBillingEvidence();
  } catch (error) {
    reportOperationError(error, "日结失败");
  }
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
        <el-button v-if="!isReadOnly && isCancel" :icon="Money" type="warning" @click="cancelRegistration()">退号</el-button>
        <el-button v-else-if="!isReadOnly && isRefund" :icon="Money" type="warning" @click="refundBill()">退费结算</el-button>
        <el-button v-else-if="!isReadOnly" :icon="Wallet" type="primary" @click="settleAll">收费结算</el-button>
        <el-button v-if="!isReadOnly" :icon="Printer" @click="issueInvoice()">发票</el-button>
        <el-button v-if="!isReadOnly && isRecords" :icon="Coin" @click="createDailySettlement">日结</el-button>
      </div>
    </section>

    <section v-if="evidence.length || coordinationItems.length" class="surface section">
      <h2 class="section-title">后端处理证据</h2>
      <el-alert
        v-for="item in evidence"
        :key="item"
        :title="item"
        type="success"
        :closable="false"
        class="evidence-alert"
      />
      <el-alert
        v-for="item in coordinationItems"
        :key="item"
        :title="item"
        type="warning"
        :closable="false"
        class="evidence-alert"
      />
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
            <el-button v-if="!isReadOnly && row.status === 'UNPAID'" size="small" type="primary" :icon="Coin" @click="paySingleBill(row)">缴费</el-button>
            <el-button v-if="!isReadOnly && row.status === 'PAID'" size="small" type="warning" :icon="Money" @click="refundBill(row)">退费</el-button>
            <el-button v-if="!isReadOnly && (row.status === 'PAID' || row.status === 'REFUNDED')" size="small" :icon="Printer" @click="issueInvoice(row)">开票</el-button>
            <el-button v-if="!isReadOnly && (row.status === 'PAID' || row.status === 'REFUNDED')" size="small" :icon="Printer" @click="reprintInvoice(row)">重打</el-button>
            <el-button v-if="!isReadOnly && row.businessType === 'REGISTRATION' && row.status !== 'CANCELLED' && row.status !== 'REFUNDED'" size="small" type="danger" @click="cancelRegistration(row)">退号</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section v-if="latestInvoices.length" class="surface section">
      <h2 class="section-title">发票记录</h2>
      <DataTable
        :rows="latestInvoices"
        :columns="[
          { prop: 'id', label: '发票ID', width: 90 },
          { prop: 'invoiceNo', label: '发票号' },
          { prop: 'chargeBillId', label: '账单ID', width: 100 },
          { prop: 'invoiceAmount', label: '金额', width: 100 },
          { prop: 'status', label: '状态', width: 100 },
          { prop: 'printedCount', label: '打印次数', width: 100 },
          { prop: 'issuedAt', label: '开票时间' }
        ]"
      />
    </section>

    <section v-if="isRecords && settlements.length" class="surface section">
      <h2 class="section-title">日结记录</h2>
      <DataTable
        :rows="settlements"
        :columns="[
          { prop: 'id', label: '日结ID', width: 90 },
          { prop: 'settlementDate', label: '日期', width: 120 },
          { prop: 'totalPaidAmount', label: '实收' },
          { prop: 'totalRefundedAmount', label: '退费' },
          { prop: 'totalInvoiceAmount', label: '发票金额' },
          { prop: 'paymentCount', label: '收费笔数' },
          { prop: 'refundCount', label: '退费笔数' },
          { prop: 'invoiceCount', label: '发票数' },
          { prop: 'status', label: '状态' },
          { prop: 'confirmedAt', label: '确认时间' }
        ]"
      />
    </section>
  </div>
</template>

<style scoped>
.evidence-alert + .evidence-alert {
  margin-top: 8px;
}
</style>
