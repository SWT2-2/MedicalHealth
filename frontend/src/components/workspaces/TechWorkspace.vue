<script setup lang="ts">
import { computed, reactive, ref, watch, onMounted } from "vue";
import { DocumentChecked, MagicStick, Refresh, Select, Sort, VideoPlay } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { medicalTechApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import type { MedicalTask } from "../../types";
import { sortTasksByTriage } from "../../utils/triage";
import DataTable from "../common/DataTable.vue";
import EvidenceDrawer from "../common/EvidenceDrawer.vue";
import type { EvidenceDetailItem, EvidenceSection, EvidenceTimelineItem } from "../common/evidence";

const props = defineProps<{ mode: string; pageKey: string }>();
const workflow = useWorkflowStore();
const isLab = computed(() => props.mode === "LAB_TEST");
const patientIdQuery = ref("");
const patientNameQuery = ref("");
const currentPage = ref(1);
const pageSize = ref(12);
const triageEnabled = ref(false);
const rawRows = computed(() => isLab.value ? workflow.labTasks : workflow.examTasks);
const pageKind = computed<"queue" | "entry" | "result" | "management">(() => {
  const key = props.pageKey || "";
  if (key.includes("result")) return "result";
  if (key.includes("entry")) return "entry";
  if (key.includes("management")) return "management";
  return "queue";
});
const roleScopeHint = computed(() => isLab.value
  ? "当前页面只显示已缴费的检验任务，例如血常规、C 反应蛋白、尿常规等；心电图、胸片、超声等检查项目请到检查医生端处理。"
  : "当前页面只显示已缴费的检查任务，例如心电图、胸片、超声等；血常规、C 反应蛋白等取样化验项目属于检验，请到检验医生端处理。");
const rows = computed(() => {
  const idQuery = patientIdQuery.value.trim().toLowerCase();
  const nameQuery = patientNameQuery.value.trim().toLowerCase();
  return rawRows.value.filter((task) => {
    const idText = [
      task.id,
      task.patientId,
      task.visitCaseId
    ].filter((value) => value !== undefined && value !== null).join(" ").toLowerCase();
    const nameText = [
      task.patientName,
      task.itemName,
      task.executionSummary,
      task.finalResult?.conclusion,
      task.finalResult?.resultContent
    ].filter(Boolean).join(" ").toLowerCase();
    return (!idQuery || idText.includes(idQuery)) && (!nameQuery || nameText.includes(nameQuery));
  });
});
const pageRows = computed(() => {
  if (pageKind.value === "management") return rows.value;
  const statusesByPage: Record<"queue" | "entry" | "result" | "management", string[]> = {
    queue: ["CREATED"],
    entry: isLab.value ? ["SAMPLE_COLLECTED", "ACCEPTED", "IN_PROGRESS"] : ["ACCEPTED", "IN_PROGRESS"],
    result: ["COMPLETED"],
    management: []
  };
  const statuses = statusesByPage[pageKind.value];
  return rows.value.filter((task) => statuses.includes(String(task.status || "").toUpperCase()));
});
const displayRows = computed(() => {
  if (!triageEnabled.value) {
    return pageRows.value.map((task) => ({
      ...task,
      statusText: formatStatus(task.status)
    }));
  }
  return sortTasksByTriage(pageRows.value).map(({ task, priority, priorityLabel, waitingMinutes }) => ({
    ...task,
    statusText: formatStatus(task.status),
    triagePriority: priority,
    triagePriorityLabel: priorityLabel,
    triageWaitingMinutes: waitingMinutes
  }));
});
const pagedRows = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value;
  return displayRows.value.slice(start, start + pageSize.value);
});
const pageTitle = computed(() => isLab.value ? "检验工作台" : "检查工作台");
const pageTaskText = computed(() => {
  if (pageKind.value === "queue") return "待接收申请";
  if (pageKind.value === "entry") return isLab.value ? "采样接收任务" : "到检执行任务";
  if (pageKind.value === "result") return "待回流结果";
  return "全量任务";
});
const pageMeta = computed(() => {
  const kind = isLab.value ? "检验" : "检查";
  const key = props.pageKey || "";
  if (key.includes("result")) {
    return {
      title: `${kind}结果录入`,
      kicker: "结果回流",
      description: `完成执行摘要、AI 辅助复核与最终结论保存，结果会回流医生端和患者端。`,
      focus: "先完成执行，再保存结果"
    };
  }
  if (key.includes("entry")) {
    return {
      title: isLab.value ? "检验标本录入" : `${kind}患者录入`,
      kicker: isLab.value ? "标本接收" : "到检登记",
      description: isLab.value
        ? "核对患者身份、检验项目与标本状态，完成标本接收和检验执行登记。"
        : `核对患者身份与${kind}项目，选择任务后按状态完成接收和执行登记。`,
      focus: isLab.value ? "先接收标本，再执行检验" : "先核对患者，再处理任务"
    };
  }
  if (key.includes("management")) {
    return {
      title: `${kind}闭环管理`,
      kicker: "全量追踪",
      description: `集中查看${kind}任务状态、AI 证据、最终报告与回流结果。`,
      focus: "按状态追踪任务闭环"
    };
  }
  return {
    title: `${kind}申请处理`,
    kicker: "申请队列",
    description: `处理医生开立且已缴费的${kind}申请，选择任务后按流程接收和执行。`,
    focus: "从待处理申请开始"
  };
});
const selectedTaskId = ref<number>();
const aiReport = ref<any>();
const imageAnalysis = ref<any>();
const aiReportHistory = ref<any[]>([]);
const imageAnalysisHistory = ref<any[]>([]);
const actionInProgress = ref("");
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
const selectedTask = computed(() => {
  if (!selectedTaskId.value) return undefined;
  return pageRows.value.find((task) => task.id === selectedTaskId.value);
});
const canCollectSample = computed(() => isLab.value && selectedTask.value?.status === "CREATED");
const canAccept = computed(() => Boolean(selectedTask.value)
  && (isLab.value ? selectedTask.value?.status === "SAMPLE_COLLECTED" : selectedTask.value?.status === "CREATED"));
const canStart = computed(() => selectedTask.value?.status === "ACCEPTED");
const canCompleteExecution = computed(() => selectedTask.value?.status === "IN_PROGRESS" && form.executionSummary.trim().length > 0);
const canRequestAi = computed(() => selectedTask.value?.status === "COMPLETED");
const resolvedAiReviewStatuses = new Set(["ADOPTED", "MODIFIED", "MODIFIED_ADOPTED", "REJECTED"]);
const aiReportReviewResolved = computed(() => !aiReport.value?.id
  || resolvedAiReviewStatuses.has(String(aiReport.value.status || aiReport.value.reviewStatus || "").toUpperCase()));
const imageAnalysisReviewResolved = computed(() => !imageAnalysis.value?.id
  || resolvedAiReviewStatuses.has(String(imageAnalysis.value.reviewStatus || imageAnalysis.value.status || "").toUpperCase()));
const aiEvidenceReviewResolved = computed(() => aiReportReviewResolved.value && imageAnalysisReviewResolved.value);
const canSubmitFinal = computed(() => selectedTask.value?.status === "COMPLETED"
  && form.resultContent.trim().length > 0 && form.conclusion.trim().length > 0
  && aiEvidenceReviewResolved.value);
const selectedTaskActionHint = computed(() => selectedTask.value ? taskActionHint(selectedTask.value) : "请先在列表中点击“选择”，再执行后续操作。");
const selectedTaskLabel = computed(() => selectedTask.value
  ? `${selectedTask.value.id} / ${selectedTask.value.patientName || "-"} / ${selectedTask.value.itemName} / ${formatStatus(selectedTask.value.status)}`
  : "请先点击列表中的“选择”");
const statusCounts = computed(() => {
  const list = rows.value;
  const count = (statuses: string[]) => list.filter((task) => statuses.includes(String(task.status || "").toUpperCase())).length;
  return {
    pending: count(isLab.value ? ["CREATED", "SAMPLE_COLLECTED"] : ["CREATED"]),
    running: count(["ACCEPTED", "IN_PROGRESS"]),
    completed: count(["COMPLETED"]),
    final: count(["FINAL_RESULT", "FINAL_RESULT_CONFIRMED", "REPORTED"])
  };
});
const resultPendingCount = computed(() => rows.value.filter((task) => String(task.status || "").toUpperCase() === "COMPLETED").length);
const showQueueActions = computed(() => pageKind.value === "queue" || pageKind.value === "management");
const showSampleAction = computed(() => isLab.value && (pageKind.value === "queue" || pageKind.value === "management"));
const showAcceptAction = computed(() => showQueueActions.value || (isLab.value && pageKind.value === "entry"));
const showEntryActions = computed(() => pageKind.value === "entry" || pageKind.value === "management");
const showExecutionWorkspace = computed(() => pageKind.value === "entry" || pageKind.value === "management");
const showResultWorkspace = computed(() => showExecutionWorkspace.value || pageKind.value === "result" || pageKind.value === "management");
const showAiWorkspace = computed(() => pageKind.value === "result" || pageKind.value === "management");
const showFinalWorkspace = computed(() => pageKind.value === "result" || pageKind.value === "management");
const workspaceTitle = computed(() => {
  if (pageKind.value === "entry") return isLab.value ? "标本接收与检验执行" : "到检执行登记";
  if (pageKind.value === "result") return "AI 复核与结果回流";
  return "执行、AI 复核与结果回流";
});
const emptyText = computed(() => {
  const kind = isLab.value ? "检验" : "检查";
  if (pageKind.value === "queue") return `暂无待接收${kind}申请。已接收、执行中和已回流的任务请到其他页面查看。`;
  if (pageKind.value === "entry") {
    return isLab.value
      ? "暂无已采样待接收或执行中的检验任务。请先在检验申请页完成标本采集。"
      : `暂无需要到检录入或执行中的${kind}任务。请先在${kind}申请页接收任务。`;
  }
  if (pageKind.value === "result") return `暂无待录入结果的${kind}任务。任务完成执行后会进入这里。`;
  return `暂无${kind}任务。请确认项目类型是否匹配当前角色，并确认患者或收费员已完成缴费。`;
});
const activeStep = computed(() => {
  const status = String(selectedTask.value?.status || "").toUpperCase();
  if (!selectedTask.value) return 0;
  if (["FINAL_RESULT", "FINAL_RESULT_CONFIRMED", "REPORTED"].includes(status)) return 4;
  if (status === "COMPLETED") return 3;
  if (["ACCEPTED", "IN_PROGRESS"].includes(status)) return 2;
  return 1;
});
const workflowSteps = computed(() => [
  { index: 1, title: "选择任务", text: selectedTask.value ? `#${selectedTask.value.id}` : "未选择" },
  { index: 2, title: isLab.value ? "采样接收" : "接收执行", text: activeStep.value >= 3 ? "已完成" : activeStep.value >= 2 ? "处理中" : "待处理" },
  { index: 3, title: "AI 复核", text: aiReport.value || imageAnalysis.value ? "有证据" : "按需生成" },
  { index: 4, title: "结果回流", text: activeStep.value >= 4 ? "已回流" : "待保存" }
]);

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
    MODIFIED: "已修改采纳",
    MODIFIED_ADOPTED: "已修改采纳",
    REJECTED: "已拒绝",
    CANCELLED: "已取消"
  };
  return map[String(status || "").toUpperCase()] || status || "-";
}

function triagePriorityTagType(priority?: string): "danger" | "warning" | "success" | "info" {
  if (priority === "EMERGENCY") return "danger";
  if (priority === "HIGH") return "warning";
  if (priority === "FASTING") return "success";
  return "info";
}

function formatTaskType(type?: string) {
  const map: Record<string, string> = {
    LAB_TEST: "检验",
    EXAMINATION: "检查",
    TREATMENT: "处置"
  };
  return map[String(type || "").toUpperCase()] || type || "-";
}

function formatAiScenario(scenario?: string) {
  const map: Record<string, string> = {
    LAB_REPORT_ASSIST: "检验报告辅助",
    EXAMINATION_REPORT_ASSIST: "检查报告辅助",
    IMAGE_ANALYSIS_ASSIST: "影像分析辅助"
  };
  return map[String(scenario || "").toUpperCase()] || "AI 辅助";
}

function parseJsonObject(value: unknown) {
  if (!value) return undefined;
  if (typeof value === "object") return value as Record<string, unknown>;
  if (typeof value !== "string") return undefined;
  try {
    const parsed = JSON.parse(value);
    return typeof parsed === "object" && parsed !== null ? parsed as Record<string, unknown> : undefined;
  } catch {
    return undefined;
  }
}

function toggleTriageSort() {
  triageEnabled.value = !triageEnabled.value;
}

function structuredReportSummary(report: any) {
  const data = parseJsonObject(report?.structuredResultJson);
  const lines = [
    data?.summary,
    data?.interpretation,
    data?.clinicalRelevance,
    data?.reviewHint
  ]
    .map((item) => typeof item === "string" ? item.trim() : "")
    .filter(Boolean);
  return Array.from(new Set(lines)).join("\n");
}

function reportDetailText(report: any) {
  const structured = structuredReportSummary(report);
  return structured || reportDraftText(report);
}

function formatDateTime(value?: string) {
  return value ? value.replace("T", " ") : "-";
}

function historyRows(rows: any[], type: "report" | "image") {
  return rows.map((row, index) => ({
    sequence: `第 ${index + 1} 次`,
    statusText: formatStatus(row.status || row.reviewStatus),
    reviewComment: row.reviewComment || "-",
    reviewedAt: formatDateTime(row.reviewedAt),
    scenarioText: type === "report" ? formatAiScenario(row.aiScenario) : "影像分析辅助"
  }));
}

function taskActionHint(task: MedicalTask) {
  const status = String(task.status || "").toUpperCase();
  if (isLab.value && status === "CREATED") return "下一步请点击“标本采集”。";
  if ((!isLab.value && status === "CREATED") || (isLab.value && status === "SAMPLE_COLLECTED")) return "下一步请点击“接收任务”。";
  if (status === "ACCEPTED") return "下一步请点击“开始执行”。";
  if (status === "IN_PROGRESS") return "填写执行摘要后点击“完成执行状态”。";
  if (status === "COMPLETED") return "可生成 AI 初步报告并人工复核，或直接填写最终结果和结论后回流。";
  if (["FINAL_RESULT", "FINAL_RESULT_CONFIRMED"].includes(status)) return "该任务结果已回流，可点击“详情”查看证据。";
  return "请根据任务状态继续处理。";
}

function timelineType(status?: string): EvidenceTimelineItem["type"] {
  const normalized = String(status || "").toUpperCase();
  if (["COMPLETED", "FINAL_RESULT", "FINAL_RESULT_CONFIRMED", "ADOPTED", "MODIFIED", "MODIFIED_ADOPTED"].includes(normalized)) return "success";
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
      status: formatStatus("CREATED"),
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
      status: formatStatus("FINAL_RESULT_CONFIRMED"),
      description: task.finalResult.conclusion || task.finalResult.resultContent || "最终结果已保存并回流医生端。",
      type: "success" as const
    }] : [])
  );
  return steps;
}

async function openTaskDetail(row: MedicalTask) {
  selectTask(row);
  await loadAiEvidenceForTask(row);
  const result = row.finalResult;
  const detailKind = row.taskType === "LAB_TEST" ? "检验" : "检查";
  openEvidenceDetail({
    title: `${detailKind}任务 #${row.id}`,
    subtitle: "任务执行、AI 辅助、人工复核和最终结果证据",
    summary: [
      { label: "任务ID", value: row.id },
      { label: "任务类型", value: formatTaskType(row.taskType || props.mode) },
      { label: "就诊ID", value: row.visitCaseId },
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
          { label: "结论", value: result?.conclusion, span: 2 }
        ],
        text: result?.resultContent || form.resultContent
      },
      ...(aiReport.value?.id ? [{
        title: "AI 报告复核证据",
        items: [
          { label: "辅助类型", value: formatAiScenario(aiReport.value?.aiScenario) },
          { label: "复核状态", value: formatStatus(aiReport.value?.status || aiReport.value?.reviewStatus), tagType: timelineType(aiReport.value?.status || aiReport.value?.reviewStatus) as any },
          { label: "复核时间", value: formatDateTime(aiReport.value?.reviewedAt) },
          { label: "复核意见", value: aiReport.value?.reviewComment || form.reportReviewComment, span: 2 }
        ],
        text: reportDetailText(aiReport.value),
        table: aiReportHistory.value.length > 1 ? {
          title: "历史 AI 初步报告",
          rows: historyRows(aiReportHistory.value, "report"),
          columns: [
            { prop: "sequence", label: "次数", width: 100 },
            { prop: "scenarioText", label: "辅助类型" },
            { prop: "statusText", label: "复核状态", width: 130 },
            { prop: "reviewComment", label: "复核意见" },
            { prop: "reviewedAt", label: "复核时间" }
          ],
          emptyText: "暂无 AI 初步报告"
        } : undefined
      }] : []),
      ...(!isLab.value && imageAnalysis.value?.id ? [{
        title: "影像分析复核证据",
        items: [
          { label: "影像编号", value: imageAnalysis.value?.imageId || form.imageId },
          { label: "复核状态", value: formatStatus(imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status), tagType: timelineType(imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status) as any },
          { label: "风险等级", value: displayAiValue(imageAnalysis.value?.riskLevel) },
          { label: "置信度", value: displayAiValue(imageAnalysis.value?.confidence) },
          { label: "复核时间", value: formatDateTime(imageAnalysis.value?.reviewedAt) },
          { label: "复核意见", value: imageAnalysis.value?.reviewComment || form.imageReviewComment, span: 2 },
          { label: "影像结论", value: imageFindingText(imageAnalysis.value), span: 2 }
        ],
        table: imageAnalysisHistory.value.length > 1 ? {
          title: "历史影像 AI 分析",
          rows: historyRows(imageAnalysisHistory.value, "image"),
          columns: [
            { prop: "sequence", label: "次数", width: 100 },
            { prop: "imageId", label: "影像编号" },
            { prop: "statusText", label: "复核状态", width: 130 },
            { prop: "reviewComment", label: "复核意见" },
            { prop: "reviewedAt", label: "复核时间" }
          ],
          emptyText: "暂无影像 AI 分析"
        } : undefined
      }] : [])
    ],
    evidence: reviewEvidence.value,
    raw: row
  });
}

function selectTask(row: MedicalTask) {
  selectedTaskId.value = row.id;
  aiReport.value = undefined;
  imageAnalysis.value = undefined;
  aiReportHistory.value = [];
  imageAnalysisHistory.value = [];
  reviewEvidence.value = [];
  ElMessage.success(`已选择任务 ${row.id} / ${row.itemName}。${taskActionHint(row)}`);
}

function pushReviewEvidence(message: string) {
  reviewEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...reviewEvidence.value].slice(0, 8);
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

function reportDraftText(report: any) {
  return report?.reportContent || report?.content || report?.draftContent || report?.resultContent || report?.findingText || "";
}

function imageFindingText(analysis: any) {
  return analysis?.findingText || analysis?.analysisText || analysis?.resultContent || analysis?.content || "";
}

function displayAiValue(value: unknown) {
  const text = String(value || "").trim();
  if (!text || ["UNKNOWN", "MODEL_UNSPECIFIED", "UNSPECIFIED", "NULL"].includes(text.toUpperCase())) return "-";
  return text;
}

async function loadAiEvidenceForTask(task: MedicalTask) {
  const [reports, images] = await Promise.allSettled([
    medicalTechApi.aiReports(task.id),
    task.taskType === "EXAMINATION" ? medicalTechApi.imageAnalyses(task.id) : Promise.resolve([])
  ]);
  aiReportHistory.value = reports.status === "fulfilled" ? reports.value : [];
  imageAnalysisHistory.value = images.status === "fulfilled" ? images.value : [];
  aiReport.value = aiReportHistory.value[0] || aiReport.value;
  imageAnalysis.value = imageAnalysisHistory.value[0] || imageAnalysis.value;
  reviewEvidence.value = [
    ...reviewEvidence.value,
    aiReportHistory.value.length ? `历史 AI 初步报告 ${aiReportHistory.value.length} 条，最新状态 ${formatStatus(aiReport.value?.status || aiReport.value?.reviewStatus)}` : "暂无历史 AI 初步报告",
    ...(!isLab.value ? [
      imageAnalysisHistory.value.length ? `历史影像 AI 分析 ${imageAnalysisHistory.value.length} 条，最新状态 ${formatStatus(imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status)}` : "暂无历史影像 AI 分析"
    ] : [])
  ].slice(0, 8);
}

async function refreshCurrentTasks() {
  await workflow.refreshMedicalTechTasks(isLab.value ? "LAB_TEST" : "EXAMINATION");
  if (selectedTaskId.value && !rows.value.some((task) => task.id === selectedTaskId.value)) {
    selectedTaskId.value = undefined;
  }
}

async function runForSelected(action: () => Promise<unknown>, message: string, key = "task-action") {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("医技操作正在处理中，请勿重复提交");
    return;
  }
  if (!selectedTask.value) throw new Error("请先选择任务");
  actionInProgress.value = key;
  try {
    await workflow.run(action, message);
    try {
      await refreshCurrentTasks();
    } catch (error) {
      const detail = error instanceof Error && error.message ? `：${error.message}` : "";
      ElMessage.warning(`任务动作已提交，但列表刷新失败，请手动查询确认${detail}`);
    }
  } finally {
    actionInProgress.value = "";
  }
}

async function collectSample() {
  const confirmed = await confirmOrCancel(
    `确认登记标本采集？\n任务：${selectedTask.value?.id || "-"} / ${selectedTask.value?.itemName || "-"}\n患者：${selectedTask.value?.patientName || "-"}`,
    "确认标本采集",
    { type: "warning", confirmButtonText: "确认采集", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => medicalTechApi.sampleCollect(selectedTask.value!.id), "标本采集已登记", "sample");
}

async function acceptTask() {
  const confirmed = await confirmOrCancel(
    `确认接收任务 ${selectedTask.value?.id || "-"} / ${selectedTask.value?.itemName || "-"}？`,
    "确认接收任务",
    { type: "warning", confirmButtonText: "确认接收", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => medicalTechApi.accept(selectedTask.value!.id), "任务已接收", "accept");
}

async function startTask() {
  const confirmed = await confirmOrCancel(
    `确认开始执行任务 ${selectedTask.value?.id} / ${selectedTask.value?.itemName}？`,
    "确认开始执行",
    { type: "warning", confirmButtonText: "确认开始", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => medicalTechApi.start(selectedTask.value!.id), "任务已开始执行", "start");
}

async function completeExecution() {
  const confirmed = await confirmOrCancel(
    "确认执行摘要已来自真实检查/检验过程，并将任务推进为已完成执行状态？",
    "确认完成执行",
    { type: "warning", confirmButtonText: "确认完成", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(
    () => medicalTechApi.complete(selectedTask.value!.id, form.executionSummary.trim()),
    "执行状态已完成",
    "complete"
  );
}

async function generateAiReport() {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("医技操作正在处理中，请勿重复提交");
    return;
  }
  if (!selectedTask.value) throw new Error("请先选择任务");
  const confirmed = await confirmOrCancel("AI 初步报告只作为辅助草稿，必须人工复核后才能保存最终结果。确认生成？", "生成 AI 初步报告", {
    type: "warning"
  });
  if (!confirmed) return;
  actionInProgress.value = "ai-report";
  try {
    aiReport.value = await workflow.run(() => medicalTechApi.generateAiReport(selectedTask.value!.id, {
      symptom: form.symptom.trim(),
      itemName: selectedTask.value!.itemName,
      executionSummary: form.executionSummary.trim()
    }), "AI 初步报告已生成，待人工复核");
    form.modifiedReportContent = reportDraftText(aiReport.value);
    pushReviewEvidence(`AI 初步报告已生成，当前${formatStatus(aiReport.value?.status || aiReport.value?.reviewStatus)}`);
  } finally {
    actionInProgress.value = "";
  }
}

async function reviewAiReport(action: "ADOPT" | "MODIFY" | "REJECT") {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("医技操作正在处理中，请勿重复提交");
    return;
  }
  if (!aiReport.value?.id) throw new Error("请先生成 AI 初步报告");
  if (action === "MODIFY" && !form.modifiedReportContent.trim()) {
    ElMessage.warning("请填写修改后的报告内容");
    return;
  }
  const confirmed = await confirmOrCancel(
    action === "REJECT" ? "确认拒绝该 AI 初步报告？拒绝后需人工录入最终结果。" : `确认${action === "MODIFY" ? "修改采纳" : "采纳"} AI 初步报告？`,
    action === "REJECT" ? "拒绝 AI 报告" : "确认 AI 报告复核",
    { type: "warning", confirmButtonText: "确认", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  actionInProgress.value = `review-report-${action}`;
  try {
    aiReport.value = await workflow.run(() => medicalTechApi.reviewReport(aiReport.value.id, {
      action,
      modifiedReportContent: action === "MODIFY" ? form.modifiedReportContent.trim() : undefined,
      reviewComment: form.reportReviewComment.trim()
        || (action === "REJECT" ? "人工复核拒绝，改由人工录入最终报告。" : action === "MODIFY" ? "人工修改后采纳。" : "人工复核采纳。")
    }), action === "REJECT" ? "AI 初步报告已拒绝" : "AI 初步报告已人工复核");
    pushReviewEvidence(`AI 初步报告已${formatStatus(aiReport.value?.status || aiReport.value?.reviewStatus)}。`);
  } finally {
    actionInProgress.value = "";
  }
}

async function generateImageAnalysis() {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("医技操作正在处理中，请勿重复提交");
    return;
  }
  if (!selectedTask.value) throw new Error("请先选择任务");
  if (!form.imageId.trim()) {
    ElMessage.warning("请填写来自影像设备或附件系统的影像编号");
    return;
  }
  const confirmed = await confirmOrCancel("影像分析只作为辅助判断，必须人工复核后才能保存最终结果。确认生成？", "生成影像分析", {
    type: "warning"
  });
  if (!confirmed) return;
  actionInProgress.value = "image-analysis";
  try {
    imageAnalysis.value = await workflow.run(() => medicalTechApi.imageAnalysis(selectedTask.value!.id, {
      imageId: form.imageId.trim(),
      itemName: selectedTask.value!.itemName,
      symptom: form.symptom.trim()
    }), "AI 影像分析已生成，待人工复核");
    form.modifiedFindingText = imageFindingText(imageAnalysis.value);
    form.modifiedOverlayJson = imageAnalysis.value?.overlayJson || "";
    pushReviewEvidence(`AI 影像分析已生成，当前${formatStatus(imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status)}`);
  } finally {
    actionInProgress.value = "";
  }
}

async function reviewImageAnalysis(action: "ADOPT" | "MODIFY" | "REJECT") {
  if (actionInProgress.value || workflow.busy) {
    ElMessage.warning("医技操作正在处理中，请勿重复提交");
    return;
  }
  if (!imageAnalysis.value?.id) throw new Error("请先生成影像分析");
  if (action === "MODIFY" && !form.modifiedFindingText.trim()) {
    ElMessage.warning("请填写修改后的影像结论");
    return;
  }
  const confirmed = await confirmOrCancel(
    action === "REJECT" ? "确认拒绝该 AI 影像分析？拒绝后需人工录入最终影像结论。" : `确认${action === "MODIFY" ? "修改采纳" : "采纳"} AI 影像分析？`,
    action === "REJECT" ? "拒绝影像分析" : "确认影像分析复核",
    { type: "warning", confirmButtonText: "确认", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  actionInProgress.value = `review-image-${action}`;
  try {
    imageAnalysis.value = await workflow.run(() => medicalTechApi.reviewImage(imageAnalysis.value.id, {
      action,
      version: imageAnalysis.value.version,
      modifiedFindingText: action === "MODIFY" ? form.modifiedFindingText.trim() : undefined,
      modifiedOverlayJson: action === "MODIFY" && form.modifiedOverlayJson.trim() ? form.modifiedOverlayJson.trim() : undefined,
      reviewComment: form.imageReviewComment.trim()
        || (action === "REJECT" ? "人工复核拒绝，改由人工录入最终影像结论。" : action === "MODIFY" ? "人工修正影像结论后采纳。" : "影像分析人工复核采纳。")
    }), action === "REJECT" ? "影像分析已拒绝" : "影像分析已人工复核");
    pushReviewEvidence(`AI 影像分析已${formatStatus(imageAnalysis.value?.reviewStatus || imageAnalysis.value?.status)}。`);
  } finally {
    actionInProgress.value = "";
  }
}

async function submitFinalResult() {
  const confirmed = await confirmOrCancel(
    "确认最终结果和结论已由医技人员复核，并回流医生端/患者端？",
    "确认最终结果回流",
    { type: "warning", confirmButtonText: "确认回流", cancelButtonText: "取消" }
  );
  if (!confirmed) return;
  await runForSelected(() => medicalTechApi.finalResult(selectedTask.value!.id, {
    resultContent: form.resultContent.trim(),
    conclusion: form.conclusion.trim()
  }), isLab.value ? "检验最终结果已保存" : "检查最终结果已保存", "final");
}

watch(selectedTask, (task) => {
  if (!task) {
    form.executionSummary = "";
    form.symptom = "";
    form.imageId = "";
    form.reportReviewComment = "";
    form.imageReviewComment = "";
    form.modifiedReportContent = "";
    form.modifiedFindingText = "";
    form.modifiedOverlayJson = "";
    form.resultContent = "";
    form.conclusion = "";
    aiReport.value = undefined;
    imageAnalysis.value = undefined;
    aiReportHistory.value = [];
    imageAnalysisHistory.value = [];
    reviewEvidence.value = [];
    return;
  }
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

watch([patientIdQuery, patientNameQuery, () => props.pageKey, triageEnabled], () => {
  currentPage.value = 1;
});

watch(pageRows, (nextRows) => {
  if (selectedTaskId.value && !nextRows.some((task) => task.id === selectedTaskId.value)) {
    selectedTaskId.value = undefined;
  }
  const maxPage = Math.max(1, Math.ceil(nextRows.length / pageSize.value));
  if (currentPage.value > maxPage) currentPage.value = maxPage;
});
</script>

<template>
  <div class="page tech-workspace-page">
    <section class="tech-command surface">
      <div class="tech-command-main">
        <span class="tech-kicker">{{ pageMeta.kicker }}</span>
        <h2>{{ pageMeta.title }}</h2>
        <p>{{ pageMeta.description }}</p>
      </div>
      <div class="tech-flow" :aria-label="isLab ? '检验流程' : '检查流程'">
        <div
          v-for="step in workflowSteps"
          :key="step.title"
          :class="['tech-step', { 'is-active': activeStep === step.index, 'is-done': activeStep > step.index }]"
        >
          <span>{{ step.index }}</span>
          <strong>{{ step.title }}</strong>
          <small>{{ step.text }}</small>
        </div>
      </div>
    </section>

    <section class="tech-metrics" aria-label="任务统计">
      <div class="tech-metric">
        <span>{{ pageTaskText }}</span>
        <strong>{{ displayRows.length }}</strong>
        <small>{{ pageMeta.focus }}</small>
      </div>
      <div class="tech-metric">
        <span>待接收</span>
        <strong>{{ statusCounts.pending }}</strong>
        <small>{{ isLab ? '待采样或待接收' : '待接收执行' }}</small>
      </div>
      <div class="tech-metric">
        <span>执行中</span>
        <strong>{{ statusCounts.running }}</strong>
        <small>已接收或执行中</small>
      </div>
      <div class="tech-metric">
        <span>待录结果</span>
        <strong>{{ resultPendingCount }}</strong>
        <small>执行完成待回流</small>
      </div>
      <div class="tech-metric">
        <span>已回流</span>
        <strong>{{ statusCounts.final }}</strong>
        <small>医生端可查看</small>
      </div>
    </section>

    <section class="surface section tech-list-panel">
      <div class="tech-section-head">
        <div>
          <span class="tech-kicker">{{ pageTitle }}</span>
          <h2 class="section-title">任务队列</h2>
        </div>
        <div class="tech-selected-pill" :class="{ 'is-empty': !selectedTask }">
          <span>当前任务</span>
          <strong>{{ selectedTask?.id || '未选择' }}</strong>
        </div>
      </div>
      <div class="tech-filterbar">
        <el-input v-model="patientIdQuery" clearable placeholder="患者/就诊/任务编号" />
        <el-input v-model="patientNameQuery" clearable placeholder="患者姓名/项目/结论" />
        <el-button :icon="Refresh" :disabled="Boolean(actionInProgress) || workflow.busy" @click="refreshCurrentTasks">查询</el-button>
        <el-button v-if="showSampleAction" :icon="Select" :loading="actionInProgress === 'sample'" :disabled="Boolean(actionInProgress) || workflow.busy || !canCollectSample" @click="collectSample">标本采集</el-button>
        <el-button v-if="showAcceptAction" :icon="Select" :loading="actionInProgress === 'accept'" :disabled="Boolean(actionInProgress) || workflow.busy || !canAccept" @click="acceptTask">接收任务</el-button>
        <el-button v-if="showEntryActions" :icon="VideoPlay" type="primary" :loading="actionInProgress === 'start'" :disabled="Boolean(actionInProgress) || workflow.busy || !canStart" @click="startTask">开始执行</el-button>
        <el-button
          :icon="Sort"
          :type="triageEnabled ? 'success' : 'info'"
          plain
          :aria-pressed="triageEnabled"
          :title="triageEnabled ? '关闭后恢复原始队列顺序' : '按急症/高优、空腹与等待时长重排队列'"
          @click="toggleTriageSort"
        >
          AI 智能分诊排序{{ triageEnabled ? "（已开启）" : "" }}
        </el-button>
      </div>
      <div class="tech-scope-note">
        {{ roleScopeHint }}
      </div>
      <DataTable
        :rows="pagedRows"
        :empty-text="emptyText"
        :columns="[
          { prop: 'id', label: '编号', width: 90 },
          { prop: 'visitCaseId', label: '就诊ID', width: 110 },
          { prop: 'patientName', label: '患者姓名' },
          { prop: 'itemName', label: '项目名称' },
          { prop: 'statusText', label: '状态', width: 130 }
        ]"
      >
        <el-table-column v-if="triageEnabled" label="分诊优先级" width="150">
          <template #default="{ row }">
            <div class="triage-cell">
              <el-tag :type="triagePriorityTagType(row.triagePriority)" size="small" effect="light">
                {{ row.triagePriorityLabel }}
              </el-tag>
              <small>等待 {{ row.triageWaitingMinutes }} 分钟</small>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <div class="tech-row-actions">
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
      <div class="tech-table-footer">
        <span>共 {{ displayRows.length }} 条任务</span>
        <el-pagination
          v-model:current-page="currentPage"
          v-model:page-size="pageSize"
          background
          layout="sizes, prev, pager, next"
          :page-sizes="[8, 12, 20]"
          :total="displayRows.length"
        />
      </div>
    </section>

    <section v-if="showResultWorkspace" class="surface section tech-result-panel">
      <div class="tech-section-head">
        <div>
          <span class="tech-kicker">结果工作区</span>
          <h2 class="section-title">{{ workspaceTitle }}</h2>
        </div>
        <el-tag :type="selectedTask ? 'success' : 'info'" effect="light">{{ selectedTask ? formatStatus(selectedTask.status) : '未选择任务' }}</el-tag>
      </div>
      <el-alert
        v-if="selectedTask"
        class="selected-task-alert"
        type="success"
        :closable="false"
        :title="`当前已选择任务 ${selectedTask.id} / ${selectedTask.patientName || '-'} / ${selectedTask.itemName} / ${formatStatus(selectedTask.status)}`"
        :description="selectedTaskActionHint"
      />
      <el-form class="tech-result-form" label-position="top">
        <div class="tech-form-grid">
          <section v-if="showExecutionWorkspace" class="tech-form-block">
            <div class="tech-form-block-head">
              <strong>{{ isLab ? '标本与执行登记' : '执行登记' }}</strong>
              <span>{{ isLab ? '先接收已采样标本，再推进检验执行状态' : '先选择任务，再推进执行状态' }}</span>
            </div>
            <el-form-item label="当前任务">
              <el-input :model-value="selectedTaskLabel" disabled />
            </el-form-item>
            <el-form-item label="执行摘要">
              <el-input v-model="form.executionSummary" type="textarea" :rows="3" placeholder="录入真实执行摘要后完成执行状态" />
            </el-form-item>
            <el-form-item>
              <el-button :loading="actionInProgress === 'complete'" :disabled="Boolean(actionInProgress) || workflow.busy || !canCompleteExecution" @click="completeExecution">完成执行状态</el-button>
            </el-form-item>
          </section>

          <section v-if="showAiWorkspace" class="tech-form-block">
            <div class="tech-form-block-head">
              <strong>AI 辅助复核</strong>
              <span>生成后必须人工采纳、修改采纳或拒绝</span>
            </div>
            <el-form-item label="症状/依据">
              <el-input v-model="form.symptom" placeholder="供 AI 辅助生成使用，不替代人工结果" />
            </el-form-item>
            <el-form-item label="AI 初步报告">
              <div class="tech-button-group">
                <el-button :icon="MagicStick" type="warning" :loading="actionInProgress === 'ai-report'" :disabled="Boolean(actionInProgress) || workflow.busy || !canRequestAi" @click="generateAiReport">生成初步报告</el-button>
                <el-button :disabled="Boolean(actionInProgress) || workflow.busy || !aiReport?.id" @click="reviewAiReport('ADOPT')">采纳</el-button>
                <el-button type="primary" plain :disabled="Boolean(actionInProgress) || workflow.busy || !aiReport?.id" @click="reviewAiReport('MODIFY')">修改采纳</el-button>
                <el-button type="danger" plain :disabled="Boolean(actionInProgress) || workflow.busy || !aiReport?.id" @click="reviewAiReport('REJECT')">拒绝</el-button>
              </div>
            </el-form-item>
            <el-form-item label="AI 复核意见">
              <el-input v-model="form.reportReviewComment" placeholder="报告复核意见" />
            </el-form-item>
          </section>
        </div>
        <el-form-item v-if="showAiWorkspace && aiReport?.id" label="报告复核状态">
          <el-descriptions :column="3" border class="full-width">
            <el-descriptions-item label="报告ID">{{ aiReport.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ formatStatus(aiReport.status || aiReport.reviewStatus) }}</el-descriptions-item>
            <el-descriptions-item label="复核意见">{{ aiReport.reviewComment || form.reportReviewComment || '-' }}</el-descriptions-item>
          </el-descriptions>
        </el-form-item>
        <el-form-item v-if="showAiWorkspace && aiReport?.id" label="修改后报告">
          <el-input v-model="form.modifiedReportContent" type="textarea" :rows="3" placeholder="选择“修改采纳”前填写人工修正后的报告内容" />
        </el-form-item>
        <section v-if="!isLab && showAiWorkspace" class="tech-form-block tech-form-block-wide">
          <div class="tech-form-block-head">
            <strong>影像分析</strong>
            <span>影像编号来自设备或附件系统</span>
          </div>
          <el-form-item label="影像编号">
            <el-input v-model="form.imageId" placeholder="填写真实影像附件或设备编号后再调用影像分析" />
          </el-form-item>
          <el-form-item label="影像分析">
            <div class="tech-button-group">
              <el-button :icon="MagicStick" type="warning" :loading="actionInProgress === 'image-analysis'" :disabled="Boolean(actionInProgress) || workflow.busy || !canRequestAi" @click="generateImageAnalysis">生成影像分析</el-button>
              <el-button :disabled="Boolean(actionInProgress) || workflow.busy || !imageAnalysis?.id" @click="reviewImageAnalysis('ADOPT')">采纳</el-button>
              <el-button type="primary" plain :disabled="Boolean(actionInProgress) || workflow.busy || !imageAnalysis?.id" @click="reviewImageAnalysis('MODIFY')">修改采纳</el-button>
              <el-button type="danger" plain :disabled="Boolean(actionInProgress) || workflow.busy || !imageAnalysis?.id" @click="reviewImageAnalysis('REJECT')">拒绝</el-button>
            </div>
          </el-form-item>
          <el-form-item label="影像复核意见">
            <el-input v-model="form.imageReviewComment" placeholder="影像复核意见" />
          </el-form-item>
        </section>
        <el-form-item v-if="!isLab && showAiWorkspace && imageAnalysis?.id" label="影像复核状态">
          <el-descriptions :column="3" border class="full-width">
            <el-descriptions-item label="分析ID">{{ imageAnalysis.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ formatStatus(imageAnalysis.reviewStatus || imageAnalysis.status) }}</el-descriptions-item>
            <el-descriptions-item label="复核意见">{{ imageAnalysis.reviewComment || form.imageReviewComment || '-' }}</el-descriptions-item>
          </el-descriptions>
        </el-form-item>
        <el-form-item v-if="!isLab && showAiWorkspace && imageAnalysis?.id" label="修正影像结论">
          <el-input v-model="form.modifiedFindingText" type="textarea" :rows="2" placeholder="选择“修改采纳”前填写人工修正后的影像结论" />
        </el-form-item>
        <el-form-item v-if="!isLab && showAiWorkspace && imageAnalysis?.id" label="Overlay 修正">
          <el-input v-model="form.modifiedOverlayJson" type="textarea" :rows="2" placeholder="可选：修正后的 overlay JSON" />
        </el-form-item>
        <section v-if="showFinalWorkspace" class="tech-form-block tech-form-block-wide">
          <div class="tech-form-block-head">
            <strong>最终回流</strong>
            <span>最终结果会进入医生端检查/检验摘要</span>
          </div>
          <el-form-item label="最终结果">
            <el-input v-model="form.resultContent" type="textarea" :rows="3" placeholder="医技人员确认后的最终结果" />
          </el-form-item>
          <el-form-item label="结论">
            <el-input v-model="form.conclusion" placeholder="最终结论" />
          </el-form-item>
        </section>
        <el-alert
          v-if="selectedTask?.status === 'COMPLETED' && !aiEvidenceReviewResolved"
          title="已生成 AI 初步报告或影像分析，请先完成采纳、修改采纳或拒绝复核，再保存最终结果回流。"
          type="warning"
          :closable="false"
          class="evidence-alert"
        />
        <el-form-item v-if="showFinalWorkspace">
          <el-button type="success" :loading="actionInProgress === 'final'" :disabled="Boolean(actionInProgress) || workflow.busy || !canSubmitFinal" @click="submitFinalResult">保存最终结果并回流</el-button>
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
.tech-workspace-page {
  gap: 16px;
  color: #203243;
}

.tech-command {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(420px, 0.9fr);
  gap: 18px;
  align-items: stretch;
  padding: 22px;
  overflow: hidden;
  border-radius: 8px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.98) 0%, rgba(243, 249, 252, 0.97) 54%, rgba(247, 252, 249, 0.96) 100%);
  box-shadow: 0 18px 40px rgba(22, 45, 68, 0.07);
}

.tech-command-main {
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-height: 112px;
}

.tech-kicker {
  color: #247f68;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0;
}

.tech-command h2 {
  margin: 8px 0 10px;
  color: #1c2838;
  font-size: 24px;
  line-height: 1.2;
}

.tech-command p {
  max-width: 720px;
  margin: 0;
  color: #627184;
  line-height: 1.7;
}

.tech-flow {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.tech-step {
  min-width: 0;
  padding: 14px;
  border: 1px solid rgba(220, 232, 239, 0.9);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.78);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.72);
}

.tech-step span {
  display: grid;
  width: 28px;
  height: 28px;
  margin-bottom: 10px;
  place-items: center;
  border-radius: 50%;
  background: #eaf1f6;
  color: #536579;
  font-weight: 800;
}

.tech-step strong,
.tech-step small {
  display: block;
}

.tech-step strong {
  color: #263241;
  font-size: 14px;
}

.tech-step small {
  margin-top: 5px;
  color: #7a8797;
}

.tech-step.is-active {
  border-color: #2f8fb8;
  background: linear-gradient(180deg, #f0f8fb, #ffffff);
}

.tech-step.is-active span {
  background: #2f8fb8;
  color: #fff;
}

.tech-step.is-done span {
  background: #2f9b7c;
  color: #fff;
}

.tech-metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
}

.tech-metric {
  min-height: 92px;
  padding: 15px;
  border: 1px solid rgba(220, 232, 239, 0.9);
  border-radius: 8px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(247, 251, 253, 0.98));
  box-shadow: 0 12px 28px rgba(22, 45, 68, 0.055);
}

.tech-metric span,
.tech-metric small {
  display: block;
  color: #6b7788;
}

.tech-metric strong {
  display: block;
  margin: 7px 0 4px;
  color: #1f2d3d;
  font-size: 24px;
}

.tech-section-head {
  display: flex;
  justify-content: space-between;
  gap: 14px;
  align-items: flex-start;
  margin-bottom: 16px;
}

.tech-section-head .section-title {
  margin: 4px 0 0;
}

.tech-selected-pill {
  min-width: 132px;
  padding: 10px 13px;
  border: 1px solid rgba(207, 230, 220, 0.95);
  border-radius: 8px;
  background: linear-gradient(180deg, #f7fffb, #edf9f3);
  text-align: right;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.84);
}

.tech-selected-pill.is-empty {
  border-color: #dce8ef;
  background: #f7fafc;
}

.tech-selected-pill span,
.tech-selected-pill strong {
  display: block;
}

.tech-selected-pill span {
  color: #768394;
  font-size: 12px;
}

.tech-selected-pill strong {
  color: #233244;
  font-size: 16px;
}

.tech-filterbar {
  display: grid;
  grid-template-columns: minmax(180px, 240px) minmax(180px, 260px) repeat(5, max-content);
  gap: 10px;
  align-items: center;
  margin-bottom: 14px;
  padding: 12px;
  border: 1px solid rgba(217, 229, 238, 0.78);
  border-radius: 8px;
  background: rgba(248, 251, 253, 0.72);
}

.triage-cell {
  display: grid;
  gap: 4px;
  justify-items: start;
}

.triage-cell small {
  color: #7a8797;
  font-size: 11px;
}

.tech-scope-note {
  position: relative;
  margin-bottom: 14px;
  padding: 11px 14px 11px 17px;
  border: 1px solid rgba(216, 233, 240, 0.95);
  border-radius: 8px;
  background:
    linear-gradient(90deg, rgba(245, 250, 252, 0.98), rgba(248, 252, 249, 0.98));
  color: #536579;
  line-height: 1.6;
}

.tech-scope-note::before {
  position: absolute;
  top: 12px;
  bottom: 12px;
  left: 0;
  width: 3px;
  border-radius: 999px;
  background: #2f8fb8;
  content: "";
}

.tech-row-actions,
.tech-button-group {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.tech-row-actions :deep(.el-button) {
  min-width: 68px;
  border-radius: 999px;
}

.tech-button-group :deep(.el-button) {
  min-height: 34px;
  border-radius: 999px;
  font-weight: 700;
}

.tech-row-actions :deep(.el-button + .el-button),
.tech-button-group :deep(.el-button + .el-button) {
  margin-left: 0;
}

.tech-table-footer {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  align-items: center;
  padding: 12px 2px 0;
  color: #6b7788;
}

.tech-list-panel,
.tech-result-panel {
  overflow: hidden;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(250, 253, 254, 0.96));
}

.tech-result-form {
  margin-top: 14px;
}

.tech-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.tech-form-block:only-child {
  grid-column: 1 / -1;
}

.tech-form-block {
  position: relative;
  padding: 16px 18px 18px;
  border: 1px solid rgba(220, 232, 239, 0.92);
  border-radius: 8px;
  background:
    linear-gradient(180deg, rgba(252, 254, 255, 0.98), rgba(247, 251, 252, 0.98));
}

.tech-form-block::before {
  position: absolute;
  top: 0;
  right: 18px;
  left: 18px;
  height: 3px;
  border-radius: 0 0 999px 999px;
  background: linear-gradient(90deg, rgba(47, 143, 184, 0.55), rgba(47, 155, 124, 0.46), rgba(183, 119, 22, 0.36));
  content: "";
}

.tech-form-block-wide {
  margin-top: 16px;
}

.tech-form-block-head {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  align-items: flex-start;
  margin-bottom: 14px;
}

.tech-form-block-head strong {
  color: #243243;
  font-size: 16px;
}

.tech-form-block-head span {
  color: #7a8797;
  font-size: 12px;
  line-height: 1.6;
  text-align: right;
}

.tech-workspace-page :deep(.el-input__wrapper),
.tech-workspace-page :deep(.el-textarea__inner) {
  border-radius: 8px;
  box-shadow: 0 0 0 1px rgba(217, 229, 238, 0.95) inset;
}

.tech-workspace-page :deep(.el-input__wrapper:hover),
.tech-workspace-page :deep(.el-textarea__inner:hover) {
  box-shadow: 0 0 0 1px rgba(47, 143, 184, 0.42) inset;
}

.tech-workspace-page :deep(.el-input__wrapper.is-focus),
.tech-workspace-page :deep(.el-textarea__inner:focus) {
  box-shadow:
    0 0 0 1px rgba(31, 122, 168, 0.66) inset,
    0 0 0 3px rgba(31, 122, 168, 0.08);
}

.tech-workspace-page :deep(.el-form-item__label) {
  color: #536579;
  font-weight: 700;
}

.tech-result-panel :deep(.el-alert) {
  border-radius: 8px;
}

.tech-result-panel :deep(.el-form-item) {
  margin-bottom: 16px;
}

.tech-result-panel :deep(.el-form-item:last-child) {
  margin-bottom: 0;
}

.selected-task-alert {
  margin-bottom: 14px;
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}

@media (max-width: 1180px) {
  .tech-command,
  .tech-form-grid {
    grid-template-columns: 1fr;
  }

  .tech-filterbar {
    grid-template-columns: 1fr 1fr;
  }
}

@media (max-width: 760px) {
  .tech-flow,
  .tech-metrics,
  .tech-filterbar {
    grid-template-columns: 1fr;
  }

  .tech-section-head,
  .tech-table-footer {
    flex-direction: column;
    align-items: stretch;
  }

  .tech-selected-pill {
    text-align: left;
  }
}
</style>
