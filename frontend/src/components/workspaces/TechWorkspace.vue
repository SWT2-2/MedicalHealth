<script setup lang="ts">
import { computed, reactive, ref, watch, onMounted } from "vue";
import { DocumentChecked, MagicStick, Refresh, Select, VideoPlay } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { medicalTechApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { MedicalTask } from "../../types";
import DataTable from "../common/DataTable.vue";
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";

const props = defineProps<{ mode: string; pageKey: string }>();
const workflow = useWorkflowStore();
const isLab = computed(() => props.mode === "LAB_TEST");
const rows = computed(() => isLab.value ? workflow.labTasks : workflow.examTasks);
const pageTitle = computed(() => isLab.value ? "检验工作台" : "检查工作台");
const selectedTaskId = ref<number>();
const aiReport = ref<any>();
const imageAnalysis = ref<any>();
const reviewEvidence = ref<string[]>([]);
const detailVisible = ref(false);
const detailTitle = ref("任务详情");
const detailSubtitle = ref("");
const detailSummary = ref<EvidenceDetailItem[]>([]);
const detailTimeline = ref<EvidenceTimelineItem[]>([]);
const detailSections = ref<EvidenceSection[]>([]);
const detailEvidence = ref<string[]>([]);
const detailRaw = ref<unknown>();
const form = reactive({
  executionSummary: "",
  resultContent: "",
  conclusion: "",
  symptom: "",
  imageId: "",
  reportReviewComment: "",
  imageReviewComment: "",
  modifiedReportContent: "",
  modifiedFindingText: "",
  modifiedOverlayJson: ""
});
const selectedTask = computed(() => rows.value.find((task) => task.id === selectedTaskId.value) || rows.value[0]);
const canCollectSample = computed(() => isLab.value && selectedTask.value?.status === "CREATED");
const canAccept = computed(() => Boolean(selectedTask.value)
  && (isLab.value ? selectedTask.value?.status === "SAMPLE_COLLECTED" : selectedTask.value?.status === "CREATED"));
const canStart = computed(() => selectedTask.value?.status === "ACCEPTED");
const canCompleteExecution = computed(() => selectedTask.value?.status === "IN_PROGRESS" && form.executionSummary.trim().length > 0);
const canRequestAi = computed(() => selectedTask.value?.status === "COMPLETED");
const canSubmitFinal = computed(() => selectedTask.value?.status === "COMPLETED"
  && form.resultContent.trim().length > 0 && form.conclusion.trim().length > 0);

function formatStatus(status?: string) {
  const map: Record<string, string> = {
    CREATED: "已创建",
    SAMPLE_COLLECTED: "已采样",
    ACCEPTED: "已接收",
    IN_PROGRESS: "执行中",
    COMPLETED: "执行完成",
    FINAL_RESULT: "结果已回流",
    FINAL_RESULT_CONFIRMED: "结果已确认",
    REPORTED: "报告已出",
    ADOPTED: "已采纳",
    MODIFIED: "修改采纳",
    REJECTED: "已拒绝"
  };
  return map[status || ""] || status || "-";
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["COMPLETED", "FINAL_RESULT", "FINAL_RESULT_CONFIRMED", "ADOPTED", "MODIFIED"].includes(normalized)) return "success";
  if (["CREATED", "SAMPLE_COLLECTED", "ACCEPTED", "IN_PROGRESS"].includes(normalized)) return "warning";
  if (["REJECTED", "FAILED"].includes(normalized)) return "danger";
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

function taskTimeline(task: MedicalTask): EvidenceTimelineItem[] {
  const steps: EvidenceTimelineItem[] = [
    {
      title: "任务创建",
      status: "CREATED",
      description: `就诊 ID ${task.visitCaseId}，项目 ${task.itemName}。`,
      type: "info"
    }
  ];
  if (isLab.value) {
    steps.push({
      title: "标本采集",
      status: ["SAMPLE_COLLECTED", "ACCEPTED", "IN_PROGRESS", "COMPLETED", "FINAL_RESULT", "FINAL_RESULT_CONFIRMED"].includes(task.status) ? "已采集" : "待采集",
      description: "检验任务需先采集标本再接收执行。",
      type: ["CREATED"].includes(task.status) ? "warning" : "success"
    });
  }
  steps.push(
    {
      title: "接收执行",
      status: formatStatus(task.status),
      description: task.executionSummary || "任务状态来自后端医技服务回显。",
      type: timelineType(task.status)
    },
    ...(task.finalResult ? [{
      title: "最终结果保存",
      status: "FINAL_RESULT_CONFIRMED",
      description: task.finalResult.conclusion || task.finalResult.resultContent || "最终结果已保存并回流医生端。",
      type: "success" as const
    }] : [])
  );
  return steps;
}

function openTaskDetail(row: MedicalTask) {
  selectTask(row);
  const result = row.finalResult;
  const detailKind = row.taskType === "LAB_TEST" ? "检验" : "检查";
  openEvidenceDetail({
    title: `${detailKind}任务 #${row.id}`,
    subtitle: "任务执行、AI 辅助、人工复核和最终结果证据",
    summary: [
      { label: "任务ID", value: row.id },
      { label: "任务类型", value: row.taskType || props.mode },
      { label: "就诊ID", value: row.visitCaseId },
      { label: "患者ID", value: row.patientId },
      { label: "患者", value: row.patientName },
      { label: "项目", value: row.itemName, span: 2 },
      { label: "状态", value: formatStatus(row.status), tagType: timelineType(row.status) as any }
    ],
    timeline: taskTimeline(row),
    sections: [
      {
        title: "执行与最终结果",
        items: [
          { label: "执行摘要", value: row.executionSummary, span: 2 },
          { label: "最终结果ID", value: result?.id },
          { label: "结论", value: result?.conclusion, span: 2 }
        ],
        text: result?.resultContent || form.resultContent
      },
      {
        title: "AI 报告复核证据",
        items: [
          { label: "报告ID", value: aiReport.value?.id },
          { label: "状态", value: aiReport.value?.status || aiReport.value?.reviewStatus },
          { label: "复核意见", value: aiReport.value?.reviewComment || form.reportReviewComment, span: 2 },
          { label: "报告草稿", value: reportDraftText(aiReport.value), span: 2 }
        ]
      },
      {
        title: "影像分析复核证据",
        items: [
          { label: "分析ID", value: imageAnalysis.value?.id },
          { label: "影像编号", value: form.imageId },
          { label: "状态", value: imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status },
          { label: "复核意见", value: imageAnalysis.value?.reviewComment || form.imageReviewComment, span: 2 },
          { label: "影像结论", value: imageFindingText(imageAnalysis.value), span: 2 },
          { label: "Overlay", value: imageAnalysis.value?.overlayJson || form.modifiedOverlayJson, span: 2 }
        ]
      }
    ],
    evidence: reviewEvidence.value,
    raw: row
  });
}

function selectTask(row: MedicalTask) {
  selectedTaskId.value = row.id;
  aiReport.value = undefined;
  imageAnalysis.value = undefined;
  reviewEvidence.value = [];
}

function pushReviewEvidence(message: string) {
  reviewEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...reviewEvidence.value].slice(0, 8);
}

function reportDraftText(report: any) {
  return report?.reportContent || report?.content || report?.draftContent || report?.resultContent || report?.findingText || "";
}

function imageFindingText(analysis: any) {
  return analysis?.findingText || analysis?.analysisText || analysis?.resultContent || analysis?.content || "";
}

async function refreshCurrentTasks() {
  await workflow.refreshMedicalTechTasks(isLab.value ? "LAB_TEST" : "EXAMINATION");
  if (!selectedTask.value && rows.value[0]) selectedTaskId.value = rows.value[0].id;
}

async function runForSelected(action: () => Promise<unknown>, message: string) {
  if (!selectedTask.value) throw new Error("请先选择任务");
  await workflow.run(action, message);
  try {
    await refreshCurrentTasks();
  } catch (error) {
    const detail = error instanceof Error && error.message ? `：${error.message}` : "";
    ElMessage.warning(`任务动作已提交，但列表刷新失败，请手动查询确认${detail}`);
  }
}

async function collectSample() {
  await runForSelected(() => medicalTechApi.sampleCollect(selectedTask.value!.id), "标本采集已登记");
}

async function acceptTask() {
  await runForSelected(() => medicalTechApi.accept(selectedTask.value!.id), "任务已接收");
}

async function startTask() {
  await ElMessageBox.confirm(
    `确认开始执行任务 ${selectedTask.value?.id} / ${selectedTask.value?.itemName}？`,
    "确认开始执行",
    { type: "warning", confirmButtonText: "确认开始", cancelButtonText: "取消" }
  );
  await runForSelected(() => medicalTechApi.start(selectedTask.value!.id), "任务已开始执行");
}

async function completeExecution() {
  await ElMessageBox.confirm(
    "确认执行摘要已来自真实检查/检验过程，并将任务推进为已完成执行状态？",
    "确认完成执行",
    { type: "warning", confirmButtonText: "确认完成", cancelButtonText: "取消" }
  );
  await runForSelected(
    () => medicalTechApi.complete(selectedTask.value!.id, form.executionSummary.trim()),
    "执行状态已完成"
  );
}

async function generateAiReport() {
  if (!selectedTask.value) throw new Error("请先选择任务");
  await ElMessageBox.confirm("AI 初步报告只作为辅助草稿，必须人工复核后才能保存最终结果。确认生成？", "生成 AI 初步报告", {
    type: "warning"
  });
  aiReport.value = await workflow.run(() => medicalTechApi.generateAiReport(selectedTask.value!.id, {
    symptom: form.symptom.trim(),
    itemName: selectedTask.value!.itemName,
    executionSummary: form.executionSummary.trim()
  }), "AI 初步报告已生成，待人工复核");
  form.modifiedReportContent = reportDraftText(aiReport.value);
  pushReviewEvidence(`AI 初步报告生成：reportId=${aiReport.value?.id || "-"}，status=${aiReport.value?.status || aiReport.value?.reviewStatus || "-"}`);
}

async function reviewAiReport(action: "ADOPT" | "MODIFY" | "REJECT") {
  if (!aiReport.value?.id) throw new Error("请先生成 AI 初步报告");
  if (action === "MODIFY" && !form.modifiedReportContent.trim()) {
    ElMessage.warning("请填写修改后的报告内容");
    return;
  }
  if (action === "REJECT") {
    await ElMessageBox.confirm("确认拒绝该 AI 初步报告？拒绝后需人工录入最终结果。", "拒绝 AI 报告", {
      type: "warning",
      confirmButtonText: "确认拒绝",
      cancelButtonText: "取消"
    });
  }
  aiReport.value = await workflow.run(() => medicalTechApi.reviewReport(aiReport.value.id, {
    action,
    modifiedReportContent: action === "MODIFY" ? form.modifiedReportContent.trim() : undefined,
    reviewComment: form.reportReviewComment.trim()
      || (action === "REJECT" ? "人工复核拒绝，改由人工录入最终报告。" : action === "MODIFY" ? "人工修改后采纳。" : "人工复核采纳。")
  }), action === "REJECT" ? "AI 初步报告已拒绝" : "AI 初步报告已人工复核");
  pushReviewEvidence(`报告复核：reportId=${aiReport.value?.id || "-"}，action=${action}，status=${aiReport.value?.status || aiReport.value?.reviewStatus || "-"}`);
}

async function generateImageAnalysis() {
  if (!selectedTask.value) throw new Error("请先选择任务");
  if (!form.imageId.trim()) {
    ElMessage.warning("请填写来自影像设备或附件系统的影像编号");
    return;
  }
  await ElMessageBox.confirm("影像分析只作为辅助判断，必须人工复核后才能保存最终结果。确认生成？", "生成影像分析", {
    type: "warning"
  });
  imageAnalysis.value = await workflow.run(() => medicalTechApi.imageAnalysis(selectedTask.value!.id, {
    imageId: form.imageId.trim(),
    itemName: selectedTask.value!.itemName,
    symptom: form.symptom.trim()
  }), "AI 影像分析已生成，待人工复核");
  form.modifiedFindingText = imageFindingText(imageAnalysis.value);
  form.modifiedOverlayJson = imageAnalysis.value?.overlayJson || "";
  pushReviewEvidence(`AI 影像分析生成：analysisId=${imageAnalysis.value?.id || "-"}，status=${imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status || "-"}`);
}

async function reviewImageAnalysis(action: "ADOPT" | "MODIFY" | "REJECT") {
  if (!imageAnalysis.value?.id) throw new Error("请先生成影像分析");
  if (action === "MODIFY" && !form.modifiedFindingText.trim()) {
    ElMessage.warning("请填写修改后的影像结论");
    return;
  }
  if (action === "REJECT") {
    await ElMessageBox.confirm("确认拒绝该 AI 影像分析？拒绝后需人工录入最终影像结论。", "拒绝影像分析", {
      type: "warning",
      confirmButtonText: "确认拒绝",
      cancelButtonText: "取消"
    });
  }
  imageAnalysis.value = await workflow.run(() => medicalTechApi.reviewImage(imageAnalysis.value.id, {
    action,
    version: imageAnalysis.value.version,
    modifiedFindingText: action === "MODIFY" ? form.modifiedFindingText.trim() : undefined,
    modifiedOverlayJson: action === "MODIFY" && form.modifiedOverlayJson.trim() ? form.modifiedOverlayJson.trim() : undefined,
    reviewComment: form.imageReviewComment.trim()
      || (action === "REJECT" ? "人工复核拒绝，改由人工录入最终影像结论。" : action === "MODIFY" ? "人工修正影像结论后采纳。" : "影像分析人工复核采纳。")
  }), action === "REJECT" ? "影像分析已拒绝" : "影像分析已人工复核");
  pushReviewEvidence(`影像复核：analysisId=${imageAnalysis.value?.id || "-"}，action=${action}，status=${imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status || "-"}`);
}

async function submitFinalResult() {
  await runForSelected(() => medicalTechApi.finalResult(selectedTask.value!.id, {
    resultContent: form.resultContent.trim(),
    conclusion: form.conclusion.trim()
  }), isLab.value ? "检验最终结果已保存" : "检查最终结果已保存");
}

watch(selectedTask, (task) => {
  if (!task) return;
  form.executionSummary = task.status === "IN_PROGRESS" ? form.executionSummary : task.itemName + " 执行完成。";
  form.symptom = "";
  form.imageId = "";
  form.reportReviewComment = "";
  form.imageReviewComment = "";
  form.modifiedReportContent = "";
  form.modifiedFindingText = "";
  form.modifiedOverlayJson = "";
  form.resultContent = task.itemName ? `${task.itemName}：` : "";
  form.conclusion = "";
}, { immediate: true });

onMounted(refreshCurrentTasks);
</script>

<template>
  <div class="page">
    <section class="metrics">
      <div class="metric">
        <span class="muted">当前排队</span>
        <strong>{{ rows.length }}</strong>
      </div>
      <div class="metric">
        <span class="muted">已选择任务</span>
        <strong>{{ selectedTask?.id || '-' }}</strong>
      </div>
      <div class="metric">
        <span class="muted">任务类型</span>
        <strong>{{ isLab ? '检验' : '检查' }}</strong>
      </div>
      <div class="metric">
        <span class="muted">AI 辅助</span>
        <strong>{{ aiReport || imageAnalysis ? '待复核/已复核' : '按需生成' }}</strong>
      </div>
    </section>

    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">{{ pageTitle }}</h2>
        <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
        <el-input placeholder="请输入患者姓名" style="max-width: 220px" />
        <el-button :icon="Refresh" @click="refreshCurrentTasks">查询</el-button>
        <el-button v-if="isLab" :icon="Select" :disabled="!canCollectSample" @click="collectSample">标本采集</el-button>
        <el-button :icon="Select" :disabled="!canAccept" @click="acceptTask">接收任务</el-button>
        <el-button :icon="VideoPlay" type="primary" :disabled="!canStart" @click="startTask">开始执行</el-button>
      </div>
      <DataTable
        :rows="rows"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'visitCaseId', label: '就诊ID' },
          { prop: 'patientName', label: '患者姓名' },
          { prop: 'itemName', label: '项目名称' },
          { prop: 'status', label: '状态' }
        ]"
      >
        <el-table-column label="操作" width="260">
          <template #default="{ row }">
            <el-button size="small" type="primary" :icon="DocumentChecked" @click="selectTask(row)">选择</el-button>
            <el-button size="small" plain @click="openTaskDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </DataTable>
    </section>

    <section class="surface section">
      <h2 class="section-title">结果录入</h2>
      <el-form label-width="120px">
        <el-form-item label="当前任务">
          <el-input :model-value="selectedTask ? `${selectedTask.id} / ${selectedTask.itemName} / ${selectedTask.status}` : '暂无任务'" disabled />
        </el-form-item>
        <el-form-item label="执行摘要">
          <el-input v-model="form.executionSummary" type="textarea" :rows="2" placeholder="录入真实执行摘要后完成执行状态" />
        </el-form-item>
        <el-form-item>
          <el-button :disabled="!canCompleteExecution" @click="completeExecution">完成执行状态</el-button>
        </el-form-item>
        <el-form-item label="症状/依据">
          <el-input v-model="form.symptom" placeholder="供 AI 辅助生成使用，不替代人工结果" />
        </el-form-item>
        <el-form-item label="AI 初步报告">
          <el-button :icon="MagicStick" type="warning" :disabled="!canRequestAi" @click="generateAiReport">生成初步报告</el-button>
          <el-button :disabled="!aiReport?.id" @click="reviewAiReport('ADOPT')">采纳</el-button>
          <el-button type="primary" plain :disabled="!aiReport?.id" @click="reviewAiReport('MODIFY')">修改采纳</el-button>
          <el-button type="danger" plain :disabled="!aiReport?.id" @click="reviewAiReport('REJECT')">拒绝</el-button>
        </el-form-item>
        <el-form-item v-if="aiReport?.id" label="报告复核状态">
          <el-descriptions :column="3" border class="full-width">
            <el-descriptions-item label="报告ID">{{ aiReport.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ aiReport.status || aiReport.reviewStatus || '-' }}</el-descriptions-item>
            <el-descriptions-item label="复核意见">{{ aiReport.reviewComment || form.reportReviewComment || '-' }}</el-descriptions-item>
          </el-descriptions>
        </el-form-item>
        <el-form-item v-if="aiReport?.id" label="修改后报告">
          <el-input v-model="form.modifiedReportContent" type="textarea" :rows="3" placeholder="选择“修改采纳”前填写人工修正后的报告内容" />
        </el-form-item>
        <el-form-item v-if="!isLab" label="影像编号">
          <el-input v-model="form.imageId" placeholder="填写真实影像附件或设备编号后再调用影像分析" />
        </el-form-item>
        <el-form-item v-if="!isLab" label="影像分析">
          <el-button :icon="MagicStick" type="warning" :disabled="!canRequestAi" @click="generateImageAnalysis">生成影像分析</el-button>
          <el-button :disabled="!imageAnalysis?.id" @click="reviewImageAnalysis('ADOPT')">采纳</el-button>
          <el-button type="primary" plain :disabled="!imageAnalysis?.id" @click="reviewImageAnalysis('MODIFY')">修改采纳</el-button>
          <el-button type="danger" plain :disabled="!imageAnalysis?.id" @click="reviewImageAnalysis('REJECT')">拒绝</el-button>
        </el-form-item>
        <el-form-item v-if="!isLab && imageAnalysis?.id" label="影像复核状态">
          <el-descriptions :column="3" border class="full-width">
            <el-descriptions-item label="分析ID">{{ imageAnalysis.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ imageAnalysis.reviewStatus || imageAnalysis.status || '-' }}</el-descriptions-item>
            <el-descriptions-item label="复核意见">{{ imageAnalysis.reviewComment || form.imageReviewComment || '-' }}</el-descriptions-item>
          </el-descriptions>
        </el-form-item>
        <el-form-item v-if="!isLab && imageAnalysis?.id" label="修正影像结论">
          <el-input v-model="form.modifiedFindingText" type="textarea" :rows="2" placeholder="选择“修改采纳”前填写人工修正后的影像结论" />
        </el-form-item>
        <el-form-item v-if="!isLab && imageAnalysis?.id" label="Overlay 修正">
          <el-input v-model="form.modifiedOverlayJson" type="textarea" :rows="2" placeholder="可选：修正后的 overlay JSON" />
        </el-form-item>
        <el-form-item label="AI 复核意见">
          <el-input v-model="form.reportReviewComment" placeholder="报告复核意见" />
        </el-form-item>
        <el-form-item v-if="!isLab" label="影像复核意见">
          <el-input v-model="form.imageReviewComment" placeholder="影像复核意见" />
        </el-form-item>
        <el-form-item label="最终结果">
          <el-input v-model="form.resultContent" type="textarea" :rows="3" placeholder="医技人员确认后的最终结果" />
        </el-form-item>
        <el-form-item label="结论">
          <el-input v-model="form.conclusion" placeholder="最终结论" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" :disabled="!canSubmitFinal" @click="submitFinalResult">保存最终结果并回流</el-button>
        </el-form-item>
      </el-form>
    </section>

    <section v-if="reviewEvidence.length" class="surface section">
      <h2 class="section-title">AI 复核证据</h2>
      <el-alert
        v-for="item in reviewEvidence"
        :key="item"
        :title="item"
        type="info"
        :closable="false"
        class="evidence-alert"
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
