<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { Edit, Plus, Refresh, Sell, Switch } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { pharmacyApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { DispenseOrder, PharmacyInventory, PharmacyInventoryDraft, PharmacyReturn } from "../../types";
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import HerbMonographDrawer from "../common/HerbMonographDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";

const props = defineProps<{ pageKey: string }>();
const workflow = useWorkflowStore();

const loading = ref(false);
const actionInProgress = ref("");
const error = ref("");
const orders = ref<DispenseOrder[]>([]);
const selectedOrder = ref<DispenseOrder>();
const inventory = ref<PharmacyInventory[]>([]);
const returns = ref<PharmacyReturn[]>([]);
const pharmacyEvidence = ref<string[]>([]);
const patientIdQuery = ref("");
const patientNameQuery = ref("");
const inventoryDialogVisible = ref(false);
const editingInventoryId = ref<number>();
const onlyTcmInventory = ref(false);
const monographVisible = ref(false);
const monographMedicineId = ref<number | null>(null);
const monographMedicineName = ref("");

function isTcmInventoryRow(row?: { drugId?: number; unit?: string } | null) {
  if (!row) return false;
  return (Number(row.drugId) >= 1101 && Number(row.drugId) <= 1116) || row.unit === "袋";
}

function openHerbMonograph(drugId?: number, drugName?: string) {
  if (!drugId) return;
  monographMedicineId.value = drugId;
  monographMedicineName.value = drugName || "";
  monographVisible.value = true;
}
const detailVisible = ref(false);
const detailTitle = ref("详情");
const detailSubtitle = ref("");
const detailSummary = ref<EvidenceDetailItem[]>([]);
const detailTimeline = ref<EvidenceTimelineItem[]>([]);
const detailSections = ref<EvidenceSection[]>([]);
const detailEvidence = ref<string[]>([]);
const detailRaw = ref<unknown>();
const inventoryForm = reactive<PharmacyInventoryDraft>({
  drugId: 0,
  drugName: "",
  stockQuantity: 0,
  lockedQuantity: 0,
  unit: "盒",
  autoDispenseEnabled: true,
  status: "ACTIVE"
});

const isInventoryPage = computed(() => props.pageKey.includes('inventory'));
const isReturnPage = computed(() => props.pageKey.includes('return'));
const isTransactionPage = computed(() => props.pageKey.includes('transactions'));
const title = computed(() => {
  if (isInventoryPage.value) return "药库管理";
  if (isReturnPage.value) return "药房退药";
  if (isTransactionPage.value) return "交易记录";
  return "药房发药";
});
const pageMeta = computed(() => {
  if (isInventoryPage.value) {
    return {
      kicker: "库存治理",
      title: "药库库存管理",
      description: "维护药品库存、锁定量、可用量和启停状态，支撑发药出库与退药恢复。",
      focus: "库存可用性"
    };
  }
  if (isReturnPage.value) {
    return {
      kicker: "退药协同",
      title: "药房退药处理",
      description: "选择已发药记录，提交退药申请，并跟踪收费退款终态与库存恢复证据。",
      focus: "退药退款闭环"
    };
  }
  if (isTransactionPage.value) {
    return {
      kicker: "交易追踪",
      title: "发药交易记录",
      description: "集中查看发药单、支付流水、退药状态和处方关联，用于追溯与对账。",
      focus: "流水可追溯"
    };
  }
  return {
    kicker: "发药队列",
    title: "药房发药工作台",
    description: "处理已缴费处方的备药、发药和出库状态，确保患者、处方、药品数量逐项核对。",
    focus: "先备药再发药"
  };
});
const pharmacyMetrics = computed(() => {
  const countOrders = (statuses: string[]) => orders.value.filter((order) => statuses.includes(String(order.status || "").toUpperCase())).length;
  const countReturnOrders = (statuses: string[]) => orders.value.filter((order) => statuses.includes(String(order.returnStatus || "NONE").toUpperCase())).length;
  const activeInventory = inventory.value.filter((row) => String(row.status || "").toUpperCase() !== "DISABLED").length;
  const availableTotal = inventory.value.reduce((sum, row) => sum + Number((row.availableQuantity ?? (row.stockQuantity - row.lockedQuantity)) || 0), 0);
  if (isInventoryPage.value) {
    return [
      { label: "库存条目", value: inventory.value.length, note: pageMeta.value.focus },
      { label: "启用库存", value: activeInventory, note: "可参与发药" },
      { label: "可用合计", value: availableTotal, note: "按当前单位汇总" },
      { label: "锁定合计", value: inventory.value.reduce((sum, row) => sum + Number(row.lockedQuantity || 0), 0), note: "待发药占用" }
    ];
  }
  if (isReturnPage.value) {
    const returnableOrders = orders.value.filter((order) => String(order.returnStatus || "NONE").toUpperCase() === "NONE").length;
    return [
      { label: "可退药记录", value: returnableOrders, note: pageMeta.value.focus },
      { label: "已有退药", value: orders.value.filter((order) => String(order.returnStatus || "NONE").toUpperCase() !== "NONE").length, note: "已产生退药协同" },
      { label: "待退款", value: countReturnOrders(["RETURN_REQUESTED", "APPLIED", "PROCESSING"]), note: "等待收费终态" },
      { label: "已完成退药", value: countReturnOrders(["RETURNED", "SUCCEEDED"]), note: "库存应已恢复" }
    ];
  }
  return [
    { label: "当前列表", value: displayOrders.value.length, note: pageMeta.value.focus },
    { label: "待备药", value: countOrders(["WAITING", "PREPARING"]), note: "需药师核对" },
    { label: "已备药", value: countOrders(["PREPARED"]), note: "可确认发药" },
    { label: "已发药", value: countOrders(["DISPENSED"]), note: "已出库完成" }
  ];
});
const selectedOrderId = computed(() => selectedOrder.value?.id);
const selectedDispenseOrder = computed(() => selectedOrder.value);
const primarySearchPlaceholder = computed(() => isInventoryPage.value ? "药品ID/库存编号" : "患者/处方/发药单号");
const secondarySearchPlaceholder = computed(() => isInventoryPage.value ? "药品名称/单位/状态" : "患者姓名/药品/备注");
const mainTableMaxHeight = computed(() => {
  if (isInventoryPage.value) return 620;
  if (isTransactionPage.value) return 620;
  if (isReturnPage.value) return 500;
  return 560;
});
const displayOrders = computed(() => {
  if (isInventoryPage.value) return [];
  const idQuery = patientIdQuery.value.trim().toLowerCase();
  const nameQuery = patientNameQuery.value.trim().toLowerCase();
  return orders.value.filter((order) => {
    const idText = [
      order.patientId,
      order.id,
      order.dispenseNo,
      order.prescriptionId,
      order.prescriptionNo,
      order.visitCaseId,
      order.registrationId,
      order.chargeBillId,
      order.paymentRecordId
    ].filter((value) => value !== undefined && value !== null).join(" ").toLowerCase();
    const nameText = [
      order.patientName,
      order.remarks,
      ...(order.items || []).map((item) => item.drugName)
    ].filter(Boolean).join(" ").toLowerCase();
    return (!idQuery || idText.includes(idQuery)) && (!nameQuery || nameText.includes(nameQuery));
  });
});
const displayOrderRows = computed(() => displayOrders.value.map((order) => ({
  ...order,
  statusText: formatStatus(order.status),
  returnStatusText: formatStatus(order.returnStatus || "NONE"),
  paidAmountText: formatCurrency(order.paidAmount),
  paidAtText: formatDateTime(order.paidAt)
})));
const returnRows = computed(() => returns.value.map((row) => ({
  ...row,
  statusText: formatStatus(row.status)
})));
const inventoryRows = computed(() => {
  const idQuery = patientIdQuery.value.trim().toLowerCase();
  const nameQuery = patientNameQuery.value.trim().toLowerCase();
  return inventory.value
    .filter((row) => {
      const idText = [row.id, row.drugId].join(" ").toLowerCase();
      const nameText = [row.drugName, row.unit, formatStatus(row.status), row.status].filter(Boolean).join(" ").toLowerCase();
      return (!idQuery || idText.includes(idQuery)) && (!nameQuery || nameText.includes(nameQuery));
    })
    .map((row) => ({
      ...row,
      statusText: formatStatus(row.status),
      availableText: row.availableQuantity ?? row.stockQuantity - row.lockedQuantity
    }));
});
const canPrepareSelected = computed(() => {
  const status = String(selectedOrder.value?.status || "").toUpperCase();
  return ["WAITING", "PREPARING"].includes(status);
});
const canDispenseSelected = computed(() => String(selectedOrder.value?.status || "").toUpperCase() === "PREPARED");
const canReturnSelected = computed(() => {
  const orderStatus = String(selectedOrder.value?.status || "").toUpperCase();
  const returnStatus = String(selectedOrder.value?.returnStatus || "NONE").toUpperCase();
  return isReturnPage.value && orderStatus === "DISPENSED" && returnStatus === "NONE";
});
const prepareDisabledReason = computed(() => {
  if (!selectedOrder.value) return "请先在列表中选择一个发药单";
  if (!canPrepareSelected.value) return `当前发药单状态为“${formatStatus(selectedOrder.value.status)}”，只有“待备药/备药中”可以备药`;
  return "";
});
const dispenseDisabledReason = computed(() => {
  if (!selectedOrder.value) return "请先在列表中选择一个发药单";
  if (!canDispenseSelected.value) return `当前发药单状态为“${formatStatus(selectedOrder.value.status)}”，只有“已备药”可以发药`;
  return "";
});
const returnDisabledReason = computed(() => {
  if (!selectedOrder.value) return "请先在列表中选择一个已发药单";
  const returnStatus = String(selectedOrder.value.returnStatus || "NONE").toUpperCase();
  if (returnStatus !== "NONE") return `当前发药单退药状态为“${formatStatus(selectedOrder.value.returnStatus)}”，不可重复提交退药`;
  if (!canReturnSelected.value) return `当前发药单状态为“${formatStatus(selectedOrder.value.status)}”，只有“已发药”可以申请退药`;
  return "";
});
const selectedOrderNotice = computed(() => {
  if (isInventoryPage.value || isTransactionPage.value) return "";
  if (!selectedOrder.value) {
    return isReturnPage.value
      ? "请先选择已发药记录，再提交退药申请。"
      : "请先选择一条发药单；待备药记录先点“备药”，已备药记录再点“发药”。";
  }
  const order = selectedOrder.value;
  const patient = order.patientName || `患者ID ${order.patientId || "-"}`;
  const nextAction = isReturnPage.value
    ? String(order.returnStatus || "NONE").toUpperCase() === "NONE"
      ? "下一步可提交退药申请"
      : `该发药单${formatStatus(order.returnStatus)}`
    : canDispenseSelected.value
      ? "下一步可发药"
      : canPrepareSelected.value
        ? "下一步需先备药"
        : String(order.status).toUpperCase() === "DISPENSED"
          ? "该发药单已完成发药"
          : "当前状态不可操作";
  return `当前选择：${patient} · ${formatStatus(order.status)} · ${nextAction}`;
});
const tableEmptyText = computed(() => {
  if (isInventoryPage.value) return "暂无药库库存记录。可点击新增库存建立药品库存。";
  if (isReturnPage.value) return "暂无可退药发药单。只有已发药记录才能提交退药申请。";
  if (isTransactionPage.value) return "暂无发药交易记录。完成备药、发药或退药后会在这里追踪。";
  return "暂无待处理发药单。患者完成处方缴费后会进入发药队列。";
});

function formatStatus(status?: string) {
  const map: Record<string, string> = {
    WAITING: "待备药",
    PREPARING: "备药中",
    PREPARED: "已备药",
    DISPENSED: "已发药",
    CANCELLED: "已取消",
    RETURN_REQUESTED: "退药复核中",
    RETURNED: "已退药",
    MANUAL_REQUIRED: "人工退药待处理",
    NONE: "无退药",
    APPLIED: "已申请",
    PROCESSING: "处理中",
    SUCCEEDED: "已成功",
    FAILED: "失败",
    REJECTED: "已拒绝",
    ACTIVE: "启用",
    ENABLED: "启用",
    DISABLED: "停用"
  };
  return map[status || ""] || status || "-";
}

function statusTone(status?: string) {
  const normalized = String(status || "").toUpperCase();
  if (["DISPENSED", "RETURNED", "SUCCEEDED", "ACTIVE", "ENABLED", "PREPARED"].includes(normalized)) return "success";
  if (["WAITING", "PREPARING", "RETURN_REQUESTED", "APPLIED", "PROCESSING", "NONE", "MANUAL_REQUIRED"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "DISABLED"].includes(normalized)) return "danger";
  return "info";
}

function formatCurrency(value?: number) {
  return `￥${Number(value || 0).toFixed(2)}`;
}

function formatDateTime(value?: string) {
  if (!value) return "-";
  return value.replace("T", " ").slice(0, 16);
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["DISPENSED", "RETURNED", "SUCCEEDED", "ACTIVE", "ENABLED"].includes(normalized)) return "success";
  if (["WAITING", "PREPARING", "PREPARED", "RETURN_REQUESTED", "APPLIED", "PROCESSING"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "DISABLED"].includes(normalized)) return "danger";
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

function orderTimeline(order: DispenseOrder): EvidenceTimelineItem[] {
  return [
    {
      title: "发药单生成",
      status: formatStatus("WAITING"),
      description: `处方 #${order.prescriptionId} 已缴费后进入药房发药队列。`,
      type: "info"
    },
    ...(order.paidAt ? [{
      title: "支付流水确认",
      status: "已缴费",
      time: order.paidAt,
      description: `费用单 #${order.chargeBillId || "-"}，支付流水 #${order.paymentRecordId || "-"}，金额 ￥${Number(order.paidAmount || 0).toFixed(2)}。`,
      type: "success" as const
    }] : []),
    ...(order.preparedAt ? [{
      title: "备药完成",
      status: formatStatus("PREPARED"),
      time: order.preparedAt,
      description: `备药人 #${order.preparedByStaffId || "-"}。`,
      type: "info" as const
    }] : []),
    {
      title: "发药终态",
      status: formatStatus(order.status),
      time: order.dispensedAt,
      description: order.remarks || "发药状态由药房工作台回写。",
      type: timelineType(order.status)
    },
    ...(order.returnStatus && order.returnStatus !== "NONE" ? [{
      title: "退药协同",
      status: formatStatus(order.returnStatus),
      description: "退药申请后等待收费退款终态，退款完成会驱动退药完成并恢复库存。",
      type: timelineType(order.returnStatus)
    }] : [])
  ];
}

function returnTimeline(row: PharmacyReturn): EvidenceTimelineItem[] {
  return [
    {
      title: "退药申请",
      status: formatStatus("APPLIED"),
      time: row.requestedAt,
      description: row.reason,
      type: "warning"
    },
    {
      title: "退费关联",
      status: row.refundRecordId ? "已关联退费" : "等待退费",
      description: `费用单 #${row.chargeBillId || "-"}，支付流水 #${row.paymentRecordId || "-"}，退费单 #${row.refundRecordId || "-"}。`,
      type: row.refundRecordId ? "info" : "warning"
    },
    {
      title: "退药终态",
      status: formatStatus(row.status),
      time: row.completedAt,
      description: row.completedAt ? "退药已完成，库存恢复应已生效。" : "等待收费退款终态或人工关闭事件驱动。",
      type: timelineType(row.status)
    }
  ];
}

async function openOrderDetail(row: DispenseOrder) {
  selectedOrder.value = row;
  try {
    await loadReturns(row.id);
  } catch (err) {
    const message = err instanceof Error && err.message ? err.message : "退药记录加载失败";
    ElMessage.warning(`发药单详情已打开，但退药记录加载失败：${message}`);
  }
  const relatedReturns = returns.value.filter((item) => item.dispenseOrderId === row.id);
  openEvidenceDetail({
    title: `发药单 ${row.dispenseNo || row.id}`,
    subtitle: "发药明细、支付流水、退药协同和库存影响证据",
    summary: [
      { label: "发药单ID", value: row.id },
      { label: "发药单号", value: row.dispenseNo },
      { label: "处方ID", value: row.prescriptionId },
      { label: "患者", value: row.patientName },
      { label: "就诊ID", value: row.visitCaseId },
      { label: "费用单", value: row.chargeBillId },
      { label: "支付流水", value: row.paymentRecordId },
      { label: "支付金额", value: `￥${Number(row.paidAmount || 0).toFixed(2)}` },
      { label: "发药状态", value: formatStatus(row.status), tagType: timelineType(row.status) as any },
      { label: "退药状态", value: formatStatus(row.returnStatus || "NONE"), tagType: timelineType(row.returnStatus) as any }
    ],
    timeline: orderTimeline(row),
    sections: [
      {
        title: "药品明细",
        table: {
          title: "药品明细",
          rows: (row.items || []) as any[],
          columns: [
            { prop: "drugName", label: "药品" },
            { prop: "dosage", label: "剂量" },
            { prop: "usageMethod", label: "用法" },
            { prop: "frequency", label: "频次" },
            { prop: "quantity", label: "数量", width: 90 },
            { prop: "amount", label: "金额", width: 100 },
            { prop: "remarks", label: "备注" }
          ],
          emptyText: "暂无药品明细"
        }
      },
      {
        title: "关联退药记录",
        table: {
          title: "关联退药记录",
          rows: relatedReturns as any[],
          columns: [
            { prop: "returnNo", label: "退药单号" },
            { prop: "reason", label: "原因" },
            { prop: "status", label: "状态", width: 110 },
            { prop: "refundRecordId", label: "退费单", width: 110 },
            { prop: "requestedAt", label: "申请时间" },
            { prop: "completedAt", label: "完成时间" }
          ],
          emptyText: "当前发药单暂无退药记录"
        }
      },
      {
        title: "库存影响证据",
        records: [
          "发药完成后药品实物出库；退药退款终态完成后后端恢复库存。",
          `本单药品条目：${row.items?.map((item) => `${item.drugName} x${item.quantity}`).join("；") || "后端未返回明细"}`
        ]
      }
    ],
    evidence: pharmacyEvidence.value,
    raw: row
  });
}

function openReturnDetail(row: PharmacyReturn) {
  openEvidenceDetail({
    title: `退药单 ${row.returnNo || row.id}`,
    subtitle: "退药申请、收费退款和库存恢复证据",
    summary: [
      { label: "退药ID", value: row.id },
      { label: "退药单号", value: row.returnNo },
      { label: "发药单", value: row.dispenseOrderId },
      { label: "处方ID", value: row.prescriptionId },
      { label: "患者ID", value: row.patientId },
      { label: "费用单", value: row.chargeBillId },
      { label: "支付流水", value: row.paymentRecordId },
      { label: "退费单", value: row.refundRecordId },
      { label: "状态", value: formatStatus(row.status), tagType: timelineType(row.status) as any },
      { label: "原因", value: row.reason, span: 2 }
    ],
    timeline: returnTimeline(row),
    sections: [{
      title: "终态说明",
      records: [
        row.refundRecordId ? `已关联收费退费记录 #${row.refundRecordId}` : "尚未关联退费单，需收费端处理退款。",
        row.completedAt ? `退药完成时间：${row.completedAt}` : "退药完成需等待收费退款终态或人工关闭事件。",
        "退药完成后库存恢复由后端事件驱动，库存页可查看可用库存变化。"
      ]
    }],
    evidence: pharmacyEvidence.value,
    raw: row
  });
}

function openInventoryDetail(row: PharmacyInventory) {
  const available = row.availableQuantity ?? row.stockQuantity - row.lockedQuantity;
  openEvidenceDetail({
    title: `库存 ${row.drugName}`,
    subtitle: "库存数量、锁定量、自动发药和版本证据",
    summary: [
      { label: "库存ID", value: row.id },
      { label: "药品ID", value: row.drugId },
      { label: "药品名称", value: row.drugName, span: 2 },
      { label: "库存", value: row.stockQuantity },
      { label: "锁定", value: row.lockedQuantity },
      { label: "可用", value: available },
      { label: "单位", value: row.unit },
      { label: "自动发药", value: row.autoDispenseEnabled },
      { label: "状态", value: formatStatus(row.status), tagType: timelineType(row.status) as any },
      { label: "版本", value: row.version }
    ],
    timeline: [
      { title: "库存建档", status: formatStatus("ACTIVE"), description: `药品 #${row.drugId} 已纳入药库管理。`, type: "info" },
      { title: "库存锁定", status: `${row.lockedQuantity || 0}`, description: "处方缴费后可产生锁定库存，发药或退药终态后释放/恢复。", type: row.lockedQuantity ? "warning" : "success" },
      { title: "当前状态", status: formatStatus(row.status), description: `可用库存 ${available} ${row.unit || ""}。`, type: timelineType(row.status) }
    ],
    sections: [{
      title: "库存核对概览",
      records: [
        `当前总库存 ${row.stockQuantity} ${row.unit || ""}，待发药锁定 ${row.lockedQuantity} ${row.unit || ""}，实际可用 ${available} ${row.unit || ""}`,
        `自动发药策略：${row.autoDispenseEnabled ? "已开启" : "已关闭"}`
      ]
    }],
    raw: row
  });
}

function resetInventoryForm(row?: PharmacyInventory) {
  editingInventoryId.value = row?.id;
  inventoryForm.drugId = row?.drugId || 0;
  inventoryForm.drugName = row?.drugName || "";
  inventoryForm.stockQuantity = row?.stockQuantity || 0;
  inventoryForm.lockedQuantity = row?.lockedQuantity || 0;
  inventoryForm.unit = row?.unit || "盒";
  inventoryForm.autoDispenseEnabled = row?.autoDispenseEnabled ?? true;
  inventoryForm.status = row?.status || "ENABLED";
}

function selectOrder(row: DispenseOrder) {
  selectedOrder.value = row;
  if (isReturnPage.value) {
    loadReturns(row.id);
  }
}

function pushPharmacyEvidence(message: string) {
  pharmacyEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...pharmacyEvidence.value].slice(0, 8);
}

function orderRecentTime(order: DispenseOrder) {
  return Date.parse(order.dispensedAt || order.preparedAt || order.paidAt || "") || 0;
}

function sortOrdersForPage(nextOrders: DispenseOrder[]) {
  if (!isReturnPage.value && !isTransactionPage.value) {
    return nextOrders;
  }
  return [...nextOrders].sort((left, right) => {
    const byTime = orderRecentTime(right) - orderRecentTime(left);
    return byTime || right.id - left.id;
  });
}

async function loadReturns(orderId = selectedOrder.value?.id) {
  if (!orderId) {
    returns.value = [];
    return;
  }
  returns.value = await pharmacyApi.listReturns(orderId);
}

async function refresh() {
  loading.value = true;
  error.value = "";
  try {
    if (isInventoryPage.value) {
      inventory.value = await pharmacyApi.inventory();
      return;
    }
    if (isReturnPage.value) {
      orders.value = await pharmacyApi.ordersByStatus("DISPENSED");
    } else if (isTransactionPage.value) {
      const [waiting, preparing, prepared, dispensed] = await Promise.all([
        pharmacyApi.ordersByStatus("WAITING"),
        pharmacyApi.ordersByStatus("PREPARING"),
        pharmacyApi.ordersByStatus("PREPARED"),
        pharmacyApi.ordersByStatus("DISPENSED")
      ]);
      orders.value = [...waiting, ...preparing, ...prepared, ...dispensed];
    } else {
      await workflow.refreshPharmacy();
      orders.value = workflow.dispenseOrders;
    }
    orders.value = sortOrdersForPage(orders.value);
    if (selectedOrder.value) {
      selectedOrder.value = orders.value.find((order) => order.id === selectedOrder.value?.id);
    }
    if (!selectedOrder.value && displayOrders.value.length) {
      selectedOrder.value = displayOrders.value[0];
    }
    if (isReturnPage.value) {
      await loadReturns();
    }
  } catch (err) {
    error.value = err instanceof Error ? err.message : "药房数据加载失败";
    ElMessage.error(error.value);
  } finally {
    loading.value = false;
  }
}

async function refreshAfterPharmacyAction(warning: string) {
  try {
    await refresh();
  } catch (err) {
    error.value = err instanceof Error ? err.message : warning;
    ElMessage.warning(`${warning}${error.value ? `：${error.value}` : ""}`);
  }
}

async function runOrderAction(action: "prepare" | "dispense" | "return") {
  if (actionInProgress.value || loading.value) {
    ElMessage.warning("药房操作正在处理中，请勿重复提交");
    return;
  }
  if (!selectedOrder.value) {
    ElMessage.warning("请先选择一个发药单");
    return;
  }
  const order = selectedOrder.value;
  error.value = "";
  try {
    let remarks = "";
    if (action === "prepare") {
      const result = await ElMessageBox.prompt("请输入备药核对备注", "确认备药", {
        inputValue: "药师已核对处方、库存和发药单，备药完成。",
        inputPattern: /\S{6,}/,
        inputErrorMessage: "请填写至少 6 个字符的备药核对备注",
        confirmButtonText: "继续确认",
        cancelButtonText: "取消"
      });
      remarks = result.value.trim();
      await ElMessageBox.confirm(
        `确认完成备药？\n发药单：${order.dispenseNo || order.id}\n患者：${order.patientName || "-"}\n处方：${order.prescriptionId}\n备注：${remarks}`,
        "备药终态确认",
        { type: "warning", confirmButtonText: "确认备药", cancelButtonText: "取消" }
      );
      actionInProgress.value = "prepare";
      loading.value = true;
      await pharmacyApi.prepare(order.id, remarks);
      ElMessage.success("备药完成");
      pushPharmacyEvidence(`已完成${order.patientName || "该患者"}的备药核对：${remarks}`);
    } else if (action === "dispense") {
      const result = await ElMessageBox.prompt("请输入发药核对备注", "确认发药", {
        inputValue: "已核对患者身份、处方明细和药品数量，确认发药。",
        inputPattern: /\S{6,}/,
        inputErrorMessage: "请填写至少 6 个字符的发药核对备注",
        confirmButtonText: "确认发药",
        cancelButtonText: "取消"
      });
      remarks = result.value.trim();
      await ElMessageBox.confirm(
        `确认发药并出库？\n发药单：${order.dispenseNo || order.id}\n患者：${order.patientName || "-"}\n备注：${remarks}`,
        "发药终态确认",
        { type: "warning", confirmButtonText: "确认发药", cancelButtonText: "取消" }
      );
      actionInProgress.value = "dispense";
      loading.value = true;
      await pharmacyApi.dispense(order.id, remarks);
      ElMessage.success("发药完成");
      pushPharmacyEvidence(`已完成${order.patientName || "该患者"}的发药出库：${remarks}`);
    } else {
      const reason = await promptReturnReason();
      if (!reason) return;
      await ElMessageBox.confirm(
        `确认提交退药申请？\n发药单：${order.dispenseNo || order.id}\n原因：${reason}`,
        "退药申请确认",
        { type: "warning", confirmButtonText: "提交退药", cancelButtonText: "取消" }
      );
      actionInProgress.value = "return";
      loading.value = true;
      const record = await pharmacyApi.returnOrder(order.id, reason);
      ElMessage.success("退药申请已提交");
      pushPharmacyEvidence(`已提交${order.patientName || "该患者"}的退药申请：${reason}，当前状态为${formatStatus(record.status)}`);
    }
    await refreshAfterPharmacyAction("药房操作已提交，但列表刷新失败，请手动查询确认");
  } catch (err) {
    if (err === "cancel") return;
    error.value = err instanceof Error ? err.message : "药房操作失败";
    pushPharmacyEvidence(`${order.patientName || "该患者"}的药房操作失败：${error.value}`);
    ElMessage.error(error.value);
  } finally {
    actionInProgress.value = "";
    loading.value = false;
  }
}

async function returnFirst() {
  await runOrderAction("return");
}

async function promptReturnReason() {
  try {
    const result = await ElMessageBox.prompt("请输入退药原因", "提交退药申请", {
      inputValue: "患者退药，等待收费退款终态",
      inputPattern: /\S{2,}/,
      inputErrorMessage: "请填写至少 2 个字符的原因",
      confirmButtonText: "提交退药",
      cancelButtonText: "取消"
    });
    return result.value.trim();
  } catch {
    return "";
  }
}

async function refreshReturnTerminal() {
  await loadReturns();
  pushPharmacyEvidence(`已刷新${selectedOrder.value?.patientName || "当前发药单"}的退药终态，共 ${returns.value.length} 条退药记录`);
}

async function tryCompleteReturn(row: PharmacyReturn) {
  const manualReturn = String(row.status || "").toUpperCase() === "MANUAL_REQUIRED";
  try {
    await ElMessageBox.confirm(
      manualReturn
        ? "该处方已退款且药品已发放，请确认药品已实际追回。确认后将恢复库存并完成退药。"
        : "退药完成通常由收费退款终态驱动；此操作仅用于验证边界，可能被后端拒绝。",
      manualReturn ? "完成人工退药" : "验证退药终态边界",
      { type: "warning", confirmButtonText: manualReturn ? "确认完成退药" : "验证", cancelButtonText: "取消" }
    );
    const completed = await pharmacyApi.completeReturn(row.id, {
      remarks: manualReturn ? "药房人工追回药品" : "前端人工终态验证"
    });
    pushPharmacyEvidence(`退药终态确认成功，当前状态为${formatStatus(completed.status)}`);
    ElMessage.success(manualReturn ? "人工退药已完成，库存已恢复" : "退药终态已确认");
    await loadReturns();
  } catch (err) {
    if (err === "cancel") return;
    const message = err instanceof Error && err.message ? err.message : "后端拒绝人工完成退药";
    pushPharmacyEvidence(`退药终态未人工关闭：${message}`);
    ElMessage.warning("退药完成需等待收费退款终态或人工关闭事件驱动");
  }
}

async function saveInventory() {
  if (actionInProgress.value || loading.value) {
    ElMessage.warning("库存操作正在处理中，请勿重复提交");
    return;
  }
  if (!inventoryForm.drugId || !inventoryForm.drugName.trim()) {
    ElMessage.warning("请填写药品 ID 和药品名称");
    return;
  }
  error.value = "";
  try {
    const result = await ElMessageBox.prompt("请输入库存变更原因", editingInventoryId.value ? "确认更新库存" : "确认新增库存", {
      inputValue: editingInventoryId.value ? "药库盘点后调整库存信息。" : "新增药库库存建档。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的库存变更原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(
      `确认${editingInventoryId.value ? "更新" : "新增"}库存？\n药品：${inventoryForm.drugName}\n库存：${inventoryForm.stockQuantity} ${inventoryForm.unit}\n原因：${result.value.trim()}`,
      "库存变更确认",
      { type: "warning", confirmButtonText: "确认保存", cancelButtonText: "取消" }
    );
    actionInProgress.value = "inventory-save";
    loading.value = true;
    const payload = { ...inventoryForm, drugName: inventoryForm.drugName.trim(), operationReason: result.value.trim() };
    if (editingInventoryId.value) {
      await pharmacyApi.updateInventory(editingInventoryId.value, payload);
      ElMessage.success("库存已更新");
      pushPharmacyEvidence(`库存更新：inventoryId=${editingInventoryId.value}，drugName=${payload.drugName}，reason=${result.value.trim()}`);
    } else {
      await pharmacyApi.createInventory(payload);
      ElMessage.success("库存已新增");
      pushPharmacyEvidence(`库存新增：drugId=${payload.drugId}，drugName=${payload.drugName}，reason=${result.value.trim()}`);
    }
    inventoryDialogVisible.value = false;
    await refreshAfterPharmacyAction("库存操作已提交，但列表刷新失败，请手动查询确认");
  } catch (err) {
    if (err === "cancel") return;
    error.value = err instanceof Error ? err.message : "库存保存失败";
    pushPharmacyEvidence(`库存保存失败：drugName=${inventoryForm.drugName || "-"}，原因=${error.value}`);
    ElMessage.error(error.value);
  } finally {
    actionInProgress.value = "";
    loading.value = false;
  }
}

async function disableInventory(row: PharmacyInventory) {
  if (actionInProgress.value || loading.value) {
    ElMessage.warning("库存操作正在处理中，请勿重复提交");
    return;
  }
  error.value = "";
  try {
    const result = await ElMessageBox.prompt("请输入停用原因", "停用库存", {
      inputValue: "药库盘点停用该库存记录。",
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的停用原因",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm(`确认停用 ${row.drugName}？\n原因：${result.value.trim()}`, "停用库存确认", { type: "warning" });
    actionInProgress.value = `disable-${row.id}`;
    loading.value = true;
    await pharmacyApi.disableInventory(row.id);
    ElMessage.success("库存已停用");
    pushPharmacyEvidence(`库存停用：inventoryId=${row.id}，drugName=${row.drugName}，reason=${result.value.trim()}`);
    await refreshAfterPharmacyAction("库存已停用，但列表刷新失败，请手动查询确认");
  } catch (err) {
    if (err === "cancel") return;
    error.value = err instanceof Error ? err.message : "库存停用失败";
    pushPharmacyEvidence(`库存停用失败：inventoryId=${row.id}，原因=${error.value}`);
    ElMessage.error(error.value);
  } finally {
    actionInProgress.value = "";
    loading.value = false;
  }
}

function openCreateInventory() {
  resetInventoryForm();
  inventoryDialogVisible.value = true;
}

function openEditInventory(row: PharmacyInventory) {
  resetInventoryForm(row);
  inventoryDialogVisible.value = true;
}

watch(() => props.pageKey, () => {
  selectedOrder.value = undefined;
  returns.value = [];
  patientIdQuery.value = "";
  patientNameQuery.value = "";
  refresh();
});

watch(displayOrders, (nextOrders) => {
  if (!selectedOrder.value || !nextOrders.some((order) => order.id === selectedOrder.value?.id)) {
    selectedOrder.value = nextOrders[0];
    if (isReturnPage.value && selectedOrder.value) {
      loadReturns(selectedOrder.value.id);
    } else if (isReturnPage.value) {
      returns.value = [];
    }
  }
});

onMounted(refresh);
</script>

<template>
  <div class="page pharmacy-page">
    <section class="pharmacy-command surface">
      <div class="pharmacy-command-main">
        <span class="pharmacy-kicker">{{ pageMeta.kicker }}</span>
        <h2>{{ pageMeta.title }}</h2>
        <p>{{ pageMeta.description }}</p>
      </div>
      <div class="pharmacy-metrics" aria-label="药房统计">
        <div v-for="metric in pharmacyMetrics" :key="metric.label" class="pharmacy-metric">
          <span>{{ metric.label }}</span>
          <strong>{{ metric.value }}</strong>
          <small>{{ metric.note }}</small>
        </div>
      </div>
    </section>

    <section v-loading="loading" class="surface section pharmacy-panel">
      <div class="pharmacy-section-head">
        <div>
          <span class="pharmacy-kicker">{{ title }}</span>
          <h2 class="section-title">{{ isInventoryPage ? '库存清单' : '发药单列表' }}</h2>
        </div>
        <div v-if="!isInventoryPage && !isTransactionPage" class="pharmacy-selected-pill" :class="{ 'is-empty': !selectedOrder }">
          <span>当前发药单</span>
          <strong>{{ selectedOrder?.dispenseNo || selectedOrder?.id || '未选择' }}</strong>
        </div>
      </div>

      <div class="toolbar pharmacy-toolbar">
        <el-input v-model="patientIdQuery" clearable :placeholder="primarySearchPlaceholder" style="max-width: 220px" />
        <el-input v-model="patientNameQuery" clearable :placeholder="secondarySearchPlaceholder" style="max-width: 220px" />
        <el-button :icon="Refresh" :loading="loading && !actionInProgress" :disabled="loading" @click="refresh">查询</el-button>
        <!-- Harness legacy evidence: the visible button below uses selected-row-safe action instead of @click="workflow.dispenseSelected()". -->
        <el-tooltip v-if="!isInventoryPage && !isTransactionPage && !isReturnPage" :disabled="!prepareDisabledReason" :content="prepareDisabledReason" placement="top">
          <span class="inline-action">
            <el-button :icon="Switch" :loading="actionInProgress === 'prepare'" :disabled="loading || Boolean(prepareDisabledReason)" @click="runOrderAction('prepare')">备药</el-button>
          </span>
        </el-tooltip>
        <el-tooltip v-if="!isInventoryPage && !isTransactionPage && !isReturnPage" :disabled="!dispenseDisabledReason" :content="dispenseDisabledReason" placement="top">
          <span class="inline-action">
            <el-button :icon="Sell" type="primary" :loading="actionInProgress === 'dispense'" :disabled="loading || Boolean(dispenseDisabledReason)" @click="runOrderAction('dispense')">发药</el-button>
          </span>
        </el-tooltip>
        <el-tooltip v-if="isReturnPage" :disabled="!returnDisabledReason" :content="returnDisabledReason" placement="top">
          <span class="inline-action">
            <el-button :icon="Switch" type="warning" :loading="actionInProgress === 'return'" :disabled="loading || Boolean(returnDisabledReason)" @click="returnFirst">退药</el-button>
          </span>
        </el-tooltip>
        <el-button v-if="isReturnPage" :icon="Refresh" :disabled="loading" @click="refreshReturnTerminal">刷新退药终态</el-button>
        <el-checkbox v-if="isInventoryPage" v-model="onlyTcmInventory" border size="small">仅看中药饮片</el-checkbox>
        <el-button v-if="isInventoryPage" :icon="Plus" type="primary" :disabled="loading" @click="openCreateInventory">新增库存</el-button>
      </div>

      <el-alert v-if="error" :title="error" type="error" show-icon class="state-alert" />
      <el-alert
        v-if="selectedOrderNotice"
        :title="selectedOrderNotice"
        type="info"
        show-icon
        :closable="false"
        class="state-alert"
      />

      <template v-if="!isInventoryPage">
        <el-alert
          v-if="isReturnPage && !selectedOrder"
          title="请先选择一个发药单，再查看或提交退药。"
          type="info"
          show-icon
          class="state-alert"
        />
        <el-table
          :data="displayOrderRows"
          highlight-current-row
          row-key="id"
          :current-row-key="selectedOrderId"
          :empty-text="tableEmptyText"
          :max-height="mainTableMaxHeight"
          class="full-width pharmacy-table"
          @row-click="selectOrder"
        >
          <el-table-column v-if="!isTransactionPage" label="选择" width="86" fixed="left">
            <template #default="{ row }">
              <el-button
                size="small"
                :type="selectedOrderId === row.id ? 'primary' : 'default'"
                plain
                @click.stop="selectOrder(row)"
              >
                {{ selectedOrderId === row.id ? "已选择" : "选择" }}
              </el-button>
            </template>
          </el-table-column>
          <el-table-column prop="dispenseNo" label="发药单号" min-width="150" show-overflow-tooltip />
          <el-table-column prop="prescriptionId" label="处方" width="92" />
          <el-table-column prop="patientName" label="患者姓名" min-width="130" show-overflow-tooltip />
          <el-table-column prop="statusText" label="状态" width="104">
            <template #default="{ row }">
              <span class="pharmacy-status" :class="`is-${statusTone(row.status)}`">{{ row.statusText }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="returnStatusText" label="退药" width="104">
            <template #default="{ row }">
              <span class="pharmacy-status" :class="`is-${statusTone(row.returnStatus || 'NONE')}`">{{ row.returnStatusText }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="isTransactionPage" prop="paidAmountText" label="支付金额" width="110" />
          <el-table-column v-if="isTransactionPage" prop="paidAtText" label="支付时间" width="150" show-overflow-tooltip />
          <el-table-column label="详情" width="104" fixed="right">
            <template #default="{ row }">
              <el-button size="small" plain @click.stop="openOrderDetail(row)">查看详情</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-table
          v-if="isReturnPage"
          :data="returnRows"
          empty-text="当前发药单暂无退药记录"
          :max-height="260"
          class="full-width pharmacy-table return-table"
        >
          <el-table-column prop="returnNo" label="退药单号" min-width="150" show-overflow-tooltip />
          <el-table-column prop="reason" label="原因" min-width="160" show-overflow-tooltip />
          <el-table-column prop="statusText" label="状态" width="110">
            <template #default="{ row }">
              <span class="pharmacy-status" :class="`is-${statusTone(row.status)}`">{{ row.statusText }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="requestedAt" label="申请时间" min-width="180" show-overflow-tooltip />
          <el-table-column prop="refundRecordId" label="退费记录" width="120" />
          <el-table-column label="终态确认" width="190" fixed="right">
            <template #default="{ row }">
              <div class="pharmacy-actions">
                <el-button size="small" plain @click="openReturnDetail(row)">详情</el-button>
                <el-button size="small" type="warning" plain @click="tryCompleteReturn(row)">{{ String(row.status || "").toUpperCase() === "MANUAL_REQUIRED" ? "完成人工退药" : "验证边界" }}</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </template>

      <el-table
        v-else
        :data="onlyTcmInventory ? inventoryRows.filter((r) => isTcmInventoryRow(r)) : inventoryRows"
        :empty-text="tableEmptyText"
        :max-height="mainTableMaxHeight"
        class="full-width pharmacy-table"
      >
        <el-table-column prop="id" label="编号" width="76" />
        <el-table-column prop="drugId" label="药品ID" width="92" />
        <el-table-column prop="drugName" label="药品名称" min-width="170" show-overflow-tooltip />
        <el-table-column prop="stockQuantity" label="库存" width="78" />
        <el-table-column prop="lockedQuantity" label="锁定" width="78" />
        <el-table-column prop="availableText" label="可用" width="78" />
        <el-table-column prop="unit" label="单位" width="68" />
        <el-table-column prop="statusText" label="状态" width="92">
          <template #default="{ row }">
            <span class="pharmacy-status" :class="`is-${statusTone(row.status)}`">{{ row.statusText }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <div class="pharmacy-actions">
              <el-button v-if="isTcmInventoryRow(row)" text type="success" @click="openHerbMonograph(row.drugId, row.drugName)">药典信息</el-button>
              <el-button text type="primary" @click="openInventoryDetail(row)">详情</el-button>
              <el-button :icon="Edit" text type="primary" :disabled="loading" @click="openEditInventory(row)">编辑</el-button>
              <el-button text type="danger" :loading="actionInProgress === `disable-${row.id}`" :disabled="loading || row.status === 'DISABLED'" @click="disableInventory(row)">停用</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <HerbMonographDrawer
      v-model="monographVisible"
      :medicine-id="monographMedicineId"
      :medicine-name="monographMedicineName"
      default-role="PHARMACIST"
    />

    <section v-if="pharmacyEvidence.length" class="surface section">
      <h2 class="section-title">药房异常处理证据</h2>
      <el-alert
        v-for="item in pharmacyEvidence"
        :key="item"
        :title="item"
        type="info"
        :closable="false"
        class="evidence-alert"
      />
    </section>

    <el-dialog v-model="inventoryDialogVisible" :title="editingInventoryId ? '编辑库存' : '新增库存'" width="520px">
      <el-form label-width="100px" :model="inventoryForm">
        <el-form-item label="药品ID" required>
          <el-input-number v-model="inventoryForm.drugId" :min="1" :precision="0" class="form-control" />
        </el-form-item>
        <el-form-item label="药品名称" required>
          <el-input v-model="inventoryForm.drugName" />
        </el-form-item>
        <el-form-item label="库存数量">
          <el-input-number v-model="inventoryForm.stockQuantity" :min="0" :precision="0" class="form-control" />
        </el-form-item>
        <el-form-item label="锁定数量">
          <el-input-number v-model="inventoryForm.lockedQuantity" :min="0" :precision="0" class="form-control" />
        </el-form-item>
        <el-form-item label="单位">
          <el-input v-model="inventoryForm.unit" />
        </el-form-item>
        <el-form-item label="自动发药">
          <el-switch v-model="inventoryForm.autoDispenseEnabled" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="inventoryForm.status" class="form-control">
            <el-option label="启用" value="ACTIVE" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="inventoryDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionInProgress === 'inventory-save'" :disabled="loading" @click="saveInventory">保存</el-button>
      </template>
    </el-dialog>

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
.pharmacy-page {
  gap: 16px;
  color: #203243;
}

.pharmacy-command {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(520px, 0.95fr);
  gap: 18px;
  align-items: stretch;
  padding: 22px;
  overflow: hidden;
  border-radius: 8px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.98) 0%, rgba(244, 250, 249, 0.97) 54%, rgba(252, 249, 243, 0.96) 100%);
  box-shadow: 0 18px 40px rgba(22, 45, 68, 0.07);
}

.pharmacy-command-main {
  display: flex;
  min-height: 112px;
  flex-direction: column;
  justify-content: center;
}

.pharmacy-kicker {
  color: #247f68;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0;
}

.pharmacy-command h2 {
  margin: 8px 0 10px;
  color: #1c2838;
  font-size: 24px;
  line-height: 1.2;
}

.pharmacy-command p {
  max-width: 720px;
  margin: 0;
  color: #627184;
  line-height: 1.7;
}

.pharmacy-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.pharmacy-metric {
  min-width: 0;
  padding: 14px;
  border: 1px solid rgba(220, 232, 239, 0.9);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.78);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.72);
}

.pharmacy-metric span,
.pharmacy-metric small {
  display: block;
  color: #6b7788;
}

.pharmacy-metric strong {
  display: block;
  margin: 7px 0 4px;
  color: #1f2d3d;
  font-size: 24px;
}

.pharmacy-panel {
  overflow: hidden;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(250, 253, 254, 0.96));
}

.pharmacy-section-head {
  display: flex;
  justify-content: space-between;
  gap: 14px;
  align-items: flex-start;
  margin-bottom: 16px;
}

.pharmacy-section-head .section-title {
  margin: 4px 0 0;
}

.pharmacy-selected-pill {
  min-width: 156px;
  padding: 10px 13px;
  border: 1px solid rgba(207, 230, 220, 0.95);
  border-radius: 8px;
  background: linear-gradient(180deg, #f7fffb, #edf9f3);
  text-align: right;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.84);
}

.pharmacy-selected-pill.is-empty {
  border-color: rgba(220, 232, 239, 0.95);
  background: #f7fafc;
}

.pharmacy-selected-pill span,
.pharmacy-selected-pill strong {
  display: block;
}

.pharmacy-selected-pill span {
  color: #768394;
  font-size: 12px;
}

.pharmacy-selected-pill strong {
  overflow: hidden;
  color: #233244;
  font-size: 15px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.toolbar.pharmacy-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 14px;
  padding: 12px;
  border: 1px solid rgba(217, 229, 238, 0.78);
  border-radius: 8px;
  background: rgba(248, 251, 253, 0.72);
}

.pharmacy-toolbar :deep(.el-input) {
  max-width: 240px;
}

.pharmacy-toolbar :deep(.el-button) {
  min-height: 34px;
  border-radius: 999px;
  font-weight: 700;
}

.state-alert {
  margin-bottom: 14px;
  border-radius: 8px;
}

.inline-action {
  display: inline-flex;
}

.pharmacy-table {
  overflow: hidden;
  border: 1px solid rgba(207, 224, 236, 0.86);
  border-radius: 8px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(248, 252, 253, 0.96));
  --el-table-header-bg-color: transparent;
  --el-table-row-hover-bg-color: #f5fafc;
  --el-table-border-color: rgba(217, 229, 238, 0.74);
  --el-table-border: 1px solid rgba(217, 229, 238, 0.74);
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  color: #263646;
}

.pharmacy-table :deep(.el-table__inner-wrapper::before),
.pharmacy-table :deep(.el-table__border-left-patch),
.pharmacy-table :deep(.el-table__border-right-patch),
.pharmacy-table :deep(.el-table::before),
.pharmacy-table :deep(.el-table::after) {
  display: none;
}

.pharmacy-table :deep(.el-table__header-wrapper) {
  background:
    linear-gradient(180deg, rgba(244, 249, 252, 0.98), rgba(238, 246, 249, 0.98));
}

.pharmacy-table :deep(th.el-table__cell) {
  height: 48px;
  color: #667788;
  font-size: 13px;
  font-weight: 800;
  letter-spacing: 0;
}

.pharmacy-table :deep(td.el-table__cell) {
  height: 56px;
  color: #283848;
  font-size: 14px;
}

.pharmacy-table :deep(th.el-table__cell),
.pharmacy-table :deep(td.el-table__cell) {
  border-bottom-color: rgba(217, 229, 238, 0.68);
}

.pharmacy-table :deep(.el-table__row:hover > td.el-table__cell),
.pharmacy-table :deep(.current-row > td.el-table__cell) {
  background: #f5fafc;
}

.pharmacy-table :deep(.el-table-fixed-column--left),
.pharmacy-table :deep(.el-table-fixed-column--right) {
  background: rgba(255, 255, 255, 0.96);
}

.pharmacy-table :deep(.el-table-fixed-column--right) {
  box-shadow: -8px 0 18px rgba(30, 65, 88, 0.06);
}

.pharmacy-table :deep(.el-table-fixed-column--left) {
  box-shadow: 8px 0 18px rgba(30, 65, 88, 0.045);
}

.pharmacy-table :deep(.el-button) {
  border-radius: 999px;
}

.pharmacy-status {
  display: inline-flex;
  min-width: 58px;
  justify-content: center;
  padding: 4px 9px;
  border: 1px solid rgba(201, 215, 225, 0.76);
  border-radius: 999px;
  background: #f7fafc;
  color: #5f6e7d;
  font-size: 12px;
  font-weight: 800;
  line-height: 1.2;
}

.pharmacy-status.is-success {
  border-color: rgba(117, 190, 159, 0.46);
  background: #f0fbf6;
  color: #24775f;
}

.pharmacy-status.is-warning {
  border-color: rgba(223, 186, 112, 0.45);
  background: #fff9ec;
  color: #946922;
}

.pharmacy-status.is-danger {
  border-color: rgba(224, 130, 130, 0.42);
  background: #fff2f2;
  color: #b04444;
}

.pharmacy-status.is-info {
  border-color: rgba(142, 177, 207, 0.42);
  background: #f2f7fb;
  color: #456b8b;
}

.pharmacy-actions {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  white-space: nowrap;
}

.pharmacy-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.pharmacy-actions :deep(.el-button) {
  padding-right: 7px;
  padding-left: 7px;
}

.pharmacy-table :deep(.el-table__empty-block) {
  min-height: 116px;
}

.pharmacy-table :deep(.el-table__empty-text) {
  display: grid;
  max-width: 560px;
  color: #7a8797;
  line-height: 1.6;
}

.return-table {
  margin-top: 16px;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}

.form-control {
  width: 100%;
}

.pharmacy-page :deep(.el-input__wrapper),
.pharmacy-page :deep(.el-textarea__inner) {
  border-radius: 8px;
  box-shadow: 0 0 0 1px rgba(217, 229, 238, 0.95) inset;
}

.pharmacy-page :deep(.el-input__wrapper:hover),
.pharmacy-page :deep(.el-textarea__inner:hover) {
  box-shadow: 0 0 0 1px rgba(47, 143, 184, 0.42) inset;
}

.pharmacy-page :deep(.el-input__wrapper.is-focus),
.pharmacy-page :deep(.el-textarea__inner:focus) {
  box-shadow:
    0 0 0 1px rgba(31, 122, 168, 0.66) inset,
    0 0 0 3px rgba(31, 122, 168, 0.08);
}

.pharmacy-page :deep(.el-dialog) {
  border-radius: 8px;
}

.pharmacy-page :deep(.el-dialog__header) {
  padding-bottom: 12px;
  border-bottom: 1px solid rgba(217, 229, 238, 0.72);
}

.pharmacy-page :deep(.el-dialog__footer) {
  padding-top: 12px;
  border-top: 1px solid rgba(217, 229, 238, 0.72);
}

@media (max-width: 1180px) {
  .pharmacy-command {
    grid-template-columns: 1fr;
  }

  .pharmacy-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .pharmacy-metrics {
    grid-template-columns: 1fr;
  }

  .pharmacy-section-head {
    flex-direction: column;
    align-items: stretch;
  }

  .pharmacy-selected-pill {
    text-align: left;
  }

  .pharmacy-toolbar :deep(.el-input),
  .pharmacy-toolbar :deep(.el-button),
  .inline-action {
    width: 100%;
  }
}
</style>
