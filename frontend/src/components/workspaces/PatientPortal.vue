<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  Bell,
  Calendar,
  ChatDotRound,
  CircleCheck,
  Document,
  FirstAidKit,
  Refresh,
  Tickets,
  Wallet
} from "@element-plus/icons-vue";
import { useAuthStore } from "../../stores/auth";
import { useNotificationStore } from "../../stores/notification";
import { useWorkflowStore } from "../../stores/workflow";
import type { ChargeBill, DispenseOrder, PrescriptionRecord, ScheduleItem } from "../../types";
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";

const auth = useAuthStore();
const notifications = useNotificationStore();
const workflow = useWorkflowStore();
const activeTab = ref("triage");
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
const MOBILE_PHONE_PATTERN = /^1[3-9]\d{9}$/;

const profileForm = reactive({
  realName: workflow.patient.realName,
  phone: workflow.patient.phone,
  gender: workflow.patient.gender,
  birthDate: workflow.patient.birthDate,
  idDocumentType: workflow.patient.idDocumentType,
  idDocumentNo: workflow.patient.idDocumentNo,
  address: workflow.patient.address
});
const profilePhoneError = computed(() => {
  const phone = profileForm.phone.trim();
  return phone && !MOBILE_PHONE_PATTERN.test(phone) ? "请输入有效的患者手机号" : "";
});

const triageForm = reactive({
  chiefComplaint: "咳嗽、咽痛两天，低热",
  symptomDescription: "受凉后出现咽痛、鼻塞、干咳，体温 37.8℃，无胸闷气促。",
  medicalHistory: "既往体健，无药物过敏史。",
  visitPurpose: "希望完成 AI 预问诊并预约合适医生。"
});

const unpaidBills = computed(() => workflow.bills.filter((bill) => bill.status === "UNPAID"));
const paidBills = computed(() => workflow.bills.filter((bill) => bill.status === "PAID"));
const hasArchivedRecord = computed(() => workflow.medicalRecords.some((item) => String(item.status).toUpperCase() === "ARCHIVED"));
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
    workflow.triage?.promptVersion ? `Prompt ${workflow.triage.promptVersion}` : "",
    workflow.triage?.aiRecordId ? `AI记录 #${workflow.triage.aiRecordId}` : "",
    workflow.triageStreamSessionNo ? `流式会话 ${workflow.triageStreamSessionNo}` : ""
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

const selectedScheduleText = computed(() => {
  const schedule = workflow.selectedSchedule;
  if (!schedule) return "未选择排班";
  return `${schedule.departmentName} · ${schedule.doctorName} · ${schedule.scheduleDate} ${formatTimeSlot(schedule.timeSlot)}`;
});

const currentRegistration = computed(() => workflow.registration || workflow.registrations[0]);
const currentQueueTicketId = computed(() => currentRegistration.value?.queueTicketId);
const currentQueueTicket = computed(() => workflow.queue.find((item) => Number(item.id) === currentQueueTicketId.value));
const TERMINAL_REGISTRATION_STATUSES = new Set(["COMPLETED", "CANCELLED", "DONE", "ARCHIVED"]);
const CANCELLABLE_REGISTRATION_STATUSES = new Set(["WAIT_PAY_BILL_PENDING", "WAITING_PAYMENT"]);
const completedRegistrationStatuses = new Set(["COMPLETED", "DONE", "ARCHIVED"]);

const nextStepTitle = computed(() => {
  if (!workflow.registration && !workflow.registrations.length) return "选择推荐排班";
  const status = String(currentRegistration.value?.status || "").toUpperCase();
  if (completedRegistrationStatuses.has(status) || hasArchivedRecord.value) return "就诊已完成";
  if (status === "CANCELLED") return "挂号已取消";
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
  if (unpaidBills.value.length) return "缴费后系统会尝试生成候诊队列。";
  if (ticket) return `当前候诊票 ${ticket}，请留意叫号。`;
  return "缴费已完成，请等待候诊队列刷新。";
});

const patientTimeline = computed(() => [
  { label: "AI 问诊", done: Boolean(workflow.triage), icon: ChatDotRound },
  { label: "线上挂号", done: Boolean(workflow.registration || workflow.registrations.length), icon: Tickets },
  { label: "缴费", done: workflow.bills.length > 0 && unpaidBills.value.length === 0, icon: Wallet },
  { label: "诊疗结果", done: hasCareTasks.value, icon: FirstAidKit },
  { label: "病历归档", done: hasArchivedRecord.value, icon: Document }
]);

function syncProfileForm() {
  Object.assign(profileForm, {
    realName: workflow.patient.realName,
    phone: workflow.patient.phone,
    gender: workflow.patient.gender,
    birthDate: workflow.patient.birthDate,
    idDocumentType: workflow.patient.idDocumentType,
    idDocumentNo: workflow.patient.idDocumentNo,
    address: workflow.patient.address
  });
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
    ARCHIVED: "已归档",
    SAVED: "已保存"
  };
  return map[status || ""] || status || "";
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

function billTimeline(bill: ChargeBill): EvidenceTimelineItem[] {
  const invoices = billInvoices(bill.id);
  return [
    {
      title: "费用单创建",
      status: "CREATED",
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

function taskTimeline(item: any, typeName: string): EvidenceTimelineItem[] {
  const normalized = String(item.status || "").toUpperCase();
  return [
    {
      title: `${typeName}任务创建`,
      status: "CREATED",
      description: `就诊 ID ${item.visitCaseId || "-"}，项目 ${item.itemName || "-"}。`,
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
      status: "FINAL_RESULT_CONFIRMED",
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
      description: `处方 ${item.prescriptionNo || item.id}，总金额 ￥${Number(item.totalAmount || 0).toFixed(2)}。`,
      type: timelineType(item.status)
    },
    ...(item.aiReview ? [{
      title: "AI 药事审核",
      status: item.aiReview.reviewStatus,
      time: item.aiReview.reviewedAt || item.aiReview.boundAt,
      description: item.aiReview.medicationSuggestions || item.aiReview.interactionWarnings || "AI 审核记录已绑定。",
      type: timelineType(item.aiReview.reviewStatus)
    }] : []),
    ...(item.chargeBillId ? [{
      title: "费用关联",
      status: formatPaymentStatus(paymentStatus),
      time: item.payment?.paidAt,
      description: `费用单 #${item.chargeBillId}，已付 ￥${Number(item.payment?.paidAmount || 0).toFixed(2)}。`,
      type: timelineType(paymentStatus)
    }] : []),
    ...(item.payment?.refundStatus && item.payment.refundStatus !== "NONE" ? [{
      title: "退费回写",
      status: formatOrderStatus(item.payment.refundStatus) || item.payment.refundStatus,
      time: item.payment.refundedAt,
      description: `退费单 #${item.payment.refundRecordId || "-"}，已退 ￥${Number(item.payment.refundedAmount || 0).toFixed(2)}。`,
      type: timelineType(item.payment.refundStatus)
    }] : [])
  ];
}

function dispenseTimeline(item: DispenseOrder): EvidenceTimelineItem[] {
  return [
    {
      title: "发药单生成",
      status: "CREATED",
      description: `关联处方 #${item.prescriptionId}，费用单 #${item.chargeBillId || "-"}。`,
      type: "info"
    },
    ...(item.paidAt ? [{
      title: "支付流水确认",
      status: "PAID",
      time: item.paidAt,
      description: `支付流水 #${item.paymentRecordId || "-"}，金额 ￥${Number(item.paidAmount || 0).toFixed(2)}。`,
      type: "success" as const
    }] : []),
    ...(item.preparedAt ? [{
      title: "药房备药",
      status: "PREPARED",
      time: item.preparedAt,
      description: `备药人 #${item.preparedByStaffId || "-"}。`,
      type: "info" as const
    }] : []),
    {
      title: "发药状态",
      status: formatOrderStatus(item.status) || item.status,
      time: item.dispensedAt,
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
  const invoices = billInvoices(bill.id);
  openEvidenceDetail({
    title: `${billTitle(bill)}详情`,
    subtitle: "费用单、支付、退款、发票和业务关联证据",
    summary: [
      { label: "费用单ID", value: bill.id },
      { label: "费用单号", value: bill.billNo },
      { label: "业务类型", value: bill.businessType },
      { label: "关联业务ID", value: bill.businessId || bill.medicalOrderId || bill.registrationId },
      { label: "金额", value: `￥${amount(bill)}` },
      { label: "已收", value: `￥${Number(bill.paidAmount || 0).toFixed(2)}` },
      { label: "已退", value: `￥${Number(bill.refundedAmount || 0).toFixed(2)}` },
      { label: "状态", value: formatPaymentStatus(bill.status), tagType: billTagType(bill.status) as any },
      { label: "科室", value: bill.departmentName },
      { label: "就诊ID", value: bill.visitCaseId }
    ],
    timeline: billTimeline(bill),
    sections: [
      {
        title: "关联证据",
        records: [
          `患者 ID：${bill.patientId || workflow.patient.patientId || "-"}`,
          `挂号单 ID：${bill.registrationId || "-"}`,
          `医嘱/业务 ID：${bill.medicalOrderId || bill.businessId || "-"}`,
          `支付时间：${bill.paidAt || "未支付或后端未返回"}`
        ]
      },
      {
        title: "发票记录",
        table: {
          title: "发票记录",
          rows: invoices as any[],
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
      }
    ],
    raw: bill
  });
}

function openTaskDetail(item: any, typeName: string) {
  openEvidenceDetail({
    title: `${typeName}任务 #${item.id}`,
    subtitle: "任务详情、执行摘要和结果回流证据",
    summary: [
      { label: "任务ID", value: item.id },
      { label: "就诊ID", value: item.visitCaseId },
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
          { label: "最终结果ID", value: item.finalResult?.id },
          { label: "结论", value: item.finalResult?.conclusion, span: 2 }
        ],
        text: item.finalResult?.resultContent
      }
    ],
    raw: item
  });
}

function openPrescriptionDetail(item: PrescriptionRecord) {
  openEvidenceDetail({
    title: `处方 #${item.id}`,
    subtitle: "处方明细、药事审核、缴费和退费证据",
    summary: [
      { label: "处方号", value: item.prescriptionNo || item.id },
      { label: "就诊ID", value: item.visitCaseId },
      { label: "费用单", value: item.chargeBillId },
      { label: "状态", value: formatOrderStatus(item.status) || item.status, tagType: timelineType(item.status) as any },
      { label: "支付状态", value: prescriptionPaymentText(item), tagType: prescriptionPaymentTag(item) as any },
      { label: "总金额", value: `￥${Number(item.totalAmount || 0).toFixed(2)}` },
      { label: "撤回原因", value: item.withdrawReason, span: 2 },
      { label: "人工覆盖原因", value: item.manualOverrideReason, span: 2 }
    ],
    timeline: prescriptionTimeline(item),
    sections: [
      {
        title: "药品明细",
        table: {
          title: "药品明细",
          rows: (item.items || []) as any[],
          columns: [
            { prop: "drugName", label: "药品" },
            { prop: "dosage", label: "剂量" },
            { prop: "usageMethod", label: "用法" },
            { prop: "frequency", label: "频次" },
            { prop: "quantity", label: "数量", width: 90 },
            { prop: "amount", label: "金额", width: 100 },
            { prop: "remarks", label: "备注" }
          ],
          emptyText: "暂无处方药品明细"
        }
      },
      {
        title: "AI 与支付证据",
        items: [
          { label: "AI审核ID", value: item.aiReview?.id },
          { label: "风险等级", value: item.aiReview?.riskLevel },
          { label: "相互作用", value: item.aiReview?.interactionWarnings, span: 2 },
          { label: "用药建议", value: item.aiReview?.medicationSuggestions, span: 2 },
          { label: "支付流水", value: item.payment?.paymentRecordId },
          { label: "退费单", value: item.payment?.refundRecordId },
          { label: "退费来源事件", value: item.payment?.refundSourceEventId, span: 2 }
        ]
      }
    ],
    raw: item
  });
}

function openDispenseDetail(item: DispenseOrder) {
  openEvidenceDetail({
    title: `发药单 #${item.id}`,
    subtitle: "取药、退药、退款和药品明细证据",
    summary: [
      { label: "发药单号", value: item.dispenseNo || item.id },
      { label: "处方ID", value: item.prescriptionId },
      { label: "患者", value: item.patientName || workflow.patient.realName },
      { label: "费用单", value: item.chargeBillId },
      { label: "支付流水", value: item.paymentRecordId },
      { label: "金额", value: `￥${Number(item.paidAmount || 0).toFixed(2)}` },
      { label: "发药状态", value: formatOrderStatus(item.status) || item.status, tagType: dispenseTagType(item) as any },
      { label: "退药状态", value: formatOrderStatus(item.returnStatus) || item.returnStatus || "无", tagType: dispenseTagType(item) as any }
    ],
    timeline: dispenseTimeline(item),
    sections: [{
      title: "发药药品明细",
      table: {
        title: "发药药品明细",
        rows: (item.items || []) as any[],
        columns: [
          { prop: "drugName", label: "药品" },
          { prop: "dosage", label: "剂量" },
          { prop: "usageMethod", label: "用法" },
          { prop: "frequency", label: "频次" },
          { prop: "quantity", label: "数量", width: 90 },
          { prop: "amount", label: "金额", width: 100 },
          { prop: "remarks", label: "备注" }
        ],
        emptyText: "暂无发药明细"
      }
    }],
    raw: item
  });
}

function openRecordDetail(item: any) {
  const sections: EvidenceSection[] = [
    {
      title: "病历正文",
      items: [
        { label: "主诉", value: item.chiefComplaint, span: 2 },
        { label: "现病史", value: item.presentIllness || item.medicalRecordContent || item.content, span: 2 },
        { label: "既往史", value: item.pastHistory, span: 2 },
        { label: "体格检查", value: item.physicalExam, span: 2 },
        { label: "诊断结论", value: item.diagnosis || item.diagnosisName, span: 2 }
      ]
    },
    {
      title: "检查检验与处置摘要",
      items: [
        { label: "辅助检查摘要", value: item.auxiliaryExamSummary, span: 2 },
        { label: "处置/用药摘要", value: item.treatmentSummary, span: 2 },
        { label: "治疗意见", value: item.treatmentAdvice, span: 2 }
      ],
      records: [
        workflow.examTasks.length ? `检查任务 ${workflow.examTasks.map((task) => `#${task.id} ${formatOrderStatus(task.status) || task.status}`).join("，")}` : "",
        workflow.labTasks.length ? `检验任务 ${workflow.labTasks.map((task) => `#${task.id} ${formatOrderStatus(task.status) || task.status}`).join("，")}` : "",
        workflow.treatmentTasks.length ? `处置任务 ${workflow.treatmentTasks.map((task) => `#${task.id} ${formatOrderStatus(task.status) || task.status}`).join("，")}` : "",
        workflow.dispenseOrders.length ? `发药单 ${workflow.dispenseOrders.map((order) => `#${order.id} ${formatOrderStatus(order.status) || order.status}`).join("，")}` : ""
      ].filter(Boolean)
    }
  ];
  openEvidenceDetail({
    title: item.recordNo || `病历 #${item.id}`,
    subtitle: "电子病历详情、诊断记录和归档证据",
    summary: [
      { label: "病历ID", value: item.id },
      { label: "病历号", value: item.recordNo },
      { label: "就诊ID", value: item.visitCaseId },
      { label: "患者", value: item.patientName || workflow.patient.realName },
      { label: "状态", value: formatOrderStatus(item.status) || item.status, tagType: timelineType(item.status) as any },
      { label: "版本", value: item.version },
      { label: "医生确认", value: item.confirmedByStaffId ? `医生 #${item.confirmedByStaffId}` : "-" },
      { label: "确认时间", value: item.confirmedAt || "-" },
      { label: "关联草稿", value: item.draftId || "-" },
      { label: "主诉", value: item.chiefComplaint, span: 2 },
      { label: "诊断", value: item.diagnosis || item.diagnosisName, span: 2 }
    ],
    timeline: [
      { title: "AI 草稿与医生确认", status: "CONFIRMED", time: item.confirmedAt || item.createdAt, description: item.draftId ? `AI 草稿 #${item.draftId} 经医生编辑确认。` : "医生人工确认正式病历。", type: "info" },
      { title: "病历归档", status: formatOrderStatus(item.status) || item.status, time: item.archivedAt || item.updatedAt, description: "归档后患者端可查看病案资料。", type: timelineType(item.status) }
    ],
    sections,
    raw: item
  });
}

function openVisitDetail(item: any) {
  openEvidenceDetail({
    title: item.visitNo || `就诊记录 #${item.visitCaseId}`,
    subtitle: "就诊状态、医嘱数量和归档可见性证据",
    summary: [
      { label: "就诊ID", value: item.visitCaseId },
      { label: "就诊号", value: item.visitNo },
      { label: "挂号单", value: item.registrationId },
      { label: "患者", value: item.patientName || workflow.patient.realName },
      { label: "科室", value: item.departmentName },
      { label: "医生", value: item.doctorName },
      { label: "日期", value: item.appointmentDate },
      { label: "状态", value: formatOrderStatus(item.status) || item.status, tagType: timelineType(item.status) as any },
      { label: "初诊", value: item.hasInitialConsultation },
      { label: "诊断数", value: item.diagnosisCount },
      { label: "医嘱数", value: item.orderCount }
    ],
    timeline: [
      { title: "接诊建档", status: "IN_CONSULTATION", description: `挂号单 #${item.registrationId || "-"} 进入就诊。`, type: "info" },
      { title: "诊疗推进", status: formatOrderStatus(item.status) || item.status, description: `诊断 ${item.diagnosisCount || 0} 条，医嘱 ${item.orderCount || 0} 条。`, type: timelineType(item.status) },
      ...(String(item.status).toUpperCase() === "ARCHIVED" ? [{ title: "病历归档", status: "ARCHIVED", description: "患者端已可查看归档病历。", type: "success" as const }] : [])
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
    syncProfileForm();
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

async function updateProfile() {
  await withPatientAction("profile", async () => {
    if (profilePhoneError.value) {
      ElMessage.error("请输入有效的患者手机号");
      return;
    }
    await ElMessageBox.confirm("确认保存个人资料变更？保存后将同步患者档案。", "确认保存资料", {
      type: "warning",
      confirmButtonText: "确认保存",
      cancelButtonText: "取消"
    });
    await workflow.updatePatientProfile(profileForm);
    syncProfileForm();
  });
}

async function runTriage() {
  await withPatientAction("triage", async () => {
    await workflow.triageConsult({ ...triageForm });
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

onMounted(refreshAll);
</script>

<template>
  <section class="patient-portal">
    <div class="phone-shell surface">
      <header class="phone-header">
        <div class="phone-header-text">
          <p class="muted">东软云医院</p>
          <h2>{{ workflow.patient.realName || "患者端" }}</h2>
        </div>
        <el-button :icon="Refresh" circle :loading="refreshing" @click="refreshAll" />
      </header>

      <div class="patient-card">
        <div class="patient-card-item">
          <span class="muted">病历号</span>
          <strong>{{ workflow.patient.recordNo || workflow.patient.patientId || "未建档" }}</strong>
        </div>
        <div class="patient-card-item">
          <span class="muted">手机号</span>
          <strong>{{ workflow.patient.phone }}</strong>
        </div>
      </div>

      <div class="timeline">
        <div v-for="item in patientTimeline" :key="item.label" :class="{ done: item.done }">
          <el-icon><component :is="item.done ? CircleCheck : item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </div>
      </div>

      <el-tabs v-model="activeTab" stretch class="patient-tabs">
        <el-tab-pane label="问诊" name="triage">
          <div class="tab-body">
            <h3>AI 预问诊与智能分诊</h3>
            <el-form label-position="top">
              <el-form-item label="主诉">
                <el-input v-model="triageForm.chiefComplaint" />
              </el-form-item>
              <el-form-item label="症状描述">
                <el-input v-model="triageForm.symptomDescription" type="textarea" :rows="3" />
              </el-form-item>
              <el-form-item label="既往史">
                <el-input v-model="triageForm.medicalHistory" />
              </el-form-item>
              <el-form-item label="就诊诉求">
                <el-input v-model="triageForm.visitPurpose" />
              </el-form-item>
              <div class="action-row">
                <el-button type="primary" :loading="patientAction === 'triage' || workflow.busy" :disabled="Boolean(patientAction) || workflow.busy" @click="runTriage">开始分诊</el-button>
                <el-button :loading="patientAction === 'stream' || workflow.busy" :disabled="Boolean(patientAction) || workflow.busy" @click="runStream">流式说明</el-button>
                <el-button :loading="patientAction === 'stream-cancel' || workflow.busy" :disabled="Boolean(patientAction) || workflow.busy" @click="cancelStream">取消流式</el-button>
              </div>
            </el-form>

            <div v-if="workflow.triage" class="result-card">
              <div class="result-head">
                <strong>{{ workflow.triage.departmentName || workflow.triage.department || "推荐科室" }}</strong>
                <el-tag type="warning">紧急程度 {{ formatUrgency(workflow.triage.urgency) }}</el-tag>
                <el-tag effect="plain">{{ triageStatusText }}</el-tag>
              </div>
              <p>{{ workflow.triage.reason || workflow.triage.summary || "AI 已完成分诊建议。" }}</p>
              <p v-if="triageEvidenceText" class="muted">{{ triageEvidenceText }}</p>
              <p v-if="workflow.triage.ragHitSummary" class="muted">知识库：{{ formatRagStatus(workflow.triage.ragHitSummary) }}</p>
              <p class="muted">推荐医生：{{ recommendedDoctorsText }}</p>
              <div class="doctor-list">
                <button v-for="doctor in recommendedDoctors" :key="doctor.doctorProfileId" type="button" @click="loadSchedules(Number(doctor.doctorProfileId))">
                  {{ doctor.doctorName }} · {{ doctor.title || "医生" }} · 选择挂号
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
                <strong>流式生成内容</strong>
                <el-tag effect="plain">{{ streamStatusText }}</el-tag>
              </div>
              <pre class="stream-box">{{ streamText }}</pre>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane label="挂号" name="register">
          <div class="tab-body">
            <h3>推荐挂号</h3>
            <div class="selected-line">
              <el-icon><Calendar /></el-icon>
              <span>{{ selectedScheduleText }}</span>
            </div>
            <div class="action-row">
              <el-button :loading="workflow.busy" :disabled="Boolean(patientAction)" @click="loadSchedules()">刷新排班</el-button>
              <el-button type="primary" :disabled="!workflow.selectedSchedule || Boolean(patientAction) || workflow.busy" :loading="patientAction === 'registration' || workflow.busy" @click="createRegistration">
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
                <strong>{{ schedule.departmentName }} · {{ schedule.doctorName }}</strong>
                <span>{{ schedule.scheduleDate }} {{ formatTimeSlot(schedule.timeSlot) }} · 余号 {{ schedule.remainingQuota }}</span>
                <span v-if="schedule.recommendationReason" class="muted">{{ schedule.recommendationReason }}</span>
              </button>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane label="候诊" name="queue">
          <div class="tab-body">
            <h3>我的挂号与候诊</h3>
            <template v-if="workflow.registrations.length">
              <div class="record-list">
                <article v-for="item in workflow.registrations" :key="item.id">
                  <strong>{{ item.departmentName }} · {{ item.doctorName }}</strong>
                  <span>{{ item.appointmentDate }} {{ formatTimeSlot(item.timeSlot) }}</span>
                  <div class="record-tags">
                    <el-tag>{{ registrationStatusText(item) }}</el-tag>
                    <el-tag :type="item.paymentStatus === 'PAID' ? 'success' : 'warning'">{{ formatPaymentStatus(item.paymentStatus) }}</el-tag>
                    <el-tag v-if="item.compensationStatus === 'PENDING'" type="warning">需刷新确认</el-tag>
                    <el-tag v-if="item.queueTicketId" type="success">候诊票 #{{ item.queueTicketId }}</el-tag>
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
              <div class="selected-line">
                <el-icon><Tickets /></el-icon>
                <span>{{ nextStepTitle }}：{{ nextStepDescription }}</span>
              </div>
            </template>
            <el-empty v-else description="暂无挂号记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="缴费" name="billing">
          <div class="tab-body">
            <h3>缴费与发票状态</h3>
            <div class="metric-row">
              <div><span class="muted">待缴费</span><strong>{{ unpaidBills.length }}</strong></div>
              <div><span class="muted">已支付</span><strong>{{ paidBills.length }}</strong></div>
            </div>
            <div class="selected-line">
              <el-icon><Wallet /></el-icon>
              <span>挂号费：{{ registrationPaymentText }}</span>
            </div>
            <div v-if="workflow.bills.length" class="record-list">
              <article v-for="bill in workflow.bills" :key="bill.id">
                <strong>{{ billDisplayTitle(bill) }} · ￥{{ amount(bill) }}</strong>
                <span>
                  {{ bill.billNo || `费用单 ${bill.id}` }}
                  <template v-if="bill.departmentName"> · {{ bill.departmentName }}</template>
                  <template v-if="bill.visitCaseId"> · 就诊 #{{ bill.visitCaseId }}</template>
                </span>
                <div class="record-tags">
                  <el-tag :type="billTagType(bill.status)">{{ formatPaymentStatus(bill.status) }}</el-tag>
                  <el-tag type="info">{{ bill.businessType }}</el-tag>
                  <el-tag v-if="bill.patientId" type="info">患者 #{{ bill.patientId }}</el-tag>
                  <el-tag v-if="Number(bill.refundedAmount || 0) > 0" type="info">
                    已退 ￥{{ Number(bill.refundedAmount || 0).toFixed(2) }}
                  </el-tag>
                  <el-tag v-for="invoice in billInvoices(bill.id)" :key="invoice.id" type="success">
                    发票 {{ invoice.invoiceNo }} · 打印 {{ invoice.printedCount }} 次
                  </el-tag>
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
            <h3>处方、检查检验、取药和处置状态</h3>
            <div class="record-list">
              <article v-for="item in workflow.examTasks" :key="`exam-${item.id}`">
                <strong>检查任务 #{{ item.id }}</strong>
                <span>{{ item.itemName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openTaskDetail(item, '检查')">查看详情</el-button>
                </div>
              </article>
              <article v-for="item in workflow.labTasks" :key="`lab-${item.id}`">
                <strong>检验任务 #{{ item.id }}</strong>
                <span>{{ item.itemName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openTaskDetail(item, '检验')">查看详情</el-button>
                </div>
              </article>
              <article v-for="item in workflow.treatmentTasks" :key="`treatment-${item.id}`">
                <strong>处置任务 #{{ item.id }}</strong>
                <span>{{ item.itemName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openTaskDetail(item, '处置')">查看详情</el-button>
                </div>
              </article>
              <article v-for="item in workflow.prescriptions" :key="`rx-${item.id}`">
                <strong>处方 #{{ item.id }}</strong>
                <span>
                  金额 ￥{{ Number(item.totalAmount || 0).toFixed(2) }}
                  <template v-if="item.chargeBillId"> · 费用单 #{{ item.chargeBillId }}</template>
                </span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-tag :type="prescriptionPaymentTag(item)">{{ prescriptionPaymentText(item) }}</el-tag>
                  <el-tag v-if="item.payment?.refundStatus && item.payment.refundStatus !== 'NONE'" type="info">
                    {{ formatOrderStatus(item.payment.refundStatus) || item.payment.refundStatus }}
                  </el-tag>
                  <el-button size="small" plain @click.stop="openPrescriptionDetail(item)">查看详情</el-button>
                </div>
              </article>
              <article v-for="item in workflow.dispenseOrders" :key="`drug-${item.id}`">
                <strong>发药单 #{{ item.id }}</strong>
                <span>关联处方 #{{ item.prescriptionId }}</span>
                <div class="record-tags">
                  <el-tag :type="dispenseTagType(item)">{{ formatDispenseStatus(item.status) || item.status }}</el-tag>
                  <el-tag v-if="item.returnStatus && item.returnStatus !== 'NONE'" :type="dispenseTagType(item)">
                    {{ formatDispenseStatus(item.returnStatus) || item.returnStatus }}
                  </el-tag>
                  <el-tag v-if="item.chargeBillId" type="info">费用单 #{{ item.chargeBillId }}</el-tag>
                  <el-button size="small" plain @click.stop="openDispenseDetail(item)">查看详情</el-button>
                </div>
              </article>
            </div>
            <el-empty v-if="!hasCareTasks" description="暂无处方、检查检验、处置或取药记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="病历" name="record">
          <div class="tab-body">
            <h3>电子病历与通知</h3>
            <div v-if="workflow.medicalRecords.length" class="record-list">
              <article v-for="item in workflow.medicalRecords" :key="item.id">
                <strong>{{ item.recordNo || `病历 #${item.id}` }}</strong>
                <span>{{ item.patientName || workflow.patient.realName }}</span>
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
              <article v-for="item in workflow.visitOverviews" :key="`visit-${item.visitCaseId}`">
                <strong>{{ item.visitNo || `就诊记录 #${item.visitCaseId}` }}</strong>
                <span>{{ item.departmentName }} · {{ item.doctorName }}</span>
                <div class="record-tags">
                  <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
                  <el-button size="small" plain @click.stop="openVisitDetail(item)">查看详情</el-button>
                </div>
              </article>
            </div>
            <div class="notification-head">
              <el-icon><Bell /></el-icon>
              <strong>实时通知</strong>
            </div>
            <div v-if="notifications.items.length" class="record-list">
              <article v-for="item in notifications.items" :key="item.notificationId">
                <strong>{{ item.title || "通知" }}</strong>
                <span>{{ item.content || item.status }}</span>
                <el-tag size="small" :type="item.status === 'UNREAD' ? 'warning' : 'info'">
                  {{ item.status === "UNREAD" ? "未读" : "已读" }}
                </el-tag>
              </article>
            </div>
            <el-empty v-else description="暂无通知" />
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <aside class="patient-side">
      <section class="surface section">
        <h3 class="section-title">个人中心</h3>
        <el-form label-position="top">
          <el-form-item label="姓名">
            <el-input v-model="profileForm.realName" />
          </el-form-item>
          <el-form-item label="手机号" :error="profilePhoneError">
            <el-input v-model="profileForm.phone" />
          </el-form-item>
          <div class="grid-2">
            <el-form-item label="性别">
              <el-radio-group v-model="profileForm.gender">
                <el-radio-button value="MALE">男</el-radio-button>
                <el-radio-button value="FEMALE">女</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="出生日期">
              <el-date-picker v-model="profileForm.birthDate" value-format="YYYY-MM-DD" type="date" class="full-width" />
            </el-form-item>
          </div>
          <el-form-item label="证件类型">
            <el-select v-model="profileForm.idDocumentType" class="full-width">
              <el-option label="居民身份证" value="ID_CARD" />
              <el-option label="护照（暂不开放）" value="PASSPORT" disabled />
              <el-option label="其他证件（暂不开放）" value="OTHER" disabled />
            </el-select>
          </el-form-item>
          <el-form-item label="身份证号">
            <el-input v-model="profileForm.idDocumentNo" />
          </el-form-item>
          <el-form-item label="地址">
            <el-input v-model="profileForm.address" />
          </el-form-item>
          <el-button type="primary" :loading="patientAction === 'profile' || workflow.busy" :disabled="Boolean(patientAction) || workflow.busy" @click="updateProfile">保存资料</el-button>
        </el-form>
      </section>

      <section class="surface section">
        <h3 class="section-title">就诊闭环状态</h3>
        <div class="coverage-list">
          <span v-for="item in patientTimeline" :key="item.label" :class="{ done: item.done }">
            <el-icon><component :is="item.done ? CircleCheck : item.icon" /></el-icon>
            {{ item.label }}
          </span>
        </div>
      </section>
    </aside>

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
  </section>
</template>

<style scoped>
.patient-portal {
  display: flex;
  flex-direction: column;
  gap: 22px;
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
  gap: 16px;
}

.phone-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 4px 4px 8px;
  background: transparent;
  color: #1d1d1f;
}

.phone-header-text {
  min-width: 0;
}

.phone-header p,
.phone-header h2 {
  margin: 0;
}

.phone-header p.muted {
  color: #0f766e;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.phone-header h2 {
  font-size: 26px;
  font-weight: 700;
  letter-spacing: -0.025em;
  line-height: 1.12;
  margin-top: 4px;
}

.patient-card {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  margin: 0;
}

.patient-card-item,
.metric-row > div {
  position: relative;
  padding: 16px 16px 14px;
  border: none;
  border-radius: 18px;
  background: linear-gradient(160deg, #ffffff 0%, #f5f5f7 100%);
  box-shadow: 0 1px 0 rgba(255, 255, 255, 0.9) inset, 0 6px 18px rgba(0, 0, 0, 0.035);
  overflow: hidden;
}

.patient-card-item::before,
.metric-row > div::before {
  content: "";
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background: linear-gradient(180deg, #0f766e, rgba(15, 118, 110, 0.15));
}

.patient-card .muted,
.metric-row .muted {
  display: block;
  color: #86868b;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
}

.patient-card strong,
.metric-row strong {
  display: block;
  margin-top: 8px;
  color: #1d1d1f;
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.01em;
  word-break: break-all;
}

.timeline {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 7px;
  padding: 0;
}

.timeline div,
.coverage-list span {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-height: 52px;
  padding: 8px 4px;
  border: none;
  border-radius: 14px;
  background: #f5f5f7;
  color: #a8a8ae;
  font-size: 10px;
  font-weight: 600;
  line-height: 1.2;
  text-align: center;
  transition: all 200ms cubic-bezier(0.25, 0.8, 0.25, 1);
}

.timeline div :deep(.el-icon) {
  font-size: 16px;
}

.timeline .done,
.coverage-list .done {
  background: linear-gradient(160deg, #eefaf5 0%, #e0f4ec 100%);
  color: #0f766e;
  font-weight: 700;
  box-shadow: 0 4px 14px rgba(15, 118, 110, 0.12);
}

.patient-tabs {
  padding: 0;
}

.patient-tabs :deep(.el-tabs__header) {
  margin: 0 0 18px;
}

.patient-tabs :deep(.el-tabs__nav-wrap::after) {
  background-color: rgba(0, 0, 0, 0.06);
  height: 1px;
}

.patient-tabs :deep(.el-tabs__item) {
  font-size: 14px;
  font-weight: 600;
  height: 42px;
  padding: 0 12px;
  color: #a8a8ae;
  transition: color 200ms ease;
}

.patient-tabs :deep(.el-tabs__item.is-active) {
  color: #0f766e;
  font-weight: 700;
}

.patient-tabs :deep(.el-tabs__active-bar) {
  background-color: #0f766e;
  border-radius: 2px;
  height: 3px;
}

.tab-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 2px 2px 10px;
}

.tab-body h3 {
  margin: 2px 0 0;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.015em;
  color: #1d1d1f;
}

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
  box-shadow: 0 0 0 2px #1d1d1f inset, 0 4px 12px rgba(0, 0, 0, 0.04) !important;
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
  margin-top: 4px;
}

.action-row :deep(.el-button) {
  border-radius: 16px;
  font-weight: 600;
  height: 42px;
  padding: 0 18px;
}

.action-row :deep(.el-button--primary) {
  background: #1d1d1f;
  border-color: #1d1d1f;
  box-shadow: 0 8px 20px rgba(29, 29, 31, 0.18);
}

.action-row :deep(.el-button--primary:hover) {
  background: #0f1112;
}

.selected-line {
  padding: 14px 16px;
  border-radius: 16px;
  background: linear-gradient(160deg, #f5f5f7 0%, #ececf1 100%);
  color: #444;
  font-size: 13px;
  line-height: 1.55;
  font-weight: 500;
}

.selected-line :deep(.el-icon) {
  color: #0f766e;
  font-size: 17px;
}

.result-card,
.stream-card {
  padding: 18px;
  border: 1px solid rgba(15, 118, 110, 0.08);
  border-radius: 20px;
  background: linear-gradient(165deg, #ffffff 0%, #f7fbfa 100%);
  box-shadow: 0 10px 30px rgba(15, 118, 110, 0.05), 0 1px 0 rgba(255, 255, 255, 0.9) inset;
}

.result-card .result-head {
  margin-bottom: 4px;
}

.result-card .result-head strong {
  font-size: 16px;
  font-weight: 700;
  color: #0c5750;
  letter-spacing: -0.01em;
}

.result-card p {
  margin: 10px 0 0;
  line-height: 1.65;
  font-size: 13px;
  color: #3a3a3c;
}

.result-card .muted {
  color: #86868b;
  font-size: 12px;
  line-height: 1.5;
}

.result-card .muted + .muted {
  margin-top: 4px;
}

.triage-alert {
  --el-alert-border-radius-base: 16px;
}

.doctor-list,
.schedule-list,
.record-list,
.coverage-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.doctor-list button,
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

.doctor-list button:hover,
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

.doctor-list button strong,
.schedule-list button strong {
  font-size: 14px;
  font-weight: 700;
  letter-spacing: -0.01em;
}

.schedule-list button .muted {
  color: #86868b;
  font-size: 12px;
}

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
  border-radius: 8px;
  font-weight: 600;
}

.record-tags :deep(.el-button) {
  border-radius: 12px;
  font-weight: 600;
}

.stream-box {
  overflow: auto;
  max-height: 200px;
  padding: 14px;
  border: 1px solid rgba(15, 118, 110, 0.06);
  border-radius: 14px;
  background: #f5f5f7;
  margin: 8px 0 0;
  white-space: pre-wrap;
  color: #264557;
  font-size: 13px;
  line-height: 1.6;
  font-family: "SF Mono", "Menlo", monospace;
}

.metric-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.patient-side {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.patient-side .section {
  padding: 20px 18px;
  border: 1px solid rgba(0, 0, 0, 0.05);
  border-radius: 24px;
  background: linear-gradient(165deg, #ffffff 0%, #f7fbfa 100%);
  box-shadow: 0 10px 30px rgba(15, 118, 110, 0.04), 0 1px 0 rgba(255, 255, 255, 0.9) inset;
}

.section-title {
  margin: 0 0 18px;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.015em;
  color: #0c5750;
  display: flex;
  align-items: center;
  gap: 8px;
}

.section-title::before {
  content: "";
  display: inline-block;
  width: 4px;
  height: 18px;
  border-radius: 2px;
  background: linear-gradient(180deg, #0f766e, #0c5750);
}

.patient-side :deep(.el-form-item) {
  margin-bottom: 14px;
}

.patient-side :deep(.el-form-item__label) {
  font-size: 12px;
  font-weight: 600;
  color: #6f6f76;
  margin-bottom: 7px;
  padding: 0;
  letter-spacing: 0.01em;
}

.patient-side :deep(.el-input__wrapper),
.patient-side :deep(.el-select__wrapper),
.patient-side :deep(.el-date-editor.el-input__wrapper) {
  border-radius: 14px;
  background: #f2f2f7;
  box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.04) !important;
  transition: box-shadow 180ms ease;
}

.patient-side :deep(.el-form-item:focus-within .el-input__wrapper),
.patient-side :deep(.el-form-item:focus-within .el-select__wrapper) {
  box-shadow: 0 0 0 2px #1d1d1f inset, 0 4px 12px rgba(0, 0, 0, 0.04) !important;
}

.patient-side :deep(.el-date-editor.el-input),
.patient-side :deep(.el-date-editor.el-input__inner) {
  width: 100%;
}

.patient-side :deep(.el-input__inner),
.patient-side :deep(.el-select__selected-item) {
  font-size: 15px;
}

.patient-side :deep(.el-radio-group) {
  width: 100%;
  display: flex;
  gap: 4px;
  padding: 3px;
  border-radius: 14px;
  background: #e3e3e8;
}

.patient-side :deep(.el-radio-button__inner) {
  width: 100%;
  border-radius: 11px;
  font-weight: 600;
}

.patient-side :deep(.el-radio-button__original-radio:checked + .el-radio-button__inner) {
  background: #ffffff;
  color: #1d1d1f;
  box-shadow: 0 3px 8px rgba(0, 0, 0, 0.1);
}

.patient-side :deep(.el-button--primary) {
  width: 100%;
  border-radius: 16px;
  font-weight: 600;
  height: 46px;
  background: #1d1d1f;
  border-color: #1d1d1f;
  box-shadow: 0 10px 24px rgba(29, 29, 31, 0.18);
}

.patient-side :deep(.el-button--primary:hover) {
  background: #0f1112;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.coverage-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.coverage-list span {
  flex: 1 1 auto;
  min-height: 44px;
}

.notification-head {
  margin-top: 8px;
  padding: 0 2px 6px;
  font-size: 14px;
  font-weight: 700;
  color: #0c5750;
  letter-spacing: -0.01em;
}

.notification-head :deep(.el-icon) {
  color: #0f766e;
  font-size: 16px;
}

@media (max-width: 520px) {
  .timeline {
    grid-template-columns: repeat(5, minmax(0, 1fr));
  }

  .patient-card,
  .metric-row {
    grid-template-columns: 1fr 1fr;
  }

  .grid-2 {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
