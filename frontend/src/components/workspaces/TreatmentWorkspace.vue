<script setup lang="ts">
import { computed, reactive, ref, watch, onMounted } from "vue";
import { DocumentChecked, Edit, Refresh, Select, Warning, VideoPlay } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { treatmentApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { TreatmentTask } from "../../types";
import DataTable from "../common/DataTable.vue";
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";

const props = defineProps<{ pageKey: string }>();
const workflow = useWorkflowStore();
const title = computed(() =>
  props.pageKey.includes("management")
    ? "处置管理"
    : props.pageKey.includes("result")
      ? "录入处置结果"
      : props.pageKey.includes("entry")
        ? "患者录入"
        : "处置申请"
);
const pageMeta = computed(() => {
  if (props.pageKey.includes("result")) {
    return {
      kicker: "处置执行",
      title: "处置结果录入",
      description: "完成接收、开始、执行记录、完成回流和异常复核，保证处置结果能进入医生端与患者端。",
      focus: "先保存记录再完成"
    };
  }
  if (props.pageKey.includes("entry")) {
    return {
      kicker: "处置登记",
      title: "处置患者录入与报到",
      description: "核对已缴费处置患者的报到信息、执行科室与材料准备，完成接单登记并进入执行流程。",
      focus: "核对报到后接单"
    };
  }
  if (props.pageKey.includes("management")) {
    return {
      kicker: "处置追踪",
      title: "处置任务管理",
      description: "按患者、项目和状态追踪处置任务，查看执行记录、纠错记录和人工复核证据。",
      focus: "结果可追溯"
    };
  }
  return {
    kicker: "处置队列",
    title: "处置申请工作台",
    description: "接收医生开立且已缴费的处置任务，按标准步骤完成执行和结果回流。",
    focus: "接收后开始执行"
  };
});
const selectedTaskId = ref<number>();
const actionInProgress = ref("");
const patientIdQuery = ref("");
const patientNameQuery = ref("");
const executionRecords = ref<any[]>([]);
const manualReviews = ref<any[]>([]);
const treatmentEvidence = ref<string[]>([]);
const detailVisible = ref(false);
const detailTitle = ref("处置详情");
const detailSubtitle = ref("");
const detailSummary = ref<EvidenceDetailItem[]>([]);
const detailTimeline = ref<EvidenceTimelineItem[]>([]);
const detailSections = ref<EvidenceSection[]>([]);
const detailEvidence = ref<string[]>([]);
const detailRaw = ref<unknown>();
const form = reactive({
  executionContent: "",
  materialsUsed: "",
  executionSummary: "",
  correctionContent: "",
  correctionMaterials: "",
  correctionReason: "",
  reviewResolution: "",
  reviewReason: "",
  financialReference: "",
  allowArchive: true
});
const filteredTasks = computed(() => {
  const idQuery = patientIdQuery.value.trim().toLowerCase();
  const nameQuery = patientNameQuery.value.trim().toLowerCase();
  return workflow.treatmentTasks.filter((task) => {
    const idText = [
      task.id,
      task.patientId,
      task.visitCaseId
    ].filter((value) => value !== undefined && value !== null).join(" ").toLowerCase();
    const nameText = [
      task.patientName,
      task.itemName,
      task.executionSummary,
      task.status
    ].filter(Boolean).join(" ").toLowerCase();
    return (!idQuery || idText.includes(idQuery)) && (!nameQuery || nameText.includes(nameQuery));
  });
});
const displayRows = computed(() => filteredTasks.value.map((task) => ({
  ...task,
  statusText: formatStatus(task.status)
})));
const treatmentMetrics = computed(() => {
  const count = (statuses: string[]) => filteredTasks.value.filter((task) => statuses.includes(String(task.status || "").toUpperCase())).length;
  return [
    { label: "当前任务", value: filteredTasks.value.length, note: pageMeta.value.focus },
    { label: "待接收", value: count(["CREATED"]), note: "需确认接收" },
    { label: "处置中", value: count(["ACCEPTED", "IN_PROGRESS"]), note: "需执行记录" },
    { label: "已完成", value: count(["COMPLETED", "MANUAL_CLOSED"]), note: "已回流或关闭" }
  ];
});
const selectedTask = computed(() => {
  if (!selectedTaskId.value) return undefined;
  return filteredTasks.value.find((task) => task.id === selectedTaskId.value);
});
const hasSavedExecutionRecord = computed(() => executionRecords.value.some((record) =>
  record.taskId === selectedTask.value?.id && record.recordStatus === "CONFIRMED"
));
const displayExecutionRecords = computed(() => executionRecords.value.map((record) => ({
  ...record,
  recordStatusText: formatRecordStatus(record.recordStatus)
})));
const canAccept = computed(() => selectedTask.value?.status === "CREATED");
const canStart = computed(() => selectedTask.value?.status === "ACCEPTED");
const canRecord = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionContent.trim().length > 0);
const canComplete = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionSummary.trim().length > 0
  && hasSavedExecutionRecord.value);
const canManualClose = computed(() => (selectedTask.value?.status === "IN_PROGRESS" || selectedTask.value?.status === "COMPLETED")
  && form.reviewResolution.trim().length > 0
  && form.reviewReason.trim().length > 0);

function formatStatus(status?: string) {
  const map: Record<string, string> = {
    CREATED: "已创建",
    ACCEPTED: "已接收",
    IN_PROGRESS: "处置中",
    COMPLETED: "已完成",
    MANUAL_CLOSED: "人工关闭",
    CONFIRMED: "已确认",
    VOIDED: "已作废",
    CORRECTED: "已纠错"
  };
  return map[status || ""] || status || "-";
}

function formatRecordStatus(status?: string) {
  const map: Record<string, string> = {
    CONFIRMED: "已确认",
    VOIDED: "已作废",
    CORRECTED: "已纠错"
  };
  return map[status || ""] || status || "-";
}

function statusTone(status?: string) {
  const normalized = String(status || "").toUpperCase();
  if (["COMPLETED", "CONFIRMED", "CORRECTED"].includes(normalized)) return "success";
  if (["CREATED", "ACCEPTED", "IN_PROGRESS", "MANUAL_CLOSED"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "VOIDED", "CANCELLED"].includes(normalized)) return "danger";
  return "info";
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["COMPLETED", "CONFIRMED", "CORRECTED"].includes(normalized)) return "success";
  if (["CREATED", "ACCEPTED", "IN_PROGRESS", "MANUAL_CLOSED"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "VOIDED", "CANCELLED"].includes(normalized)) return "danger";
  return "info";
}

function taskActionHint(task?: TreatmentTask) {
  if (!task) return "请先在列表中点击“选择”，再执行接收、开始、保存和完成。";
  if (task.status === "CREATED") return "下一步请点击“接收任务”。";
  if (task.status === "ACCEPTED") return "下一步请点击“开始处置”。";
  if (task.status === "IN_PROGRESS" && !hasSavedExecutionRecord.value) return "下一步请填写处置内容并点击“保存执行记录”。";
  if (task.status === "IN_PROGRESS") return "下一步请填写完成摘要并点击“完成处置并回流”。";
  if (task.status === "COMPLETED") return "处置已完成，结果已回流医生端和患者端。";
  if (task.status === "MANUAL_CLOSED") return "该任务已人工关闭，可在详情中查看复核记录。";
  return "该状态下没有可继续执行的标准处置动作。";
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

function treatmentTimeline(task: TreatmentTask): EvidenceTimelineItem[] {
  return [
    {
      title: "处置任务创建",
      status: "CREATED",
      description: `就诊 ID ${task.visitCaseId}，项目 ${task.itemName}。`,
      type: "info"
    },
    {
      title: "接收执行",
      status: formatStatus(task.status),
      description: task.executionSummary || "任务状态由处置服务回写。",
      type: timelineType(task.status)
    },
    ...(task.status === "COMPLETED" ? [{
      title: "结果回流",
      status: "COMPLETED",
      description: "处置结果已回流医生端和患者端，可进入病历归档。",
      type: "success" as const
    }] : []),
    ...(task.status === "MANUAL_CLOSED" ? [{
      title: "人工关闭",
      status: "MANUAL_CLOSED",
      description: "异常处置经人工复核关闭，记录允许归档标记和财务参考。",
      type: "warning" as const
    }] : [])
  ];
}

async function openTaskDetail(row: TreatmentTask) {
  selectedTaskId.value = row.id;
  await Promise.allSettled([loadRecords(), loadManualReviews()]);
  openEvidenceDetail({
    title: `处置任务 #${row.id}`,
    subtitle: "处置执行、纠错、人工复核关闭和结果回流证据",
    summary: [
      { label: "任务ID", value: row.id },
      { label: "就诊ID", value: row.visitCaseId },
      { label: "患者ID", value: row.patientId },
      { label: "患者", value: row.patientName },
      { label: "项目", value: row.itemName, span: 2 },
      { label: "状态", value: formatStatus(row.status), tagType: timelineType(row.status) as any },
      { label: "执行摘要", value: row.executionSummary, span: 2 }
    ],
    timeline: treatmentTimeline(row),
    sections: [
      {
        title: "执行记录明细",
        table: {
          title: "执行记录明细",
          rows: displayExecutionRecords.value,
          columns: [
            { prop: "id", label: "记录ID", width: 90 },
            { prop: "executionContent", label: "处置内容" },
            { prop: "materialsUsed", label: "材料" },
            { prop: "recordStatusText", label: "状态", width: 110 },
            { prop: "correctionReason", label: "纠错原因" },
            { prop: "createdAt", label: "记录时间" }
          ],
          emptyText: "暂无执行记录"
        }
      },
      {
        title: "人工复核记录",
        table: {
          title: "人工复核记录",
          rows: manualReviews.value,
          columns: [
            { prop: "id", label: "复核ID", width: 90 },
            { prop: "resolution", label: "结论" },
            { prop: "reason", label: "原因" },
            { prop: "financialReference", label: "财务参考" },
            { prop: "allowArchive", label: "允许归档", width: 100 },
            { prop: "resolvedAt", label: "复核时间" }
          ],
          emptyText: "暂无人工复核记录"
        }
      },
      {
        title: "异常分支证据",
        records: [
          `执行记录数：${executionRecords.value.length}`,
          `人工复核记录数：${manualReviews.value.length}`,
          treatmentEvidence.value[0] || "暂无前端异常处理记录"
        ]
      }
    ],
    evidence: treatmentEvidence.value,
    raw: row
  });
}

function selectTask(row: TreatmentTask) {
  selectedTaskId.value = row.id;
  loadRecords();
  loadManualReviews();
  ElMessage.success(`已选择处置任务 ${row.id} / ${row.itemName}。${taskActionHint(row)}`);
}

function pushTreatmentEvidence(message: string) {
  treatmentEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...treatmentEvidence.value].slice(0, 8);
}

function isCancelled(error: unknown) {
  return error === "cancel" || error === "close";
}

async function confirmOrCancel(message: string, title: string, options: Record<string, any> = {}) {
  try {
    await ElMessageBox.confirm(message, title, options);
    return true;
  } catch (error) {
    if (!isCancelled(error)) {
      const detail = error instanceof Error && error.message ? error.message : "确认操作失败";
      ElMessage.error(detail);
    }
    return false;
  }
}

async function refreshTasks() {
  await workflow.refreshTreatmentTasks();
  if (selectedTaskId.value && !filteredTasks.value.some((task) => task.id === selectedTaskId.value)) {
    selectedTaskId.value = undefined;
  }
}

async function runForSelected(action: () => Promise<unknown>, message: string, key = "task-action") {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("处置操作正在处理中，请勿重复提交");
    return;
  }
  if (!selectedTask.value) throw new Error("请先选择处置任务");
  actionInProgress.value = key;
  try {
    await workflow.run(action, message);
    try {
      await refreshTasks();
      await loadRecords();
      await loadManualReviews();
    } catch (error) {
      const detail = error instanceof Error && error.message ? `：${error.message}` : "";
      ElMessage.warning(`处置动作已提交，但任务列表刷新失败，请手动查询确认${detail}`);
    }
  } finally {
    actionInProgress.value = "";
  }
}

async function acceptTask() {
  const confirmed = await confirmOrCancel(
    `确认接收处置任务 ${selectedTask.value?.id || "-"} / ${selectedTask.value?.itemName || "-"}？`,
    "确认接收处置任务",
    { type: "warning", confirmButtonText: "确认接收", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => treatmentApi.accept(selectedTask.value!.id), "处置任务已接收", "accept");
}

async function startTask() {
  const confirmed = await confirmOrCancel(
    `确认开始处置任务 ${selectedTask.value?.id} / ${selectedTask.value?.itemName}？`,
    "确认开始处置",
    { type: "warning", confirmButtonText: "确认开始", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => treatmentApi.start(selectedTask.value!.id), "处置已开始", "start");
}

async function saveRecord() {
  const confirmed = await confirmOrCancel(
    "确认处置内容和材料使用来自本次真实执行记录？",
    "确认保存处置记录",
    { type: "warning", confirmButtonText: "确认保存", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => treatmentApi.record(selectedTask.value!.id, {
    executionContent: form.executionContent.trim(),
    materialsUsed: form.materialsUsed.trim()
  }), "处置记录已保存", "record");
}

async function completeTask() {
  const confirmed = await confirmOrCancel(
    "确认处置已完成并允许结果回流医生端和病案材料？",
    "确认完成处置",
    { type: "warning", confirmButtonText: "确认完成", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => treatmentApi.complete(selectedTask.value!.id, {
    executionSummary: form.executionSummary.trim(),
    materialsUsed: form.materialsUsed.trim()
  }), "处置已完成并回流", "complete");
}

async function loadRecords() {
  if (!selectedTask.value) {
    executionRecords.value = [];
    return;
  }
  executionRecords.value = await treatmentApi.records(selectedTask.value.id);
}

async function loadManualReviews() {
  if (!selectedTask.value) {
    manualReviews.value = [];
    return;
  }
  manualReviews.value = await treatmentApi.manualReviews(selectedTask.value.id);
}

async function correctRecord(row: any) {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("处置操作正在处理中，请勿重复提交");
    return;
  }
  if (!row?.id) return;
  if (!form.correctionContent.trim() || !form.correctionReason.trim()) {
    ElMessage.warning("请填写纠错内容和纠错原因");
    return;
  }
  const confirmed = await confirmOrCancel(
    `确认纠正执行记录 ${row.id}？原记录会标记为已作废并保留追溯。`,
    "确认纠错",
    { type: "warning", confirmButtonText: "确认纠错", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  actionInProgress.value = `correct-${row.id}`;
  try {
    const corrected = await workflow.run(() => treatmentApi.correctRecord(row.id, {
      executionContent: form.correctionContent.trim(),
      materialsUsed: form.correctionMaterials.trim(),
      reason: form.correctionReason.trim()
    }), "处置记录已纠错");
    pushTreatmentEvidence(`处置纠错：oldRecordId=${row.id}，newRecordId=${corrected.id}，reason=${corrected.correctionReason || form.correctionReason}`);
    await loadRecords();
  } finally {
    actionInProgress.value = "";
  }
}

async function resolveManualReview() {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("处置操作正在处理中，请勿重复提交");
    return;
  }
  if (!selectedTask.value) return;
  if (!canManualClose.value) {
    ElMessage.warning("仅开始后或完成后的处置任务可人工复核关闭");
    return;
  }
  if (!form.reviewResolution.trim() || !form.reviewReason.trim()) {
    ElMessage.warning("请填写复核结论和原因");
    return;
  }
  const confirmed = await confirmOrCancel(
    "确认提交人工复核关闭？该任务会进入人工关闭终态并记录是否允许归档。",
    "人工复核关闭",
    { type: "warning", confirmButtonText: "确认关闭", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  actionInProgress.value = "manual-review";
  try {
    const review = await workflow.run(() => treatmentApi.manualReview(selectedTask.value!.id, {
      resolution: form.reviewResolution.trim(),
      reason: form.reviewReason.trim(),
      financialReference: form.financialReference.trim(),
      allowArchive: form.allowArchive
    }), "处置任务已人工复核关闭");
    pushTreatmentEvidence(`人工复核关闭：taskId=${review.taskId}，reviewId=${review.id}，allowArchive=${review.allowArchive ? "是" : "否"}`);
    await refreshTasks();
    await loadManualReviews();
  } finally {
    actionInProgress.value = "";
  }
}

watch(selectedTask, (task) => {
  if (!task) {
    form.executionContent = "";
    form.materialsUsed = "";
    form.executionSummary = "";
    form.correctionContent = "";
    form.correctionMaterials = "";
    form.correctionReason = "";
    form.reviewResolution = "";
    form.reviewReason = "";
    form.financialReference = "";
    form.allowArchive = true;
    executionRecords.value = [];
    manualReviews.value = [];
    return;
  }
  form.executionContent = "";
  form.materialsUsed = "";
  form.executionSummary = task.executionSummary || "";
  form.correctionContent = "";
  form.correctionMaterials = "";
  form.correctionReason = "";
  form.reviewResolution = task.status === "COMPLETED" ? "已复核完成记录，允许归档。" : "";
  form.reviewReason = "";
  form.financialReference = "";
  form.allowArchive = true;
}, { immediate: true });

watch(filteredTasks, (nextTasks) => {
  if (selectedTaskId.value && !nextTasks.some((task) => task.id === selectedTaskId.value)) {
    selectedTaskId.value = undefined;
  }
});

onMounted(refreshTasks);
</script>

<template>
  <div class="page treatment-page">
    <section class="treatment-command surface">
      <div>
        <span class="treatment-kicker">{{ pageMeta.kicker }}</span>
        <h2>{{ pageMeta.title }}</h2>
        <p>{{ pageMeta.description }}</p>
      </div>
      <div class="treatment-metrics" aria-label="处置统计">
        <article v-for="metric in treatmentMetrics" :key="metric.label" class="treatment-metric">
          <span>{{ metric.label }}</span>
          <strong>{{ metric.value }}</strong>
          <small>{{ metric.note }}</small>
        </article>
      </div>
    </section>

    <section class="surface section treatment-panel">
      <div class="treatment-section-head">
        <div>
          <span class="treatment-kicker">{{ title }}</span>
          <h2 class="section-title">处置任务列表</h2>
        </div>
        <div class="selected-task-pill" :class="{ 'is-empty': !selectedTask }">
          <span>当前任务</span>
          <strong>{{ selectedTask?.id || '未选择' }}</strong>
        </div>
      </div>
      <div class="toolbar treatment-toolbar">
        <el-input v-model="patientIdQuery" clearable placeholder="患者/就诊/处置编号" style="max-width: 220px" />
        <el-input v-model="patientNameQuery" clearable placeholder="患者姓名/处置/状态" style="max-width: 220px" />
        <el-button :icon="Refresh" :disabled="Boolean(actionInProgress) || workflow.busy" @click="refreshTasks">查询</el-button>
        <el-button :icon="Select" :loading="actionInProgress === 'accept'" :disabled="Boolean(actionInProgress) || workflow.busy || !canAccept" @click="acceptTask">接收任务</el-button>
        <el-button :icon="VideoPlay" type="primary" :loading="actionInProgress === 'start'" :disabled="Boolean(actionInProgress) || workflow.busy || !canStart" @click="startTask">开始处置</el-button>
      </div>
      <el-alert
        class="scope-alert"
        type="info"
        :closable="false"
        :title="selectedTask ? `当前已选择处置任务 ${selectedTask.id} / ${selectedTask.patientName || '-'} / ${selectedTask.itemName} / ${formatStatus(selectedTask.status)}` : '请先在下方列表中点击“选择”以操作处置任务'"
        :description="selectedTask ? taskActionHint(selectedTask) : ''"
      />
      <DataTable
        :rows="displayRows"
        empty-text="暂无处置任务。请确认门诊医生已提交处置申请，且患者或收费员已完成对应费用缴费。"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'visitCaseId', label: '就诊ID' },
          { prop: 'patientName', label: '患者姓名' },
          { prop: 'itemName', label: '处置项目' },
          { prop: 'statusText', label: '状态' }
        ]"
      >
        <el-table-column label="操作" width="250">
          <template #default="{ row }">
            <div class="treatment-actions">
              <el-button
                size="small"
                :type="row.id === selectedTask?.id ? 'success' : 'primary'"
                :icon="DocumentChecked"
                @click="selectTask(row)"
              >
                {{ row.id === selectedTask?.id ? "已选择" : "选择" }}
              </el-button>
              <el-button size="small" plain @click="openTaskDetail(row)">详情</el-button>
            </div>
          </template>
        </el-table-column>
      </DataTable>
    </section>
    <section class="surface section treatment-panel">
      <div class="treatment-section-head">
        <div>
          <span class="treatment-kicker">执行记录</span>
          <h2 class="section-title">处置记录</h2>
        </div>
        <span v-if="selectedTask" class="treatment-status" :class="`is-${statusTone(selectedTask.status)}`">{{ formatStatus(selectedTask.status) }}</span>
      </div>
      <el-alert
        v-if="selectedTask"
        class="selected-task-alert"
        type="success"
        :closable="false"
        :title="`当前任务 ${selectedTask.id} / ${selectedTask.patientName || '-'} / ${selectedTask.itemName}`"
        :description="taskActionHint(selectedTask)"
      />
      <el-form label-width="120px" class="treatment-form">
        <el-form-item label="当前任务">
          <el-input :model-value="selectedTask ? `${selectedTask.id} / ${selectedTask.itemName} / ${formatStatus(selectedTask.status)}` : '请先点击列表中的“选择”'" disabled />
        </el-form-item>
        <el-form-item label="处置内容">
          <el-input v-model="form.executionContent" type="textarea" :rows="3" :disabled="!selectedTask || selectedTask.status !== 'IN_PROGRESS'" placeholder="开始处置后录入本次真实处置记录" />
        </el-form-item>
        <el-form-item label="材料使用">
          <el-input v-model="form.materialsUsed" :disabled="!selectedTask || selectedTask.status !== 'IN_PROGRESS'" placeholder="开始处置后录入本次实际材料使用" />
        </el-form-item>
        <el-form-item>
          <el-button :loading="actionInProgress === 'record'" :disabled="Boolean(actionInProgress) || workflow.busy || !canRecord" @click="saveRecord">保存执行记录</el-button>
        </el-form-item>
        <el-form-item label="完成摘要">
          <el-input v-model="form.executionSummary" type="textarea" :rows="2" :disabled="!selectedTask || selectedTask.status !== 'IN_PROGRESS'" placeholder="保存执行记录后填写完成摘要" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" :loading="actionInProgress === 'complete'" :disabled="Boolean(actionInProgress) || workflow.busy || !canComplete" @click="completeTask">完成处置并回流</el-button>
        </el-form-item>
        <el-divider />
        <el-form-item label="纠错内容">
          <el-input v-model="form.correctionContent" type="textarea" :rows="2" placeholder="完成后发现处置记录错误时，填写修正后的内容" />
        </el-form-item>
        <el-form-item label="纠错材料">
          <el-input v-model="form.correctionMaterials" placeholder="修正后的材料使用，可选" />
        </el-form-item>
        <el-form-item label="纠错原因">
          <el-input v-model="form.correctionReason" placeholder="填写纠错原因后，在下方记录列表点击纠错" />
        </el-form-item>
        <el-divider />
        <el-form-item label="复核结论">
          <el-input v-model="form.reviewResolution" type="textarea" :rows="2" placeholder="异常处置或线下补录后填写人工复核结论" />
        </el-form-item>
        <el-form-item label="复核原因">
          <el-input v-model="form.reviewReason" placeholder="人工关闭原因" />
        </el-form-item>
        <el-form-item label="财务参考">
          <el-input v-model="form.financialReference" placeholder="可选：退费单、线下单据或审批编号" />
        </el-form-item>
        <el-form-item label="允许归档">
          <el-switch v-model="form.allowArchive" />
        </el-form-item>
        <el-form-item>
          <el-button type="warning" :icon="Warning" :loading="actionInProgress === 'manual-review'" :disabled="Boolean(actionInProgress) || workflow.busy || !canManualClose" @click="resolveManualReview">人工复核关闭</el-button>
        </el-form-item>
      </el-form>
      <DataTable
        :rows="displayExecutionRecords"
        :columns="[
          { prop: 'id', label: '记录ID', width: 90 },
          { prop: 'executionContent', label: '处置内容' },
          { prop: 'materialsUsed', label: '材料' },
          { prop: 'recordStatusText', label: '状态' }
        ]"
      >
        <el-table-column label="纠错" width="120">
          <template #default="{ row }">
            <el-button size="small" :icon="Edit" type="warning" plain :loading="actionInProgress === `correct-${row.id}`" :disabled="Boolean(actionInProgress) || workflow.busy || selectedTask?.status !== 'COMPLETED' || row.recordStatus !== 'CONFIRMED'" @click="correctRecord(row)">纠错</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section v-if="manualReviews.length || treatmentEvidence.length" class="surface section">
      <h2 class="section-title">处置异常处理证据</h2>
      <el-alert
        v-for="item in treatmentEvidence"
        :key="item"
        :title="item"
        type="info"
        :closable="false"
        class="evidence-alert"
      />
      <DataTable
        v-if="manualReviews.length"
        :rows="manualReviews"
        :columns="[
          { prop: 'id', label: '复核ID', width: 90 },
          { prop: 'taskId', label: '任务ID', width: 90 },
          { prop: 'resolution', label: '结论' },
          { prop: 'reason', label: '原因' },
          { prop: 'financialReference', label: '财务参考' },
          { prop: 'allowArchive', label: '允许归档', width: 100 },
          { prop: 'resolvedAt', label: '复核时间' }
        ]"
      />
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
.treatment-page {
  gap: 16px;
  color: #203243;
}

.treatment-command {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(500px, 0.95fr);
  gap: 18px;
  align-items: center;
  padding: 22px;
  border-radius: 8px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.98), rgba(243, 249, 252, 0.98) 55%, rgba(252, 249, 242, 0.96));
  box-shadow: 0 18px 40px rgba(22, 45, 68, 0.07);
}

.treatment-kicker {
  color: #287b71;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0;
}

.treatment-command h2 {
  margin: 8px 0 10px;
  color: #1f2d3d;
  font-size: 24px;
  line-height: 1.2;
}

.treatment-command p {
  max-width: 720px;
  margin: 0;
  color: #667587;
  line-height: 1.7;
}

.treatment-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.treatment-metric {
  min-width: 0;
  padding: 14px;
  border: 1px solid rgba(214, 228, 238, 0.9);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.8);
}

.treatment-metric span,
.treatment-metric small {
  display: block;
  color: #6e7b8d;
}

.treatment-metric strong {
  display: block;
  margin: 7px 0 4px;
  color: #1f2d3d;
  font-size: 24px;
}

.treatment-panel {
  overflow: hidden;
}

.treatment-section-head {
  display: flex;
  justify-content: space-between;
  gap: 14px;
  align-items: flex-start;
  margin-bottom: 16px;
}

.treatment-section-head .section-title {
  margin: 4px 0 0;
}

.selected-task-pill {
  min-width: 150px;
  padding: 10px 13px;
  border: 1px solid rgba(204, 228, 220, 0.95);
  border-radius: 8px;
  background: linear-gradient(180deg, #f8fffc, #eef9f5);
  text-align: right;
}

.selected-task-pill.is-empty {
  border-color: rgba(220, 232, 239, 0.95);
  background: #f7fafc;
}

.selected-task-pill span,
.selected-task-pill strong {
  display: block;
}

.selected-task-pill span {
  color: #768394;
  font-size: 12px;
}

.selected-task-pill strong {
  color: #233244;
  font-size: 15px;
}

.toolbar.treatment-toolbar {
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

.treatment-toolbar :deep(.el-button) {
  min-height: 34px;
  border-radius: 999px;
  font-weight: 700;
}

.treatment-actions {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  white-space: nowrap;
}

.treatment-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.treatment-status {
  display: inline-flex;
  min-width: 70px;
  justify-content: center;
  padding: 6px 10px;
  border: 1px solid rgba(201, 215, 225, 0.76);
  border-radius: 999px;
  background: #f7fafc;
  color: #5f6e7d;
  font-size: 12px;
  font-weight: 800;
  line-height: 1.2;
}

.treatment-status.is-success {
  border-color: rgba(117, 190, 159, 0.46);
  background: #f0fbf6;
  color: #24775f;
}

.treatment-status.is-warning {
  border-color: rgba(223, 186, 112, 0.45);
  background: #fff9ec;
  color: #946922;
}

.treatment-status.is-danger {
  border-color: rgba(224, 130, 130, 0.42);
  background: #fff2f2;
  color: #b04444;
}

.treatment-form {
  padding: 14px 12px 4px;
  border: 1px solid rgba(217, 229, 238, 0.76);
  border-radius: 8px;
  background: rgba(248, 251, 253, 0.68);
}

.treatment-page :deep(.el-input__wrapper),
.treatment-page :deep(.el-textarea__inner) {
  border-radius: 8px;
  box-shadow: 0 0 0 1px rgba(217, 229, 238, 0.95) inset;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}

@media (max-width: 1180px) {
  .treatment-command {
    grid-template-columns: 1fr;
  }

  .treatment-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .treatment-metrics {
    grid-template-columns: 1fr;
  }

  .treatment-section-head {
    flex-direction: column;
    align-items: stretch;
  }

  .selected-task-pill {
    text-align: left;
  }
}
</style>
