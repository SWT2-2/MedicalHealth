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
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const auth = useAuthStore();
const isRefund = computed(() => props.mode.includes("refund"));
const isCancel = computed(() => props.mode.includes("cancel"));
const isRecords = computed(() => props.mode.includes("records") || props.mode.includes("fees"));
const isReadOnly = computed(() => props.mode === "doctor-fees");
const canQueryBilling = computed(() => Boolean(workflow.patientToken) || ["CASHIER", "ADMIN", "ROOT"].includes(auth.role));
const latestInvoices = ref<InvoiceRecord[]>([]);
const refundRecords = ref<RefundRecord[]>([]);
const settlements = ref<SettlementRecord[]>([]);
const billingAction = ref("");
const evidence = ref<string[]>([]);
const coordinationItems = ref<string[]>([]);
const detailVisible = ref(false);
const detailTitle = ref("详情");
const detailSubtitle = ref("");
const detailSummary = ref<EvidenceDetailItem[]>([]);
const detailTimeline = ref<EvidenceTimelineItem[]>([]);
const detailSections = ref<EvidenceSection[]>([]);
const detailEvidence = ref<string[]>([]);
const detailRaw = ref<unknown>();
const query = reactive<{
  patientId?: number;
  patientKeyword: string;
  status?: string;
  businessType?: string;
  dateRange: string[];
}>({
  patientId: undefined,
  patientKeyword: "",
  status: undefined,
  businessType: undefined,
  dateRange: []
});

function billAmount(bill: ChargeBill) {
  return Number(bill.totalAmount ?? bill.amount ?? 0);
}

const filteredBills = computed(() => {
  const keyword = query.patientKeyword.trim().toLowerCase();
  if (!keyword) return workflow.bills;
  return workflow.bills.filter((bill) => {
    const haystack = [
      bill.billNo,
      bill.patientId,
      bill.businessType,
      bill.itemName,
      bill.departmentName,
      bill.status,
      bill.registrationId,
      bill.visitCaseId,
      bill.medicalOrderId
    ]
      .filter((value) => value !== undefined && value !== null)
      .map((value) => String(value).toLowerCase());
    return haystack.some((value) => value.includes(keyword));
  });
});

const total = computed(() => filteredBills.value.reduce((sum, bill) => sum + billAmount(bill), 0));
const displayBills = computed(() => {
  if (!isRefund.value) return filteredBills.value;
  return filteredBills.value.filter((bill) => {
    const status = String(bill.status || "").toUpperCase();
    return ["PAID", "REFUNDING", "REFUNDED"].includes(status) || Number(bill.refundedAmount || 0) > 0;
  });
});
const displayTotal = computed(() => displayBills.value.reduce((sum, bill) => sum + billAmount(bill), 0));
const paidDisplayTotal = computed(() => displayBills.value.reduce((sum, bill) => sum + Number(bill.paidAmount || 0), 0));
const refundedDisplayTotal = computed(() => displayBills.value.reduce((sum, bill) => sum + Number(bill.refundedAmount || 0), 0));
const visibleUnpaidBills = computed(() => displayBills.value.filter((bill) => bill.status === "UNPAID"));
const visibleBillIds = computed(() => new Set(displayBills.value.map((bill) => bill.id)));
const filteredRefundRecords = computed(() => refundRecords.value.filter((record) => visibleBillIds.value.has(record.chargeBillId)));
const filteredInvoices = computed(() => latestInvoices.value.filter((invoice) => visibleBillIds.value.has(invoice.chargeBillId)));
const pendingRefundRecords = computed(() => filteredRefundRecords.value.filter((record) => ["APPLIED", "PROCESSING"].includes(record.status)));
const pageSummaryTitle = computed(() => {
  if (isRefund.value) return "退费复核";
  if (isCancel.value) return "窗口退号";
  if (isRecords.value) return "费用记录";
  return "收费结算";
});
const pageSummaryText = computed(() => {
  if (isRefund.value) return "处理已收费项目、药房退药协同退款和异常退款关闭。";
  if (isCancel.value) return "核对挂号状态，处理未支付退号或已支付退号退款协同。";
  if (isRecords.value) return "查询费用、发票、退费和日结记录。";
  return "核对患者费用，完成单笔缴费或批量结算。";
});
const primaryActionText = computed(() => {
  if (isRefund.value) return "申请退费";
  if (isCancel.value) return "退号";
  if (isRecords.value) return "搜索";
  return "收费结算";
});
const hasScopedBillQuery = computed(() => Boolean(
  query.patientId
  || query.patientKeyword.trim()
  || query.status
  || query.businessType
));
const showPatientSummary = computed(() => {
  if (!workflow.patient.patientId) return false;
  if (isRecords.value) return Boolean(query.patientId && query.patientId === workflow.patient.patientId);
  if (query.patientId && workflow.patient.patientId && query.patientId !== workflow.patient.patientId) return false;
  return true;
});
const billingContextHint = computed(() => {
  if (showPatientSummary.value) return "";
  const conditions = [
    query.patientId ? `患者ID ${query.patientId}` : "",
    query.patientKeyword.trim() ? `关键字 ${query.patientKeyword.trim()}` : "",
    query.status ? `状态 ${paymentStatusText(query.status)}` : "",
    query.businessType ? `类型 ${businessTypeText(query.businessType)}` : ""
  ].filter(Boolean);
  return conditions.length
    ? `当前为费用记录查询视图，已按 ${conditions.join("、")} 筛选，未锁定单一患者档案。`
    : "当前为费用记录查询视图，未锁定单一患者档案。";
});

function effectiveRefundedAmount(bill: ChargeBill) {
  const direct = Number(bill.refundedAmount ?? 0);
  if (direct > 0) return direct;
  return refundRecords.value
    .filter((item) => item.chargeBillId === bill.id && ["SUCCEEDED", "MANUAL_CLOSED"].includes(item.status))
    .reduce((sum, item) => sum + Number(item.amount || 0), 0);
}

function remainingRefundAmount(bill: ChargeBill) {
  return Math.max(0, Number(bill.paidAmount ?? billAmount(bill)) - effectiveRefundedAmount(bill));
}

function paymentStatusText(status?: string) {
  const map: Record<string, string> = {
    UNPAID: "待收费",
    PAID: "已收费",
    SETTLED: "已结算",
    REFUNDING: "退费中",
    REFUNDED: "已退费",
    CANCELLED: "已取消"
  };
  return map[status || ""] || status || "-";
}

function businessTypeText(type?: string) {
  const map: Record<string, string> = {
    REGISTRATION: "挂号",
    EXAMINATION: "检查",
    LAB_TEST: "检验",
    TREATMENT: "处置",
    PRESCRIPTION: "处方"
  };
  return map[String(type || "").toUpperCase()] || type || "-";
}

function invoiceStatusText(status?: string) {
  const map: Record<string, string> = {
    ISSUED: "已开具",
    REPRINTED: "已重打",
    CANCELLED: "已作废"
  };
  return map[String(status || "").toUpperCase()] || status || "-";
}

function settlementStatusText(status?: string) {
  const map: Record<string, string> = {
    CREATED: "已生成",
    CONFIRMED: "已确认",
    LOCKED: "已锁定",
    EXPORTED: "已导出"
  };
  return map[String(status || "").toUpperCase()] || status || "-";
}

function formatCurrency(value: unknown) {
  return `￥${Number(value || 0).toFixed(2)}`;
}

function compactBillNo(value?: string) {
  if (!value) return "-";
  return value.length > 14 ? `${value.slice(0, 10)}...${value.slice(-4)}` : value;
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["PAID", "SETTLED", "REFUNDED", "SUCCEEDED", "ISSUED", "CONFIRMED"].includes(normalized)) return "success";
  if (["UNPAID", "REFUNDING", "APPLIED", "PROCESSING"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "CANCELLED"].includes(normalized)) return "danger";
  if (["MANUAL_CLOSED"].includes(normalized)) return "warning";
  return "info";
}

function tagType(status?: string) {
  return timelineType(status) as "success" | "warning" | "danger" | "info";
}

function openEvidenceDetail(options: {
  title: string;
  subtitle?: string;
  summary?: EvidenceDetailItem[];
  timeline?: EvidenceTimelineItem[];
  sections?: EvidenceSection[];
  evidence?: string[];
  raw?: unknown;
}) {
  detailTitle.value = options.title;
  detailSubtitle.value = options.subtitle || "";
  detailSummary.value = options.summary || [];
  detailTimeline.value = options.timeline || [];
  detailSections.value = options.sections || [];
  detailEvidence.value = options.evidence || [];
  detailRaw.value = options.raw;
  detailVisible.value = true;
}

function billTimeline(row: ChargeBill): EvidenceTimelineItem[] {
  const refunded = effectiveRefundedAmount(row);
  return [
    {
      title: "费用单创建",
      status: "已创建",
      time: row.createdAt,
      description: `业务类型 ${businessTypeText(row.businessType)}，项目 ${row.itemName || "-"}。`,
      type: "info"
    },
    {
      title: "收费状态",
      status: paymentStatusText(row.status),
      time: row.paidAt,
      description: `应收 ￥${billAmount(row).toFixed(2)}，已收 ￥${Number(row.paidAmount || 0).toFixed(2)}。`,
      type: timelineType(row.status)
    },
    ...(refunded > 0 ? [{
      title: "退费回写",
      status: "已退费",
      description: `已退 ￥${refunded.toFixed(2)}，剩余可退 ￥${remainingRefundAmount(row).toFixed(2)}。`,
      type: "success" as const
    }] : []),
    ...(latestInvoices.value.some((invoice) => invoice.chargeBillId === row.id) ? [{
      title: "发票开具",
      status: "已开具",
      description: `发票 ${latestInvoices.value.filter((invoice) => invoice.chargeBillId === row.id).map((invoice) => invoice.invoiceNo).join("、")}。`,
      type: "success" as const
    }] : [])
  ];
}

function openBillDetail(row: ChargeBill) {
  const relatedRefunds = refundRecords.value.filter((item) => item.chargeBillId === row.id);
  const relatedInvoices = latestInvoices.value.filter((item) => item.chargeBillId === row.id);
  const refunded = effectiveRefundedAmount(row);
  openEvidenceDetail({
    title: `费用单 ${row.billNo || row.id}`,
    subtitle: "收费、退费、发票和业务关联证据",
    summary: [
      { label: "账单ID", value: row.id },
      { label: "账单号", value: row.billNo },
      { label: "患者ID", value: row.patientId },
      { label: "业务类型", value: businessTypeText(row.businessType) },
      { label: "业务ID", value: row.businessId || row.medicalOrderId || row.registrationId },
      { label: "项目", value: row.itemName, span: 2 },
      { label: "科室", value: row.departmentName },
      { label: "应收", value: `￥${billAmount(row).toFixed(2)}` },
      { label: "已收", value: `￥${Number(row.paidAmount || 0).toFixed(2)}` },
      { label: "已退", value: `￥${refunded.toFixed(2)}` },
      { label: "可退", value: `￥${remainingRefundAmount(row).toFixed(2)}` },
      { label: "状态", value: paymentStatusText(row.status), tagType: timelineType(row.status) as any }
    ],
    timeline: billTimeline(row),
    sections: [
      {
        title: "退费记录",
        table: {
          title: "退费记录",
          rows: relatedRefunds as any[],
          columns: [
            { prop: "refundNo", label: "退费单号" },
            { prop: "amount", label: "金额", width: 100 },
            { prop: "status", label: "状态", width: 110 },
            { prop: "reason", label: "原因" },
            { prop: "rejectReason", label: "拒绝原因" },
            { prop: "manualCloseReason", label: "关闭原因" },
            { prop: "appliedAt", label: "申请时间" },
            { prop: "processedAt", label: "处理时间" }
          ],
          emptyText: "暂无关联退费记录"
        }
      },
      {
        title: "发票记录",
        table: {
          title: "发票记录",
          rows: relatedInvoices as any[],
          columns: [
            { prop: "invoiceNo", label: "发票号" },
            { prop: "invoiceAmount", label: "金额", width: 100 },
            { prop: "status", label: "状态", width: 100 },
            { prop: "printedCount", label: "打印次数", width: 100 },
            { prop: "issuedAt", label: "开票时间" },
            { prop: "lastPrintedAt", label: "最近打印" }
          ],
          emptyText: "暂无发票记录"
        }
      },
      {
        title: "跨角色同步证据",
        records: [
          `收费状态会同步到患者端、医生端医嘱状态和药房/医技任务执行入口。`,
          `关联挂号：${row.registrationId || "-"}，关联就诊：${row.visitCaseId || "-"}，关联医嘱：${row.medicalOrderId || row.businessId || "-"}`,
          evidence.value[0] || "暂无本页操作记录"
        ]
      }
    ],
    evidence: [...evidence.value, ...coordinationItems.value],
    raw: row
  });
}

function openRefundDetail(row: RefundRecord) {
  const bill = workflow.bills.find((item) => item.id === row.chargeBillId);
  openEvidenceDetail({
    title: `退费单 ${row.refundNo || row.id}`,
    subtitle: "退费申请、审核拒绝、失败关闭和跨角色同步证据",
    summary: [
      { label: "退费ID", value: row.id },
      { label: "退费单号", value: row.refundNo },
      { label: "账单ID", value: row.chargeBillId },
      { label: "支付流水", value: row.paymentRecordId },
      { label: "业务类型", value: businessTypeText(row.businessType) },
      { label: "业务ID", value: row.businessId },
      { label: "患者ID", value: row.patientId },
      { label: "金额", value: `￥${Number(row.amount || 0).toFixed(2)}` },
      { label: "状态", value: refundStatusText(row.status), tagType: timelineType(row.status) as any },
      { label: "允许归档", value: row.allowArchive },
      { label: "申请原因", value: row.reason, span: 2 },
      { label: "拒绝原因", value: row.rejectReason, span: 2 },
      { label: "人工关闭原因", value: row.manualCloseReason, span: 2 }
    ],
    timeline: [
      { title: "退费申请", status: "已申请", time: row.appliedAt, description: row.reason || "窗口或业务端提交退费。", type: "warning" },
      { title: "退费复核", status: refundStatusText(row.status), time: row.processedAt, description: row.rejectReason || row.manualCloseReason || "等待收费员复核或退款渠道回调。", type: timelineType(row.status) },
      ...(row.closedAt ? [{ title: "人工关闭", status: "MANUAL_CLOSED", time: row.closedAt, description: row.manualCloseReason || "线下核销后关闭。", type: "warning" as const }] : [])
    ],
    sections: [
      {
        title: "关联费用单",
        items: [
          { label: "账单号", value: bill?.billNo },
          { label: "项目", value: bill?.itemName, span: 2 },
          { label: "账单状态", value: bill ? paymentStatusText(bill.status) : undefined },
          { label: "已退金额", value: bill ? `￥${Number(bill.refundedAmount || 0).toFixed(2)}` : undefined }
        ]
      },
      {
        title: "异常分支证据",
        records: [
          row.rejectReason ? `拒绝原因：${row.rejectReason}` : "未走拒绝分支或后端未返回拒绝原因。",
          row.manualCloseReason ? `人工关闭原因：${row.manualCloseReason}` : "未走人工关闭分支或后端未返回关闭原因。",
          row.status === "FAILED" ? "退款失败后可人工关闭。" : `当前退费状态：${refundStatusText(row.status)}`
        ]
      }
    ],
    evidence: evidence.value,
    raw: row
  });
}

function openInvoiceDetail(row: InvoiceRecord) {
  const bill = workflow.bills.find((item) => item.id === row.chargeBillId);
  openEvidenceDetail({
    title: `发票 ${row.invoiceNo}`,
    subtitle: "发票开具和重打记录证据",
    summary: [
      { label: "发票ID", value: row.id },
      { label: "发票号", value: row.invoiceNo },
      { label: "账单ID", value: row.chargeBillId },
      { label: "金额", value: `￥${Number(row.invoiceAmount || 0).toFixed(2)}` },
      { label: "状态", value: invoiceStatusText(row.status), tagType: timelineType(row.status) as any },
      { label: "打印次数", value: row.printedCount },
      { label: "开票时间", value: row.issuedAt },
      { label: "最近打印", value: row.lastPrintedAt }
    ],
    timeline: [
      { title: "发票开具", status: invoiceStatusText(row.status), time: row.issuedAt, description: `来源费用单 ${bill?.billNo || row.chargeBillId}。`, type: timelineType(row.status) },
      { title: "发票重打", status: String(row.printedCount || 0), time: row.lastPrintedAt, description: `累计打印 ${row.printedCount || 0} 次。`, type: row.printedCount > 1 ? "warning" : "info" }
    ],
    sections: [{
      title: "关联费用单",
      items: [
        { label: "账单号", value: bill?.billNo },
        { label: "患者ID", value: bill?.patientId },
        { label: "项目", value: bill?.itemName, span: 2 },
        { label: "账单状态", value: bill ? paymentStatusText(bill.status) : undefined }
      ]
    }],
    evidence: evidence.value,
    raw: row
  });
}

function openSettlementDetail(row: SettlementRecord) {
  openEvidenceDetail({
    title: `日结 ${row.settlementDate}`,
    subtitle: "日结汇总、人工调整和确认记录证据",
    summary: [
      { label: "日结ID", value: row.id },
      { label: "日期", value: row.settlementDate },
      { label: "实收", value: `￥${Number(row.totalPaidAmount || 0).toFixed(2)}` },
      { label: "退费", value: `￥${Number(row.totalRefundedAmount || 0).toFixed(2)}` },
      { label: "人工关闭退费", value: `￥${Number(row.totalManualClosedRefundAmount || 0).toFixed(2)}` },
      { label: "发票金额", value: `￥${Number(row.totalInvoiceAmount || 0).toFixed(2)}` },
      { label: "收费笔数", value: row.paymentCount },
      { label: "退费笔数", value: row.refundCount },
      { label: "发票数", value: row.invoiceCount },
      { label: "状态", value: settlementStatusText(row.status), tagType: timelineType(row.status) as any },
      { label: "调整金额", value: row.adjustmentAmount },
      { label: "调整原因", value: row.adjustmentReason, span: 2 }
    ],
    timeline: [
      { title: "日结生成", status: "已生成", description: `统计日期 ${row.settlementDate}。`, type: "info" },
      { title: "日结确认", status: settlementStatusText(row.status), time: row.confirmedAt, description: `确认人 ${row.confirmedBy || "-"}。`, type: timelineType(row.status) },
      ...(row.exportedAt ? [{ title: "日结导出", status: row.exportFormat ? settlementStatusText(row.exportFormat) : "已导出", time: row.exportedAt, description: `导出次数 ${row.exportCount || 0}。`, type: "info" as const }] : [])
    ],
    sections: [{
      title: "汇总口径",
      records: [
        `收费 ${row.paymentCount} 笔，退费 ${row.refundCount} 笔，人工关闭 ${row.manualClosedRefundCount || 0} 笔。`,
        `发票 ${row.invoiceCount} 张，金额 ￥${Number(row.totalInvoiceAmount || 0).toFixed(2)}。`,
        row.adjustmentReason ? `调整原因：${row.adjustmentReason}` : "无人工调整原因。"
      ]
    }],
    evidence: evidence.value,
    raw: row
  });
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
  const refundBills = workflow.bills.filter((bill) => {
    return ["PAID", "REFUNDING", "REFUNDED"].includes(bill.status)
      || Number(bill.refundedAmount || 0) > 0;
  }).slice(0, 20);
  const refundResults = await Promise.allSettled(refundBills.map((bill) => billingApi.refunds(bill.id)));
  refundRecords.value = refundResults
    .flatMap((result) => result.status === "fulfilled" ? result.value : [])
    .sort((left, right) => String(right.appliedAt || "").localeCompare(String(left.appliedAt || "")));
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

function refundStatusText(status?: string) {
  const map: Record<string, string> = {
    APPLIED: "已申请",
    PROCESSING: "处理中",
    SUCCEEDED: "已成功",
    REJECTED: "已拒绝",
    FAILED: "退款失败",
    MANUAL_CLOSED: "人工关闭"
  };
  return map[status || ""] || status || "-";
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

async function withBillingAction<T>(key: string, action: () => Promise<T>): Promise<T | undefined> {
  if (billingAction.value || workflow.busy) {
    ElMessage.warning("收费操作正在处理中，请勿重复提交");
    return undefined;
  }
  billingAction.value = key;
  try {
    return await action();
  } finally {
    billingAction.value = "";
  }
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
  await withBillingAction(`pay-${row.id}`, async () => {
    await ElMessageBox.confirm(
      `确认收取该费用？\n账单：${row.billNo || row.id}\n项目：${row.itemName || "-"}\n金额：￥${billAmount(row).toFixed(2)}`,
      "确认收费",
      { type: "warning", confirmButtonText: "确认收费", cancelButtonText: "取消" }
    );
    const payment = await workflow.payBill(row, false);
    if (!payment) return;
    assertPaymentSucceeded(payment);
    pushEvidence(`缴费成功：billId=${payment.chargeBillId}，paymentRecordId=${payment.paymentRecordId}，paymentNo=${payment.paymentNo}`);
    await refreshAfterBillingAction("收费已完成，但列表刷新失败，请手动搜索确认");
  }).catch((error) => reportOperationError(error, "收费失败"));
}

async function settleAll() {
  const pending = [...visibleUnpaidBills.value];
  if (!pending.length) {
    ElMessage.info("没有待收费项目");
    return;
  }
  await withBillingAction("settle-all", async () => {
    await ElMessageBox.confirm(`确认结算 ${pending.length} 笔待收费项目？\n合计：￥${pending.reduce((sum, bill) => sum + billAmount(bill), 0).toFixed(2)}`, "收费结算", {
      type: "warning",
      confirmButtonText: "确认结算",
      cancelButtonText: "取消"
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
  }).catch((error) => reportOperationError(error, "批量收费失败"));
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
  return await withBillingAction(`refund-${target.id}`, async () => {
    const result = await ElMessageBox.prompt("请输入退费金额", "退费结算", {
      inputValue: remaining.toFixed(2),
      inputPattern: /^(?:[1-9]\d*|0)(?:\.\d{1,2})?$/,
      inputErrorMessage: "请输入有效金额",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    const amount = Number(result.value);
    if (!Number.isFinite(amount) || amount <= 0 || amount > remaining) {
      ElMessage.error("退费金额超出可退范围");
      return undefined;
    }
    const reasonResult = await ElMessageBox.prompt("请输入退费原因", "退费原因确认", {
      inputValue: defaultReason,
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的退费原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    const reason = reasonResult.value.trim();
    await ElMessageBox.confirm(
      `确认提交退费申请？\n账单：${target.billNo || target.id}\n金额：￥${amount.toFixed(2)}\n原因：${reason}`,
      "确认退费申请",
      { type: "warning", confirmButtonText: "提交退费", cancelButtonText: "取消" }
    );
    const refund = await workflow.run(() => billingApi.refund(target.id, amount, reason));
    if (!refund?.id || refund.status !== "APPLIED") {
      throw new Error("后端未返回退费申请记录");
    }
    ElMessage.success(`退费申请已提交，退费单 ${refund.refundNo}`);
    pushEvidence(`退费申请：billId=${refund.chargeBillId}，refundId=${refund.id}，refundNo=${refund.refundNo}，amount=${refund.amount}，status=${refund.status}，reason=${reason}`);
    await refreshAfterBillingAction("退费申请已提交，但列表刷新失败，请手动搜索确认");
    return refund;
  }).catch((error) => {
    reportOperationError(error, "退费申请失败");
    return undefined;
  });
}

async function approveRefund(row: RefundRecord) {
  await withBillingAction(`approve-refund-${row.id}`, async () => {
    const result = await ElMessageBox.prompt("请输入退费通过复核说明", "通过退费", {
      inputValue: "收费员已核对原支付流水、退费金额和业务凭证，确认通过退费。",
      inputPattern: /\S{6,}/,
      inputErrorMessage: "请填写至少 6 个字符的复核说明",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    const note = result.value.trim();
    await ElMessageBox.confirm(
      `确认通过退费单？\n退费单：${row.refundNo || row.id}\n金额：￥${Number(row.amount || 0).toFixed(2)}\n复核说明：${note}`,
      "退费通过终态确认",
      { type: "warning", confirmButtonText: "确认通过", cancelButtonText: "取消" }
    );
    const approved = await workflow.run(() => billingApi.approveRefund(row.id, note));
    if (approved.status !== "SUCCEEDED") {
      throw new Error(`退费未成功，当前状态 ${approved.status}`);
    }
    ElMessage.success(`退费结算完成，退费单 ${approved.refundNo}`);
    pushEvidence(`退费通过：billId=${approved.chargeBillId}，refundId=${approved.id}，refundNo=${approved.refundNo}，amount=${approved.amount}，note=${note}`);
    await refreshAfterBillingAction("退费已完成，但列表刷新失败，请手动搜索确认");
  }).catch((error) => {
    reportOperationError(error, "退费通过失败");
  });
}

async function rejectRefund(row: RefundRecord) {
  await withBillingAction(`reject-refund-${row.id}`, async () => {
    const result = await ElMessageBox.prompt("请输入拒绝原因", "拒绝退费", {
      inputValue: "资料不完整，退费申请退回修改。",
      inputPattern: /\S{2,}/,
      inputErrorMessage: "请填写至少 2 个字符的拒绝原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    const rejectReason = result.value.trim();
    await ElMessageBox.confirm(
      `确认拒绝退费单？\n退费单：${row.refundNo || row.id}\n金额：￥${Number(row.amount || 0).toFixed(2)}\n拒绝原因：${rejectReason}`,
      "退费拒绝终态确认",
      { type: "warning", confirmButtonText: "确认拒绝", cancelButtonText: "取消" }
    );
    const rejected = await workflow.run(() => billingApi.rejectRefund(row.id, rejectReason));
    if (rejected.status !== "REJECTED") {
      throw new Error(`退费未进入拒绝终态，当前状态 ${rejected.status}`);
    }
    pushEvidence(`退费拒绝：refundId=${rejected.id}，reason=${rejected.rejectReason || rejectReason}`);
    await refreshAfterBillingAction("退费已拒绝，但列表刷新失败，请手动搜索确认");
  }).catch((error) => {
    reportOperationError(error, "退费拒绝失败");
  });
}

async function simulateRefundFailure(row: RefundRecord) {
  await withBillingAction(`fail-refund-${row.id}`, async () => {
    await ElMessageBox.confirm(
      `确认模拟退费单 ${row.refundNo} 的渠道失败？失败后可走人工关闭。`,
      "模拟退费失败",
      { type: "warning", confirmButtonText: "模拟失败", cancelButtonText: "取消" }
    );
    const failed = await workflow.run(() => billingApi.failRefund(row.id));
    if (failed.status !== "FAILED") {
      throw new Error(`退费未进入失败状态，当前状态 ${failed.status}`);
    }
    pushEvidence(`退费失败：refundId=${failed.id}，status=${failed.status}`);
    await refreshAfterBillingAction("退费失败状态已记录，但列表刷新失败，请手动搜索确认");
  }).catch((error) => {
    reportOperationError(error, "模拟退费失败未完成");
  });
}

async function manualCloseRefund(row: RefundRecord) {
  await withBillingAction(`manual-close-refund-${row.id}`, async () => {
    const result = await ElMessageBox.prompt("请输入人工关闭原因", "人工关闭失败退费", {
      inputValue: "退款渠道失败，线下人工核销后关闭。",
      inputPattern: /\S{2,}/,
      inputErrorMessage: "请填写至少 2 个字符的关闭原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    const reason = result.value.trim();
    await ElMessageBox.confirm(
      `确认人工关闭失败退费？\n退费单：${row.refundNo || row.id}\n金额：￥${Number(row.amount || 0).toFixed(2)}\n关闭后允许归档：是\n原因：${reason}`,
      "人工关闭终态确认",
      { type: "warning", confirmButtonText: "确认关闭", cancelButtonText: "取消" }
    );
    const closed = await workflow.run(() => billingApi.manualCloseRefund(row.id, reason, true));
    if (closed.status !== "MANUAL_CLOSED") {
      throw new Error(`退费未人工关闭，当前状态 ${closed.status}`);
    }
    pushEvidence(`退费人工关闭：refundId=${closed.id}，allowArchive=${closed.allowArchive ? "是" : "否"}，reason=${closed.manualCloseReason || reason}`);
    await refreshAfterBillingAction("退费已人工关闭，但列表刷新失败，请手动搜索确认");
  }).catch((error) => {
    reportOperationError(error, "人工关闭失败");
  });
}

async function cancelRegistration(row?: ChargeBill) {
  try {
    if (billingAction.value || workflow.busy) {
      ElMessage.warning("收费操作正在处理中，请勿重复提交");
      return;
    }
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
      pushEvidence(`已支付退号已提交：registrationId=${cancelled.id}，status=${cancelled.status}，paymentStatus=${cancelled.paymentStatus}，refundNo=${refund.refundNo}，refundStatus=${refund.status}`);
      coordinationItems.value = Array.from(new Set([
        "已支付退号进入退款协同态：请在退费复核列表中通过、拒绝、模拟失败或人工关闭退款终态。",
        ...coordinationItems.value
      ]));
    } else {
      const reasonResult = await ElMessageBox.prompt("请输入退号原因", "确认退号", {
        inputValue: "患者窗口退号。",
        inputPattern: /\S{4,}/,
        inputErrorMessage: "请填写至少 4 个字符的退号原因",
        confirmButtonText: "继续确认",
        cancelButtonText: "取消"
      });
      await ElMessageBox.confirm(`确认取消挂号单 ${registrationId}？\n原因：${reasonResult.value.trim()}`, "退号终态确认", {
        type: "warning",
        confirmButtonText: "确认退号",
        cancelButtonText: "取消"
      });
      billingAction.value = `cancel-${registrationId}`;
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
  } finally {
    billingAction.value = "";
  }
}

async function issueInvoice(row?: ChargeBill) {
  await withBillingAction(row ? `invoice-${row.id}` : "invoice", async () => {
    const target = row || workflow.paidBills[0];
    if (!target) {
      ElMessage.info("没有可开票账单");
      return;
    }
    await ElMessageBox.confirm(
      `确认开具发票？\n账单：${target.billNo || target.id}\n金额：￥${billAmount(target).toFixed(2)}`,
      "确认开票",
      { type: "warning", confirmButtonText: "确认开票", cancelButtonText: "取消" }
    );
    const invoice = await workflow.run(() => billingApi.invoice(target.id));
    if (!invoice.id || invoice.status !== "ISSUED") {
      throw new Error("后端未返回已开具发票");
    }
    ElMessage.success(`发票号 ${invoice.invoiceNo}`);
    pushEvidence(`发票开具：billId=${invoice.chargeBillId}，invoiceId=${invoice.id}，invoiceNo=${invoice.invoiceNo}`);
    await refreshBillingEvidence();
  }).catch((error) => reportOperationError(error, "开票失败"));
}

async function reprintInvoice(row: ChargeBill) {
  await withBillingAction(`reprint-${row.id}`, async () => {
    const invoices = await billingApi.invoices(row.id);
    if (!invoices.length) {
      ElMessage.warning("该账单暂无已开具发票，请先完成开票后再重打");
      return;
    }
    await ElMessageBox.confirm(
      `确认重打发票？\n发票：${invoices[0].invoiceNo}\n账单：${row.billNo || row.id}`,
      "确认发票重打",
      { type: "warning", confirmButtonText: "确认重打", cancelButtonText: "取消" }
    );
    const invoice = await workflow.run(() => billingApi.reprintInvoice(invoices[0].id), "发票已重打");
    ElMessage.success(`打印次数 ${invoice.printedCount}`);
    pushEvidence(`发票重打：invoiceId=${invoice.id}，invoiceNo=${invoice.invoiceNo}，printedCount=${invoice.printedCount}`);
    await refreshBillingEvidence();
  }).catch((error) => {
    reportOperationError(error, "发票重打失败");
  });
}

async function createDailySettlement() {
  await withBillingAction("daily-settlement", async () => {
    const date = dayjs().format("YYYY-MM-DD");
    const result = await ElMessageBox.prompt("请输入日结确认说明", "生成日结", {
      inputValue: `收费员确认 ${date} 当日收费、退费、发票汇总无误。`,
      inputPattern: /\S{6,}/,
      inputErrorMessage: "请填写至少 6 个字符的日结说明",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认生成并确认 ${date} 日结？\n说明：${result.value.trim()}`,
      "日结终态确认",
      { type: "warning", confirmButtonText: "确认日结", cancelButtonText: "取消" }
    );
    const settlement = await workflow.run(() => billingApi.createSettlement(date));
    const confirmed = settlement.status === "CONFIRMED" || settlement.status === "LOCKED"
      ? settlement
      : await workflow.run(() => billingApi.confirmSettlement(settlement.id));
    if (confirmed.status !== "CONFIRMED" && confirmed.status !== "LOCKED") {
      throw new Error(`日结未确认，当前状态 ${confirmed.status}`);
    }
    ElMessage.success(`日结已完成，日结单 ${confirmed.id}`);
    pushEvidence(`日结确认：settlementId=${confirmed.id}，date=${confirmed.settlementDate}，paid=${confirmed.totalPaidAmount}，refund=${confirmed.totalRefundedAmount}，invoice=${confirmed.totalInvoiceAmount}，reason=${result.value.trim()}`);
    await refreshBillingEvidence();
  }).catch((error) => reportOperationError(error, "日结失败"));
}

onMounted(refresh);
</script>

<template>
  <div :class="['page', { 'doctor-glass-page': isReadOnly }]">
    <section class="surface section billing-hero">
      <div>
        <p class="billing-eyebrow">{{ pageSummaryTitle }}</p>
        <h2 class="section-title">{{ pageSummaryTitle }}</h2>
        <p class="billing-subtitle">{{ pageSummaryText }}</p>
      </div>
      <div class="billing-metrics">
        <div>
          <span>当前项目</span>
          <strong>{{ displayBills.length }}</strong>
        </div>
        <div>
          <span>应收合计</span>
          <strong>{{ formatCurrency(displayTotal) }}</strong>
        </div>
        <div>
          <span>已收合计</span>
          <strong>{{ formatCurrency(paidDisplayTotal) }}</strong>
        </div>
        <div v-if="isRefund">
          <span>待复核退费</span>
          <strong>{{ pendingRefundRecords.length }}</strong>
        </div>
      </div>
    </section>

    <section class="surface section billing-filter-panel">
      <div class="billing-filter-grid">
        <el-input-number v-model="query.patientId" :min="1" placeholder="患者ID" controls-position="right" />
        <el-select v-model="query.status" clearable placeholder="全部状态" popper-class="doctor-glass-popper">
          <el-option label="待收费" value="UNPAID" />
          <el-option label="已收费" value="PAID" />
          <el-option label="退费中" value="REFUNDING" />
          <el-option label="已退费" value="REFUNDED" />
          <el-option label="已取消" value="CANCELLED" />
        </el-select>
        <el-select v-model="query.businessType" clearable placeholder="全部类型" popper-class="doctor-glass-popper">
          <el-option label="挂号" value="REGISTRATION" />
          <el-option label="检查" value="EXAMINATION" />
          <el-option label="检验" value="LAB_TEST" />
          <el-option label="处置" value="TREATMENT" />
          <el-option label="处方" value="PRESCRIPTION" />
        </el-select>
        <el-date-picker v-model="query.dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" popper-class="doctor-glass-popper" />
        <el-input v-model="query.patientKeyword" clearable placeholder="姓名、账单号、项目名称" />
      </div>
      <div class="billing-actions">
        <el-button :icon="Refresh" :loading="workflow.busy && !billingAction" :disabled="Boolean(billingAction)" @click="refresh">搜索</el-button>
        <el-button v-if="!isReadOnly && isCancel" :icon="Money" type="warning" :loading="billingAction.startsWith('cancel-')" :disabled="Boolean(billingAction) || workflow.busy" @click="cancelRegistration()">{{ primaryActionText }}</el-button>
        <el-button v-else-if="!isReadOnly && isRefund" :icon="Money" type="warning" :loading="billingAction.startsWith('refund-')" :disabled="Boolean(billingAction) || workflow.busy" @click="refundBill()">{{ primaryActionText }}</el-button>
        <el-button v-else-if="!isReadOnly && !isRecords" :icon="Wallet" type="primary" :loading="billingAction === 'settle-all'" :disabled="Boolean(billingAction) || workflow.busy" @click="settleAll">{{ primaryActionText }}</el-button>
        <el-button v-if="!isReadOnly" :icon="Printer" :loading="billingAction === 'invoice'" :disabled="Boolean(billingAction) || workflow.busy" @click="issueInvoice()">发票</el-button>
        <el-button v-if="!isReadOnly && isRecords" :icon="Coin" :loading="billingAction === 'daily-settlement'" :disabled="Boolean(billingAction) || workflow.busy" @click="createDailySettlement">日结</el-button>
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

    <section v-if="showPatientSummary" class="surface section">
      <h2 class="section-title">患者信息确认</h2>
      <PatientSummary />
    </section>
    <section v-else class="surface section">
      <h2 class="section-title">费用查询上下文</h2>
      <el-alert :title="billingContextHint" type="info" :closable="false" />
    </section>

    <section class="surface section">
      <div class="section-head">
        <h2 class="section-title">费用项目</h2>
        <div class="billing-tag-row">
          <el-tag type="success">项目金额 {{ formatCurrency(displayTotal) }}</el-tag>
          <el-tag v-if="isRefund && refundedDisplayTotal > 0" type="warning">已退 {{ formatCurrency(refundedDisplayTotal) }}</el-tag>
        </div>
      </div>
      <el-table :data="displayBills" empty-text="暂无费用项目" class="billing-table" stripe>
        <el-table-column label="账单" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="bill-main">
              <strong>#{{ row.id }}</strong>
              <span>{{ compactBillNo(row.billNo) }}</span>
            </div>
            <p class="bill-sub">患者 ID {{ row.patientId }}</p>
          </template>
        </el-table-column>
        <el-table-column label="类型 / 状态" width="160">
          <template #default="{ row }">
            <div class="tag-stack">
              <el-tag effect="plain">{{ businessTypeText(row.businessType) }}</el-tag>
              <el-tag :type="tagType(row.status)">{{ paymentStatusText(row.status) }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="项目" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="bill-main">
              <strong>{{ row.itemName || '-' }}</strong>
              <span>{{ row.departmentName || '未标注科室' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="180">
          <template #default="{ row }">
            <div class="amount-stack">
              <strong>{{ formatCurrency(billAmount(row)) }}</strong>
              <span>已收 {{ formatCurrency(row.paidAmount) }}</span>
              <span v-if="Number(row.refundedAmount || 0) > 0">已退 {{ formatCurrency(row.refundedAmount) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="开立时间" min-width="170" show-overflow-tooltip>
          <template #default="{ row }">{{ row.createdAt || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="245" fixed="right">
          <template #default="{ row }">
            <div class="bill-actions-cell">
              <el-button size="small" plain @click="openBillDetail(row)">详情</el-button>
              <el-button v-if="!isReadOnly && row.status === 'UNPAID'" size="small" type="primary" :icon="Coin" :loading="billingAction === `pay-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy" @click="paySingleBill(row)">缴费</el-button>
              <el-button v-if="!isReadOnly && row.status === 'PAID'" size="small" type="warning" :icon="Money" :loading="billingAction === `refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy" @click="refundBill(row)">申请退费</el-button>
              <el-button v-if="!isReadOnly && row.status === 'REFUNDING'" size="small" type="warning" plain disabled>待复核</el-button>
              <el-button v-if="!isReadOnly && (row.status === 'PAID' || row.status === 'REFUNDED')" size="small" :icon="Printer" :loading="billingAction === `invoice-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy" @click="issueInvoice(row)">开票</el-button>
              <el-button v-if="!isReadOnly && row.businessType === 'REGISTRATION' && row.status !== 'CANCELLED' && row.status !== 'REFUNDED'" size="small" type="danger" :loading="billingAction === `cancel-${row.registrationId || row.businessId}`" :disabled="Boolean(billingAction) || workflow.busy" @click="cancelRegistration(row)">退号</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section v-if="filteredRefundRecords.length" class="surface section">
      <h2 class="section-title">退费复核与异常关闭</h2>
      <DataTable
        :rows="filteredRefundRecords"
        :columns="[
          { prop: 'id', label: '退费ID', width: 90 },
          { prop: 'refundNo', label: '退费单号' },
          { prop: 'chargeBillId', label: '账单ID', width: 100 },
          { prop: 'amount', label: '金额', width: 100 },
          { prop: 'reason', label: '申请原因' },
          { prop: 'rejectReason', label: '拒绝原因' },
          { prop: 'manualCloseReason', label: '关闭原因' },
          { prop: 'appliedAt', label: '申请时间' }
        ]"
      >
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 'SUCCEEDED' ? 'success' : row.status === 'FAILED' ? 'danger' : row.status === 'REJECTED' ? 'warning' : 'info'">
              {{ refundStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="!isReadOnly" label="复核/关闭" width="370" fixed="right">
          <template #default="{ row }">
            <el-button size="small" plain @click="openRefundDetail(row)">详情</el-button>
            <el-button size="small" type="success" :loading="billingAction === `approve-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || !['APPLIED', 'PROCESSING'].includes(row.status)" @click="approveRefund(row)">通过</el-button>
            <el-button size="small" type="warning" plain :loading="billingAction === `reject-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || !['APPLIED', 'PROCESSING'].includes(row.status)" @click="rejectRefund(row)">拒绝</el-button>
            <el-button size="small" type="danger" plain :loading="billingAction === `fail-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || !['APPLIED', 'PROCESSING'].includes(row.status)" @click="simulateRefundFailure(row)">模拟失败</el-button>
            <el-button size="small" type="primary" plain :loading="billingAction === `manual-close-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || row.status !== 'FAILED'" @click="manualCloseRefund(row)">人工关闭</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section v-if="filteredInvoices.length" class="surface section">
      <h2 class="section-title">发票记录</h2>
      <DataTable
        :rows="filteredInvoices"
        :columns="[
          { prop: 'id', label: '发票ID', width: 90 },
          { prop: 'invoiceNo', label: '发票号' },
          { prop: 'chargeBillId', label: '账单ID', width: 100 },
          { prop: 'invoiceAmount', label: '金额', width: 100 },
          { prop: 'status', label: '状态', width: 100, formatter: (_row, _column, value) => invoiceStatusText(value) },
          { prop: 'printedCount', label: '打印次数', width: 100 },
          { prop: 'issuedAt', label: '开票时间' }
        ]"
      >
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button size="small" plain @click="openInvoiceDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section v-if="isRecords && settlements.length && !hasScopedBillQuery" class="surface section">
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
          { prop: 'status', label: '状态', formatter: (_row, _column, value) => settlementStatusText(value) },
          { prop: 'confirmedAt', label: '确认时间' }
        ]"
      >
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button size="small" plain @click="openSettlementDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <EvidenceDrawer
      v-model="detailVisible"
      :title="detailTitle"
      :subtitle="detailSubtitle"
      :summary="detailSummary"
      :timeline="detailTimeline"
      :sections="detailSections"
      :evidence="detailEvidence"
      :raw="detailRaw"
    />
  </div>
</template>

<style scoped>
.section-head,
.billing-hero,
.billing-actions,
.billing-tag-row {
  align-items: center;
  display: flex;
}

.section-head,
.billing-hero {
  justify-content: space-between;
  gap: 16px;
}

.billing-hero {
  background:
    linear-gradient(120deg, rgba(255, 255, 255, 0.96), rgba(248, 251, 255, 0.9)),
    radial-gradient(circle at 92% 18%, rgba(0, 122, 255, 0.08), transparent 34%);
}

.billing-eyebrow {
  margin: 0 0 6px;
  color: #168267;
  font-size: 13px;
  font-weight: 800;
}

.billing-subtitle {
  margin: 8px 0 0;
  color: #6b7280;
  font-size: 14px;
}

.billing-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(118px, 1fr));
  gap: 10px;
  min-width: min(620px, 100%);
}

.billing-metrics > div {
  padding: 13px 14px;
  border: 1px solid rgba(229, 234, 242, 0.9);
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.74);
}

.billing-metrics span,
.bill-sub,
.amount-stack span {
  color: #6b7280;
  font-size: 12px;
}

.billing-metrics strong {
  display: block;
  margin-top: 5px;
  color: #1f2937;
  font-size: 18px;
}

.billing-filter-panel {
  display: grid;
  gap: 14px;
}

.billing-filter-grid {
  display: grid;
  grid-template-columns: minmax(140px, 0.8fr) minmax(140px, 0.8fr) minmax(140px, 0.8fr) minmax(260px, 1.4fr) minmax(220px, 1.2fr);
  gap: 12px;
}

.billing-filter-grid :deep(.el-input),
.billing-filter-grid :deep(.el-input-number),
.billing-filter-grid :deep(.el-select),
.billing-filter-grid :deep(.el-date-editor) {
  width: 100%;
}

.billing-actions,
.billing-tag-row,
.bill-actions-cell {
  flex-wrap: wrap;
  gap: 8px;
}

.billing-actions :deep(.el-button),
.bill-actions-cell :deep(.el-button) {
  margin-left: 0;
}

.billing-table {
  margin-top: 14px;
}

.bill-main,
.amount-stack,
.tag-stack {
  display: grid;
  gap: 5px;
}

.bill-main strong,
.amount-stack strong {
  color: #1f2937;
  font-size: 14px;
}

.bill-main span {
  color: #6b7280;
  font-size: 12px;
}

.bill-sub {
  margin: 5px 0 0;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}

@media (max-width: 1200px) {
  .billing-hero {
    align-items: stretch;
    flex-direction: column;
  }

  .billing-filter-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .billing-filter-grid,
  .billing-metrics {
    grid-template-columns: 1fr;
  }
}
</style>
