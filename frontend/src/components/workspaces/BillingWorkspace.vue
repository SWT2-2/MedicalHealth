<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { Coin, Money, Printer, Refresh, Wallet } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import dayjs from "dayjs";
import { billingApi, patientApi, registrationApi } from "../../api/services";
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
const canQueryBilling = computed(() => Boolean(workflow.patientToken) || ["CASHIER", "ADMIN", "ROOT", "DOCTOR"].includes(auth.role));
const canQuerySettlements = computed(() => ["CASHIER", "ADMIN", "ROOT"].includes(auth.role));
const latestInvoices = ref<InvoiceRecord[]>([]);
const refundRecords = ref<RefundRecord[]>([]);
const settlements = ref<SettlementRecord[]>([]);
const billingAction = ref("");
const evidence = ref<string[]>([]);
const coordinationItems = ref<string[]>([]);
const resolvedKeywordPatientId = ref<number | undefined>();
const resolvedKeywordLabel = ref("");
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
  if (keyword && resolvedKeywordPatientId.value) return workflow.bills;
  if (!keyword) return workflow.bills;
  return workflow.bills.filter((bill) => {
    const haystack = [
      bill.id,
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
const billPage = ref(1);
const billPageSize = ref(15);
const visibleDisplayBills = computed(() => {
  const start = (billPage.value - 1) * billPageSize.value;
  return displayBills.value.slice(start, start + billPageSize.value);
});
const visibleSettlements = computed(() => hasScopedBillQuery.value ? settlements.value : settlements.value.slice(0, 24));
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
  || resolvedKeywordPatientId.value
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
    resolvedKeywordPatientId.value ? `患者 ${resolvedKeywordLabel.value || `#${resolvedKeywordPatientId.value}`}` : "",
    query.patientKeyword.trim() ? `关键字 ${query.patientKeyword.trim()}` : "",
    query.status ? `状态 ${paymentStatusText(query.status)}` : "",
    query.businessType ? `类型 ${businessTypeText(query.businessType)}` : ""
  ].filter(Boolean);
  return conditions.length
    ? `当前为${pageSummaryTitle.value}视图，已按 ${conditions.join("、")} 筛选，未锁定单一患者档案。`
    : `当前为${pageSummaryTitle.value}视图，未锁定单一患者档案。`;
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

function visibleBillLabel(row: ChargeBill) {
  return `费用单 #${row.id}`;
}

function visibleBillId(value?: number) {
  return value ? `#${value}` : "-";
}

function visibleRefundLabel(row: RefundRecord) {
  return `退费单 #${row.id}`;
}

function visibleInvoiceLabel(row: InvoiceRecord) {
  return row.invoiceNo ? `发票 ${row.invoiceNo}` : `发票 #${row.id}`;
}

function formatDateTime(value?: string) {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 16);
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
  const registrationRef = row.registrationId || (row.businessType === "REGISTRATION" ? row.businessId : undefined);
  const orderRef = row.medicalOrderId || (row.businessType !== "REGISTRATION" ? row.businessId : undefined);
  openEvidenceDetail({
    title: visibleBillLabel(row),
    subtitle: "收费、退费、发票和业务关联证据",
    summary: [
      { label: "费用单", value: `#${row.id}` },
      { label: "患者档案", value: row.patientId ? "已关联" : "未关联" },
      { label: "业务类型", value: businessTypeText(row.businessType) },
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
          `关联挂号：${registrationRef || "-"}，关联就诊：${row.visitCaseId || "-"}，关联医嘱：${orderRef || "-"}`,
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
    patientId: query.patientId || resolvedKeywordPatientId.value || undefined,
    status: query.status || undefined,
    businessType: query.businessType || undefined,
    dateFrom: query.dateRange?.[0],
    dateTo: query.dateRange?.[1]
  };
}

async function resolvePatientKeyword() {
  resolvedKeywordPatientId.value = undefined;
  resolvedKeywordLabel.value = "";
  const keyword = query.patientKeyword.trim();
  if (!keyword) return;
  const matches = await patientApi.search(keyword).catch(() => []);
  const exact = matches.find((item: any) => item.realName === keyword || item.phone === keyword || item.patientNo === keyword);
  const match = exact || matches[0];
  if (!match?.patientId) return;
  resolvedKeywordPatientId.value = Number(match.patientId);
  resolvedKeywordLabel.value = `${match.realName || "患者"}${match.patientNo ? `（${match.patientNo}）` : ""}`;
}

async function refresh() {
  if (isReadOnly.value && !canQueryBilling.value) {
    workflow.bills = [];
    latestInvoices.value = [];
    settlements.value = [];
    return;
  }
  await resolvePatientKeyword();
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
  if (isRecords.value && canQuerySettlements.value) {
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
      await ElMessageBox.confirm(
        "已支付挂号退号时，系统会自动发起对应账单的退费申请。\n提交后请在下方退费复核列表中审批退费，退款成功或失败会同步回挂号状态。",
        "已支付退号",
        { type: "warning", confirmButtonText: "确认退号", cancelButtonText: "取消" }
      );
      billingAction.value = `cancel-${registrationId}`;
      // The registration cancellation already applies the refund through billing; calling the
      // refund API here as well creates two pending refunds and the second call always conflicts.
      const cancelled = await workflow.run(() => registrationApi.cancel(registrationId, "窗口退号退费"));
      if (cancelled.status !== "CANCELLED"
        && cancelled.paymentStatus !== "REFUNDING"
        && cancelled.paymentStatus !== "CANCELLED") {
        throw new Error(`退费申请未提交，挂号当前状态 ${cancelled.status}/${cancelled.paymentStatus}，已记录补偿，请稍后重试`);
      }
      pushEvidence(`已支付退号已提交：registrationId=${cancelled.id}，status=${cancelled.status}，paymentStatus=${cancelled.paymentStatus}`);
      coordinationItems.value = Array.from(new Set([
        "已支付退号已进入退款流程：请在退费复核列表中通过、拒绝或人工关闭退款终态。",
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
  <div :class="['page', isReadOnly ? 'doctor-glass-page' : 'cashier-billing-page']">
    <section class="surface section billing-hero">
      <div>
        <p class="billing-eyebrow">{{ isReadOnly ? "医生诊疗" : "柜台业务" }}</p>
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
      <div class="billing-filter-head">
        <div>
          <span class="filter-kicker">检索条件</span>
          <strong>按患者、状态、类型或日期定位费用</strong>
        </div>
      </div>
      <div class="billing-filter-grid">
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

    <section class="surface section">
      <div class="section-head">
        <h2 class="section-title">费用项目</h2>
        <div class="billing-tag-row">
          <el-tag type="success">项目金额 {{ formatCurrency(displayTotal) }}</el-tag>
          <el-tag v-if="isRefund && refundedDisplayTotal > 0" type="warning">已退 {{ formatCurrency(refundedDisplayTotal) }}</el-tag>
          <el-tag type="info">共 {{ displayBills.length }} 条</el-tag>
        </div>
      </div>
      <el-table :data="visibleDisplayBills" empty-text="暂无费用项目" class="billing-table" stripe>
        <el-table-column label="账单" min-width="165" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="bill-main">
              <strong>{{ visibleBillLabel(row) }}</strong>
              <span>{{ businessTypeText(row.businessType) }}业务 · 流水已留存</span>
            </div>
            <p class="bill-sub">{{ row.patientId ? '患者档案已关联' : '未关联患者档案' }}</p>
          </template>
        </el-table-column>
        <el-table-column label="类型 / 状态" width="138">
          <template #default="{ row }">
            <div class="tag-stack">
              <el-tag effect="plain">{{ businessTypeText(row.businessType) }}</el-tag>
              <el-tag :type="tagType(row.status)">{{ paymentStatusText(row.status) }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="项目" min-width="170" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="bill-main">
              <strong>{{ row.itemName || '-' }}</strong>
              <span>{{ row.departmentName || '未标注科室' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="140">
          <template #default="{ row }">
            <div class="amount-stack">
              <strong>{{ formatCurrency(billAmount(row)) }}</strong>
              <span>已收 {{ formatCurrency(row.paidAmount) }}</span>
              <span v-if="Number(row.refundedAmount || 0) > 0">已退 {{ formatCurrency(row.refundedAmount) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="开立时间" width="145" show-overflow-tooltip>
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="252" fixed="right" align="center" class-name="billing-action-column">
          <template #default="{ row }">
            <div class="bill-actions-cell">
              <el-button class="bill-action bill-action-quiet" size="small" plain @click="openBillDetail(row)">详情</el-button>
              <el-button v-if="!isReadOnly && row.status === 'UNPAID'" class="bill-action bill-action-primary" size="small" type="primary" :icon="Coin" :loading="billingAction === `pay-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy" @click="paySingleBill(row)">缴费</el-button>
              <el-button v-if="!isReadOnly && row.status === 'PAID'" class="bill-action bill-action-warm" size="small" type="warning" :icon="Money" :loading="billingAction === `refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy" @click="refundBill(row)">申请退费</el-button>
              <el-button v-if="!isReadOnly && row.status === 'REFUNDING'" class="bill-action bill-action-muted" size="small" type="warning" plain disabled>待复核</el-button>
              <el-button v-if="!isReadOnly && (row.status === 'PAID' || row.status === 'REFUNDED')" class="bill-action bill-action-quiet" size="small" :icon="Printer" :loading="billingAction === `invoice-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy" @click="issueInvoice(row)">开票</el-button>
              <el-button v-if="!isReadOnly && row.businessType === 'REGISTRATION' && row.status !== 'CANCELLED' && row.status !== 'REFUNDED'" class="bill-action bill-action-danger" size="small" type="danger" :loading="billingAction === `cancel-${row.registrationId || row.businessId}`" :disabled="Boolean(billingAction) || workflow.busy" @click="cancelRegistration(row)">退号</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="displayBills.length > billPageSize" style="display:flex;justify-content:flex-end;margin-top:12px;">
        <el-pagination
          v-model:current-page="billPage"
          :page-size="billPageSize"
          :total="displayBills.length"
          layout="total, prev, pager, next"
          background
          small
        />
      </div>
    </section>

    <section v-if="isRefund && filteredRefundRecords.length" class="surface section">
      <h2 class="section-title">退费复核与异常关闭</h2>
      <DataTable
        :rows="filteredRefundRecords"
        :columns="[
          { prop: 'id', label: '退费单', width: 120, formatter: (row) => visibleRefundLabel(row) },
          { prop: 'chargeBillId', label: '费用单', width: 100, formatter: (_row, _column, value) => visibleBillId(value) },
          { prop: 'amount', label: '金额', width: 110, formatter: (_row, _column, value) => formatCurrency(value) },
          { prop: 'reason', label: '申请原因' },
          { prop: 'rejectReason', label: '拒绝原因' },
          { prop: 'manualCloseReason', label: '关闭原因' },
          { prop: 'appliedAt', label: '申请时间', formatter: (_row, _column, value) => formatDateTime(value) }
        ]"
      >
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 'SUCCEEDED' ? 'success' : row.status === 'FAILED' ? 'danger' : row.status === 'REJECTED' ? 'warning' : 'info'">
              {{ refundStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="!isReadOnly" label="复核/关闭" width="430" align="right" class-name="billing-action-column">
          <template #default="{ row }">
            <div class="review-actions-cell">
              <el-button class="bill-action bill-action-quiet" size="small" plain @click="openRefundDetail(row)">详情</el-button>
              <el-button class="bill-action bill-action-success" size="small" type="success" :loading="billingAction === `approve-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || !['APPLIED', 'PROCESSING'].includes(row.status)" @click="approveRefund(row)">通过</el-button>
              <el-button class="bill-action bill-action-warm-outline" size="small" type="warning" plain :loading="billingAction === `reject-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || !['APPLIED', 'PROCESSING'].includes(row.status)" @click="rejectRefund(row)">拒绝</el-button>
              <el-button class="bill-action bill-action-danger-outline" size="small" type="danger" plain :loading="billingAction === `fail-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || !['APPLIED', 'PROCESSING'].includes(row.status)" @click="simulateRefundFailure(row)">模拟失败</el-button>
              <el-button class="bill-action bill-action-primary-outline" size="small" type="primary" plain :loading="billingAction === `manual-close-refund-${row.id}`" :disabled="Boolean(billingAction) || workflow.busy || row.status !== 'FAILED'" @click="manualCloseRefund(row)">人工关闭</el-button>
            </div>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section v-if="filteredInvoices.length" class="surface section">
      <h2 class="section-title">发票记录</h2>
      <DataTable
        :rows="filteredInvoices"
        :columns="[
          { prop: 'id', label: '发票', formatter: (row) => visibleInvoiceLabel(row) },
          { prop: 'chargeBillId', label: '费用单', width: 100, formatter: (_row, _column, value) => visibleBillId(value) },
          { prop: 'invoiceAmount', label: '金额', width: 110, formatter: (_row, _column, value) => formatCurrency(value) },
          { prop: 'status', label: '状态', width: 100, formatter: (_row, _column, value) => invoiceStatusText(value) },
          { prop: 'printedCount', label: '打印次数', width: 100 },
          { prop: 'issuedAt', label: '开票时间', formatter: (_row, _column, value) => formatDateTime(value) }
        ]"
      >
        <el-table-column label="操作" width="120" align="right" class-name="billing-action-column">
          <template #default="{ row }">
            <div class="single-action-cell">
              <el-button class="bill-action bill-action-quiet" size="small" plain @click="openInvoiceDetail(row)">详情</el-button>
            </div>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section v-if="isRecords && settlements.length && !hasScopedBillQuery" class="surface section">
      <h2 class="section-title">日结记录</h2>
      <DataTable
        :rows="visibleSettlements"
        :columns="[
          { prop: 'id', label: '日结单', width: 100, formatter: (_row, _column, value) => `#${value}` },
          { prop: 'settlementDate', label: '日期', width: 120 },
          { prop: 'totalPaidAmount', label: '实收', formatter: (_row, _column, value) => formatCurrency(value) },
          { prop: 'totalRefundedAmount', label: '退费', formatter: (_row, _column, value) => formatCurrency(value) },
          { prop: 'totalInvoiceAmount', label: '发票金额', formatter: (_row, _column, value) => formatCurrency(value) },
          { prop: 'paymentCount', label: '收费笔数' },
          { prop: 'refundCount', label: '退费笔数' },
          { prop: 'invoiceCount', label: '发票数' },
          { prop: 'status', label: '状态', formatter: (_row, _column, value) => settlementStatusText(value) },
          { prop: 'confirmedAt', label: '确认时间', formatter: (_row, _column, value) => formatDateTime(value) }
        ]"
      >
        <el-table-column label="操作" width="120" align="right" class-name="billing-action-column">
          <template #default="{ row }">
            <div class="single-action-cell">
              <el-button class="bill-action bill-action-quiet" size="small" plain @click="openSettlementDetail(row)">详情</el-button>
            </div>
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
.cashier-billing-page {
  --cashier-ink: #1f2937;
  --cashier-muted: #72808d;
  --cashier-line: rgba(198, 214, 226, 0.72);
  --cashier-blue: #0f7fb0;
  --cashier-green: #248a3d;
}

.cashier-billing-page :deep(.surface),
.cashier-billing-page .surface {
  border-color: rgba(255, 255, 255, 0.94);
  border-radius: 24px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(250, 252, 253, 0.94));
  box-shadow: 0 14px 36px rgba(29, 49, 68, 0.055);
}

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
  min-height: 118px;
  background:
    radial-gradient(circle at 86% 18%, rgba(52, 199, 89, 0.065), transparent 28%),
    linear-gradient(120deg, rgba(255, 255, 255, 0.98), rgba(247, 251, 253, 0.93));
}

.billing-eyebrow {
  margin: 0 0 6px;
  color: #168267;
  font-size: 12px;
  font-weight: 850;
}

.billing-subtitle {
  margin: 8px 0 0;
  max-width: 560px;
  color: var(--cashier-muted, #6b7280);
  font-size: 14px;
  line-height: 1.7;
}

.billing-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(116px, 1fr));
  gap: 10px;
  min-width: min(620px, 100%);
}

.billing-metrics > div {
  min-height: 72px;
  padding: 13px 14px;
  border: 1px solid rgba(206, 220, 230, 0.74);
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.78);
  box-shadow: 0 10px 22px rgba(29, 49, 68, 0.035);
}

.billing-metrics span,
.bill-sub,
.amount-stack span {
  color: var(--cashier-muted, #6b7280);
  font-size: 12px;
}

.billing-metrics strong {
  display: block;
  margin-top: 5px;
  color: var(--cashier-ink, #1f2937);
  font-size: 19px;
  letter-spacing: 0;
}

.billing-filter-panel {
  display: grid;
  gap: 12px;
  padding-top: 16px;
  padding-bottom: 16px;
}

.billing-filter-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.billing-filter-head strong {
  color: var(--cashier-ink, #1f2937);
  font-size: 14px;
  font-weight: 850;
}

.filter-kicker {
  display: block;
  margin-bottom: 4px;
  color: #168267;
  font-size: 12px;
  font-weight: 850;
}

.billing-filter-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 10px;
}

.billing-filter-grid :deep(.el-input),
.billing-filter-grid :deep(.el-input-number),
.billing-filter-grid :deep(.el-select),
.billing-filter-grid :deep(.el-date-editor) {
  width: 100%;
}

.billing-filter-grid :deep(.el-date-editor) {
  grid-column: span 2;
}

.cashier-billing-page .billing-filter-grid :deep(.el-input__wrapper),
.cashier-billing-page .billing-filter-grid :deep(.el-select__wrapper),
.cashier-billing-page .billing-filter-grid :deep(.el-input-number .el-input__wrapper) {
  min-height: 42px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.82);
  box-shadow: 0 0 0 1px rgba(196, 211, 223, 0.78) inset;
}

.cashier-billing-page .billing-filter-grid :deep(.el-input__wrapper:hover),
.cashier-billing-page .billing-filter-grid :deep(.el-select__wrapper:hover),
.cashier-billing-page .billing-filter-grid :deep(.el-input-number .el-input__wrapper:hover) {
  box-shadow: 0 0 0 1px rgba(10, 132, 255, 0.22) inset;
}

.billing-actions,
.billing-tag-row {
  flex-wrap: wrap;
  gap: 8px;
}

.billing-actions :deep(.el-button),
.bill-actions-cell :deep(.el-button),
.review-actions-cell :deep(.el-button),
.single-action-cell :deep(.el-button) {
  margin-left: 0;
}

.billing-actions :deep(.el-button) {
  min-height: 40px;
  border-radius: 12px;
  font-weight: 800;
}

.billing-context-section {
  padding: 0;
}

.billing-context-card {
  border-radius: 22px;
  background:
    radial-gradient(circle at 100% 0%, rgba(10, 132, 255, 0.06), transparent 32%),
    linear-gradient(135deg, rgba(255, 255, 255, 0.98), rgba(247, 251, 253, 0.94));
  padding: 20px 24px;
}

.billing-context-card span {
  color: #168267;
  display: block;
  font-size: 12px;
  font-weight: 850;
  margin-bottom: 6px;
}

.billing-context-card strong {
  color: var(--cashier-ink, #1f2937);
  display: block;
  font-size: 18px;
  font-weight: 850;
  margin-bottom: 8px;
}

.billing-context-card p {
  color: var(--cashier-muted, #6b7280);
  font-size: 14px;
  line-height: 1.7;
  margin: 0;
}

.billing-table {
  margin-top: 14px;
}

.cashier-billing-page .billing-table {
  overflow: hidden;
  border: 1px solid rgba(206, 220, 230, 0.62);
  border-radius: 18px;
  --el-table-header-bg-color: rgba(242, 247, 250, 0.92);
  --el-table-row-hover-bg-color: rgba(247, 251, 253, 0.92);
  --el-table-border-color: rgba(216, 226, 235, 0.72);
}

.cashier-billing-page .billing-table :deep(th.el-table__cell) {
  color: #7b8794;
  font-weight: 850;
}

.cashier-billing-page .billing-table :deep(td.el-table__cell) {
  padding: 14px 0;
}

.bill-main,
.amount-stack,
.tag-stack {
  display: grid;
  gap: 5px;
}

.bill-main strong,
.amount-stack strong {
  color: var(--cashier-ink, #1f2937);
  font-size: 14px;
}

.bill-main span {
  color: #6b7280;
  font-size: 12px;
}

.bill-sub {
  margin: 5px 0 0;
}

.cashier-billing-page :deep(.billing-action-column .cell) {
  padding-right: 14px;
  padding-left: 14px;
}

.bill-actions-cell {
  display: grid;
  grid-template-columns: repeat(2, minmax(72px, max-content));
  justify-content: center;
  align-items: center;
  gap: 7px;
}

.review-actions-cell {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
}

.single-action-cell {
  display: flex;
  justify-content: flex-end;
}

.bill-action {
  min-width: 66px;
  height: 30px;
  padding: 0 11px;
  border-radius: 10px;
  border-color: rgba(190, 204, 216, 0.92);
  background: linear-gradient(180deg, #ffffff, #f7fafc);
  color: #425466;
  font-size: 12px;
  font-weight: 850;
  letter-spacing: 0;
  box-shadow: 0 5px 12px rgba(28, 45, 61, 0.045);
  transition:
    transform 0.16s ease,
    border-color 0.16s ease,
    box-shadow 0.16s ease,
    background 0.16s ease;
}

.bill-action:hover,
.bill-action:focus {
  transform: translateY(-1px);
  border-color: rgba(15, 127, 176, 0.34);
  background: linear-gradient(180deg, #ffffff, #eef7fb);
  color: #0f6f9c;
  box-shadow: 0 8px 18px rgba(28, 45, 61, 0.085);
}

.bill-action :deep(.el-icon) {
  margin-right: 4px;
}

.bill-action-primary {
  min-width: 76px;
  border-color: rgba(15, 127, 176, 0.62) !important;
  background: linear-gradient(180deg, #1594c6, #0f7fb0) !important;
  color: #fff !important;
  box-shadow: 0 9px 18px rgba(15, 127, 176, 0.18);
}

.bill-action-success {
  border-color: rgba(36, 138, 61, 0.52) !important;
  background: linear-gradient(180deg, #35a759, #248a3d) !important;
  color: #fff !important;
  box-shadow: 0 9px 18px rgba(36, 138, 61, 0.16);
}

.bill-action-warm {
  min-width: 92px;
  border-color: rgba(184, 119, 30, 0.32) !important;
  background: linear-gradient(180deg, #fffaf0, #f8ecd3) !important;
  color: #935f18 !important;
  box-shadow: 0 7px 16px rgba(184, 119, 30, 0.08);
}

.bill-action-danger {
  border-color: rgba(192, 71, 71, 0.3) !important;
  background: linear-gradient(180deg, #fffafa, #f9eeee) !important;
  color: #a43f3f !important;
  box-shadow: 0 7px 16px rgba(192, 71, 71, 0.08);
}

.bill-action-quiet,
.bill-action-muted,
.bill-action-primary-outline,
.bill-action-warm-outline,
.bill-action-danger-outline {
  background: rgba(255, 255, 255, 0.82) !important;
}

.bill-action-primary-outline {
  min-width: 82px;
  border-color: rgba(15, 127, 176, 0.26) !important;
  color: #0f6f9c !important;
}

.bill-action-warm-outline {
  border-color: rgba(184, 119, 30, 0.28) !important;
  color: #9a651b !important;
}

.bill-action-danger-outline {
  min-width: 82px;
  border-color: rgba(192, 71, 71, 0.28) !important;
  color: #a63c3c !important;
}

.bill-action-muted {
  min-width: 78px;
  color: #8a6d2f !important;
}

.bill-action.is-disabled,
.bill-action:disabled {
  transform: none;
  opacity: 0.55;
  box-shadow: none;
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

  .billing-filter-grid :deep(.el-date-editor) {
    grid-column: span 1;
  }
}
</style>
