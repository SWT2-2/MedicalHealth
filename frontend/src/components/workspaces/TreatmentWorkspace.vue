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
const title = computed(() => props.pageKey.includes("management") ? "处置管理" : props.pageKey.includes("result") ? "录入处置结果" : "处置申请");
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
const selectedTask = computed(() => filteredTasks.value.find((task) => task.id === selectedTaskId.value) || filteredTasks.value[0]);
const canAccept = computed(() => selectedTask.value?.status === "CREATED");
const canStart = computed(() => selectedTask.value?.status === "ACCEPTED");
const canRecord = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionContent.trim().length > 0);
const canComplete = computed(() => selectedTask.value?.status === "IN_PROGRESS"
  && form.executionSummary.trim().length > 0);
const canManualClose = computed(() => selectedTask.value?.status === "IN_PROGRESS" || selectedTask.value?.status === "COMPLETED");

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

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["COMPLETED", "CONFIRMED", "CORRECTED"].includes(normalized)) return "success";
  if (["CREATED", "ACCEPTED", "IN_PROGRESS", "MANUAL_CLOSED"].includes(normalized)) return "warning";
  if (["FAILED", "REJECTED", "VOIDED", "CANCELLED"].includes(normalized)) return "danger";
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
          rows: executionRecords.value,
          columns: [
            { prop: "id", label: "记录ID", width: 90 },
            { prop: "executionContent", label: "处置内容" },
            { prop: "materialsUsed", label: "材料" },
            { prop: "recordStatus", label: "状态", width: 110 },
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
  if (!selectedTask.value && filteredTasks.value[0]) selectedTaskId.value = filteredTasks.value[0].id;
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
  if (!task) return;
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
  if (!selectedTask.value || !nextTasks.some((task) => task.id === selectedTask.value?.id)) {
    selectedTaskId.value = nextTasks[0]?.id;
  }
});

onMounted(refreshTasks);
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ title }}</h2>
        <el-input v-model="patientIdQuery" clearable placeholder="患者/就诊/处置编号" style="max-width: 220px" />
        <el-input v-model="patientNameQuery" clearable placeholder="患者姓名/处置/状态" style="max-width: 220px" />
        <el-button :icon="Refresh" :disabled="Boolean(actionInProgress) || workflow.busy" @click="refreshTasks">查询</el-button>
        <el-button :icon="Select" :loading="actionInProgress === 'accept'" :disabled="Boolean(actionInProgress) || workflow.busy || !canAccept" @click="acceptTask">接收任务</el-button>
        <el-button :icon="VideoPlay" type="primary" :loading="actionInProgress === 'start'" :disabled="Boolean(actionInProgress) || workflow.busy || !canStart" @click="startTask">开始处置</el-button>
      </div>
      <DataTable
        :rows="filteredTasks"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'visitCaseId', label: '就诊ID' },
          { prop: 'patientName', label: '患者姓名' },
          { prop: 'itemName', label: '处置项目' },
          { prop: 'status', label: '状态' }
        ]"
      >
        <el-table-column label="操作" width="250">
          <template #default="{ row }">
            <el-button size="small" type="primary" :icon="DocumentChecked" @click="selectTask(row)">选择</el-button>
            <el-button size="small" plain @click="openTaskDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>
    <section class="surface section">
      <h2 class="section-title">处置记录</h2>
      <el-form label-width="120px">
        <el-form-item label="当前任务">
          <el-input :model-value="selectedTask ? `${selectedTask.id} / ${selectedTask.itemName} / ${selectedTask.status}` : '暂无任务'" disabled />
        </el-form-item>
        <el-form-item label="处置内容">
          <el-input v-model="form.executionContent" type="textarea" :rows="3" placeholder="录入本次真实处置记录" />
        </el-form-item>
        <el-form-item label="材料使用">
          <el-input v-model="form.materialsUsed" placeholder="录入本次实际材料使用" />
        </el-form-item>
        <el-form-item>
          <el-button :loading="actionInProgress === 'record'" :disabled="Boolean(actionInProgress) || workflow.busy || !canRecord" @click="saveRecord">保存执行记录</el-button>
        </el-form-item>
        <el-form-item label="完成摘要">
          <el-input v-model="form.executionSummary" type="textarea" :rows="2" placeholder="完成处置前填写人工确认摘要" />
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
        :rows="executionRecords"
        :columns="[
          { prop: 'id', label: '记录ID', width: 90 },
          { prop: 'executionContent', label: '处置内容' },
          { prop: 'materialsUsed', label: '材料' },
          { prop: 'recordStatus', label: '状态' }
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
.evidence-alert + .evidence-alert {
  margin-top: 8px;
}
</style>
