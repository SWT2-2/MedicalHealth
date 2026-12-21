<script setup lang="ts">
import {
  computed,
  defineAsyncComponent,
  defineComponent,
  h,
  nextTick,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  watch
} from "vue";
import { useRoute } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  Bell,
  Calendar,
  ChatDotRound,
  CircleCheck,
  Close,
  Document,
  FirstAidKit,
  Location,
  Refresh,
  Tickets,
  Wallet
} from "@element-plus/icons-vue";
import { useAuthStore } from "../../stores/auth";
import { useNotificationStore } from "../../stores/notification";
import { useWorkflowStore } from "../../stores/workflow";
import type { ChargeBill, DispenseOrder, PrescriptionRecord, ScheduleItem } from "../../types";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";
import TriageAgentPanel from "../ai/TriageAgentPanel.vue";
import { buildPatientJourney, journeySignature, resolveActiveVisitCaseId } from "../navigation/patientJourney";
import { floorLabel, NAV_NODE_MAP } from "../navigation/pumchModel";
import { useHospitalNavigation } from "../navigation/useHospitalNavigation";
import {
  getOrCreateSyncCode,
  navLiveSnapshot,
  writeCompanionSnapshot,
  type CompanionSnapshot
} from "../navigation/companionSnapshot";

const NavPanelLoading = defineComponent({
  name: "NavPanelLoading",
  setup() {
    return () => h("div", { class: "nav-panel-loading", role: "status" }, "正在加载院内 3D 导航…");
  }
});

const SmartNavigationPanel = defineAsyncComponent({
  loader: () => import("../navigation/SmartNavigationPanel.vue"),
  loadingComponent: NavPanelLoading,
  delay: 150,
  timeout: 20000
});

const auth = useAuthStore();
const route = useRoute();
const notifications = useNotificationStore();
const workflow = useWorkflowStore();
const { navState, openNavigation, clearFocus, closeNavigation, resetNavProgress } = useHospitalNavigation();
const activeTab = ref("triage");
const tabsAnchorRef = ref<HTMLElement | null>(null);
const streamText = computed(() => workflow.patientStreamText);
const refreshing = ref(false);
const patientAction = ref("");
const detailVisible = ref(false);
const detailTitle = ref("详情");
const detailSubtitle = ref("");
const detailSummary = ref<EvidenceDetailItem[]>([]);
const detailTimeline = ref<EvidenceTimelineItem[]>([]);
const detailSections = ref<EvidenceSection[]>([]);
const detailEvidence = ref<string[]>([]);
const detailRaw = ref<unknown>();
const billDetailVisible = ref(false);
const currentBillDetail = ref<ChargeBill | null>(null);
const MOBILE_PHONE_PATTERN = /^1[3-9]\d{9}$/;

const triageForm = reactive({
  chiefComplaint: "",
  symptomDescription: "",
  medicalHistory: "",
  visitPurpose: ""
});

const unpaidBills = computed(() => workflow.bills.filter((bill) => bill.status === "UNPAID"));
const paidBills = computed(() => workflow.bills.filter((bill) => bill.status === "PAID"));
const hasArchivedRecord = computed(() => workflow.medicalRecords.some((item) => String(item.status).toUpperCase() === "ARCHIVED"));

const activeNavVisitCaseId = computed(() =>
  resolveActiveVisitCaseId(
    workflow.registration,
    workflow.registrations,
    workflow.visitCase,
    workflow.visitOverviews
  )
);

const activeNavRegistrationId = computed(() => {
  const latest = [workflow.registration, ...workflow.registrations]
    .filter((item): item is NonNullable<typeof item> => Boolean(item))
    .sort((a, b) => (b.id ?? 0) - (a.id ?? 0))[0];
  if (!latest || String(latest.status || "").toUpperCase() === "CANCELLED") return null;
  return latest.id ?? null;
});

const navJourney = computed(() =>
  buildPatientJourney(
    {
      triageDepartment:
        workflow.triage?.recommendedDepartmentName ||
        workflow.triage?.departmentName ||
        workflow.triage?.department ||
        workflow.triage?.recommendedDepartment,
      registration: workflow.registration,
      registrations: workflow.registrations,
      bills: workflow.bills,
      examTasks: workflow.examTasks,
      labTasks: workflow.labTasks,
      treatmentTasks: workflow.treatmentTasks,
      prescriptions: workflow.prescriptions,
      dispenseOrders: workflow.dispenseOrders,
      hasArchivedRecord: hasArchivedRecord.value,
      visitCaseId: activeNavVisitCaseId.value,
      visitOverviews: workflow.visitOverviews
    },
    new Set(navState.completedNodeIds),
    false
  )
);

const navNextDestination = computed(() => {
  const first = navJourney.value.pendingTasks[0];
  if (!first) return "1F 东门出口 · 就诊已完成";
  const node = NAV_NODE_MAP[first.navTargetNodeId || first.nodeId];
  const fl = node ? floorLabel(node.floor) : "1F";
  const rawLabel = (first.customLabel || node?.shortName || "门诊大厅").trim();
  return rawLabel.startsWith(fl) ? rawLabel : `${fl} ${rawLabel}`;
});

const COMPANION_BROADCAST_DEBOUNCE_MS = 1000;
let companionBroadcastTimer: ReturnType<typeof setTimeout> | null = null;
let lastCompanionBroadcastKey = "";

function companionNowLabel(): string {
  return new Date().toLocaleTimeString("zh-CN", { hour12: false });
}

function fallbackCompanionEtaMinutes(): number {
  const pendingCount = navJourney.value.pendingTasks.length;
  return pendingCount > 0 ? Math.max(1, pendingCount * 4) : 0;
}

function buildLiveCompanionSnapshot(): CompanionSnapshot {
  const journey = navJourney.value;
  const currentFloor = NAV_NODE_MAP[navState.currentNodeId]?.floor ?? 1;
  const planMatchesCurrentJourney =
    Boolean(navLiveSnapshot.journeySignature) &&
    navLiveSnapshot.journeySignature === journeySignature(journey);
  if (planMatchesCurrentJourney) {
    return {
      code: getOrCreateSyncCode("live"),
      stageBadge: navLiveSnapshot.stageBadge || journey.stageBadge,
      currentFloor:
        typeof navLiveSnapshot.currentFloor === "number" && Number.isFinite(navLiveSnapshot.currentFloor)
          ? navLiveSnapshot.currentFloor
          : currentFloor,
      nextStopLabel: navLiveSnapshot.nextStopLabel || navNextDestination.value,
      etaMinutes:
        typeof navLiveSnapshot.etaMinutes === "number" && Number.isFinite(navLiveSnapshot.etaMinutes)
          ? navLiveSnapshot.etaMinutes
          : fallbackCompanionEtaMinutes(),
      modeLabel: navLiveSnapshot.modeLabel || "智能导航 · 全程陪同",
      updatedAt: companionNowLabel(),
      scope: "live"
    };
  }
  return {
    code: getOrCreateSyncCode("live"),
    stageBadge: journey.stageBadge,
    currentFloor,
    nextStopLabel: navNextDestination.value,
    etaMinutes: fallbackCompanionEtaMinutes(),
    modeLabel: "标准导航 · 全程陪同",
    updatedAt: companionNowLabel(),
    scope: "live"
  };
}

const liveCompanionSnapshot = computed<CompanionSnapshot>(() => buildLiveCompanionSnapshot());

// Always-on, debounced companion sync. A matching AI live snapshot keeps the
// panel's more precise plan; otherwise we fall back to the live journey state.
watch(
  liveCompanionSnapshot,
  () => {
    if (companionBroadcastTimer) clearTimeout(companionBroadcastTimer);
    companionBroadcastTimer = setTimeout(() => {
      companionBroadcastTimer = null;
      const snapshot = buildLiveCompanionSnapshot();
      const valueKey = [
        snapshot.code,
        snapshot.stageBadge,
        snapshot.currentFloor,
        snapshot.nextStopLabel,
        snapshot.etaMinutes,
        snapshot.modeLabel,
        snapshot.scope || ""
      ].join("|");
      if (valueKey === lastCompanionBroadcastKey) return;
      lastCompanionBroadcastKey = valueKey;
      writeCompanionSnapshot(snapshot, "medicalhealth-twin-sync");
    }, COMPANION_BROADCAST_DEBOUNCE_MS);
  },
  { immediate: true }
);

async function scrollToTabs() {
  await nextTick();
  tabsAnchorRef.value?.scrollIntoView({ behavior: "smooth", block: "start" });
}

function handleNavJumpTab(tab: "triage" | "register" | "queue" | "billing" | "medicine" | "record") {
  activeTab.value = tab;
  scrollToTabs();
}
const recommendedDoctors = computed(() => workflow.triage?.recommendedDoctors || []);
const hasTriage = computed(() => Boolean(workflow.triage?.sessionId || workflow.triage?.departmentName || workflow.triage?.department || workflow.triage?.reason || workflow.triage?.summary));
const recommendedDoctorsText = computed(() => recommendedDoctors.value
  .map((doctor: any) => doctor.doctorName || doctor.name || doctor.title || "")
  .filter(Boolean)
  .join("、") || "暂无指定医生");
const triageStatusText = computed(() => formatAiStatus(
  workflow.triage?.aiCallStatus || workflow.triage?.aiStatus || workflow.triage?.status,
  hasTriage.value
));
const streamStatusText = computed(() => formatAiStatus(workflow.patientStreamStatus, Boolean(streamText.value)));
const triageEvidenceText = computed(() => {
  const parts = [
    workflow.triage ? "AI 分诊建议已生成，需由医生最终确认" : "",
    workflow.triageStreamSessionNo ? "流式就诊说明已生成" : ""
  ].filter(Boolean);
  return parts.join(" · ");
});
const registrationPaymentText = computed(() => {
  if (!workflow.registration && !workflow.registrations.length) return "未挂号";
  return formatPaymentStatus((workflow.registration || workflow.registrations[0])?.paymentStatus);
});
const hasCareTasks = computed(() => Boolean(
  workflow.prescriptions.length
  || workflow.dispenseOrders.length
  || workflow.examTasks.length
  || workflow.labTasks.length
  || workflow.treatmentTasks.length
));
const careTaskCount = computed(() => (
  workflow.prescriptions.length
  + workflow.dispenseOrders.length
  + workflow.examTasks.length
  + workflow.labTasks.length
  + workflow.treatmentTasks.length
));

const selectedScheduleText = computed(() => {
  const schedule = workflow.selectedSchedule;
  if (!schedule) return "未选择排班";
  return `${schedule.departmentName} · ${schedule.doctorName} · ${schedule.scheduleDate} ${formatTimeSlot(schedule.timeSlot)}`;
});

const currentRegistration = computed(() => workflow.registration || workflow.registrations[0]);
const currentRegistrationStatus = computed(() => String(currentRegistration.value?.status || "").toUpperCase());
const currentRegistrationText = computed(() => {
  const item = currentRegistration.value;
  if (!item) return "";
  return [
    `${item.departmentName || "门诊"} · ${item.doctorName || "医生"}`,
    [item.appointmentDate, formatTimeSlot(item.timeSlot)].filter(Boolean).join(" "),
    registrationStatusText(item),
    formatPaymentStatus(item.paymentStatus)
  ].filter(Boolean).join(" · ");
});
const currentQueueTicketId = computed(() => currentRegistration.value?.queueTicketId);
const currentQueueTicket = computed(() => workflow.queue.find((item) => Number(item.id) === currentQueueTicketId.value));
const TERMINAL_REGISTRATION_STATUSES = new Set(["COMPLETED", "CANCELLED", "DONE", "ARCHIVED"]);
const CANCELLABLE_REGISTRATION_STATUSES = new Set(["WAIT_PAY_BILL_PENDING", "WAITING_PAYMENT"]);
const completedRegistrationStatuses = new Set(["COMPLETED", "DONE", "ARCHIVED"]);

function wait(ms: number) {
  return new Promise((resolve) => window.setTimeout(resolve, ms));
}

const nextStepTitle = computed(() => {
  if (!workflow.registration && !workflow.registrations.length) return "选择推荐排班";
  const status = String(currentRegistration.value?.status || "").toUpperCase();
  if (completedRegistrationStatuses.has(status) || hasArchivedRecord.value) return "就诊已完成";
  if (status === "CANCELLED") return "挂号已取消";
  if (status === "IN_CONSULTATION") return "医生接诊中";
  if (unpaidBills.value.length) return "完成缴费";
  return currentQueueTicketId.value ? "查看候诊状态" : "等待系统生成候诊号";
});

const nextStepDescription = computed(() => {
  const ticket = currentQueueTicket.value?.ticketNo || currentQueueTicket.value?.no || currentQueueTicketId.value;
  const status = String(currentRegistration.value?.status || "").toUpperCase();
  if (!workflow.registration && !workflow.registrations.length) return "提交分诊后查询推荐科室排班并挂号。";
  if (completedRegistrationStatuses.has(status) || hasArchivedRecord.value) {
    return "挂号、候诊、诊疗、发药和病历归档已闭环，可在诊疗/病历标签查看详情。";
  }
  if (status === "CANCELLED") return "该挂号已取消，可重新选择排班并挂号。";
  if (status === "IN_CONSULTATION") return "医生已接诊，请按医生指引完成诊疗、检查检验、处置或取药。";
  if (unpaidBills.value.length) return "缴费后系统会尝试生成候诊队列。";
  if (ticket) return `当前候诊序号 ${ticket}，请留意叫号。`;
  return "缴费已完成，请等待候诊队列刷新。";
});

const portalActions = computed(() => [
  {
    key: "triage",
    label: "AI 问诊",
    caption: workflow.triage ? "建议已生成" : "症状预分诊",
    icon: ChatDotRound,
    done: Boolean(workflow.triage)
  },
  {
    key: "register",
    label: "挂号",
    caption: workflow.registration || workflow.registrations.length
      ? registrationStatusText(currentRegistration.value)
      : (workflow.selectedSchedule ? "已选择号源" : "推荐医生"),
    icon: Tickets,
    done: Boolean(workflow.registration || workflow.registrations.length)
  },
  {
    key: "queue",
    label: "候诊",
    caption: currentQueueTicketId.value
      ? (formatOrderStatus(currentQueueTicket.value?.status || currentRegistrationStatus.value) || "已生成候诊号")
      : "叫号状态",
    icon: Calendar,
    done: Boolean(currentQueueTicketId.value)
  },
  {
    key: "billing",
    label: "缴费",
    caption: unpaidBills.value.length
      ? `${unpaidBills.value.length} 笔待支付`
      : (workflow.bills.length ? "费用已处理" : "暂无费用"),
    icon: Wallet,
    done: workflow.bills.length > 0 && unpaidBills.value.length === 0
  },
  {
    key: "medicine",
    label: "诊疗",
    caption: hasCareTasks.value ? `${careTaskCount.value} 项记录` : "暂无医嘱",
    icon: FirstAidKit,
    done: hasCareTasks.value
  },
  {
    key: "record",
    label: "病历",
    caption: hasArchivedRecord.value ? "已归档" : "就诊记录",
    icon: Document,
    done: hasArchivedRecord.value
  },
  {
    key: "nav",
    label: "院内导航",
    caption: "3D 实景指路",
    icon: Location,
    done: false
  }
]);

function handlePortalAction(key: string) {
  if (key === "nav") {
    openNavigation();
    return;
  }
  activeTab.value = key;
  scrollToTabs();
}

function amount(bill: ChargeBill) {
  return Number(bill.totalAmount ?? bill.amount ?? 0).toFixed(2);
}

function billTitle(bill: ChargeBill) {
  const map: Record<string, string> = {
    REGISTRATION: "挂号费",
    MEDICAL_ORDER: "检查/检验/处置费",
    EXAMINATION: "检查费",
    LAB_TEST: "检验费",
    PRESCRIPTION: "处方费",
    TREATMENT: "处置费"
  };
  return map[bill.businessType] || bill.businessType || "费用";
}

function billDisplayTitle(bill: ChargeBill) {
  const title = billTitle(bill);
  const itemName = String(bill.itemName || "").trim();
  if (!itemName || itemName === title) return title;
  return `${title} · ${itemName}`;
}

function billInvoices(billId?: number) {
  return workflow.invoices.filter((invoice) => invoice.chargeBillId === billId);
}

function invoiceSummary(bill: ChargeBill) {
  const count = billInvoices(bill.id).length;
  if (!count) return "";
  return count === 1 ? "发票已开具" : `发票 ${count} 张`;
}

function billCardSubtitle(bill: ChargeBill) {
  const parts = [
    bill.departmentName,
    bill.createdAt ? `生成时间 ${formatDateTime(bill.createdAt)}` : "",
    bill.visitCaseId ? "已关联本次就诊" : ""
  ].filter(Boolean);
  return parts.join(" · ") || "线上门诊费用";
}

function formatDateTime(value?: string | number | Date) {
  if (!value) return "";
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) return String(value).replace("T", " ").slice(0, 16);
  const pad = (part: number) => String(part).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function formatDate(value?: string | number | Date) {
  if (!value) return "";
  const text = formatDateTime(value);
  return text ? text.slice(0, 10) : "";
}

function sanitizePatientText(value?: string) {
  if (!value) return "";
  const map: Record<string, string> = {
    LAB_TEST: "检验",
    EXAMINATION: "检查",
    TREATMENT: "处置",
    PRESCRIPTION: "处方",
    FINAL_RESULT_CONFIRMED: "结果已确认",
    FINAL_RESULT: "结果已回流",
    COMPLETED: "已完成",
    PAID: "已支付",
    ARCHIVED: "已归档",
    REGISTRATION: "挂号",
    BILLING: "收费",
    PAYMENT: "缴费",
    PHARMACY: "药房",
    MEDICAL_RECORD: "病历",
    MEDICAL_TECH: "检查检验",
    OUTPATIENT: "门诊"
  };
  const localized = Object.entries(map).reduce(
    (text, [key, label]) => text.replace(new RegExp(`\\b${key}\\b`, "g"), label),
    value
  );
  return localized
    .replace(/\s*(MR|RX|VIS|DP|PR|RF|PAY)[A-Za-z0-9-]+/g, "")
    .replace(/任务\s*#\d+/g, "任务")
    .replace(/发药单\s*#\d+/g, "发药记录")
    .replace(/费用单\s*#\d+/g, "费用记录")
    .replace(/:+/g, "：")
    .replace(/\s{2,}/g, " ")
    .trim();
}

function formatTimeSlot(slot?: string) {
  const map: Record<string, string> = {
    MORNING: "上午",
    AFTERNOON: "下午",
    EVENING: "夜诊"
  };
  return map[slot || ""] || slot || "";
}

function formatRagStatus(status?: string) {
  const map: Record<string, string> = {
    RAG_HIT: "已命中知识库",
    RAG_MISSED: "未命中知识库",
    RAG_UNAVAILABLE: "知识库暂不可用"
  };
  return map[status || ""] || status || "";
}

function formatPaymentStatus(status?: string) {
  const map: Record<string, string> = {
    UNPAID: "待支付",
    PAID: "已支付",
    SETTLED: "已结算",
    CANCELLED: "已取消",
    REFUNDING: "退款中",
    REFUNDED: "已退款"
  };
  return map[status || ""] || status || "待支付";
}

function isSystemNo(value?: string) {
  return /^(MR|RX|VIS|DP|PR|RF|PAY)[A-Za-z0-9-]+$/i.test(String(value || ""));
}

function formatOrderStatus(status?: string) {
  const map: Record<string, string> = {
    CREATED: "已创建",
    DRAFT: "待确认",
    PENDING: "待处理",
    WAITING: "候诊中",
    CALLED: "已叫号",
    SKIPPED: "已跳过",
    WAITING_PAYMENT: "待支付",
    UNPAID: "待支付",
    PAID: "已支付",
    ACCEPTED: "已接收",
    READY: "待执行",
    PREPARED: "已备药",
    IN_PROGRESS: "进行中",
    EXECUTING: "执行中",
    EXECUTED: "已执行",
    COMPLETED: "已完成",
    FINISHED: "已完成",
    REPORTED: "报告已出",
    FINAL_RESULT: "结果已回流",
    FINAL_RESULT_CONFIRMED: "结果已确认",
    CANCELLED: "已取消",
    CONFIRMED: "已确认",
    CONFIRMED_BOUND: "已完成审核",
    ORDER_CONFIRMED: "医嘱已确认",
    IN_CONSULTATION: "接诊中",
    TRIAGE_COMPLETED: "分诊已完成",
    DEGRADED_COMPLETED: "降级分诊已完成",
    BOUND_REGISTRATION: "已关联挂号",
    BOUND_VISIT: "已关联就诊",
    CLOSED: "已关闭",
    DISPENSE_PENDING: "待发药",
    PENDING_DISPENSE: "待发药",
    DISPENSED: "已发药",
    RETURN_REQUESTED: "退药复核中",
    RETURNED: "已退药",
    REJECTED: "已拒绝",
    FAILED: "失败",
    MANUAL_CLOSED: "人工关闭",
    REFUNDED: "已退款",
    PARTIALLY_REFUNDED: "部分退款",
    MANUAL_REQUIRED: "人工退药待处理",
    ARCHIVED: "已归档",
    NONE: "无",
    SAVED: "已保存"
  };
  return map[status || ""] || status || "";
}

function formatRiskLevel(status?: string) {
  const map: Record<string, string> = {
    LOW: "低风险",
    MEDIUM: "中风险",
    HIGH: "高风险",
    CRITICAL: "高危",
    UNKNOWN: "待评估"
  };
  return map[String(status || "").toUpperCase()] || status || "";
}

function formatDispenseStatus(status?: string) {
  const map: Record<string, string> = {
    WAITING: "待发药",
    PENDING: "待发药",
    DISPENSE_PENDING: "待发药",
    PENDING_DISPENSE: "待发药",
    PREPARING: "备药中",
    PREPARED: "已备药",
    DISPENSED: "已发药",
    RETURN_REQUESTED: "退药复核中",
    RETURNED: "已退药",
    REJECTED: "已拒绝",
    FAILED: "失败",
    MANUAL_CLOSED: "人工关闭"
  };
  return map[String(status || "").toUpperCase()] || formatOrderStatus(status);
}

function billTagType(status?: string) {
  if (status === "PAID" || status === "SETTLED") return "success";
  if (status === "REFUNDED") return "info";
  if (status === "REFUNDING") return "warning";
  if (status === "CANCELLED") return "info";
  return "warning";
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["PAID", "SETTLED", "SUCCEEDED", "DISPENSED", "RETURNED", "ARCHIVED", "COMPLETED", "FINISHED", "FINAL_RESULT_CONFIRMED"].includes(normalized)) {
    return "success";
  }
  if (["UNPAID", "WAITING_PAYMENT", "REFUNDING", "RETURN_REQUESTED", "SKIPPED", "MANUAL_CLOSED"].includes(normalized)) {
    return "warning";
  }
  if (["FAILED", "REJECTED", "CANCELLED"].includes(normalized)) return "danger";
  return "info";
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

function closeEvidenceDetail() {
  detailVisible.value = false;
}

function isEmptyDetailValue(value: unknown) {
  return value === undefined || value === null || String(value).trim() === "";
}

function stringifyDetailValue(value: unknown) {
  if (isEmptyDetailValue(value)) return "-";
  if (typeof value === "boolean") return value ? "是" : "否";
  if (typeof value === "number") return Number.isFinite(value) ? String(value) : "-";
  if (typeof value === "object") return JSON.stringify(value, null, 2);
  return String(value);
}

function detailItem(label: string, value: unknown, options: Partial<EvidenceDetailItem> = {}) {
  return isEmptyDetailValue(value) ? [] : [{ label, value, ...options }];
}

function taskConclusionText(item: any) {
  return item.finalResult?.conclusion || item.finalResult?.resultContent || item.executionSummary;
}

function hasSectionContent(section: EvidenceSection) {
  return Boolean(
    section.items?.length
    || section.records?.length
    || section.table
    || !isEmptyDetailValue(section.text)
  );
}

function billTimeline(bill: ChargeBill): EvidenceTimelineItem[] {
  const invoices = billInvoices(bill.id);
  return [
    {
      title: "费用单创建",
      status: formatOrderStatus("CREATED"),
      time: bill.createdAt,
      description: `业务类型 ${bill.businessType || "-"}，关联业务 ${bill.businessId || bill.medicalOrderId || "-"}。`,
      type: "info"
    },
    {
      title: "支付状态",
      status: formatPaymentStatus(bill.status),
      time: bill.paidAt,
      description: `应收 ￥${amount(bill)}，实收 ￥${Number(bill.paidAmount || 0).toFixed(2)}。`,
      type: timelineType(bill.status)
    },
    ...(Number(bill.refundedAmount || 0) > 0 ? [{
      title: "退款回写",
      status: "已退款",
      description: `已退金额 ￥${Number(bill.refundedAmount || 0).toFixed(2)}，患者端费用状态同步为 ${formatPaymentStatus(bill.status)}。`,
      type: "success" as const
    }] : []),
    ...(invoices.length ? [{
      title: "发票查看",
      status: "ISSUED",
      time: invoices[0].issuedAt,
      description: `发票 ${invoices.map((invoice) => invoice.invoiceNo).join("、")}，可在患者端查看，重打由收费员端完成。`,
      type: "success" as const
    }] : [])
  ];
}

function patientBillTimeline(bill: ChargeBill): EvidenceTimelineItem[] {
  const invoices = billInvoices(bill.id);
  return [
    {
      title: "费用生成",
      status: "已生成",
      time: bill.createdAt,
      description: bill.departmentName ? `${bill.departmentName} 已生成${billTitle(bill)}。` : `${billTitle(bill)}已生成。`,
      type: "info"
    },
    {
      title: "支付状态",
      status: formatPaymentStatus(bill.status),
      time: bill.paidAt,
      description: Number(bill.paidAmount || 0) > 0
        ? `已支付 ￥${Number(bill.paidAmount || 0).toFixed(2)}。`
        : `待支付 ￥${amount(bill)}。`,
      type: timelineType(bill.status)
    },
    ...(Number(bill.refundedAmount || 0) > 0 ? [{
      title: "退款状态",
      status: "已退款",
      description: `已退款 ￥${Number(bill.refundedAmount || 0).toFixed(2)}。`,
      type: "success" as const
    }] : []),
    ...(invoices.length ? [{
      title: "发票状态",
      status: "已开具",
      time: invoices[0].issuedAt,
      description: invoiceSummary(bill),
      type: "success" as const
    }] : [])
  ];
}

function taskTimeline(item: any, typeName: string): EvidenceTimelineItem[] {
  const normalized = String(item.status || "").toUpperCase();
  return [
    {
      title: `${typeName}任务创建`,
      status: formatOrderStatus("CREATED"),
      description: `医生已开立${typeName}项目：${item.itemName || "待确认项目"}。`,
      type: "info"
    },
    {
      title: "缴费与执行",
      status: formatOrderStatus(item.status) || item.status,
      description: item.executionSummary || "当前状态来自后端任务回显。",
      type: timelineType(normalized)
    },
    ...(item.finalResult ? [{
      title: "结果回流",
      status: formatOrderStatus("FINAL_RESULT_CONFIRMED"),
      description: item.finalResult.conclusion || item.finalResult.resultContent || "最终结果已回流医生端和患者端。",
      type: "success" as const
    }] : [])
  ];
}

function prescriptionTimeline(item: PrescriptionRecord): EvidenceTimelineItem[] {
  const paymentStatus = item.payment?.paymentStatus || (item.chargeBillId ? item.status : undefined);
  return [
    {
      title: "处方开立",
      status: formatOrderStatus(item.status) || item.status,
      description: `医生已确认处方，总金额 ￥${Number(item.totalAmount || 0).toFixed(2)}。`,
      type: timelineType(item.status)
    },
    ...(item.aiReview ? [{
      title: "AI 药事审核",
      status: formatOrderStatus(item.aiReview.reviewStatus) || item.aiReview.reviewStatus,
      time: formatDateTime(item.aiReview.reviewedAt || item.aiReview.boundAt),
      description: item.aiReview.medicationSuggestions || item.aiReview.interactionWarnings || "AI 审核记录已绑定。",
      type: timelineType(item.aiReview.reviewStatus)
    }] : []),
    ...(item.chargeBillId ? [{
      title: "费用关联",
      status: formatPaymentStatus(paymentStatus),
      time: formatDateTime(item.payment?.paidAt),
      description: `处方费用已同步，已付 ￥${Number(item.payment?.paidAmount || 0).toFixed(2)}。`,
      type: timelineType(paymentStatus)
    }] : []),
    ...(item.payment?.refundStatus && item.payment.refundStatus !== "NONE" ? [{
      title: "退费回写",
      status: formatOrderStatus(item.payment.refundStatus) || item.payment.refundStatus,
      time: formatDateTime(item.payment.refundedAt),
      description: `处方退费状态已同步，已退 ￥${Number(item.payment.refundedAmount || 0).toFixed(2)}。`,
      type: timelineType(item.payment.refundStatus)
    }] : [])
  ];
}

function dispenseTimeline(item: DispenseOrder): EvidenceTimelineItem[] {
  return [
    {
      title: "取药任务生成",
      status: formatOrderStatus("CREATED"),
      description: "药房已接收到处方取药任务。",
      type: "info"
    },
    ...(item.paidAt ? [{
      title: "支付确认",
      status: formatPaymentStatus("PAID"),
      time: formatDateTime(item.paidAt),
      description: `处方费用已支付，金额 ￥${Number(item.paidAmount || 0).toFixed(2)}。`,
      type: "success" as const
    }] : []),
    ...(item.preparedAt ? [{
      title: "药房备药",
      status: formatOrderStatus("PREPARED"),
      time: formatDateTime(item.preparedAt),
      description: "药房已完成备药。",
      type: "info" as const
    }] : []),
    {
      title: "发药状态",
      status: formatOrderStatus(item.status) || item.status,
      time: formatDateTime(item.dispensedAt),
      description: item.remarks || "药房发药状态已同步。",
      type: timelineType(item.status)
    },
    ...(item.returnStatus && item.returnStatus !== "NONE" ? [{
      title: "退药状态",
      status: formatOrderStatus(item.returnStatus) || item.returnStatus,
      description: "退药由药房申请、收费退款终态驱动，患者端同步展示。",
      type: timelineType(item.returnStatus)
    }] : [])
  ];
}

function openBillDetail(bill: ChargeBill) {
  currentBillDetail.value = bill;
  billDetailVisible.value = true;
}

function closeBillDetail() {
  billDetailVisible.value = false;
}

function openTaskDetail(item: any, typeName: string) {
  openEvidenceDetail({
    title: `${typeName}详情`,
    subtitle: "任务详情、执行摘要和结果回流证据",
    summary: [
      { label: "患者", value: item.patientName || workflow.patient.realName },
      { label: "项目", value: item.itemName, span: 2 },
      { label: "状态", value: formatOrderStatus(item.status) || item.status, tagType: timelineType(item.status) as any }
    ],
    timeline: taskTimeline(item, typeName),
    sections: [
      {
        title: "执行与结果明细",
        items: [
          { label: "执行摘要", value: item.executionSummary, span: 2 },
          { label: "结论", value: taskConclusionText(item), span: 2 }
        ],
        text: item.finalResult?.resultContent
      }
    ],
    raw: item
  });
}

function openPrescriptionDetail(item: PrescriptionRecord) {
  const statusText = formatOrderStatus(item.status) || item.status;
  const paymentText = prescriptionPaymentText(item);
  const summary: EvidenceDetailItem[] = [
    { label: "状态", value: statusText, tagType: timelineType(item.status) as any },
    ...(paymentText && paymentText !== statusText ? [{ label: "支付状态", value: paymentText, tagType: prescriptionPaymentTag(item) as any }] : []),
    { label: "总金额", value: `￥${Number(item.totalAmount || 0).toFixed(2)}` },
    ...detailItem("撤回原因", item.withdrawReason, { span: 2 }),
    ...detailItem("人工覆盖原因", item.manualOverrideReason, { span: 2 })
  ];
  const aiEvidenceItems: EvidenceDetailItem[] = [
    { label: "风险等级", value: formatRiskLevel(item.aiReview?.riskLevel) },
    { label: "相互作用", value: item.aiReview?.interactionWarnings, span: 2 },
    { label: "用药建议", value: item.aiReview?.medicationSuggestions, span: 2 },
    ...(item.payment?.refundStatus && item.payment.refundStatus !== "NONE"
      ? [{ label: "退费状态", value: formatOrderStatus(item.payment.refundStatus) || item.payment.refundStatus, span: 2 }]
      : [])
  ];
  openEvidenceDetail({
    title: "处方详情",
    subtitle: "处方明细、药事审核、缴费和退费证据",
    summary,
    timeline: prescriptionTimeline(item),
    sections: [
      {
        title: "药品明细",
        table: {
          title: "药品明细",
          rows: (item.items || []).map((row: any) => ({
            ...row,
            quantityDisplay: `${row.quantity ?? 0}${Number(row.drugId) >= 1101 && Number(row.drugId) <= 1116 ? " 袋" : ""}`
          })) as any[],
          columns: [
            { prop: "drugName", label: "药品" },
            { prop: "dosage", label: "规格/剂量" },
            { prop: "usageMethod", label: "用法" },
            { prop: "frequency", label: "频次" },
            { prop: "quantityDisplay", label: "数量/单位", width: 100 },
            { prop: "amount", label: "金额", width: 100 },
            { prop: "remarks", label: "备注" }
          ],
          emptyText: "暂无处方药品明细"
        }
      },
      {
        title: "AI 与支付证据",
        items: aiEvidenceItems
      }
    ],
    raw: item
  });
}

function openDispenseDetail(item: DispenseOrder) {
  openEvidenceDetail({
    title: "取药详情",
    subtitle: "取药、退药、退款和药品明细证据",
    summary: [
      { label: "患者", value: item.patientName || workflow.patient.realName },
      { label: "金额", value: `￥${Number(item.paidAmount || 0).toFixed(2)}` },
      { label: "发药状态", value: formatOrderStatus(item.status) || item.status, tagType: dispenseTagType(item) as any },
      { label: "退药状态", value: formatOrderStatus(item.returnStatus) || item.returnStatus || "无", tagType: dispenseTagType(item) as any }
    ],
    timeline: dispenseTimeline(item),
    sections: [{
      title: "发药药品明细",
      table: {
        title: "发药药品明细",
        rows: (item.items || []).map((row: any) => ({
          ...row,
          quantityDisplay: `${row.quantity ?? 0}${Number(row.drugId) >= 1101 && Number(row.drugId) <= 1116 ? " 袋" : ""}`
        })) as any[],
        columns: [
          { prop: "drugName", label: "药品" },
          { prop: "dosage", label: "规格/剂量" },
          { prop: "usageMethod", label: "用法" },
          { prop: "frequency", label: "频次" },
          { prop: "quantityDisplay", label: "数量/单位", width: 100 },
          { prop: "amount", label: "金额", width: 100 },
          { prop: "remarks", label: "备注" }
        ],
        emptyText: "暂无发药明细"
      }
    }],
    raw: item
  });
}

function isTerminalRecordTask(item: any, terminalStatuses: string[]) {
  return terminalStatuses.includes(String(item?.status || "").toUpperCase());
}

function terminalTaskRecord(prefix: string, tasks: any[], fallbackName: string, terminalStatuses: string[]) {
  const terminalTasks = tasks.filter((task) => isTerminalRecordTask(task, terminalStatuses));
  return terminalTasks.length
    ? `${prefix}：${terminalTasks.map((task) => `${task.itemName || fallbackName} ${formatOrderStatus(task.status) || task.status}`).join("，")}`
    : "";
}

function openRecordDetail(item: any) {
  const archivedRecord = String(item.status || "").toUpperCase() === "ARCHIVED";
  const sections: EvidenceSection[] = [
    {
      title: "病历正文",
      items: [
        { label: "主诉", value: item.chiefComplaint, span: 2 },
        { label: "现病史", value: sanitizePatientText(item.presentIllness || item.medicalRecordContent || item.content), span: 2 },
        { label: "既往史", value: sanitizePatientText(item.pastHistory), span: 2 },
        { label: "体格检查", value: sanitizePatientText(item.physicalExam), span: 2 },
        { label: "诊断结论", value: sanitizePatientText(item.diagnosis || item.diagnosisName), span: 2 }
      ]
    },
    {
      title: "检查检验与处置摘要",
      items: [
        { label: "辅助检查摘要", value: sanitizePatientText(item.auxiliaryExamSummary), span: 2 },
        { label: "处置/用药摘要", value: sanitizePatientText(item.treatmentSummary), span: 2 },
        { label: "治疗意见", value: sanitizePatientText(item.treatmentAdvice), span: 2 }
      ],
      records: [
        terminalTaskRecord("检查", workflow.examTasks, "检查项目", ["FINAL_RESULT_CONFIRMED"]),
        terminalTaskRecord("检验", workflow.labTasks, "检验项目", ["FINAL_RESULT_CONFIRMED"]),
        terminalTaskRecord("处置", workflow.treatmentTasks, "处置项目", ["COMPLETED"]),
        terminalTaskRecord("取药", workflow.dispenseOrders, "发药单", ["DISPENSED", "RETURNED", "PARTIAL_RETURNED"])
      ].filter(Boolean)
    }
  ];
  openEvidenceDetail({
    title: "电子病历详情",
    subtitle: "电子病历详情、诊断记录和归档证据",
    summary: [
      { label: "患者", value: item.patientName || workflow.patient.realName },
      { label: "状态", value: formatOrderStatus(item.status) || item.status, tagType: timelineType(item.status) as any },
      { label: "确认时间", value: formatDateTime(item.confirmedAt) || "-" },
      { label: "主诉", value: item.chiefComplaint, span: 2 },
      { label: "诊断", value: item.diagnosis || item.diagnosisName, span: 2 }
    ],
    timeline: [
      { title: "医生确认", status: formatOrderStatus("CONFIRMED"), time: formatDateTime(item.confirmedAt || item.createdAt), description: item.draftId ? "AI 草稿经医生编辑确认。" : "医生人工确认正式病历。", type: "info" },
      {
        title: archivedRecord ? "病历归档" : "归档状态",
        status: archivedRecord ? "已归档" : "未归档",
        time: archivedRecord ? formatDateTime(item.archivedAt || item.updatedAt) : undefined,
        description: archivedRecord ? "患者端已可查看归档病历。" : "正式病历已确认，待医生完成归档材料检查。",
        type: archivedRecord ? "success" : "warning"
      }
    ],
    sections,
    raw: item
  });
}

function openVisitDetail(item: any) {
  openEvidenceDetail({
    title: "就诊详情",
    subtitle: "就诊状态、医嘱数量和归档可见性证据",
    summary: [
      { label: "患者", value: item.patientName || workflow.patient.realName },
      { label: "科室", value: item.departmentName },
      { label: "医生", value: item.doctorName },
      { label: "日期", value: formatDate(item.appointmentDate) || item.appointmentDate },
      { label: "状态", value: formatOrderStatus(item.status) || item.status, tagType: timelineType(item.status) as any },
      { label: "初诊", value: item.hasInitialConsultation },
      { label: "诊断记录", value: `${item.diagnosisCount || 0} 条` },
      { label: "医嘱记录", value: `${item.orderCount || 0} 条` }
    ],
    timeline: [
      { title: "接诊建档", status: formatOrderStatus("IN_CONSULTATION"), description: "医生已接诊并建立本次就诊记录。", type: "info" },
      { title: "诊疗推进", status: formatOrderStatus(item.status) || item.status, description: `诊断 ${item.diagnosisCount || 0} 条，医嘱 ${item.orderCount || 0} 条。`, type: timelineType(item.status) },
      ...(String(item.status).toUpperCase() === "ARCHIVED" ? [{ title: "病历归档", status: formatOrderStatus("ARCHIVED"), description: "患者端已可查看归档病历。", type: "success" as const }] : [])
    ],
    raw: item
  });
}

function prescriptionPaymentText(item: PrescriptionRecord) {
  return formatPaymentStatus(item.payment?.paymentStatus || (item.chargeBillId ? item.status : undefined));
}

function prescriptionPaymentTag(item: PrescriptionRecord) {
  const status = item.payment?.paymentStatus || item.status;
  return status === "PAID" ? "success" : status === "UNPAID" ? "warning" : "info";
}

function dispenseTagType(item: DispenseOrder) {
  if (item.returnStatus === "MANUAL_REQUIRED") return "warning";
  if (item.returnStatus === "RETURNED") return "info";
  if (item.returnStatus === "RETURN_REQUESTED") return "warning";
  if (["REJECTED", "FAILED", "MANUAL_CLOSED"].includes(String(item.returnStatus || ""))) return "danger";
  return item.status === "DISPENSED" ? "success" : "warning";
}

function registrationStatusText(item: any) {
  if (item.compensationStatus === "PENDING") {
    return item.compensationAction === "CANCEL_UNPAID_CHARGE_BILL" ? "取消处理中" : "补偿处理中";
  }
  return formatOrderStatus(item.status) || item.status;
}

function visitDisplayTitle(item: any) {
  const date = formatDate(item.appointmentDate);
  return date ? `${date} 就诊记录` : "就诊记录";
}

function recordDisplayTitle(item: any) {
  const recordNo = String(item.recordNo || "").trim();
  if (recordNo && !isSystemNo(recordNo)) return recordNo;
  return "电子病历";
}

function formatNotificationContent(content?: string) {
  if (!content) return "暂无通知详情";
  return sanitizePatientText(content);
}

function canCancelRegistration(item: any) {
  const status = String(item.status || "").toUpperCase();
  return item.paymentStatus !== "PAID"
    && item.compensationStatus !== "PENDING"
    && CANCELLABLE_REGISTRATION_STATUSES.has(status);
}

function canRequestPaidRegistrationRefund(item: any) {
  const status = String(item.status || "").toUpperCase();
  return item.paymentStatus === "PAID"
    && !TERMINAL_REGISTRATION_STATUSES.has(status)
    && !["IN_CONSULTATION", "CALLED", "WAITING", "SKIPPED"].includes(status);
}

function formatUrgency(status?: string) {
  const map: Record<string, string> = {
    LOW: "低",
    MEDIUM: "中",
    HIGH: "高"
  };
  return map[status || ""] || status || "待评估";
}

function formatAiStatus(status: string | undefined, ready: boolean) {
  if (!ready) return "待提交";
  const map: Record<string, string> = {
    AI_COMPLETED: "AI 已完成",
    COMPLETED: "AI 已完成",
    SUCCEEDED: "AI 已完成",
    NOT_CALLED: "待调用",
    RUNNING: "生成中",
    TRIAGE_READY: "待分诊",
    TRIAGE_RUNNING: "分诊中",
    TRIAGE_COMPLETED: "AI 已完成",
    BOUND_REGISTRATION: "已关联挂号",
    BOUND_VISIT: "已关联就诊",
    DEGRADED: "降级生成",
    DEGRADED_COMPLETED: "降级生成",
    FALLBACK: "降级生成",
    DISABLED: "AI 未启用",
    FAILED: "AI 调用失败"
  };
  return map[status || ""] || "已生成";
}

async function handleAgentRegistered() {
  await refreshAll();
  activeTab.value = "register";
}

function selectSchedule(schedule: ScheduleItem) {
  workflow.selectedSchedule = schedule;
  ElMessage.success("已选择可挂号排班");
}

async function refreshAll() {
  refreshing.value = true;
  try {
    if (auth.role === "PATIENT" && auth.token && !workflow.patientToken) {
      workflow.syncPatientSession(auth.token);
    }
    await Promise.allSettled([
      workflow.refreshPatientDashboard(),
      notifications.loadLatest(20, workflow.patientToken || (auth.role === "PATIENT" ? auth.token : undefined))
    ]);
  } finally {
    refreshing.value = false;
  }
}

async function withPatientAction<T>(key: string, action: () => Promise<T>): Promise<T | undefined> {
  if (patientAction.value || workflow.busy) {
    ElMessage.warning("患者端操作正在处理中，请勿重复提交");
    return undefined;
  }
  patientAction.value = key;
  try {
    return await action();
  } catch (error) {
    if (error === "cancel") return undefined;
    const message = error instanceof Error && error.message ? error.message : "操作失败";
    ElMessage.error(message);
    return undefined;
  } finally {
    patientAction.value = "";
  }
}

async function runTriage() {
  await withPatientAction("triage", async () => {
    await workflow.triageConsult({ ...triageForm });
    await wait(10000);
    await workflow.loadSchedules();
    activeTab.value = "register";
  });
}

async function loadSchedules(doctorProfileId?: number) {
  await workflow.loadSchedules(true, doctorProfileId);
  activeTab.value = "register";
}

async function createRegistration() {
  if (!workflow.selectedSchedule) {
    ElMessage.warning("请先选择可用排班");
    return;
  }
  await withPatientAction("registration", async () => {
    await ElMessageBox.confirm(
      `确认线上挂号？\n号源：${selectedScheduleText.value}\n挂号后需完成缴费才能进入候诊队列。`,
      "确认线上挂号",
      { type: "warning", confirmButtonText: "确认挂号", cancelButtonText: "取消" }
    );
    await workflow.createRegistration();
    await workflow.refreshPatientDashboard();
    activeTab.value = "queue";
  });
}

async function payBill(bill: ChargeBill) {
  await withPatientAction(`pay-${bill.id}`, async () => {
    await ElMessageBox.confirm(`确认支付 ${billTitle(bill)} ￥${amount(bill)}？`, "确认支付", {
      type: "warning",
      confirmButtonText: "确认支付",
      cancelButtonText: "取消"
    });
    await workflow.payBill(bill, true);
    await workflow.refreshPatientDashboard();
  });
}

async function runStream() {
  await withPatientAction("stream", () => workflow.runPatientStreamDemo());
}

async function cancelStream() {
  await withPatientAction("stream-cancel", async () => {
    await ElMessageBox.confirm("确认取消当前流式说明？已生成片段会保留为取消证据。", "取消流式说明", {
      type: "warning",
      confirmButtonText: "确认取消",
      cancelButtonText: "返回"
    });
    await workflow.cancelPatientStreamDemo();
  });
}

async function cancelRegistration(item: any) {
  if (item.paymentStatus === "PAID") {
    ElMessage.warning("已支付挂号需到收费员端发起退号退费");
    return;
  }
  await withPatientAction(`cancel-registration-${item.id}`, async () => {
    const result = await ElMessageBox.prompt("请输入取消原因", "取消挂号原因", {
      inputValue: "患者计划调整，取消未支付挂号。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的取消原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "返回"
    });
    await ElMessageBox.confirm(
      `确认取消 ${item.departmentName} ${item.appointmentDate} 的挂号？\n原因：${result.value.trim()}`,
      "取消挂号终态确认",
      { type: "warning", confirmButtonText: "确认取消", cancelButtonText: "返回" }
    );
    await workflow.cancelPatientRegistration(item, result.value.trim());
    await workflow.refreshPatientDashboard();
  });
}

async function syncRouteTab() {
  const targetTab = String(route.query.patientTab || "");
  if (targetTab === "nav") {
    openNavigation();
  } else if (targetTab && portalActions.value.some((item) => item.key === targetTab)) {
    activeTab.value = targetTab;
  }
  await nextTick();
  if (route.query.patientSection === "notifications") {
    document.querySelector("#patient-notifications")?.scrollIntoView({ behavior: "smooth", block: "start" });
  }
}

onMounted(async () => {
  await refreshAll();
  await syncRouteTab();
});

watch(() => [route.query.patientTab, route.query.patientSection, route.query.notificationAt], () => {
  syncRouteTab();
});

let lastActiveNavRegId: number | null | undefined;
let lastActiveNavVisitCaseId: number | null | undefined;

watch(
  () => [workflow.patient.patientId, activeNavRegistrationId.value, activeNavVisitCaseId.value] as const,
  ([nextPatientId, nextRegId, nextVisitCaseId], [prevPatientId, prevRegId, prevVisitCaseId]) => {
    if (nextPatientId !== prevPatientId) {
      lastActiveNavRegId = nextRegId;
      lastActiveNavVisitCaseId = nextVisitCaseId;
      lastCompanionBroadcastKey = "";
      resetNavProgress();
      return;
    }
    const visitCleared =
      (prevRegId != null && nextRegId == null) ||
      (prevVisitCaseId != null && nextVisitCaseId == null);
    const visitSwitched =
      (nextRegId != null && lastActiveNavRegId != null && nextRegId !== lastActiveNavRegId) ||
      (nextVisitCaseId != null && lastActiveNavVisitCaseId != null && nextVisitCaseId !== lastActiveNavVisitCaseId);
    if (visitCleared || visitSwitched) {
      lastCompanionBroadcastKey = "";
      navState.completedNodeIds = [];
      navState.currentNodeId = "f1_entrance";
    }
    if (nextRegId != null) lastActiveNavRegId = nextRegId;
    if (nextVisitCaseId != null) lastActiveNavVisitCaseId = nextVisitCaseId;
  }
);

watch(activeTab, (tab) => {
  if (tab === "register" && !currentRegistration.value && !workflow.schedules.length && !workflow.busy) {
    loadSchedules();
  }
});

onBeforeUnmount(() => {
  closeNavigation();
  if (companionBroadcastTimer) {
    clearTimeout(companionBroadcastTimer);
    companionBroadcastTimer = null;
  }
});
</script>

<template>
  <section class="patient-portal">
    <div class="phone-shell surface">
      <div class="patient-card">
        <div class="patient-card-glow" aria-hidden="true"></div>
        <div class="patient-pass-top">
          <div>
            <span class="pass-label">智慧云医院电子就诊卡</span>
            <strong>{{ workflow.patient.realName || "现场患者" }}</strong>
          </div>
          <el-button :icon="Refresh" circle :loading="refreshing" @click="refreshAll" />
        </div>
        <div class="patient-pass-meta">
          <div class="patient-card-item">
            <span class="muted">病历号</span>
            <strong>{{ workflow.patient.recordNo || workflow.patient.patientId || "未建档" }}</strong>
          </div>
          <div class="patient-card-item">
            <span class="muted">手机号</span>
            <strong>{{ workflow.patient.phone }}</strong>
          </div>
        </div>
      </div>

      <!-- Auto-activated Indoor 3D Navigation Strip (native to PatientPortal) -->
      <button type="button" class="nav-entry-card" @click="openNavigation()">
        <div class="nav-entry-left">
          <div class="nav-entry-badge">
            <span class="nav-pulse"></span>
            <span>已进入院区 · {{ navJourney.stageBadge }}</span>
          </div>
          <strong class="nav-entry-dest">下一站：{{ navNextDestination }}</strong>
          <small class="nav-entry-sub">{{ navJourney.stageHeadline }}</small>
        </div>
        <span class="nav-entry-cta">
          <el-icon><Location /></el-icon>
          <span>3D 指路</span>
        </span>
      </button>

      <div class="action-grid" aria-label="患者门户操作入口">
        <button
          v-for="item in portalActions"
          :key="item.key"
          type="button"
          :class="{ active: activeTab === item.key, done: item.done, 'is-nav-action': item.key === 'nav' }"
          @click="handlePortalAction(item.key)"
        >
          <span class="action-icon"><el-icon><component :is="item.done ? CircleCheck : item.icon" /></el-icon></span>
          <span class="action-copy">
            <strong>{{ item.label }}</strong>
            <small>{{ item.caption }}</small>
          </span>
        </button>
      </div>

      <div ref="tabsAnchorRef" class="patient-tabs-anchor">
      <el-tabs v-model="activeTab" stretch class="patient-tabs">
        <el-tab-pane label="问诊" name="triage">
          <div class="tab-body">
            <TriageAgentPanel :token="workflow.patientToken || auth.token" @registered="handleAgentRegistered" />
            <div class="tab-section-head">
              <h3>传统表单分诊（兼容入口）</h3>
              <span class="tab-section-sub">如需手动填写完整表单分诊，可使用下方入口</span>
            </div>
            <div class="triage-form-card">
              <el-form label-position="top">
                <el-form-item label="主诉">
                  <el-input v-model="triageForm.chiefComplaint" placeholder="一句话概括主要不适" />
                </el-form-item>
                <el-form-item label="症状描述">
                  <el-input v-model="triageForm.symptomDescription" type="textarea" :rows="3" placeholder="起病时间、症状变化、伴随情况" />
                </el-form-item>
                <el-form-item label="既往史">
                  <el-input v-model="triageForm.medicalHistory" placeholder="过敏史、慢性病、手术史" />
                </el-form-item>
                <el-form-item label="就诊诉求">
                  <el-input v-model="triageForm.visitPurpose" placeholder="希望得到的诊疗帮助" />
                </el-form-item>
              </el-form>
            </div>

            <div class="action-row triage-action-dock">
              <el-button type="primary" :loading="patientAction === 'triage' || workflow.busy" :disabled="Boolean(patientAction) || workflow.busy" @click="runTriage">开始分诊</el-button>
              <el-button :loading="patientAction === 'stream' || workflow.busy" :disabled="Boolean(patientAction) || workflow.busy" @click="runStream">流式说明</el-button>
              <el-button :loading="patientAction === 'stream-cancel' || workflow.busy" :disabled="Boolean(patientAction) || workflow.busy" @click="cancelStream">取消流式</el-button>
            </div>

            <div v-if="workflow.triage" class="result-card">
              <div class="result-head">
                <div class="result-head-title">
                  <span class="result-badge">分诊结果</span>
                  <strong>{{ workflow.triage.departmentName || workflow.triage.department || "推荐科室" }}</strong>
                </div>
                <div class="result-head-tags">
                  <span class="status-pill status-pill-warning">紧急程度 {{ formatUrgency(workflow.triage.urgency) }}</span>
                  <span class="status-pill status-pill-success">{{ triageStatusText }}</span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    @click="openNavigation({ departmentName: workflow.triage.recommendedDepartmentName || workflow.triage.departmentName || workflow.triage.department || workflow.triage.recommendedDepartment })"
                  >
                    3D 导航
                  </el-button>
                </div>
              </div>
              <p class="result-reason">{{ workflow.triage.reason || workflow.triage.summary || "AI 已完成分诊建议。" }}</p>
              <div class="result-meta">
                <p v-if="triageEvidenceText" class="muted">{{ triageEvidenceText }}</p>
                <p v-if="workflow.triage.ragHitSummary" class="muted">知识库：{{ formatRagStatus(workflow.triage.ragHitSummary) }}</p>
                <p class="muted">推荐医生：{{ recommendedDoctorsText }}</p>
              </div>
              <div class="doctor-list">
                <button v-for="doctor in recommendedDoctors" :key="doctor.doctorProfileId" type="button" @click="loadSchedules(Number(doctor.doctorProfileId))">
                  <span class="doctor-profile">
                    <span class="doctor-avatar">{{ (doctor.doctorName || "医").charAt(0) }}</span>
                    <span>
                      <span class="doctor-name">{{ doctor.doctorName }}</span>
                      <span class="doctor-title">{{ doctor.title || "医生" }}</span>
                    </span>
                  </span>
                  <span class="doctor-action">选择挂号 →</span>
                </button>
              </div>
            </div>
            <el-alert
              v-if="workflow.triageFallbackNotice"
              class="triage-alert"
              type="warning"
              :closable="false"
              :title="workflow.triageFallbackNotice"
            />
            <div v-if="streamText" class="stream-card">
              <div class="result-head">
                <div class="result-head-title">
                  <span class="result-badge">流式生成</span>
                  <strong>就诊说明</strong>
                </div>
                <span class="status-pill status-pill-ai">{{ streamStatusText }}</span>
              </div>
              <div class="stream-box">{{ streamText }}</div>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane label="挂号" name="register">
          <div class="tab-body">
            <div class="tab-section-head">
              <h3>{{ currentRegistration ? "当前挂号" : "推荐挂号" }}</h3>
              <span class="tab-section-sub">{{ currentRegistration ? "查看本次挂号医生、时间和状态" : "选择合适号源后确认线上挂号" }}</span>
            </div>
            <div class="selected-line selected-line-highlight">
              <el-icon><Calendar /></el-icon>
              <span>{{ currentRegistration ? currentRegistrationText : selectedScheduleText }}</span>
            </div>
            <div class="action-row">
              <el-button :loading="workflow.busy" :disabled="Boolean(patientAction)" @click="loadSchedules()">刷新排班</el-button>
              <el-button v-if="!currentRegistration" type="primary" :disabled="!workflow.selectedSchedule || Boolean(patientAction) || workflow.busy" :loading="patientAction === 'registration' || workflow.busy" @click="createRegistration">
                确认线上挂号
              </el-button>
            </div>
            <div class="schedule-list">
              <button
                v-for="schedule in workflow.schedules"
                :key="schedule.scheduleId"
                type="button"
                :class="{ active: workflow.selectedSchedule?.scheduleId === schedule.scheduleId }"
                @click="selectSchedule(schedule)"
              >
                <div class="schedule-row-top">
                  <strong>{{ schedule.departmentName }} · {{ schedule.doctorName }}</strong>
                  <span class="schedule-quota">余 {{ schedule.remainingQuota }}</span>
                </div>
                <span class="schedule-date">{{ schedule.scheduleDate }} {{ formatTimeSlot(schedule.timeSlot) }}</span>
                <span v-if="schedule.recommendationReason" class="muted schedule-reason">{{ schedule.recommendationReason }}</span>
              </button>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane label="候诊" name="queue">
          <div class="tab-body">
            <div class="tab-section-head">
              <h3>我的挂号与候诊</h3>
              <span class="tab-section-sub">查看挂号状态与候诊叫号</span>
            </div>
            <template v-if="workflow.registrations.length">
              <div class="record-list">
                <article v-for="item in workflow.registrations" :key="item.id" class="reg-card">
                  <div class="reg-card-head">
                    <strong>{{ item.departmentName }} · {{ item.doctorName }}</strong>
                    <span class="reg-date">{{ item.appointmentDate }} {{ formatTimeSlot(item.timeSlot) }}</span>
                  </div>
                  <div class="record-tags">
                    <el-tag :type="String(item.status || '').toUpperCase() === 'CANCELLED' ? 'info' : 'primary'">{{ registrationStatusText(item) }}</el-tag>
                    <el-tag v-if="formatPaymentStatus(item.paymentStatus) !== registrationStatusText(item)" :type="item.paymentStatus === 'PAID' ? 'success' : item.paymentStatus === 'CANCELLED' ? 'info' : 'warning'">{{ formatPaymentStatus(item.paymentStatus) }}</el-tag>
                    <el-tag v-if="item.compensationStatus === 'PENDING'" type="warning">需刷新确认</el-tag>
                    <el-tag v-if="item.queueTicketId" type="success">候诊序号 {{ item.queueTicketId }}</el-tag>
                    <el-button
                      v-if="!TERMINAL_REGISTRATION_STATUSES.has(String(item.status || '').toUpperCase())"
                      size="small"
                      type="primary"
                      plain
                      @click="openNavigation({ departmentName: item.departmentName })"
                    >
                      导航去诊室
                    </el-button>
                    <el-button
                      v-if="canCancelRegistration(item)"
                      size="small"
                      type="danger"
                      plain
                      :loading="patientAction === `cancel-registration-${item.id}`"
                      :disabled="Boolean(patientAction) || workflow.busy"
                      @click="cancelRegistration(item)"
                    >
                      取消挂号
                    </el-button>
                    <el-button
                      v-else-if="canRequestPaidRegistrationRefund(item)"
                      size="small"
                      type="warning"
                      plain
                      :disabled="Boolean(patientAction) || workflow.busy"
                      @click="cancelRegistration(item)"
                    >
                      退号退费
                    </el-button>
                  </div>
                </article>
              </div>
              <div class="next-step-card">
                <div class="next-step-head">
                  <div class="next-step-label">{{ nextStepTitle }}</div>
                  <el-button size="small" type="primary" plain @click="openNavigation()">3D 导航前往</el-button>
                </div>
                <div class="next-step-desc">{{ nextStepDescription }}</div>
              </div>
            </template>
            <el-empty v-else description="暂无挂号记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="缴费" name="billing">
          <div class="tab-body">
            <div class="tab-section-head">
              <h3>缴费与发票状态</h3>
              <span class="tab-section-sub">查看费用明细、支付与发票</span>
            </div>
            <div class="metric-row">
              <div class="metric-item metric-unpaid"><span class="muted">待缴费</span><strong>{{ unpaidBills.length }}</strong></div>
              <div class="metric-item metric-paid"><span class="muted">已支付</span><strong>{{ paidBills.length }}</strong></div>
            </div>
            <div class="selected-line">
              <el-icon><Wallet /></el-icon>
              <span>挂号费：{{ registrationPaymentText }}</span>
            </div>
            <div v-if="workflow.bills.length" class="record-list">
              <article v-for="bill in workflow.bills" :key="bill.id" class="bill-card">
                <div class="bill-card-head">
                  <strong>{{ billDisplayTitle(bill) }}</strong>
                  <span class="bill-amount">￥{{ amount(bill) }}</span>
                </div>
                <span class="bill-no">{{ billCardSubtitle(bill) }}</span>
                <div class="record-tags">
                  <el-tag :type="billTagType(bill.status)">{{ formatPaymentStatus(bill.status) }}</el-tag>
                  <el-tag type="info">{{ billTitle(bill) }}</el-tag>
                  <el-tag v-if="Number(bill.refundedAmount || 0) > 0" type="info">
                    已退 ￥{{ Number(bill.refundedAmount || 0).toFixed(2) }}
                  </el-tag>
                  <el-tag v-if="invoiceSummary(bill)" type="success">{{ invoiceSummary(bill) }}</el-tag>
                  <el-button size="small" plain @click.stop="openBillDetail(bill)">查看详情</el-button>
                  <el-button v-if="bill.status === 'UNPAID'" size="small" type="primary" :loading="patientAction === `pay-${bill.id}`" :disabled="Boolean(patientAction) || workflow.busy" @click="payBill(bill)">确认支付</el-button>
                </div>
              </article>
            </div>
            <el-empty v-else description="暂无费用记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="诊疗" name="medicine">
          <div class="tab-body">
            <div class="tab-section-head tab-section-head-row">
              <div>
                <h3>处方、检查检验、取药和处置</h3>
                <span class="tab-section-sub">诊疗过程中的医嘱执行状态</span>
              </div>
              <el-button v-if="hasCareTasks" size="small" type="primary" plain @click="openNavigation()">
                AI 导航排序
              </el-button>
              <el-button
                v-if="workflow.prescriptions.length"
                size="small"
                type="primary"
                plain
                @click="openNavigation({ nodeId: 'f1_pharmacy', label: '门诊药房取药' })"
              >
                导航去药房
              </el-button>
            </div>
            <div class="record-list">
              <article v-for="item in workflow.examTasks" :key="`exam-${item.id}`" class="care-card">
                <div class="care-card-head"><span class="care-badge care-badge-exam">检查</span><strong>检查项目</strong></div>
                <span class="care-item-name">{{ item.itemName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openTaskDetail(item, '检查')">查看详情</el-button>
                  <el-button size="small" type="primary" plain @click.stop="openNavigation({ taskName: item.itemName, taskType: 'EXAM' })">3D 导航</el-button>
                </div>
              </article>
              <article v-for="item in workflow.labTasks" :key="`lab-${item.id}`" class="care-card">
                <div class="care-card-head"><span class="care-badge care-badge-lab">检验</span><strong>检验项目</strong></div>
                <span class="care-item-name">{{ item.itemName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openTaskDetail(item, '检验')">查看详情</el-button>
                  <el-button size="small" type="primary" plain @click.stop="openNavigation({ taskName: item.itemName, taskType: 'LAB' })">3D 导航</el-button>
                </div>
              </article>
              <article v-for="item in workflow.treatmentTasks" :key="`treatment-${item.id}`" class="care-card">
                <div class="care-card-head"><span class="care-badge care-badge-treat">处置</span><strong>处置项目</strong></div>
                <span class="care-item-name">{{ item.itemName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openTaskDetail(item, '处置')">查看详情</el-button>
                  <el-button size="small" type="primary" plain @click.stop="openNavigation({ taskName: item.itemName, taskType: 'TREATMENT' })">3D 导航</el-button>
                </div>
              </article>
              <article v-for="item in workflow.prescriptions" :key="`rx-${item.id}`" class="care-card">
                <div class="care-card-head"><span class="care-badge care-badge-rx">处方</span><strong>处方明细</strong></div>
                <span class="care-item-name">金额 ￥{{ Number(item.totalAmount || 0).toFixed(2) }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-tag v-if="prescriptionPaymentText(item) !== (formatOrderStatus(item.status) || item.status)" :type="prescriptionPaymentTag(item)">{{ prescriptionPaymentText(item) }}</el-tag>
                  <el-tag v-if="item.payment?.refundStatus && item.payment.refundStatus !== 'NONE'" type="info">
                    {{ formatOrderStatus(item.payment.refundStatus) || item.payment.refundStatus }}
                  </el-tag>
                  <el-button size="small" plain @click.stop="openPrescriptionDetail(item)">查看详情</el-button>
                  <el-button
                    v-if="String(item.payment?.paymentStatus || '').toUpperCase() === 'UNPAID' || String(item.status || '').toUpperCase() === 'WAITING_PAYMENT'"
                    size="small"
                    type="warning"
                    plain
                    @click.stop="activeTab = 'billing'"
                  >
                    去缴费
                  </el-button>
                  <el-button
                    v-else
                    size="small"
                    type="primary"
                    plain
                    @click.stop="openNavigation({ nodeId: 'f1_pharmacy', label: '门诊药房取药' })"
                  >
                    导航去药房
                  </el-button>
                </div>
              </article>
              <article v-for="item in workflow.dispenseOrders" :key="`drug-${item.id}`" class="care-card">
                <div class="care-card-head"><span class="care-badge care-badge-drug">取药</span><strong>取药记录</strong></div>
                <span class="care-item-name">药房发药状态</span>
                <div class="record-tags">
                  <el-tag :type="dispenseTagType(item)">{{ formatDispenseStatus(item.status) || item.status }}</el-tag>
                  <el-tag v-if="item.returnStatus && item.returnStatus !== 'NONE'" :type="dispenseTagType(item)">
                    {{ formatDispenseStatus(item.returnStatus) || item.returnStatus }}
                  </el-tag>
                  <el-button size="small" plain @click.stop="openDispenseDetail(item)">查看详情</el-button>
                  <el-button size="small" type="primary" plain @click.stop="openNavigation({ nodeId: 'f1_pharmacy', label: '门诊药房取药' })">导航去取药</el-button>
                </div>
              </article>
            </div>
            <el-empty v-if="!hasCareTasks" description="暂无处方、检查检验、处置或取药记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="病历" name="record">
          <div class="tab-body">
            <div class="tab-section-head">
              <h3>电子病历与通知</h3>
              <span class="tab-section-sub">正式病历、就诊记录与实时消息</span>
            </div>
            <div v-if="workflow.medicalRecords.length" class="record-list">
              <article v-for="item in workflow.medicalRecords" :key="item.id" class="care-card">
                <div class="care-card-head"><span class="care-badge care-badge-record">病历</span><strong>{{ recordDisplayTitle(item) }}</strong></div>
                <span class="care-item-name">{{ item.patientName || workflow.patient.realName }}</span>
                <div class="record-tags">
                  <el-tag :type="String(item.status).toUpperCase() === 'ARCHIVED' ? 'success' : 'warning'">
                    {{ formatOrderStatus(item.status) || "已保存" }}
                  </el-tag>
                  <el-button size="small" plain @click.stop="openRecordDetail(item)">查看详情</el-button>
                </div>
              </article>
            </div>
            <el-empty v-else description="暂无电子病历" />
            <div v-if="workflow.visitOverviews.length" class="record-list">
              <article v-for="item in workflow.visitOverviews" :key="`visit-${item.visitCaseId}`" class="care-card">
                <div class="care-card-head"><span class="care-badge care-badge-visit">就诊</span><strong>{{ visitDisplayTitle(item) }}</strong></div>
                <span class="care-item-name">{{ item.departmentName }} · {{ item.doctorName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openVisitDetail(item)">查看详情</el-button>
                </div>
              </article>
            </div>
            <div id="patient-notifications" class="notification-head">
              <el-icon><Bell /></el-icon>
              <strong>实时通知</strong>
            </div>
            <div v-if="notifications.items.length" class="record-list">
              <article v-for="item in notifications.items" :key="item.notificationId" class="notice-card">
                <div class="notice-card-head">
                  <strong>{{ item.title || "通知" }}</strong>
                  <el-tag size="small" :type="item.status === 'UNREAD' ? 'warning' : 'info'">
                    {{ item.status === "UNREAD" ? "未读" : "已读" }}
                  </el-tag>
                </div>
                <span class="notice-content">{{ formatNotificationContent(item.content || item.status) }}</span>
              </article>
            </div>
            <el-empty v-else description="暂无通知" />
          </div>
        </el-tab-pane>
      </el-tabs>
      </div>
    </div>

    <Teleport to=".p-phone-screen">
      <transition name="nav-screen-slide">
        <div v-if="navState.open" class="p-nav-screen" role="dialog" aria-modal="true" aria-label="院内3D智能导航">
          <SmartNavigationPanel
            closable
            :demo-fallback="false"
            :focus-node-id="navState.focusNodeId"
            :focus-label="navState.focusLabel"
            :recommended-dept-name="workflow.triage?.recommendedDepartmentName || workflow.triage?.departmentName || workflow.triage?.department || workflow.triage?.recommendedDepartment || ''"
            @close="closeNavigation"
            @clear-focus="clearFocus"
            @navigate-tab="handleNavJumpTab"
          />
        </div>
      </transition>
    </Teleport>

    <Teleport to=".p-phone-screen">
      <transition name="phone-detail-fade">
        <div
          v-if="billDetailVisible && currentBillDetail"
          class="phone-detail-mask"
          @click.self="closeBillDetail"
        >
          <section
            class="phone-detail-panel"
            role="dialog"
            aria-modal="true"
            :aria-label="`${billTitle(currentBillDetail)}详情`"
          >
            <div class="phone-detail-grabber" aria-hidden="true"></div>
            <header class="phone-detail-header">
              <div>
                <span>费用详情</span>
                <h2>{{ billDisplayTitle(currentBillDetail) }}</h2>
              </div>
              <el-button :icon="Close" circle text aria-label="关闭费用详情" @click="closeBillDetail" />
            </header>

            <div class="phone-detail-total">
              <span>应付金额</span>
              <strong>￥{{ amount(currentBillDetail) }}</strong>
              <el-tag :type="billTagType(currentBillDetail.status)">{{ formatPaymentStatus(currentBillDetail.status) }}</el-tag>
            </div>

            <div class="phone-detail-grid">
              <div>
                <span>费用项目</span>
                <strong>{{ billTitle(currentBillDetail) }}</strong>
              </div>
              <div v-if="currentBillDetail.departmentName">
                <span>就诊科室</span>
                <strong>{{ currentBillDetail.departmentName }}</strong>
              </div>
              <div>
                <span>已支付</span>
                <strong>￥{{ Number(currentBillDetail.paidAmount || 0).toFixed(2) }}</strong>
              </div>
              <div v-if="Number(currentBillDetail.refundedAmount || 0) > 0">
                <span>已退款</span>
                <strong>￥{{ Number(currentBillDetail.refundedAmount || 0).toFixed(2) }}</strong>
              </div>
              <div v-if="currentBillDetail.createdAt">
                <span>生成时间</span>
                <strong>{{ formatDateTime(currentBillDetail.createdAt) }}</strong>
              </div>
              <div v-if="currentBillDetail.paidAt">
                <span>支付时间</span>
                <strong>{{ formatDateTime(currentBillDetail.paidAt) }}</strong>
              </div>
            </div>

            <div v-if="billInvoices(currentBillDetail.id).length" class="phone-detail-section">
              <h3>发票状态</h3>
              <p>{{ invoiceSummary(currentBillDetail) }}，可在收费窗口按需补打。</p>
            </div>

            <div class="phone-detail-section">
              <h3>状态记录</h3>
              <ol class="phone-timeline">
                <li v-for="item in patientBillTimeline(currentBillDetail)" :key="`${item.title}-${item.status || ''}`">
                  <i :class="`timeline-dot timeline-dot-${item.type || 'info'}`"></i>
                  <div>
                    <strong>{{ item.title }}</strong>
                    <span v-if="item.status">{{ item.status }}</span>
                    <p v-if="item.description">{{ item.description }}</p>
                    <small v-if="item.time">{{ formatDateTime(item.time) }}</small>
                  </div>
                </li>
              </ol>
            </div>
          </section>
        </div>
      </transition>
    </Teleport>

    <Teleport to=".p-phone-screen">
      <transition name="phone-detail-fade">
        <div
          v-if="detailVisible"
          class="phone-detail-mask"
          @click.self="closeEvidenceDetail"
        >
          <section
            class="phone-detail-panel"
            role="dialog"
            aria-modal="true"
            :aria-label="detailTitle"
          >
            <div class="phone-detail-grabber" aria-hidden="true"></div>
            <header class="phone-detail-header">
              <div>
                <span>详情</span>
                <h2>{{ detailTitle }}</h2>
              </div>
              <el-button :icon="Close" circle text aria-label="关闭详情" @click="closeEvidenceDetail" />
            </header>

            <p v-if="detailSubtitle" class="phone-detail-subtitle">{{ detailSubtitle }}</p>

            <div v-if="detailSummary.length" class="phone-detail-grid phone-detail-grid-detail">
              <div v-for="item in detailSummary" :key="item.label" :class="{ 'detail-grid-wide': item.span === 2 }">
                <span>{{ item.label }}</span>
                <strong v-if="!item.tagType">{{ stringifyDetailValue(item.value) }}</strong>
                <el-tag v-else :type="item.tagType">{{ stringifyDetailValue(item.value) }}</el-tag>
              </div>
            </div>

            <div v-if="detailTimeline.length" class="phone-detail-section">
              <h3>状态记录</h3>
              <ol class="phone-timeline">
                <li v-for="item in detailTimeline" :key="`${item.title}-${item.status || ''}-${item.time || ''}`">
                  <i :class="`timeline-dot timeline-dot-${item.type || 'info'}`"></i>
                  <div>
                    <strong>{{ item.title }}</strong>
                    <span v-if="item.status">{{ item.status }}</span>
                    <p v-if="item.description">{{ item.description }}</p>
                    <small v-if="item.time">{{ formatDateTime(item.time) || item.time }}</small>
                  </div>
                </li>
              </ol>
            </div>

            <div v-if="detailEvidence.length" class="phone-detail-section">
              <h3>操作记录</h3>
              <p v-for="item in detailEvidence" :key="item">{{ item }}</p>
            </div>

            <template v-for="section in detailSections.filter(hasSectionContent)" :key="section.title">
              <div class="phone-detail-section">
                <h3>{{ section.title }}</h3>
                <div v-if="section.items?.length" class="phone-detail-grid phone-detail-grid-detail">
                  <div v-for="item in section.items" :key="item.label" :class="{ 'detail-grid-wide': item.span === 2 }">
                    <span>{{ item.label }}</span>
                    <strong v-if="!item.tagType">{{ stringifyDetailValue(item.value) }}</strong>
                    <el-tag v-else :type="item.tagType">{{ stringifyDetailValue(item.value) }}</el-tag>
                  </div>
                </div>
                <p v-if="!isEmptyDetailValue(section.text)" class="phone-detail-text">{{ stringifyDetailValue(section.text) }}</p>
                <p v-for="record in section.records || []" :key="record" class="phone-detail-record">{{ record }}</p>
                <div v-if="section.table" class="phone-detail-table-wrap">
                  <el-table
                    :data="section.table.rows"
                    border
                    stripe
                    :empty-text="section.table.emptyText || '暂无明细'"
                    size="small"
                  >
                    <el-table-column
                      v-for="column in section.table.columns"
                      :key="column.prop"
                      :prop="column.prop"
                      :label="column.label"
                      :width="column.width"
                      show-overflow-tooltip
                    />
                  </el-table>
                </div>
              </div>
            </template>
          </section>
        </div>
      </transition>
    </Teleport>
  </section>
</template>

<style scoped>
.patient-portal {
  display: flex;
  flex-direction: column;
  gap: 24px;
  align-items: stretch;
  width: 100%;
}

.phone-shell {
  overflow: hidden;
  max-width: none;
  min-height: 0;
  background: transparent;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

/* ===== Patient Card ===== */
.patient-card {
  position: relative;
  isolation: isolate;
  display: flex;
  flex-direction: column;
  gap: 18px;
  margin: 0;
  padding: 22px;
  border: 1px solid rgba(255, 255, 255, 0.82);
  border-radius: 24px;
  background: rgba(255, 255, 255, 0.62);
  backdrop-filter: blur(24px) saturate(180%);
  box-shadow: 0 12px 32px rgba(0, 0, 0, 0.04), inset 0 1px 0 rgba(255, 255, 255, 0.9);
  overflow: hidden;
}

.patient-card-glow {
  position: absolute;
  inset: -48px auto auto -30px;
  z-index: -1;
  width: 190px;
  height: 190px;
  border-radius: 999px;
  background: radial-gradient(circle, rgba(79, 209, 197, 0.28), rgba(125, 211, 252, 0.13) 48%, transparent 70%);
  filter: blur(2px);
}

.patient-pass-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}

.patient-pass-top > div {
  min-width: 0;
}

.pass-label {
  display: block;
  margin-bottom: 7px;
  color: #6e6e73;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.patient-pass-top strong {
  display: block;
  color: #111112;
  font-size: 24px;
  font-weight: 800;
  letter-spacing: -0.035em;
  line-height: 1.05;
}

.patient-pass-top :deep(.el-button) {
  flex-shrink: 0;
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 999px;
  background: rgba(242, 242, 247, 0.82);
  color: #1d1d1f;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.55);
}

.patient-pass-meta {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 10px;
}

.patient-card-item {
  min-width: 0;
}

.patient-card .muted,
.metric-row .muted {
  display: block;
  color: #86868b;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
}

.patient-card-item strong {
  display: block;
  margin-top: 5px;
  color: #1d1d1f;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0;
  line-height: 1.2;
  white-space: nowrap;
  overflow: visible;
  text-overflow: clip;
  font-variant-numeric: tabular-nums;
}

.metric-row strong {
  display: block;
  margin-top: 8px;
  color: #1d1d1f;
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.01em;
  word-break: break-all;
}

/* ===== Action Grid ===== */
.action-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  padding: 0;
}

.action-grid button {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  justify-content: center;
  gap: 6px;
  min-width: 0;
  min-height: 86px;
  padding: 12px;
  border: none;
  border-radius: 20px;
  background: linear-gradient(160deg, rgba(246, 252, 253, 0.96) 0%, rgba(236, 248, 250, 0.96) 100%);
  color: #1d1d1f;
  text-align: left;
  cursor: pointer;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.86), 0 8px 22px rgba(36, 125, 146, 0.055);
  transition: all 200ms cubic-bezier(0.25, 0.8, 0.25, 1);
}

.action-copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.action-grid button.is-nav-action {
  grid-column: 1 / -1;
  min-height: 54px;
  flex-direction: row;
  align-items: center;
  justify-content: flex-start;
  gap: 10px;
  padding: 10px 14px;
}

.action-grid button.is-nav-action .action-copy {
  flex-direction: row;
  align-items: baseline;
  gap: 8px;
}

.action-grid button:hover {
  transform: translateY(-1px);
  background: linear-gradient(145deg, #e8fbff 0%, #f2fff9 100%);
  box-shadow: inset 0 0 0 1px rgba(31, 122, 168, 0.28), 0 12px 24px rgba(34, 136, 158, 0.12);
}

.action-grid button.done .action-icon {
  background: linear-gradient(135deg, #52d8c4 0%, #4fb8ff 100%);
  color: #ffffff;
}

.action-grid button.active {
  transform: translateY(-1px);
  background: linear-gradient(145deg, #e3f6fd 0%, #eafaf5 100%);
  box-shadow: inset 0 0 0 2px #1f7aa8, 0 12px 24px rgba(31, 122, 168, 0.16);
}

.action-grid button.active .action-icon {
  background: #1f7aa8;
  color: #ffffff;
}

.patient-tabs-anchor {
  scroll-margin-top: 12px;
}

.action-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: 13px;
  background: rgba(255, 255, 255, 0.78);
  color: #14849c;
  box-shadow: 0 5px 12px rgba(43, 137, 158, 0.08);
}

.action-icon :deep(.el-icon) {
  font-size: 17px;
}

.action-grid strong {
  color: #1d1d1f;
  font-size: 13px;
  font-weight: 800;
  letter-spacing: -0.02em;
  line-height: 1.1;
}

.action-grid small {
  display: block;
  max-width: 100%;
  color: #7b8084;
  font-size: 10px;
  font-weight: 600;
  line-height: 1.25;
}

/* ===== Tabs ===== */
.patient-tabs {
  padding: 0;
}

.patient-tabs :deep(.el-tabs__header) {
  display: none;
}

/* ===== Tab Body ===== */
.tab-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 2px 2px 10px;
}

.tab-section-head {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.tab-section-head h3 {
  margin: 2px 0 0;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: #1d1d1f;
}

.tab-section-sub {
  color: #a8a8ae;
  font-size: 12px;
  font-weight: 500;
  line-height: 1.4;
}

/* ===== Forms ===== */
.tab-body :deep(.el-form-item) {
  margin-bottom: 14px;
}

.tab-body :deep(.el-form-item__label) {
  font-size: 12px;
  font-weight: 600;
  color: #6f6f76;
  margin-bottom: 7px;
  padding: 0;
  letter-spacing: 0.01em;
}

.tab-body :deep(.el-input__wrapper),
.tab-body :deep(.el-textarea__inner),
.tab-body :deep(.el-select__wrapper),
.tab-body :deep(.el-date-editor.el-input__wrapper) {
  border-radius: 14px;
  background: #f2f2f7;
  box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.04) !important;
  transition: box-shadow 180ms ease;
}

.tab-body :deep(.el-form-item:focus-within .el-input__wrapper),
.tab-body :deep(.el-form-item:focus-within .el-textarea__inner),
.tab-body :deep(.el-form-item:focus-within .el-select__wrapper) {
  background: #ffffff;
  box-shadow: 0 0 0 1px rgba(80, 178, 255, 0.24) inset, 0 0 0 5px rgba(86, 196, 255, 0.08), 0 8px 22px rgba(86, 196, 255, 0.1) !important;
}

.tab-body :deep(.el-date-editor.el-input),
.tab-body :deep(.el-date-editor.el-input__inner) {
  width: 100%;
}

.tab-body :deep(.el-input__inner),
.tab-body :deep(.el-textarea__inner),
.tab-body :deep(.el-select__selected-item) {
  font-size: 15px;
}

.tab-body :deep(.el-input__inner::placeholder),
.tab-body :deep(.el-textarea__inner::placeholder) {
  color: #c4c4ca;
}

/* ===== Triage Form Card ===== */
.triage-form-card {
  position: relative;
  padding: 18px;
  border-radius: 24px;
  background:
    radial-gradient(circle at 10% 0%, rgba(110, 231, 255, 0.18), transparent 38%),
    linear-gradient(165deg, rgba(255, 255, 255, 0.92) 0%, rgba(247, 250, 255, 0.86) 100%);
  border: 1px solid rgba(255, 255, 255, 0.78);
  box-shadow: 0 12px 30px rgba(47, 135, 163, 0.065), 0 1px 0 rgba(255, 255, 255, 0.95) inset;
  overflow: hidden;
}

.triage-form-card::before {
  content: "";
  position: absolute;
  inset: -40% -28% auto auto;
  width: 180px;
  height: 180px;
  border-radius: 999px;
  background: conic-gradient(from 110deg, rgba(20, 184, 166, 0.14), rgba(96, 165, 250, 0.16), rgba(168, 85, 247, 0.09), rgba(20, 184, 166, 0.14));
  filter: blur(18px);
  pointer-events: none;
}

.triage-form-card :deep(.el-form) {
  position: relative;
}

.triage-form-card :deep(.el-input__wrapper),
.triage-form-card :deep(.el-textarea__inner) {
  border: none;
  border-radius: 20px 20px 4px 20px;
  background: #f2f2f7;
  box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.035) !important;
}

.triage-form-card :deep(.el-input__wrapper) {
  min-height: 46px;
  padding: 0 16px;
}

.triage-form-card :deep(.el-textarea__inner) {
  min-height: 112px !important;
  padding: 15px 16px;
  resize: none;
}

.triage-form-card :deep(.el-form-item:focus-within) {
  animation: ai-pulse 2.8s ease-in-out infinite;
}

@keyframes ai-pulse {
  0%, 100% {
    filter: drop-shadow(0 0 0 rgba(86, 196, 255, 0));
  }
  50% {
    filter: drop-shadow(0 0 12px rgba(86, 196, 255, 0.16));
  }
}

/* ===== Action Row ===== */
.action-row,
.record-tags,
.result-head,
.selected-line,
.notification-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.action-row {
  gap: 10px;
  margin-top: 6px;
}

.triage-action-dock {
  position: sticky;
  bottom: 0;
  z-index: 8;
  margin: -2px -2px 0;
  padding: 16px 2px 32px;
  background: linear-gradient(to top, rgba(255, 255, 255, 0.98) 50%, rgba(255, 255, 255, 0));
  backdrop-filter: blur(18px) saturate(160%);
}

.triage-action-dock :deep(.el-button) {
  flex: 1 1 calc(50% - 5px);
  margin: 0;
}

.triage-action-dock :deep(.el-button--primary) {
  flex-basis: 100%;
}

.action-row :deep(.el-button) {
  border: none;
  border-radius: 999px;
  font-weight: 600;
  height: 44px;
  padding: 0 17px;
  background: rgba(242, 242, 247, 0.9);
  color: #1d1d1f;
  box-shadow: none;
}

.action-row :deep(.el-button--primary) {
  background: #1d1d1f;
  border-color: #1d1d1f;
  color: #ffffff;
  box-shadow: 0 12px 26px rgba(29, 29, 31, 0.22), inset 0 1px 0 rgba(255, 255, 255, 0.12);
}

.action-row :deep(.el-button--primary:hover) {
  background: #0f1112;
}

.triage-action-dock :deep(.el-button:active) {
  transform: scale(0.98);
}

/* ===== Selected Line ===== */
.selected-line {
  padding: 14px 16px;
  border-radius: 16px;
  background: linear-gradient(160deg, #f5f5f7 0%, #ececf1 100%);
  color: #444;
  font-size: 13px;
  line-height: 1.55;
  font-weight: 500;
}

.selected-line-highlight {
  background: linear-gradient(160deg, #eefaf5 0%, #e0f4ec 100%);
  border: 1px solid rgba(15, 118, 110, 0.1);
  color: #0c5750;
  font-weight: 600;
}

.selected-line :deep(.el-icon) {
  color: #0f766e;
  font-size: 17px;
}

/* ===== Result Card ===== */
.result-card,
.stream-card {
  position: relative;
  padding: 18px;
  border: none;
  border-radius: 24px;
  background:
    linear-gradient(#ffffff, #ffffff) padding-box,
    linear-gradient(135deg, rgba(0, 199, 190, 0.22), rgba(175, 82, 222, 0.16), rgba(255, 149, 0, 0.14)) border-box;
  border: 1px solid transparent;
  box-shadow: 0 16px 34px rgba(33, 117, 143, 0.07), 0 0 34px rgba(175, 82, 222, 0.08), 0 1px 0 rgba(255, 255, 255, 0.92) inset;
  overflow: hidden;
}

.result-card::before,
.stream-card::before {
  content: "";
  position: absolute;
  inset: -90px -70px auto auto;
  width: 180px;
  height: 180px;
  border-radius: 999px;
  background: conic-gradient(from 90deg, rgba(0, 199, 190, 0.1), rgba(175, 82, 222, 0.1), rgba(255, 149, 0, 0.08), rgba(0, 199, 190, 0.1));
  filter: blur(24px);
  animation: ai-card-shift 8s ease-in-out infinite;
  pointer-events: none;
}

@keyframes ai-card-shift {
  0%, 100% {
    transform: translate3d(0, 0, 0) rotate(0deg);
  }
  50% {
    transform: translate3d(-20px, 18px, 0) rotate(18deg);
  }
}

.result-head {
  position: relative;
  justify-content: space-between;
  margin-bottom: 4px;
}

.result-head-title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.result-badge {
  padding: 5px 10px;
  border-radius: 999px;
  background: rgba(0, 122, 255, 0.1);
  color: #007aff;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.04em;
  flex-shrink: 0;
}

.result-head-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.result-head strong {
  font-size: 16px;
  font-weight: 700;
  color: #1d1d1f;
  letter-spacing: -0.01em;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  min-height: 24px;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
  white-space: nowrap;
}

.status-pill-success {
  background: rgba(52, 199, 89, 0.15);
  color: #248a3d;
}

.status-pill-warning {
  background: rgba(255, 149, 0, 0.15);
  color: #a45f00;
}

.status-pill-ai {
  background: rgba(0, 122, 255, 0.1);
  color: #007aff;
}

.result-reason {
  margin: 12px 0 0;
  line-height: 1.65;
  font-size: 14px;
  color: #2a3a40;
  font-weight: 500;
  border-radius: 20px 20px 20px 4px;
  padding: 14px 15px;
  background: rgba(255, 255, 255, 0.7);
  backdrop-filter: blur(20px) saturate(160%);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.035), inset 0 0 0 1px rgba(255, 255, 255, 0.75);
}

.result-meta {
  margin-top: 8px;
  padding-top: 10px;
  border-top: 1px solid rgba(0, 0, 0, 0.05);
}

.result-meta p {
  margin: 4px 0 0;
}

.result-card .muted {
  color: #86868b;
  font-size: 12px;
  line-height: 1.5;
}

.triage-alert {
  --el-alert-border-radius-base: 16px;
}

/* ===== Doctor List ===== */
.doctor-list,
.schedule-list,
.record-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.doctor-list button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 14px;
  border: none;
  border-radius: 16px;
  background: #ffffff;
  color: #1d1d1f;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: all 200ms cubic-bezier(0.25, 0.8, 0.25, 1);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.04), 0 1px 2px rgba(0, 0, 0, 0.02);
}

.doctor-list button:hover {
  transform: translateY(-2px);
  box-shadow: 0 14px 30px rgba(0, 0, 0, 0.065), 0 1px 2px rgba(0, 0, 0, 0.02);
}

.doctor-profile {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.doctor-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  width: 38px;
  height: 38px;
  border-radius: 14px;
  background: linear-gradient(145deg, rgba(0, 122, 255, 0.14), rgba(88, 86, 214, 0.12));
  color: #007aff;
  font-size: 15px;
  font-weight: 800;
}

.doctor-name {
  display: block;
  font-weight: 700;
  font-size: 14px;
}

.doctor-title {
  display: block;
  margin-top: 2px;
  color: #86868b;
  font-size: 12px;
}

.doctor-action {
  margin-left: auto;
  padding: 6px 14px;
  border-radius: 999px;
  background: rgba(0, 122, 255, 0.1);
  color: #007aff;
  font-size: 12px;
  font-weight: 600;
  flex-shrink: 0;
  white-space: nowrap;
}

/* ===== Schedule List ===== */
.schedule-list button {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  padding: 14px 16px;
  border: 1px solid rgba(0, 0, 0, 0.06);
  border-radius: 18px;
  background: linear-gradient(160deg, #ffffff 0%, #fafafc 100%);
  color: #1d1d1f;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: all 200ms cubic-bezier(0.25, 0.8, 0.25, 1);
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.025);
}

.schedule-list button:hover {
  border-color: rgba(15, 118, 110, 0.3);
  background: linear-gradient(160deg, #f7fbfa 0%, #eefaf5 100%);
  transform: translateY(-1px);
  box-shadow: 0 8px 22px rgba(15, 118, 110, 0.1);
}

.schedule-list button.active {
  border-color: #0f766e;
  background: linear-gradient(160deg, #eefaf5 0%, #e0f4ec 100%);
  box-shadow: 0 8px 22px rgba(15, 118, 110, 0.15);
}

.schedule-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.schedule-row-top strong {
  font-size: 14px;
  font-weight: 700;
  letter-spacing: -0.01em;
}

.schedule-quota {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: 8px;
  background: rgba(15, 118, 110, 0.1);
  color: #0f766e;
  font-size: 11px;
  font-weight: 700;
}

.schedule-date {
  color: #6e6e73;
  font-size: 13px;
}

.schedule-reason {
  color: #86868b;
  font-size: 12px;
}

/* ===== Record List (cards) ===== */
.record-list article {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px;
  border: 1px solid rgba(0, 0, 0, 0.05);
  border-radius: 18px;
  background: linear-gradient(160deg, #ffffff 0%, #fafafc 100%);
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.03);
  transition: box-shadow 200ms ease;
}

.record-list article:hover {
  box-shadow: 0 10px 28px rgba(0, 0, 0, 0.05);
}

.record-list article strong {
  font-size: 15px;
  font-weight: 700;
  color: #1d1d1f;
  letter-spacing: -0.01em;
}

.record-list article span {
  font-size: 13px;
  color: #6e6e73;
  line-height: 1.55;
}

.record-tags {
  margin-top: 2px;
  gap: 7px;
}

.record-tags :deep(.el-tag) {
  min-height: 24px;
  border: none;
  border-radius: 999px;
  background: rgba(0, 122, 255, 0.1);
  color: #007aff;
  font-weight: 600;
  font-size: 11px;
  padding: 0 10px;
}

.record-tags :deep(.el-tag.el-tag--success) {
  background: rgba(52, 199, 89, 0.15);
  color: #248a3d;
}

.record-tags :deep(.el-tag.el-tag--warning) {
  background: rgba(255, 149, 0, 0.15);
  color: #a45f00;
}

.record-tags :deep(.el-tag.el-tag--danger) {
  background: rgba(255, 59, 48, 0.14);
  color: #d70015;
}

.record-tags :deep(.el-tag.el-tag--info) {
  background: rgba(142, 142, 147, 0.14);
  color: #636366;
}

.record-tags :deep(.el-button) {
  border-radius: 12px;
  font-weight: 600;
}

/* ===== Registration Card ===== */
.reg-card-head {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.reg-date {
  color: #86868b;
  font-size: 13px;
}

/* ===== Next Step Card ===== */
.next-step-card {
  padding: 16px 18px;
  border-radius: 18px;
  background: linear-gradient(160deg, #f5f5f7 0%, #ececf1 100%);
  border: 1px solid rgba(0, 0, 0, 0.04);
}

.next-step-label {
  color: #0f766e;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.04em;
  margin-bottom: 6px;
}

.next-step-desc {
  color: #3a3a3c;
  font-size: 14px;
  line-height: 1.6;
  font-weight: 500;
}

/* ===== Metric Row ===== */
.metric-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.metric-item {
  position: relative;
  padding: 16px 16px 14px;
  border: none;
  border-radius: 18px;
  background: linear-gradient(160deg, #ffffff 0%, #f5f5f7 100%);
  box-shadow: 0 1px 0 rgba(255, 255, 255, 0.9) inset, 0 6px 18px rgba(0, 0, 0, 0.035);
  overflow: hidden;
}

.metric-unpaid::before {
  content: "";
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background: linear-gradient(180deg, #d97706, rgba(217, 119, 6, 0.15));
}

.metric-paid::before {
  content: "";
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background: linear-gradient(180deg, #0f766e, rgba(15, 118, 110, 0.15));
}

/* ===== Bill Card ===== */
.bill-card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
}

.bill-card-head strong {
  font-size: 15px;
  font-weight: 700;
  color: #1d1d1f;
}

.bill-amount {
  font-size: 18px;
  font-weight: 700;
  color: #0f766e;
  letter-spacing: -0.01em;
  flex-shrink: 0;
}

.bill-no {
  color: #86868b;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-all;
}

/* ===== Phone Detail Modal ===== */
.phone-detail-mask {
  position: absolute;
  inset: 0;
  z-index: 92;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px 16px 34px;
  background: rgba(29, 29, 31, 0.28);
  backdrop-filter: blur(10px) saturate(150%);
}

.phone-detail-panel {
  width: min(100%, 356px);
  max-height: min(76vh, 640px);
  overflow-y: auto;
  padding: 10px 16px 18px;
  border: 1px solid rgba(255, 255, 255, 0.82);
  border-radius: 26px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.98) 0%, rgba(248, 250, 252, 0.96) 100%);
  box-shadow: 0 26px 70px rgba(15, 23, 42, 0.22), inset 0 1px 0 rgba(255, 255, 255, 0.92);
  -ms-overflow-style: none;
  scrollbar-width: none;
}

.phone-detail-panel::-webkit-scrollbar {
  display: none;
}

.phone-detail-grabber {
  width: 44px;
  height: 4px;
  margin: 0 auto 12px;
  border-radius: 999px;
  background: rgba(60, 60, 67, 0.22);
}

.phone-detail-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.phone-detail-header span,
.phone-detail-total span,
.phone-detail-grid span {
  display: block;
  color: #86868b;
  font-size: 11px;
  font-weight: 700;
  line-height: 1.3;
}

.phone-detail-header h2 {
  margin: 4px 0 0;
  color: #1d1d1f;
  font-size: 20px;
  font-weight: 800;
  letter-spacing: 0;
  line-height: 1.18;
}

.phone-detail-header :deep(.el-button) {
  flex-shrink: 0;
  width: 32px;
  height: 32px;
  margin: -4px -4px 0 0;
  background: rgba(242, 242, 247, 0.9);
  color: #1d1d1f;
}

.phone-detail-total {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 6px 12px;
  align-items: center;
  padding: 16px;
  border-radius: 20px;
  background: linear-gradient(150deg, #ecfbf8 0%, #f5f8ff 100%);
  border: 1px solid rgba(15, 118, 110, 0.08);
}

.phone-detail-total strong {
  grid-column: 1;
  color: #0f766e;
  font-size: 30px;
  font-weight: 800;
  letter-spacing: 0;
  line-height: 1.05;
}

.phone-detail-total :deep(.el-tag) {
  grid-column: 2;
  grid-row: 1 / span 2;
  align-self: center;
  border: none;
  border-radius: 999px;
  font-weight: 700;
}

.phone-detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin-top: 12px;
}

.phone-detail-grid > div {
  min-width: 0;
  padding: 12px;
  border-radius: 16px;
  background: rgba(245, 245, 247, 0.92);
}

.phone-detail-grid strong {
  display: block;
  margin-top: 5px;
  color: #1d1d1f;
  font-size: 13px;
  font-weight: 700;
  line-height: 1.35;
  word-break: break-word;
}

.phone-detail-subtitle {
  margin: -6px 0 12px;
  color: #6b7280;
  font-size: 13px;
  line-height: 1.55;
}

.phone-detail-grid-detail {
  margin-top: 0;
}

.phone-detail-grid .detail-grid-wide {
  grid-column: 1 / -1;
}

.phone-detail-grid :deep(.el-tag) {
  width: fit-content;
  max-width: 100%;
  margin-top: 6px;
  border: none;
  border-radius: 999px;
  font-weight: 700;
}

.phone-detail-section {
  margin-top: 14px;
  padding: 14px;
  border-radius: 18px;
  background: #ffffff;
  border: 1px solid rgba(0, 0, 0, 0.045);
  box-shadow: 0 8px 22px rgba(15, 23, 42, 0.035);
}

.phone-detail-section h3 {
  margin: 0 0 10px;
  color: #1d1d1f;
  font-size: 14px;
  font-weight: 800;
  letter-spacing: 0;
}

.phone-detail-section p {
  margin: 0;
  color: #5f6368;
  font-size: 13px;
  line-height: 1.6;
}

.phone-detail-text {
  white-space: pre-wrap;
  word-break: break-word;
}

.phone-detail-record {
  padding: 10px 12px;
  border-radius: 12px;
  background: #f3faf8;
  color: #0f766e !important;
  font-weight: 700;
}

.phone-detail-record + .phone-detail-record {
  margin-top: 8px;
}

.phone-detail-table-wrap {
  overflow-x: auto;
  max-width: 100%;
}

.phone-detail-table-wrap :deep(.el-table) {
  min-width: 100%;
  border-radius: 12px;
  font-size: 12px;
}

.phone-detail-table-wrap :deep(.el-table__cell) {
  padding: 7px 0;
}

.phone-timeline {
  display: flex;
  flex-direction: column;
  gap: 13px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.phone-timeline li {
  display: grid;
  grid-template-columns: 12px minmax(0, 1fr);
  gap: 10px;
}

.timeline-dot {
  width: 10px;
  height: 10px;
  margin-top: 5px;
  border-radius: 999px;
  background: #007aff;
  box-shadow: 0 0 0 4px rgba(0, 122, 255, 0.1);
}

.timeline-dot-success {
  background: #34c759;
  box-shadow: 0 0 0 4px rgba(52, 199, 89, 0.12);
}

.timeline-dot-warning {
  background: #ff9500;
  box-shadow: 0 0 0 4px rgba(255, 149, 0, 0.12);
}

.timeline-dot-danger {
  background: #ff3b30;
  box-shadow: 0 0 0 4px rgba(255, 59, 48, 0.12);
}

.phone-timeline strong {
  display: inline;
  color: #1d1d1f;
  font-size: 13px;
  font-weight: 800;
  line-height: 1.35;
}

.phone-timeline span {
  display: inline-flex;
  margin-left: 8px;
  color: #0f766e;
  font-size: 12px;
  font-weight: 700;
}

.phone-timeline p {
  margin: 4px 0 0;
}

.phone-timeline small {
  display: block;
  margin-top: 3px;
  color: #a0a0a6;
  font-size: 11px;
  line-height: 1.4;
}

.phone-detail-fade-enter-active,
.phone-detail-fade-leave-active {
  transition: opacity 180ms ease;
}

.phone-detail-fade-enter-active .phone-detail-panel,
.phone-detail-fade-leave-active .phone-detail-panel {
  transition: transform 200ms ease, opacity 180ms ease;
}

.phone-detail-fade-enter-from,
.phone-detail-fade-leave-to {
  opacity: 0;
}

.phone-detail-fade-enter-from .phone-detail-panel,
.phone-detail-fade-leave-to .phone-detail-panel {
  opacity: 0;
  transform: translateY(14px) scale(0.98);
}

/* ===== Care Card (medicine/record) ===== */
.care-card-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.care-badge {
  flex-shrink: 0;
  padding: 3px 9px;
  border-radius: 8px;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.04em;
  color: #ffffff !important;
}

.care-badge-exam { background: #2563eb; }
.care-badge-lab { background: #7c3aed; }
.care-badge-treat { background: #db2777; }
.care-badge-rx { background: #0f766e; }
.care-badge-drug { background: #0891b2; }
.care-badge-record { background: #4b5563; }
.care-badge-visit { background: #0f766e; }

.care-item-name {
  color: #6e6e73;
  font-size: 13px;
  line-height: 1.55;
}

/* ===== Notice Card ===== */
.notice-card {
  gap: 8px;
}

.notice-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.notice-card-head strong {
  font-size: 14px;
  font-weight: 700;
}

.notice-content {
  color: #6e6e73;
  font-size: 13px;
  line-height: 1.55;
}

/* ===== Stream Box ===== */
.stream-box {
  overflow: auto;
  max-height: 220px;
  padding: 15px 16px;
  border: none;
  border-radius: 20px 20px 20px 4px;
  background: rgba(255, 255, 255, 0.7);
  backdrop-filter: blur(20px) saturate(160%);
  margin: 12px 0 0;
  white-space: pre-wrap;
  color: #264557;
  font-size: 13px;
  line-height: 1.6;
  font-family: inherit;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.035), inset 0 0 0 1px rgba(255, 255, 255, 0.75);
  -ms-overflow-style: none;
  scrollbar-width: none;
}

.stream-box::-webkit-scrollbar {
  display: none;
}

/* ===== Empty State ===== */
.tab-body :deep(.el-empty) {
  padding: 32px 0;
}

.tab-body :deep(.el-empty__description) {
  color: #a8a8ae;
  font-size: 13px;
}

/* ===== Native Indoor 3D Nav Entry & Fullscreen Phone Screen ===== */
.nav-entry-card {
  width: 100%;
  border: 1px solid rgba(31, 122, 168, 0.2);
  border-radius: 20px;
  padding: 14px 16px;
  background: linear-gradient(135deg, rgba(235, 247, 252, 0.95) 0%, rgba(236, 248, 244, 0.95) 100%);
  box-shadow: 0 10px 24px rgba(19, 43, 64, 0.06);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  text-align: left;
  cursor: pointer;
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}

.nav-entry-card:hover {
  transform: translateY(-1px);
  box-shadow: 0 14px 28px rgba(19, 43, 64, 0.1);
}

.nav-entry-left {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.nav-entry-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  font-weight: 700;
  color: #1f7aa8;
}

.nav-pulse {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2f9b7c;
  box-shadow: 0 0 0 3px rgba(47, 155, 124, 0.22);
}

.nav-entry-dest {
  font-size: 14px;
  font-weight: 800;
  color: #203243;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.nav-entry-sub {
  font-size: 11.5px;
  color: #6e7f8d;
}

.nav-entry-cta {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 9px 12px;
  border-radius: 12px;
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  box-shadow: 0 6px 16px rgba(31, 122, 168, 0.25);
}

.next-step-head,
.tab-section-head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.p-nav-screen {
  position: absolute;
  inset: 0;
  z-index: 80;
  background: #dceaf7;
  display: flex;
  flex-direction: column;
  padding-top: 38px;
}

.nav-panel-loading {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #0f4c6e;
  font-size: 13px;
  background: linear-gradient(180deg, #eef6fc 0%, #dfeef9 100%);
}

.nav-screen-slide-enter-active,
.nav-screen-slide-leave-active {
  transition: transform 0.26s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.2s ease;
}

.nav-screen-slide-enter-from,
.nav-screen-slide-leave-to {
  transform: translateX(100%);
  opacity: 0.6;
}

@media (max-width: 520px) {
  .timeline {
    grid-template-columns: repeat(5, minmax(0, 1fr));
  }

  .metric-row {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
